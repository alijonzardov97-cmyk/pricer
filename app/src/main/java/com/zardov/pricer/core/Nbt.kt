package com.zardov.pricer.core

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

data class NbtResult(val usdTjs: Double, val rubTjs: Double)

/** Курсы Национального банка Таджикистана: сомони за 1 USD и за 1 RUB. */
object Nbt {
    const val URL = "https://nbt.tj/en/kurs/kurs.php"

    private fun toNum(s: String): Double? = s.trim().replace(" ", "").replace(" ", "").replace(",", ".").toDoubleOrNull()

    /**
     * Ищет строки таблицы с кодом валюты (USD, RUB) и берёт номинал и курс.
     * Структура страницы не проверялась на живых данных, поэтому разбор терпимый к порядку колонок:
     * номинал — целое число, курс — последнее дробное число в строке.
     */
    fun parse(html: String): NbtResult? {
        val doc = Jsoup.parse(html)
        fun pick(code: String, numeric: String): Double? {
            // 1) строка таблицы: № | код | номинал | название | курс
            for (tr in doc.select("tr")) {
                val cells = tr.select("td,th").map { it.text().replace('\u00a0', ' ').trim() }
                val ci = cells.indexOfFirst { it == numeric || it.equals(code, true) }
                if (ci < 0) continue
                val nominal = cells.drop(ci + 1).firstOrNull { it.matches(Regex("\\d{1,4}")) }?.toDoubleOrNull() ?: 1.0
                val rate = cells.drop(ci + 1).mapNotNull { c -> if (c.matches(Regex("\\d+[.,]\\d+"))) toNum(c) else null }.lastOrNull() ?: continue
                return rate / nominal
            }
            // 2) запасной вариант: разбор простого текста страницы
            val text = doc.text().replace('\u00a0', ' ')
            val m = Regex("(?<![\\d])$numeric\\s+(\\d{1,4})\\s+[^\\d]{2,40}?\\s(\\d+[.,]\\d+)").find(text) ?: return null
            val nominal = m.groupValues[1].toDoubleOrNull() ?: 1.0
            val rate = toNum(m.groupValues[2]) ?: return null
            return rate / nominal
        }
        val usd = pick("USD", "840")
        val rub = pick("RUB", "810")
        if (usd == null || rub == null) return null
        if (usd !in 5.0..20.0 || rub !in 0.03..0.5) return null
        return NbtResult(usd, rub)
    }

    /**
     * Универсальный разбор для XML, JSON, CSV и простого текста: ищем код валюты и рядом номинал и курс.
     * Порядок полей не важен: годится любое десятичное число рядом, которое после деления на номинал похоже на курс.
     */
    fun parseJson(text: String): NbtResult? {
        val rx = Regex("\"code\"\\s*:\\s*\"(\\d+)\"\\s*,\\s*\"unit\"\\s*:\\s*\"(\\d+)\"\\s*,\\s*\"name\"\\s*:\\s*\"([^\"]*)\"\\s*,\\s*\"rate\"\\s*:\\s*\"?([\\d.,]+)")
        var usd: Double? = null
        var rub: Double? = null
        for (m in rx.findAll(text)) {
            val code = m.groupValues[1]
            val nominal = m.groupValues[2].toDoubleOrNull() ?: 1.0
            val name = m.groupValues[3].lowercase()
            val v = toNum(m.groupValues[4])?.div(nominal) ?: continue
            if (code == "840" || name.startsWith("us dollar")) usd = v
            if (code == "810" || code == "643" || name.contains("russian ruble") || name.contains("российск")) rub = v
        }
        if (usd == null || rub == null) return null
        if (usd !in 5.0..20.0 || rub !in 0.03..0.5) return null
        return NbtResult(usd, rub)
    }

    fun parseLoose(text: String): NbtResult? {
        parseJson(text)?.let { return it }
        val flat = text.replace('\u00a0', ' ')
        fun pick(numeric: String, lo: Double, hi: Double): Double? {
            val rx = Regex("(?<![\\d.])$numeric(?![\\d])")
            for (m in rx.findAll(flat)) {
                val win = flat.substring(maxOf(0, m.range.first - 140), minOf(flat.length, m.range.last + 140))
                val decs = Regex("(?<![\\d])\\d+[.,]\\d+").findAll(win).mapNotNull { toNum(it.value) }.toList()
                val noms = Regex("(?<![\\d.,])(1|10|100|1000)(?![\\d.,])").findAll(win).map { it.value.toDouble() }.toList() + 1.0
                for (d in decs) for (n in noms) { val v = d / n; if (v in lo..hi) return v }
            }
            return null
        }
        val usd = pick("840", 5.0, 20.0) ?: return null
        val rub = pick("810", 0.03, 0.5) ?: pick("643", 0.03, 0.5) ?: return null
        return NbtResult(usd, rub)
    }

    /** Загрузка с сайта НБТ. Бросает исключение при сетевой ошибке. */
    fun fetch(client: OkHttpClient = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()): NbtResult? {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val urls = ArrayList<String>()
        for (shift in listOf(0L, 1L, -1L, -2L)) urls.add("https://nbt.tj/en/kurs/export_json.php?date=${fmt.format(java.util.Date(now + shift * dayMs))}")
        urls.add("https://nbt.tj/en/kurs/export_xml.php?date=${fmt.format(java.util.Date(now))}")
        urls.add(URL)
        val errors = ArrayList<String>()
        for (u in urls) {
            try {
                val req = Request.Builder().url(u)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    .header("Accept-Language", "en,ru;q=0.8").build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) { errors.add("${u.substringAfter("date=", u.substringAfterLast('/')).take(12)}: код ${resp.code}"); return@use }
                    val r = parseJson(body) ?: parse(body) ?: parseLoose(body)
                    if (r != null) return r
                    val flat = body.replace(Regex("\\s+"), " ")
                    val i = flat.indexOf("\"840\"").let { if (it < 0) flat.indexOf("840") else it }
                    val snip = if (i >= 0) flat.substring(maxOf(0, i - 40), minOf(flat.length, i + 130)) else flat.take(70)
                    errors.add("${u.substringAfter("date=", u.substringAfterLast('/')).take(12)}: нет курсов «$snip»")
                }
            } catch (e: Exception) { errors.add("${u.substringAfter("date=", u.substringAfterLast('/')).take(12)}: ${(e.message ?: e.javaClass.simpleName).take(50)}") }
        }
        val last = errors.take(4).joinToString(" | ")
        throw IllegalStateException(last)
    }
}
