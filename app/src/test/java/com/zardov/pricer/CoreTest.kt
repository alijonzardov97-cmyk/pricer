package com.zardov.pricer

import com.zardov.pricer.core.*
import org.junit.Assert.*
import org.junit.Test

class CoreTest {

    private fun pm(price: String, unit: String = "", header: String = "", qty: Double? = null) =
        Units.toPerMeter(price, unit, header, qty)

    // ожидаемые значения получены запуском Python-версии rfq_tool.py
    @Test fun perKm() {
        val r = pm("905 000 руб за км")
        assertEquals(905.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun perMeterSlash() {
        val r = pm("38 руб/м")
        assertEquals(38.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun perCoil() {
        val r = pm("3 800 руб за бухту 100 м")
        assertEquals(38.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun unitFromColumn() {
        val r = pm("120", "за 1 м")
        assertEquals(120.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun unitFromHeader() {
        val r = pm("45", "", "цена за метр")
        assertEquals(45.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun implausibleStaysDoubtful() {
        val r = pm("905000", "км")
        assertEquals(905000.0, r.perM!!, 0.001); assertFalse(r.confident)
        val r2 = pm("1200 руб за 1000м")
        assertEquals(1.2, r2.perM!!, 0.001); assertFalse(r2.confident)
    }

    @Test fun noUnitIsDoubtful() {
        val r = pm("900")
        assertEquals(900.0, r.perM!!, 0.001); assertFalse(r.confident)
    }

    @Test fun wholeCoilByQty() {
        val r = pm("55 000", "за бухту", "", 1000.0)
        assertEquals(55.0, r.perM!!, 0.001); assertTrue(r.confident)
    }

    @Test fun keys() {
        assertEquals("КГ 4x10", Keys.norm("КГтп-ХЛ 4х10"))
        assertEquals("ПуГВ 1x1.5", Keys.norm("ПуГВ 1×1,5"))
        assertEquals("ПВС 3x2.5", Keys.norm("ПВС 3x2.5"))
        assertEquals("ПуГВ 1x6", Keys.norm("пв-3 1х6"))
        assertNull(Keys.norm("абв"))
    }

    @Test fun parseTextLines() {
        val body = "Здравствуйте!\nКГ 4х10 - 905 000 руб за км с НДС\nПуГВ 1х6 - 38,5 руб/м\nПВС 3х2.5: 120 р/м\nДоставка 3 дня\n"
        val q = QuoteText.parseText(body)
        assertEquals(3, q.size)
        assertEquals("КГ 4x10", q[0].key); assertEquals(905.0, q[0].perM, 0.001)
        assertEquals(VatStatus.WITH, q[0].vat.status)
        assertEquals("ПуГВ 1x6", q[1].key); assertEquals(38.5, q[1].perM, 0.001)
        assertEquals(VatStatus.UNKNOWN, q[1].vat.status)
        assertEquals("ПВС 3x2.5", q[2].key); assertEquals(120.0, q[2].perM, 0.001)
    }

    @Test fun quotedLetterIsIgnored() {
        val body = "КГ 4х10 - 900 руб/м без НДС\n\nОт: Закупки <z@x.ru>\nКГ 4х10 1000 м\nцена 1 руб/м"
        val q = QuoteText.parseText(body)
        assertEquals(1, q.size)
        assertEquals(VatStatus.WITHOUT, q[0].vat.status)
    }

    @Test fun vatDetect() {
        assertEquals(VatStatus.WITH, Vat.detect("цена 38 руб с НДС").status)
        assertEquals(VatStatus.WITH, Vat.detect("в т.ч. НДС 22%").status)
        assertEquals(22.0, Vat.detect("в т.ч. НДС 22%").rate, 0.001)
        assertEquals(20.0, Vat.detect("с НДС (20%)").rate, 0.001)
        assertEquals(VatStatus.WITHOUT, Vat.detect("без НДС").status)
        assertEquals(VatStatus.WITHOUT, Vat.detect("НДС не облагается, УСН").status)
        assertEquals(VatStatus.UNKNOWN, Vat.detect("38 руб/м").status)
        assertEquals(VatStatus.UNKNOWN, Vat.detect("с НДС или без НДС").status)
    }

    @Test fun vatConvert() {
        assertEquals(31.147, Vat.withoutVat(38.0, VatStatus.WITH, 22.0)!!, 0.001)
        assertEquals(38.0, Vat.withVat(31.1475, VatStatus.WITHOUT, 22.0)!!, 0.01)
        assertNull(Vat.withoutVat(38.0, VatStatus.UNKNOWN, 22.0))
    }

    @Test fun ratesConvert() {
        val r = Rates(usdTjs = 10.0, rubTjs = 0.125, source = "test")
        assertEquals(0.125, r.fromRub(1.0, Currency.TJS)!!, 1e-9)
        assertEquals(0.0125, r.fromRub(1.0, Currency.USD)!!, 1e-9)
        assertNull(Rates(null, null, "").fromRub(1.0, Currency.USD))
    }

    @Test fun formatting() {
        assertEquals("31 148,50", Fmt.num(31148.5, 2))
        assertEquals("905,00", Fmt.num(905.0, 2))
        assertEquals("1 234 567", Fmt.num(1234567.0, 0))
        assertEquals("31 148 ₽", Fmt.money(31.1475, Currency.RUB, perKm = true))
        assertEquals("—", Fmt.money(null, Currency.RUB))
    }

    @Test fun xlsxRoundTrip() {
        val rows = LetterBuilder.xlsxRows(listOf("КГ 4x10" to 1000, "ПВС 3x2.5" to 1000))
        val back = Xlsx.read(Xlsx.write(rows))
        assertEquals(3, back.size)
        assertEquals("КГ 4x10", back[1][0])
        assertEquals("1000", back[1][1])
        assertEquals("Позиция", back[0][0])
    }

    @Test fun xlsxReplyParsing() {
        val rows = listOf(
            listOf("Позиция", "Количество, м", "Цена, руб", "За что цена", "Срок", "Примечание (НДС)"),
            listOf("КГ 4x10", "1000", "905000", "за 1 км", "5 дней", "с НДС"),
            listOf("ПВС 3x2.5", "1000", "120", "", "", "")
        )
        val q = Xlsx.parseQuotes(rows)
        assertEquals(2, q.size)
        assertEquals(905.0, q[0].perM, 0.001); assertTrue(q[0].confident)
        assertEquals(VatStatus.WITH, q[0].vat.status)
        assertEquals(120.0, q[1].perM, 0.001); assertFalse(q[1].confident)
    }

    @Test fun letterContainsRfqTag() {
        val d = LetterData(
            ipName = "ИП Иванов", inn = "1234567890", personName = "Иван", position = "директор",
            city = "Душанбе", countryTo = "Таджикистан", phone = "+992", email = "a@b.c"
        )
        val l = LetterBuilder.list(14, d, 37)
        assertTrue(l.subject.contains("[RFQ-14]"))
        assertTrue(l.body.contains("ИНН 1234567890"))
        assertTrue(l.body.contains("до Душанбе"))
        assertFalse(l.body.contains("расчётный счёт"))
    }

    @Test fun nbtParse() {
        val html = """<table><tr><td>840</td><td>USD</td><td>1</td><td>US Dollar</td><td>9.4321</td></tr>
            <tr><td>810</td><td>RUB</td><td>10</td><td>Russian Ruble</td><td>1.2000</td></tr></table>"""
        val r = Nbt.parse(html)!!
        assertEquals(9.4321, r.usdTjs, 1e-6)
        assertEquals(0.12, r.rubTjs, 1e-6)
    }

    @Test fun nbtParseRealLayout() {
        val html = "<table><tr><td>10</td><td>840</td><td>1</td><td>US Dollar</td><td>9.4061</td></tr><tr><td>31</td><td>860</td><td>100</td><td>Uzbekistan Sum</td><td>0.0757</td></tr><tr><td>28</td><td>810</td><td>1</td><td>Russian Ruble</td><td>0.1168</td></tr></table>"
        val r = Nbt.parse(html)!!
        assertEquals(9.4061, r.usdTjs, 1e-6)
        assertEquals(0.1168, r.rubTjs, 1e-6)
        val flat = "<div>10 840 1 US Dollar 9.4061 11 978 1 EURO 10.9506 28 810 1 Russian Ruble 0.1168</div>"
        val r2 = Nbt.parse(flat)!!
        assertEquals(9.4061, r2.usdTjs, 1e-6)
        assertEquals(0.1168, r2.rubTjs, 1e-6)
    }

    @Test fun nbtLoose() {
        val json = "[{\"Code\":\"840\",\"Nominal\":\"1\",\"Name\":\"US Dollar\",\"Rate\":\"9.2876\"},{\"Code\":\"810\",\"Nominal\":\"1\",\"Name\":\"Russian Ruble\",\"Rate\":\"0.1168\"}]"
        val r = Nbt.parseLoose(json)!!
        assertEquals(9.2876, r.usdTjs, 1e-6); assertEquals(0.1168, r.rubTjs, 1e-6)
        val xml = "<rates><Valute><NumCode>840</NumCode><Nominal>1</Nominal><Value>9.2876</Value></Valute><Valute><NumCode>810</NumCode><Nominal>10</Nominal><Value>1.168</Value></Valute></rates>"
        val r2 = Nbt.parseLoose(xml)!!
        assertEquals(0.1168, r2.rubTjs, 1e-6)
    }

    @Test fun nbtRealJson() {
        val j = "[ { \"number\": 14, \"code\": \"840\", \"unit\": \"1\", \"name\": \"US Dollar\", \"rate\": \"9.2912\" }, { \"number\": 28, \"code\": \"643\", \"unit\": \"1\", \"name\": \"Russian Ruble\", \"rate\": \"0.1168\" } ]"
        val r = Nbt.parseJson(j)!!
        assertEquals(9.2912, r.usdTjs, 1e-6); assertEquals(0.1168, r.rubTjs, 1e-6)
    }

    @Test fun freeSearchParse() {
        val html = "<div class=\"result\"><h2><a class=\"result__a\" href=\"//duckduckgo.com/l/?uddg=https%3A%2F%2Fkabel-opt.ru%2Fcatalog&rut=x\">Кабель оптом</a></h2><a class=\"result__snippet\">Склад</a></div>"
        val h = Search.parseFree(html)
        assertEquals(1, h.size)
        assertEquals("kabel-opt.ru", h[0].domain)
    }

    @Test fun sitePrice() {
        val p = Search.sitePrice("Кабель КГ 4х10 цена 905 руб/м, в наличии. ВВГ 3х2.5 — 60 руб/м", "КГ 4x10")
        assertNotNull(p)
        assertEquals(905.0, p!!.first, 0.01)
        val q = Search.sitePrice("ПВС 3х1,5 - купить по цене 31,80 ₽/м | N-Kabel. Прайс", null)
        assertEquals(31.8, q!!.first, 0.001)
        val u = Search.sitePrice("Провод ПВС-У 3х1,5 Цена: от 27.32 руб Есть в наличии", "ПВС 3x1.5")
        assertEquals(27.32, u!!.first, 0.001)
        val r = Search.sitePrice("ПВС 3х1,5 черный 5(2) 118.33 ₽/м 124.55 ₽/м 106.80 ₽/м-14%", "ПВС 3x1.5")
        assertEquals(118.33, r!!.first, 0.001)
    }

    @Test fun tavilyParse() {
        val j = "{\"query\":\"q\",\"results\":[{\"title\":\"Кабель оптом\",\"url\":\"https://kabel-opt.ru/x\",\"content\":\"Склад\",\"score\":0.9}]}"
        val h = Search.parseTavily(j)
        assertEquals(1, h.size)
        assertEquals("kabel-opt.ru", h[0].domain)
    }

    @Test fun searchParse() {
        val xml = "<yandexsearch><response><results><grouping><group><doc><url>https://kabel-opt.ru/catalog</url><title>Кабель <hlword>оптом</hlword></title><passages><passage>Склад в Москве</passage></passages></doc></group></grouping></results></response></yandexsearch>"
        val h = Search.parseResults(xml)
        assertEquals(1, h.size)
        assertEquals("kabel-opt.ru", h[0].domain)
        assertEquals("Кабель оптом", h[0].title)
    }

    @Test fun siteInfo() {
        assertEquals(1000, Search.optThreshold("Оптовые цены на кабель при заказе от 1 000 м со склада"))
        assertNull(Search.optThreshold("Купить кабель от 50 м в розницу"))
        assertEquals("sales@kabel-opt.ru", Search.findEmails("пишите info@gmail.com или sales@kabel-opt.ru", "kabel-opt.ru")[0])
        assertTrue(Search.optScore("Продаём оптом, прайс, ндс, со склада") >= 4)
        assertTrue(Search.skipped("www.avito.ru"))
    }

    // ---------- точный разбор цены и прайс-листы ----------

    @Test fun strictKeyNotPrefix() {
        val rx = PriceParse.strictKey("КГ 4x10")
        assertTrue(rx.containsMatchIn("Кабель КГ 4х10 цена"))
        assertFalse(rx.containsMatchIn("Кабель КГ 4х100"))
        assertFalse(rx.containsMatchIn("Кабель КГ 4х10,5"))
    }

    @Test fun jsonLdMeter() {
        val html = """<html><script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"Кабель КГ 4х10","offers":{"@type":"Offer","price":"905.50","priceCurrency":"RUB","priceSpecification":{"@type":"UnitPriceSpecification","referenceQuantity":{"value":1,"unitCode":"MTR"}}}}</script></html>"""
        val h = PriceParse.fromHtml(html, "КГ 4x10")!!
        assertEquals(905.5, h.perM, 0.001); assertTrue(h.sure)
    }

    @Test fun jsonLdPer100() {
        val html = """<script type="application/ld+json">[{"@type":"Product","name":"Провод ПВС 3х1,5","offers":{"@type":"Offer","price":2732,"priceCurrency":"RUB","priceSpecification":{"price":2732,"referenceQuantity":{"value":100,"unitCode":"MTR"}}}}]</script>"""
        val h = PriceParse.fromHtml(html, "ПВС 3x1.5")!!
        assertEquals(27.32, h.perM, 0.001); assertTrue(h.sure)
    }

    @Test fun jsonLdOtherItemSkipped() {
        val html = """<script type="application/ld+json">{"@type":"Product","name":"Кабель КГ 4х100","offers":{"price":"905","priceCurrency":"RUB"}}</script>"""
        assertNull(PriceParse.fromHtml(html, "КГ 4x10"))
    }

    @Test fun jsonLdForeignCurrencyIgnored() {
        val html = """<script type="application/ld+json">{"@type":"Product","name":"Кабель КГ 4х10","offers":{"price":"10","priceCurrency":"USD"}}</script>"""
        assertNull(PriceParse.fromHtml(html, "КГ 4x10"))
    }

    @Test fun jsonLdTiers() {
        val html = """<script type="application/ld+json">{"@type":"Product","name":"КГ 4х10","offers":[
            {"price":"950","priceCurrency":"RUB","unitText":"за м","eligibleQuantity":{"minValue":1}},
            {"price":"905","priceCurrency":"RUB","unitText":"за м","eligibleQuantity":{"minValue":1000}}]}</script>"""
        val h = PriceParse.fromHtml(html, "КГ 4x10")!!
        assertEquals(905.0, h.perM, 0.001)
        assertEquals(2, h.tiers.size)
        assertEquals(1000, h.tiers.last().fromM)
    }

    @Test fun microdata() {
        val html = """<div itemscope itemtype="http://schema.org/Product"><span itemprop="name">ПВС 3х1,5</span>
            <meta itemprop="priceCurrency" content="RUB"><span itemprop="price" content="27.32">27,32 руб.</span></div>"""
        val h = PriceParse.fromHtml(html, "ПВС 3x1.5")!!
        assertEquals(27.32, h.perM, 0.001)
    }

    @Test fun tableWholesaleColumn() {
        val html = """<table><tr><th>Наименование</th><th>Ед.</th><th>Цена розн., руб</th><th>Цена от 1000 м, руб</th></tr>
            <tr><td>Кабель КГ 4х10</td><td>м</td><td>1 050,00</td><td>905,00</td></tr>
            <tr><td>Кабель КГ 4х16</td><td>м</td><td>1 600</td><td>1 400</td></tr></table>"""
        val h = PriceParse.fromHtml(html, "КГ 4x10")!!
        assertEquals(905.0, h.perM, 0.001)
        assertEquals(1000, h.tiers[0].fromM)
    }

    @Test fun tablePer100m() {
        val html = """<table><tr><th>Марка</th><th>Цена за 100 м, руб</th></tr><tr><td>ПВС 3х1,5</td><td>2 732</td></tr></table>"""
        val h = PriceParse.fromHtml(html, "ПВС 3x1.5")!!
        assertEquals(27.32, h.perM, 0.001); assertTrue(h.sure)
    }

    @Test fun tableRetailOnlyIsNotSure() {
        val html = """<table><tr><th>Название</th><th>Цена розн., руб/м</th></tr><tr><td>КГ 4х10</td><td>1 050</td></tr></table>"""
        val h = PriceParse.fromHtml(html, "КГ 4x10")!!
        assertEquals(1050.0, h.perM, 0.001); assertFalse(h.sure)
    }

    @Test fun priceListXlsx() {
        val rows = listOf<List<Any?>>(
            listOf("Наименование", "Ед.", "Цена опт, руб/м", "Цена розн., руб/м"),
            listOf("Кабель КГ 4х10", "м", "905,00", "1000"),
            listOf("Кабель КГ 4х16", "м", "1400", "1500")
        )
        val h = PriceList.fromBytes(Xlsx.write(rows), "https://x.ru/files/price.xlsx", "КГ 4x10")!!
        assertEquals(905.0, h.perM, 0.001); assertTrue(h.sure)
        assertTrue(h.note.startsWith("price.xlsx"))
    }

    @Test fun priceListCsvWindows1251() {
        val csv = "Наименование;Ед.;Цена, руб/м\nКабель КГ 4х10;м;905,00\nКабель КГ 4х16;м;1400,00\n"
        val h = PriceList.fromBytes(csv.toByteArray(charset("windows-1251")), "https://x.ru/p.csv", "КГ 4x10")!!
        assertEquals(905.0, h.perM, 0.001)
    }

    @Test fun priceListLinks() {
        val doc = org.jsoup.Jsoup.parse("""<a href="/a.pdf">pdf</a><a href="/docs/other.xlsx">Каталог</a><a href="/docs/price.xlsx">Скачать прайс-лист</a>""", "https://x.ru/")
        val l = PriceList.fileLinks(doc)
        assertEquals("https://x.ru/docs/price.xlsx", l[0])
        assertEquals(2, l.size)
    }

    @Test fun priceListXls() {
        val bytes = javaClass.getResourceAsStream("/price.xls")!!.readBytes()
        val rows = XlsRead.read(bytes)!!
        assertEquals(267, rows.size)
        assertEquals("Кабель КГ 4х10", rows[2][0])
        assertEquals("905", rows[2][3])
        val h = PriceList.fromBytes(bytes, "https://x.ru/p.xls", "КГ 4x10")!!
        assertEquals(905.0, h.perM, 0.001)
        val h2 = PriceList.fromBytes(bytes, "https://x.ru/p.xls", "ПВС 3x1.5")!!
        assertEquals(27.32, h2.perM, 0.001)
        val h3 = PriceList.fromBytes(bytes, "https://x.ru/p.xls", "ПуГВ 1x2.5")!!
        assertEquals(12.34, h3.perM, 0.001); assertTrue(h3.sure)
    }

    @Test fun xlsGarbageIsNull() {
        assertNull(XlsRead.read(ByteArray(2000)))
        assertNull(PriceList.fromBytes(ByteArray(100), "https://x.ru/p.xls", "КГ 4x10"))
    }

    @Test fun letterWithDeliveryAddress() {
        val d = LetterData(
            ipName = "ИП Иванов", inn = "1234567890", personName = "Иван", position = "директор",
            city = "Душанбе", countryTo = "Таджикистан", phone = "+992", email = "a@b.c",
            address = "г. Москва, ул. Складская, 5, склад 3"
        )
        val list = LetterBuilder.list(1, d, 5)
        assertTrue(list.body.contains("доставки по адресу: г. Москва, ул. Складская, 5, склад 3"))
        assertFalse(list.body.contains("до Душанбе"))
        val one = LetterBuilder.single(2, d, "КГ 4х10", "1000 м", "метр")
        assertTrue(one.body.contains("доставки по адресу: г. Москва"))
    }
}
