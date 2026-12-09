package com.zardov.pricer.ui

import com.zardov.pricer.core.VatStatus
import com.zardov.pricer.core.Vat
import com.zardov.pricer.data.QuoteRow

/** Цена, приведённая к выбранной основе сравнения (с НДС или без), рубли за метр. */
data class Priced(val row: QuoteRow, val perM: Double?, val withVat: Boolean)

data class ItemBest(val itemId: Long, val itemName: String, val offers: List<Priced>) {
    val best: Priced? get() = offers.firstOrNull { it.perM != null }
}

object Calc {
    fun eligible(r: QuoteRow): Boolean =
        (r.confident || r.confirmed) && r.vatStatus != VatStatus.UNKNOWN.name

    /** AUTO: поставщик из РФ и ИП на УСН (НДС не вычесть) — сравниваем с НДС, иначе без. */
    fun useVat(mode: String, r: QuoteRow, ruTax: String): Boolean = when (mode) {
        "WITH" -> true
        "AUTO" -> r.ipCountry == "RU" && ruTax != "OSNO"
        else -> false
    }

    fun price(r: QuoteRow, mode: String, ruTax: String): Priced {
        val withVat = useVat(mode, r, ruTax)
        if (!eligible(r)) return Priced(r, null, withVat)
        val st = VatStatus.valueOf(r.vatStatus)
        val v = if (withVat) Vat.withVat(r.perM, st, r.vatRate) else Vat.withoutVat(r.perM, st, r.vatRate)
        return Priced(r, v, withVat)
    }

    fun group(rows: List<QuoteRow>, mode: String, ruTax: String): List<ItemBest> =
        rows.groupBy { it.itemId }.map { (id, list) ->
            val priced = list.map { price(it, mode, ruTax) }
                .sortedWith(compareBy<Priced> { it.perM == null }.thenBy { it.perM ?: 0.0 })
            ItemBest(id, list.first().itemName, priced)
        }.sortedBy { it.itemName }
}
