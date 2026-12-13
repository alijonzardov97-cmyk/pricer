package com.zardov.pricer.core

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.util.concurrent.TimeUnit

data class Hit(val url: String, val domain: String, val title: String, val snippet: String)

/** Кандидат в поставщики: сайт, найденная почта, оценка «опта» и порог опта с сайта. */
data class Candidate(
    val domain: String,
    val title: String,
    val url: String,
    val email: String,
    val score: Int,
    val optMin: Int?,
    val note: String,
    val price: Double? = null,       // руб/м, найдено на сайте
    val priceNote: String = "",
    val itemKey: String = ""
)

/** Поиск через Yandex Search API v2 и разбор сайтов поставщиков. Сетевые вызовы блокирующие: звать из IO. */
object Search {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Сайты, которые не поставщики: площадки, соцсети, справочники. */
    private val skipDomains = listOf(
        "yandex.", "ya.ru", "avito.", "ozon.", "wildberries.", "aliexpress.", "youtube.", "vk.com", "wikipedia.",
        "dzen.", "pulscen.", "tiu.ru", "market.yandex", "2gis.", "yell.ru", "otzovik.", "irecommend.", "drive2.",
        "habr.", "t.me", "ok.ru", "instagram.", "facebook.", "hh.ru", "rusprofile.", "list-org.", "zakupki.", "sbis."
    )

    fun skipped(domain: String): Boolean = skipDomains.any { domain.contains(it) }

    // ---------- поиск ----------

    fun searchBody(query: String, folder: String, page: Int): String =
        JSONObject().apply {
            put("query", JSONObject().apply {
                put("searchType", "SEARCH_TYPE_RU")
                put("queryText", query)
                put("page", page.toString())
            })
            put("folderId", folder)
            put("responseFormat", "FORMAT_XML")
        }.toString()

