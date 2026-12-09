package com.zardov.pricer.core

enum class VatStatus { WITH, WITHOUT, UNKNOWN }

data class VatInfo(val status: VatStatus, val rate: Double)

/** Определение пометок «с НДС / без НДС» в тексте ответа и пересчёт цен. */
object Vat {
    const val DEFAULT_RATE = 22.0

    private val withoutRe = Regex(
        "без\\s*учета\\s*ндс|без\\s*ндс|ндс\\s*не\\s*облага[\\p{L}]*|не\\s*облага[\\p{L}]*\\s*ндс|" +
            "ндс\\s*не\\s*включ[\\p{L}]*|нет\\s*ндс|без\\s*налога|(?<![\\p{L}])усн(?![\\p{L}])|" +
            "упрощ[\\p{L}]+\\s*систем[\\p{L}]*"
    )
    private val withRe = Regex(
        "с\\s*учетом\\s*ндс|с\\s*ндс|включая\\s*ндс|в\\s*т\\.?\\s*ч\\.?\\s*ндс|в\\s*том\\s*числе\\s*ндс|" +
            "ндс\\s*включ[\\p{L}]*|вкл\\.?\\s*ндс|ндс\\s*\\(?\\d{1,2}\\s*%"
    )
    private val rateRe = Regex("ндс\\s*\\(?(\\d{1,2})(?:[.,]\\d+)?\\s*%")

    fun detect(text: String?): VatInfo {
        val s = (text ?: "").lowercase().replace("ё", "е")
        val w1 = withoutRe.containsMatchIn(s)
        val w2 = withRe.containsMatchIn(s)
        val status = when {
            w1 && !w2 -> VatStatus.WITHOUT
            w2 && !w1 -> VatStatus.WITH
            else -> VatStatus.UNKNOWN
        }
        val rate = rateRe.find(s)?.groupValues?.get(1)?.toDoubleOrNull() ?: DEFAULT_RATE
        return VatInfo(status, rate)
    }

    /** Цена без НДС. Для UNKNOWN вернёт null: сравнивать такую цену нельзя, пока владелец не подтвердит. */
    fun withoutVat(price: Double, status: VatStatus, rate: Double): Double? = when (status) {
        VatStatus.WITH -> price / (1 + rate / 100.0)
        VatStatus.WITHOUT -> price
        VatStatus.UNKNOWN -> null
    }

    fun withVat(price: Double, status: VatStatus, rate: Double): Double? = when (status) {
        VatStatus.WITH -> price
        VatStatus.WITHOUT -> price * (1 + rate / 100.0)
        VatStatus.UNKNOWN -> null
    }
}
