package com.zardov.pricer.core

/** Одна найденная в ответе цена, уже приведённая к рублям за метр (как в ответе, с НДС или без). */
data class ParsedQuote(
    val key: String,
    val perM: Double,
    val confident: Boolean,
    val raw: String,
    val vat: VatInfo,
    val lead: String = "",
    val note: String = ""
)

object QuoteText {
    private val cutRes = listOf(
        Regex("^\\s*(-{2,}|_{3,}).*(original|исходное|пересланное|forwarded).*", RegexOption.IGNORE_CASE),
        Regex("^\\s*(от|from)\\s*:.*", RegexOption.IGNORE_CASE),
        Regex("^\\s*(on|в|пн|вт|ср|чт|пт|сб|вс)\\b.{0,80}(wrote|написал[а-я]*)\\s*:?\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*\\d{1,2}[./]\\d{1,2}[./]\\d{2,4}.{0,80}(написал[а-я]*|пишет)", RegexOption.IGNORE_CASE),
        Regex("^\\s*(отправлено|sent)\\s*:.*", RegexOption.IGNORE_CASE)
    )

    /** Убирает цитату нашего собственного письма и подпись, чтобы цифры из запроса не приняли за цены. */
    fun stripQuoted(body: String): String {
        val out = StringBuilder()
        for (line in body.lines()) {
            if (cutRes.any { it.containsMatchIn(line) }) break
            if (line.trimStart().startsWith(">")) continue
            out.append(line).append('\n')
        }
        return out.toString()
    }

    /** Разбор писем без таблицы: строки вида 'КГ 4х10 - 905 000 руб за км'. */
    fun parseText(body: String, qtyDefault: Double = 1000.0): List<ParsedQuote> {
        val text = stripQuoted(body)
        // общая пометка про НДС берётся только из строк без позиций: «цены указаны с НДС»
        val bodyVat = Vat.detect(text.lines().filter { Keys.find(it) == null }.joinToString("\n"))
        val out = ArrayList<ParsedQuote>()
        for (line in text.lines()) {
            val m = Keys.find(line) ?: continue
            val rest = line.substring(m.range.last + 1)
            val pm = Units.toPerMeter(rest, qty = qtyDefault)
            val perM = pm.perM ?: continue
            val key = Keys.norm(line) ?: continue
            val lineVat = Vat.detect(line)
            val vat = if (lineVat.status != VatStatus.UNKNOWN) lineVat else bodyVat
            out.add(ParsedQuote(key, perM, pm.confident, line.trim().take(200), vat))
        }
        return out
    }
}