    /** Возвращает список найденных страниц или бросает исключение с понятным текстом. */
    fun web(key: String, folder: String, query: String, page: Int = 0): List<Hit> {
        val req = Request.Builder()
            .url("https://searchapi.api.cloud.yandex.net/v2/web/search")
            .header("Authorization", "Api-Key $key")
            .post(searchBody(query, folder, page).toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) throw IllegalStateException("ключ или права не подходят (код ${resp.code})")
            if (!resp.isSuccessful) throw IllegalStateException("поиск ответил кодом ${resp.code}: ${text.take(150)}")
            val raw = JSONObject(text).optString("rawData")
            if (raw.isBlank()) return emptyList()
            val xml = String(Base64.decode(raw, Base64.DEFAULT), Charsets.UTF_8)
            return parseResults(xml)
        }
    }

    /** Tavily: бесплатно 1000 запросов в месяц. Возвращает до 20 результатов за запрос. */
    fun tavily(key: String, query: String, pages: Int = 1): List<Hit> {
        val body = JSONObject().apply {
            put("query", query)
            put("search_depth", "basic")
            put("max_results", (pages * 10).coerceIn(5, 20))
            put("include_answer", false)
        }.toString()
        val req = Request.Builder().url("https://api.tavily.com/search")
            .header("Authorization", "Bearer $key")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            when {
                resp.code == 401 || resp.code == 403 -> throw IllegalStateException("ключ Tavily не подошёл (код ${resp.code})")
                resp.code == 429 || resp.code == 432 || resp.code == 433 -> throw IllegalStateException("лимит Tavily исчерпан (код ${resp.code})")
                !resp.isSuccessful -> throw IllegalStateException("Tavily ответил кодом ${resp.code}: ${text.take(120)}")
            }
            return parseTavily(text)
        }
    }

    fun parseTavily(json: String): List<Hit> {
        val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Hit>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val url = o.optString("url")
            if (url.isBlank()) continue
            out.add(Hit(url, domainOf(url), o.optString("title"), o.optString("content").take(300)))
        }
        return out
    }

    /** Поиск без ключа: HTML-версия DuckDuckGo. Для проб; может отказать при частых запросах. */
    fun free(query: String, page: Int = 0): List<Hit> {
        val url = "https://html.duckduckgo.com/html/?kl=ru-ru&q=" + java.net.URLEncoder.encode(query, "UTF-8") + (if (page > 0) "&s=${page * 30}" else "")
        val req = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            .header("Accept-Language", "ru,en;q=0.8").build()
        client.newCall(req).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("поиск без ключа ответил кодом ${resp.code}")
            val hits = parseFree(html)
            if (hits.isEmpty()) throw IllegalStateException("поиск без ключа ничего не вернул (возможно, временная блокировка); добавьте ключ Яндекса или повторите позже")
            return hits
        }
    }

    fun parseFree(html: String): List<Hit> {
        val doc = Jsoup.parse(html)
        return doc.select("a.result__a").mapNotNull { a ->
            var href = a.attr("href")
            if (href.startsWith("//")) href = "https:$href"
            val real = Regex("[?&]uddg=([^&]+)").find(href)?.groupValues?.get(1)?.let {
                try { java.net.URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { null }
            } ?: href
            if (!real.startsWith("http")) return@mapNotNull null
            val snippet = a.parent()?.parent()?.selectFirst(".result__snippet")?.text().orEmpty()
            Hit(real, domainOf(real), a.text().trim(), snippet.take(300))
        }
    }

    fun parseResults(xml: String): List<Hit> {
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("doc").mapNotNull { d ->
            val url = d.selectFirst("url")?.text()?.trim().orEmpty()
            if (url.isBlank()) return@mapNotNull null
            val domain = domainOf(url)
            Hit(
                url, domain,
                d.selectFirst("title")?.text()?.trim().orEmpty(),
                d.select("passage").joinToString(" ") { it.text() }.take(300)
            )
        }
    }

    fun domainOf(url: String): String = try {
        (URI(url).host ?: "").lowercase().removePrefix("www.")
    } catch (e: Exception) { "" }

    // ---------- разбор сайта ----------

    private val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}")
    private val junkEmail = listOf("example.", "sentry", "wixpress", "domain.", "email.com", "yourmail", "mysite", "test@")
    private val goodPrefix = listOf("opt", "sales", "zakaz", "order", "market", "info", "mail", "office", "kabel", "snab")

    fun pageText(url: String): Pair<String, String>? {
        return try {
            val req = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ct = resp.header("Content-Type").orEmpty()
                if (ct.isNotEmpty() && !ct.contains("html", true)) return null
                val html = resp.body?.string().orEmpty().take(400_000)
                html to url
            }
        } catch (e: Exception) { null }
    }

    /** Скачивает файл (прайс-лист) до maxBytes байт. null — не вышло или файл слишком большой. */
    fun fetchBytes(url: String, maxBytes: Int = 5_000_000): ByteArray? {
        return try {
            val c = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
            val req = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36").build()
            c.newCall(req).execute().use { resp ->
                val body = resp.body ?: return null
                if (!resp.isSuccessful || body.contentLength() > maxBytes) return null
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16384)
                body.byteStream().use { ins ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > maxBytes) return null
                    }
                }
                out.toByteArray()
            }
        } catch (e: Exception) { null }
    }

    fun findEmails(text: String, domain: String): List<String> {
        val all = emailRe.findAll(text).map { it.value.lowercase().trimEnd('.') }
            .filter { e -> junkEmail.none { e.contains(it) } && !e.matches(Regex(".*\\.(png|jpg|jpeg|gif|webp|svg)$")) }
            .distinct().toList()
        fun rank(e: String): Int {
            var r = 0
            if (e.substringAfter('@').removePrefix("www.").let { domain.endsWith(it) || it.endsWith(domain) }) r -= 10
            val pre = e.substringBefore('@')
            val gi = goodPrefix.indexOfFirst { pre.startsWith(it) }
            if (gi >= 0) r -= (goodPrefix.size - gi)
            return r
        }
        return all.sortedBy { rank(it) }
    }

    /** Порог опта: «от 1000 м», «опт от 500 метров». null, если на сайте не нашли. */
    fun optThreshold(text: String): Int? {
        val t = text.lowercase().replace(' ', ' ')
        val re = Regex("(?:опт[\\p{L}]*[^.\\n]{0,40}?)?от\\s*(\\d[\\d ]{0,7})\\s*(?:м(?![\\p{L}])|метр)")
        val ctx = Regex("опт")
        for (m in re.findAll(t)) {
            val around = t.substring(maxOf(0, m.range.first - 60), minOf(t.length, m.range.last + 60))
            if (!ctx.containsMatchIn(around)) continue
            val n = m.groupValues[1].replace(" ", "").toIntOrNull() ?: continue
            if (n in 20..100000) return n
        }
        return null
    }

    fun optScore(text: String): Int {
        val t = text.lowercase()
        var s = 0
        if (Regex("оптом|оптов").containsMatchIn(t)) s += 2
        if (Regex("прайс|price").containsMatchIn(t)) s += 1
        if (Regex("ндс|договор|юридическим лицам|для организаций").containsMatchIn(t)) s += 1
        if (Regex("со склада|в наличии|склад").containsMatchIn(t)) s += 1
        if (Regex("по всей россии|доставка").containsMatchIn(t)) s += 1
        return s
    }

    /** Разбирает сайт: главная и страница контактов. */
    private val ruPriceRe = Regex(
        "(\\d{1,3}(?:[ \u00a0]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)\\s*(?:₽|руб[\\p{L}.]*|р\\.?)\\s*(?:/|за)\\s*(?:1\\s*)?(км|м(?![\\p{L}])|метр[\\p{L}]*|пог)",
        RegexOption.IGNORE_CASE
    )

    /** Все цены за метр в тексте: явные пары «число ₽/м» (за километр делится на 1000). */
    fun metrePrices(text: String): List<Pair<Double, String>> =
        ruPriceRe.findAll(text).mapNotNull { m ->
            val n = m.groupValues[1].replace(Regex("[ \u00a0]"), "").replace(",", ".").toDoubleOrNull() ?: return@mapNotNull null
            val v = if (m.groupValues[2].lowercase() == "км") n / 1000.0 else n
            if (v < 3.0 || v > 60000.0) null else v to m.value
        }.toList()

    fun keyRegex(itemKey: String): Regex {
        val pat = itemKey.map { c -> when { c == 'x' -> "[xх×]"; c == ' ' -> "\\s*[-]?\\s*"; c == '.' -> "[.,]"; c.isLetterOrDigit() -> c.toString(); else -> "\\" + c } }.joinToString("")
        return Regex(pat, RegexOption.IGNORE_CASE)
    }

    /** Цена за метр на сайте: рядом с названием позиции, иначе минимальная явная цена на странице. */
    fun sitePrice(text: String, itemKey: String?): Pair<Double, String>? {
        val flat = text.replace('\u00a0', ' ').replace(Regex("\\s+"), " ")
        if (itemKey != null) {
            val pat = itemKey.map { c -> when { c == 'x' -> "[xх×]"; c == ' ' -> "\\s*"; c == '.' -> "[.,]"; c.isLetterOrDigit() -> c.toString(); else -> "\\" + c } }.joinToString("")
            val rx = Regex(pat, RegexOption.IGNORE_CASE)
            var best: Pair<Double, String>? = null
            for (m in rx.findAll(flat).take(40)) {
                val seg = flat.substring(m.range.last + 1, minOf(flat.length, m.range.last + 90))
                val first = metrePrices(seg).firstOrNull() ?: continue
                if (best == null || first.first < best.first) best = first
            }
            if (best != null) return best
        }
        metrePrices(flat).minByOrNull { it.first }?.let { return it }
        // запасной вариант: «Цена: от 27.32 руб» без единицы. У кабеля это обычно цена за метр, но не всегда
        val m = Regex("цена[^0-9]{0,20}?(?:от\\s*)?(\\d+(?:[.,]\\d{1,2})?)\\s*(?:₽|руб)", RegexOption.IGNORE_CASE).find(flat) ?: return null
        val v = m.groupValues[1].replace(",", ".").toDoubleOrNull() ?: return null
        if (v < 3.0 || v > 60000.0) return null
        return v to ("единица не указана, вероятно за метр: " + m.value.take(60))
    }

    private fun hitNote(h: PriceHit): String = PriceParse.describe(h)

    fun inspect(hit: Hit, itemKey: String? = null): Candidate? {
        // ссылка сразу на прайс-лист: берём цену из файла
        if (PriceList.isFile(hit.url)) {
            if (itemKey == null) return null
            val h = PriceList.fromUrl(hit.url, itemKey) ?: return null
            return Candidate(hit.domain, hit.title.ifBlank { hit.domain }, hit.url, "", 0, h.tiers.firstOrNull()?.fromM, hit.url, h.perM, hitNote(h), itemKey)
        }
        val first = pageText(hit.url) ?: return null
        val html = StringBuilder(first.first)
        val doc = Jsoup.parse(first.first, hit.url)
        val contact = doc.select("a[href]").firstOrNull {
            val h = it.attr("abs:href").lowercase()
            val tx = it.text().lowercase()
            (h.contains("contact") || h.contains("kontakt") || tx.contains("контакт")) && domainOf(h) == hit.domain
        }?.attr("abs:href")
        if (contact != null && contact != hit.url) pageText(contact)?.let { html.append(it.first) }
        val text = Jsoup.parse(html.toString()).text() + " " + html.toString().let { Regex("mailto:([^\"'?>]+)").findAll(it).joinToString(" ") { m -> m.groupValues[1] } }
        val emails = findEmails(text, hit.domain)
        val email = emails.firstOrNull().orEmpty()
        val score = optScore(text)
        var thr = optThreshold(text)
        var pageUrl = hit.url
        var price: Double? = null
        var priceNote = ""
        var tiers: List<Tier> = emptyList()
        fun setPrice(ph: PriceHit) { price = ph.perM; priceNote = hitNote(ph); tiers = ph.tiers }

        // 1. разметка и таблицы, 2. текст страницы
        val markup = PriceParse.fromHtml(first.first, itemKey)
        val textPrice = sitePrice(text, itemKey)
        if (markup != null && (markup.sure || textPrice == null)) setPrice(markup)
        else if (textPrice != null) { price = textPrice.first; priceNote = textPrice.second }

        // Главная без цены: ищем в каталоге ссылку на нужную позицию и берём цену со страницы товара
        if (price == null && itemKey != null) {
            val rx = keyRegex(itemKey)
            val link = doc.select("a[href]").firstOrNull { a ->
                val h = a.attr("abs:href")
                domainOf(h) == hit.domain && h != hit.url && (rx.containsMatchIn(a.text()) || rx.containsMatchIn(java.net.URLDecoder.decode(h, "UTF-8")))
            }?.attr("abs:href")
            if (link != null) pageText(link)?.let { pg ->
                val m2 = PriceParse.fromHtml(pg.first, itemKey)
                val t2 = sitePrice(Jsoup.parse(pg.first).text(), itemKey)
                if (m2 != null && (m2.sure || t2 == null)) { setPrice(m2); pageUrl = link }
                else if (t2 != null) { price = t2.first; priceNote = t2.second; pageUrl = link }
            }
        }

        // Прайс-лист на сайте: оптовая цена обычно ниже витринной
        if (itemKey != null) {
            val pl = try { PriceList.find(doc, hit.domain, itemKey) } catch (e: Exception) { null }
            val cur = price
            if (pl != null && (cur == null || pl.perM < cur)) setPrice(pl)
        }
        if (thr == null) thr = tiers.minOfOrNull { it.fromM }?.takeIf { it >= 20 }
        val note = buildString {
            append(hit.url)
            if (thr != null) append(" · опт от $thr м")
        }
        return Candidate(hit.domain, hit.title.ifBlank { hit.domain }, pageUrl, email, score, thr, note, price, priceNote, itemKey.orEmpty())
    }
}
