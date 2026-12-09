package com.zardov.pricer.core

/** Нормализация названий позиций: 'КГтп-ХЛ 4х10' -> 'КГ 4x10'. */
object Keys {
    private val pat = Regex(
        """(кг(?:тп)?(?:-хл)?|пугв(?:нг)?|пв-?3|пвс)\D{0,12}?(\d)\s*[xх×*]\s*(\d+(?:[.,]\d+)?)""",
        RegexOption.IGNORE_CASE
    )

    fun find(text: String): MatchResult? = pat.find(text)

    fun norm(text: String): String? {
        val m = pat.find(text) ?: return null
        val t = m.groupValues[1].lowercase()
        val typ = when {
            t.startsWith("кг") -> "КГ"
            t == "пвс" -> "ПВС"
            else -> "ПуГВ"
        }
        var sec = m.groupValues[3].replace(",", ".")
        if (sec.endsWith(".0")) sec = sec.dropLast(2)
        return "$typ ${m.groupValues[2]}x$sec"
    }
}

data class UnitHit(val divisor: Double, val span: IntRange?, val confident: Boolean)

data class PerMeter(val perM: Double?, val confident: Boolean, val raw: String)

/** Пересчёт цены в рубли за 1 метр. Порт логики из rfq_tool.py. */
object Units {
    private const val NUM = """\d+(?:[.,]\d+)?"""
    private const val NB = """(?![\p{L}\p{N}_])"""
    private const val WORD = """[\p{L}\p{N}_]*"""

    private val lenRe = Regex(
        "(?:за|/|бухт$WORD|катушк$WORD|барабан$WORD|отрез$WORD)\\s*($NUM)\\s*(км|м$NB|метр$WORD)"
    )
    private val perRe = Regex(
        "(?:за|/|руб$WORD/|р/)\\s*(?:1\\s*)?(км|м$NB|метр$WORD|пог\\.?\\s*м)"
    )
    private val allRe = Regex(
        "за\\s*(?:бухт$WORD|парти$WORD|весь\\s*объ[её]м|всё|все)$NB"
    )
    private val priceRe = Regex(
        "\\d{1,3}(?:[\\s\\u00a0\\u202f]\\d{3})+(?:[.,]\\d+)?|$NUM"
    )

    fun num(x: String): Double = x.replace(",", ".").toDouble()

    fun detectUnit(text: String?, qty: Double? = null): UnitHit {
        val s = (text ?: "").lowercase().replace("ё", "е")
        lenRe.find(s)?.let { m ->
            val n = num(m.groupValues[1]) * (if (m.groupValues[2] == "км") 1000.0 else 1.0)
            if (n > 0) return UnitHit(n, m.range, true)
        }
        perRe.find(s)?.let { m ->
            return UnitHit(if (m.groupValues[1] == "км") 1000.0 else 1.0, m.range, true)
        }
        allRe.find(s)?.let { m ->
            if (qty != null && qty != 0.0) return UnitHit(qty, m.range, true)
        }
        return UnitHit(1.0, null, false)
    }

    fun extractPrice(text: String?, span: IntRange? = null): Double? {
        var s = text ?: ""
        if (span != null && span.first >= 0 && span.last < s.length) {
            s = s.substring(0, span.first) + " " + s.substring(span.last + 1)
        }
        val m = priceRe.find(s) ?: return null
        val v = try {
            num(m.value.replace(Regex("[\\s\\u00a0\\u202f]"), ""))
        } catch (e: NumberFormatException) {
            return null
        }
        return if (v > 0) v else null
    }

    private fun round2(x: Double): Double = Math.round(x * 100.0) / 100.0

    /** Единицу ищем по очереди: в самой цене, в колонке единиц, в заголовке колонки. */
    fun toPerMeter(
        priceText: String?,
        unitText: String = "",
        headerText: String = "",
        qty: Double? = null,
        minPlausible: Double = 3.0,
        maxPlausible: Double = 60000.0
    ): PerMeter {
        var hit = UnitHit(1.0, null, false)
        for (t in listOf(priceText, unitText, headerText)) {
            hit = detectUnit(t, qty)
            if (hit.confident) break
        }
        val base = priceText ?: ""
        val pspan = detectUnit(base, qty).span
        val price = extractPrice(base, pspan) ?: return PerMeter(null, false, base)
        val perM = price / hit.divisor
        val plausible = perM in minPlausible..maxPlausible
        return PerMeter(round2(perM), hit.confident && plausible, "$base $unitText".trim())
    }
}
