package com.zardov.pricer.core

/** Данные для подстановки в письмо поставщику (из профиля и выбранной карточки ИП). */
data class LetterData(
    val ipName: String,          // «ИП Иванов И.И.»
    val inn: String,
    val regNo: String = "",      // рег. номер (ОГРНИП или номер регистрации в Таджикистане)
    val showRegNo: Boolean = true,
    val showInn: Boolean = true,
    val personName: String,
    val position: String,
    val city: String,            // город доставки
    val countryTo: String,       // страна назначения
    val phone: String,
    val email: String,
    val category: String = "кабельной продукции",
    val extraLines: List<String> = emptyList(),  // доп. реквизиты в подписи (уровень «Всё»)
    val address: String = ""                      // адрес доставки; если пуст, в письме только город
)

data class Letter(val subject: String, val body: String)

object LetterBuilder {

    private fun signature(d: LetterData): String {
        val ids = buildList {
            if (d.showInn && d.inn.isNotBlank()) add("ИНН ${d.inn}")
            if (d.showInn && d.showRegNo && d.regNo.isNotBlank()) add(d.regNo)
        }.joinToString(", ")
        val ipLine = listOf(d.ipName, ids).filter { it.isNotBlank() }.joinToString(", ")
        val contacts = listOf(d.phone, d.email).filter { it.isNotBlank() }.joinToString(", ")
        return (
            listOf(
                listOf(d.personName, d.position).filter { it.isNotBlank() }.joinToString(", "),
                ipLine
            ) + d.extraLines + listOf(contacts)
        ).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun deliveryTo(d: LetterData): String =
        if (d.address.isNotBlank()) "по адресу: ${d.address}" else "до ${d.city}"

    private fun who(d: LetterData): String {
        val inn = if (d.showInn && d.inn.isNotBlank()) " (ИНН ${d.inn})" else ""
        return d.ipName + inn
    }

    /** Один товар: «Запрос коммерческого предложения [RFQ-N]: товар». */
    fun single(rfqId: Long, d: LetterData, product: String, volumeText: String, unit: String): Letter {
        val subject = "Запрос коммерческого предложения [RFQ-$rfqId]: $product"
        val body = """Здравствуйте!

${who(d)} рассматривает закупку $product оптовой партией от $volumeText. Просим направить коммерческое предложение.

В предложении просим указать:
1. цену за $unit с указанием «с НДС» или «без НДС» и ставки;
2. минимальную партию и наличие на складе или срок поставки;
3. условия и стоимость доставки ${deliveryTo(d)};
4. условия оплаты.

Ответ можно направить в ответ на это письмо. Просим сохранить тему письма, по ней мы сопоставим предложение с запросом.

С уважением,
${signature(d)}
"""
        return Letter(subject, body)
    }

    /** Список позиций в приложенной таблице xlsx. */
    fun list(rfqId: Long, d: LetterData, count: Int): Letter {
        val subject = "Запрос коммерческого предложения [RFQ-$rfqId]: $count позиций"
        val body = """Здравствуйте!

${who(d)} осуществляет регулярные оптовые закупки ${d.category} и рассматривает вас как возможного прямого поставщика. Просим направить коммерческое предложение по позициям из приложенной таблицы ($count позиций, объёмы указаны).

В предложении просим указать:
1. цену за единицу измерения (метр, километр, бухта) и размер бухты;
2. «с НДС» или «без НДС» и ставку налога;
3. наличие на складе или срок изготовления;
4. минимальную партию и скидки от объёма;
5. условия и стоимость доставки ${deliveryTo(d)}, возможность отгрузки в ${d.countryTo};
6. условия оплаты.

Прайс-лист в формате Excel также подойдёт. Просим сохранить тему письма, по ней мы сопоставим предложение с запросом.

С уважением,
${signature(d)}
"""
        return Letter(subject, body)
    }

    /** Таблица xlsx для приложения к письму со списком. */
    fun xlsxRows(items: List<Pair<String, Int>>): List<List<Any?>> {
        val rows = ArrayList<List<Any?>>()
        rows.add(
            listOf(
                "Позиция", "Количество, м", "Цена, руб",
                "За что цена (за 1 м / за 1 км / за бухту 100 м)", "Срок поставки", "Примечание (НДС)"
            )
        )
        for ((name, qty) in items) rows.add(listOf(name, qty, null, null, null, null))
        return rows
    }
}
