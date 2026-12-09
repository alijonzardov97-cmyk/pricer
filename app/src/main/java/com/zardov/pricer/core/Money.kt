package com.zardov.pricer.core

import java.math.BigDecimal
import java.math.RoundingMode

enum class Currency(val symbol: String, val label: String) {
    RUB("₽", "₽"),
    TJS("сом.", "сомони"),
    USD("$", "$")
}

/** Курсы НБТ: сколько сомони за 1 USD и за 1 RUB (с учётом номинала). */
data class Rates(val usdTjs: Double?, val rubTjs: Double?, val source: String) {
    val ready: Boolean get() = usdTjs != null && rubTjs != null && usdTjs > 0 && rubTjs > 0

    /** Рубли -> выбранная валюта. Вернёт null, если курса нет. */
    fun fromRub(rub: Double, to: Currency): Double? = when (to) {
        Currency.RUB -> rub
        Currency.TJS -> rubTjs?.let { rub * it }
        Currency.USD -> if (ready) rub * rubTjs!! / usdTjs!! else null
    }
}

object Fmt {
    /** 31148.5 -> «31 148,50». Разделитель тысяч — неразрывный пробел, десятичный — запятая. */
    fun num(v: Double, decimals: Int = 2): String {
        val bd = BigDecimal.valueOf(v).setScale(decimals, RoundingMode.HALF_UP)
        val plain = bd.abs().toPlainString()
        val intPart = plain.substringBefore('.')
        val frac = if (plain.contains('.')) plain.substringAfter('.') else ""
        val grouped = StringBuilder()
        intPart.reversed().chunked(3).forEachIndexed { i, ch ->
            if (i > 0) grouped.append(' ')
            grouped.append(ch)
        }
        val sign = if (bd.signum() < 0) "-" else ""
        return sign + grouped.reverse().toString() + (if (decimals > 0) ",$frac" else "")
    }

    fun money(v: Double?, cur: Currency, perKm: Boolean = false): String {
        if (v == null) return "—"
        val value = if (perKm) v * 1000.0 else v
        val dec = when {
            cur == Currency.USD && !perKm -> 3
            perKm -> 0
            else -> 2
        }
        return num(value, dec) + " " + cur.symbol
    }
}
