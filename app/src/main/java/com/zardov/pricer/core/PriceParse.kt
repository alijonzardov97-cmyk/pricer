package com.zardov.pricer.core

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Ступень цены: от скольких метров действует эта цена за метр. */
data class Tier(val fromM: Int, val perM: Double)

/** Найденная цена за метр: sure — единица измерения в источнике названа прямо. */
data class PriceHit(
    val perM: Double,
    val note: String,
    val source: String,
    val sure: Boolean,
    val tiers: List<Tier> = emptyList()
)

/**
 * Точный разбор цены: разметка JSON-LD и microdata, таблицы цен (в том числе из прайс-листов).
 * Единицы («за 100 м», «за км», «бухта 200 м») переводятся в рубли за метр через Units.
 */
object PriceParse {
    private const val MIN = 3.0
    private const val MAX = 60000.0
    private val numOnly = Regex("^[\\d\\s., ]+$")

    /** Название позиции целиком: «КГ 4x10» не должно находиться в «КГ 4х100» или «КГ 4х10,5». */
    fun strictKey(key: String): Regex =
        Regex("(?<![\\d.,])" + Search.keyRegex(key).pattern + "(?!\\d|[.,]\\d)", RegexOption.IGNORE_CASE)

    private fun judge(priceText: String, unitText: String, header: String = ""): Pair<Double, Boolean>? {
        val pm = Units.toPerMeter(priceText, unitText, header)
        val v = pm.perM ?: return null
        if (v < MIN || v > MAX) return null
        return v to pm.confident
    }

    private fun choose(list: List<PriceHit>, requireSure: Boolean = false): PriceHit? {
        val pool = if (requireSure) list.filter { it.sure } else list
        val sure = pool.filter { it.sure }
        return (if (sure.isNotEmpty()) sure else pool).minByOrNull { it.perM }
    }

    // ---------- JSON-LD ----------

    private fun walk(o: Any?, out: MutableList<JSONObject>) {
        when (o) {
            is JSONObject -> {
                out.add(o)
                val it = o.keys()
                while (it.hasNext()) walk(o.opt(it.next()), out)
            }
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), out)
        }
    }

    private fun isProduct(o: JSONObject): Boolean {
        val t = o.opt("@type")
        return when (t) {
            is String -> t.contains("Product", true)
            is JSONArray -> (0 until t.length()).any { t.optString(it).contains("Product", true) }
            else -> false
        }
    }

    private fun offersOf(x: Any?): List<JSONObject> = when (x) {
        is JSONObject -> {
            val inner = x.opt("offers")
            if (inner != null) offersOf(inner) + x else listOf(x)
        }
        is JSONArray -> (0 until x.length()).flatMap { offersOf(x.opt(it)) }
        else -> emptyList()
    }

    private fun text(o: Any?): String = if (o == null || o == JSONObject.NULL) "" else o.toString()

    private fun unitWord(q: JSONObject?): String {
        if (q == null) return ""
        val code = text(q.opt("unitCode")).uppercase()
        val word = when (code) { "MTR" -> "м"; "KMT" -> "км"; else -> text(q.opt("unitText")) }
        val v = text(q.opt("value"))
        return if (v.isNotBlank()) "за $v $word" else word
    }

    fun fromJsonLd(doc: Document, key: String?): PriceHit? {
        val rx = key?.let { strictKey(it) }
        val found = ArrayList<PriceHit>()
        for (sc in doc.select("script[type=application/ld+json]")) {
            val raw = sc.data().trim()
            val root: Any = try {
                if (raw.startsWith("[")) JSONArray(raw) else JSONObject(raw)
            } catch (e: Exception) { continue }
            val nodes = ArrayList<JSONObject>()
            walk(root, nodes)
            for (p in nodes) {
                if (!isProduct(p)) continue
                val name = text(p.opt("name"))
                if (rx != null && !rx.containsMatchIn(name) && !rx.containsMatchIn(text(p.opt("sku")))) continue
                val tiers = ArrayList<Tier>()
                val prices = ArrayList<Pair<Double, Boolean>>()
                for (o in offersOf(p.opt("offers"))) {
                    val cur = text(o.opt("priceCurrency"))
                    if (cur.isNotBlank() && !cur.uppercase().startsWith("RU")) continue
                    val spec = o.optJSONObject("priceSpecification")
                    val price = listOf(o.opt("price"), o.opt("lowPrice"), spec?.opt("price")).map { text(it) }.firstOrNull { it.isNotBlank() } ?: continue
                    val unitCtx = listOf(unitWord(spec?.optJSONObject("referenceQuantity")), text(o.opt("unitText")), text(spec?.opt("unitText"))).joinToString(" ")
                    val r = judge(price, unitCtx) ?: continue
                    prices.add(r)
                    val minQ = o.optJSONObject("eligibleQuantity")?.optDouble("minValue", Double.NaN)
                    if (minQ != null && !minQ.isNaN() && minQ >= 1) tiers.add(Tier(minQ.toInt(), r.first))
                }
                val best = prices.minByOrNull { it.first } ?: continue
                found.add(PriceHit(best.first, name.take(60), "разметка сайта", best.second, tiers.sortedBy { it.fromM }))
            }
        }
        return choose(found, requireSure = rx == null)
    }

    // ---------- microdata ----------

    fun fromMicrodata(doc: Document, key: String?): PriceHit? {
        val rx = key?.let { strictKey(it) }
        val found = ArrayList<PriceHit>()
        for (p in doc.select("[itemscope][itemtype*=Product]")) {
            val name = p.selectFirst("[itemprop=name]")?.text().orEmpty()
            if (rx != null && !rx.containsMatchIn(name)) continue
            val pe = p.selectFirst("[itemprop=price], [itemprop=lowPrice]") ?: continue
            val price = pe.attr("content").ifBlank { pe.text() }
            val cur = p.selectFirst("[itemprop=priceCurrency]")?.let { it.attr("content").ifBlank { it.text() } }.orEmpty()
            if (cur.isNotBlank() && !cur.uppercase().startsWith("RU")) continue
            val unit = p.selectFirst("[itemprop=unitText]")?.text().orEmpty()
            val r = judge(price, unit) ?: continue
            found.add(PriceHit(r.first, name.take(60), "разметка сайта", r.second))
        }
        return choose(found, requireSure = rx == null)
    }

    // ---------- таблицы и прайс-листы ----------

    private fun isHeader(cells: List<String>): Boolean {
        val low = cells.map { it.lowercase().trim() }
        return low.any { (it.contains("цена") || it.contains("стоимость")) && it.length <= 60 } &&
            cells.none { it.isNotBlank() && numOnly.matches(it.trim()) }
    }

    private class Col(val perM: Double, val sure: Boolean, val opt: Boolean, val retail: Boolean, val from: Int?)

    private fun rowHit(heads: List<String>, cells: List<String>, rx: Regex?, source: String): PriceHit? {
        val unitCol = heads.indexOfFirst { it.startsWith("ед") || it.contains("единиц") }
        val unitCell = if (unitCol in cells.indices) cells[unitCol] else ""
        val cols = ArrayList<Col>()
        for (c in heads.indices) {
            val h = heads[c]
            val isPrice = (h.contains("цена") || h.contains("стоимость") || h.contains("руб")) && !h.contains("остат") && !h.contains("наличи")
            if (!isPrice) continue
            val cell = cells.getOrNull(c)?.trim().orEmpty()
            if (cell.isBlank() || cell == "-" || cell == "—") continue
            val r = judge(cell, unitCell, h) ?: continue
            val from = Regex("от\\s*(\\d+)").find(h)?.groupValues?.get(1)?.toIntOrNull()
            cols.add(Col(r.first, r.second, h.contains("опт"), h.contains("розн"), from))
        }
        if (cols.isEmpty()) return null
        val wholesale = cols.filter { it.opt || it.from != null }
        val pick = when {
            wholesale.isNotEmpty() -> wholesale.minByOrNull { it.perM }!!
            cols.any { !it.retail } -> cols.filter { !it.retail }.minByOrNull { it.perM }!!
            else -> cols.minByOrNull { it.perM }!!
        }
        val retailOnly = wholesale.isEmpty() && cols.none { !it.retail }
        val tiers = cols.filter { it.from != null }.map { Tier(it.from!!, it.perM) }.sortedBy { it.fromM }
        val name = cells.firstOrNull { rx != null && rx.containsMatchIn(it) }
            ?: cells.firstOrNull { it.isNotBlank() && !numOnly.matches(it.trim()) }.orEmpty()
        return PriceHit(pick.perM, name.take(60), source, pick.sure && !retailOnly, tiers)
    }

    /** Строки таблицы или листа: заголовок с «Цена» запоминается, строки с нужной позицией разбираются по нему. */
    fun scanRows(rows: List<List<String>>, rx: Regex?, source: String): PriceHit? {
        var heads: List<String>? = null
        val found = ArrayList<PriceHit>()
        for (cells in rows) {
            if (cells.size < 2) continue
            if (isHeader(cells)) { heads = cells.map { it.lowercase().trim() }; continue }
            val h = heads ?: continue
            if (rx != null && !rx.containsMatchIn(cells.joinToString(" "))) continue
            rowHit(h, cells, rx, source)?.let { found.add(it) }
        }
        return choose(found, requireSure = rx == null)
    }

    fun fromTables(doc: Document, key: String?): PriceHit? {
        val rx = key?.let { strictKey(it) } ?: return null
        val hits = doc.select("table").mapNotNull { t ->
            scanRows(t.select("tr").map { tr -> tr.select("th, td").map { it.text() } }, rx, "таблица на сайте")
        }
        return choose(hits)
    }

    /** Порядок: разметка, microdata, таблицы. Текстовый разбор остаётся запасным в Search.sitePrice. */
    fun fromHtml(html: String, key: String?): PriceHit? {
        val doc = Jsoup.parse(html)
        return fromJsonLd(doc, key) ?: fromMicrodata(doc, key) ?: fromTables(doc, key)
    }

    /** Текст для карточки: откуда цена, какая позиция, ступени цены. */
    fun describe(h: PriceHit): String = buildString {
        append(h.source)
        if (h.note.isNotBlank()) append(": ").append(h.note)
        if (h.tiers.isNotEmpty()) append(" · ").append(h.tiers.joinToString(", ") { "от ${it.fromM} м — ${Fmt.num(it.perM)} ₽" })
        if (!h.sure) append(" · единица не указана, вероятно за метр")
    }
}
