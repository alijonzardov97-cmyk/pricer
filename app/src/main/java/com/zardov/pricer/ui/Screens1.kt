package com.zardov.pricer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.zardov.pricer.core.Currency
import com.zardov.pricer.core.Fmt
import com.zardov.pricer.core.VatStatus

fun openUrl(ctx: android.content.Context, url: String) {
    if (url.isBlank()) return
    try {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { }
}

fun money(vm: AppVm, rub: Double?): String =
    Fmt.money(rub?.let { vm.rates.fromRub(it, vm.currency) }, vm.currency, vm.perKm)

@Composable
fun DisplayControls(vm: AppVm) {
    Seg(listOf("₽", "сомони", "$"), vm.currency.ordinal, { vm.chooseCurrency(Currency.values()[it]) })
    Seg(listOf("за метр", "за 1000 м"), if (vm.perKm) 1 else 0, { vm.choosePerKm(it == 1) })
    Seg(listOf("без НДС", "с НДС", "авто"), listOf("WITHOUT", "WITH", "AUTO").indexOf(vm.vatMode), { vm.chooseVatMode(listOf("WITHOUT", "WITH", "AUTO")[it]) })
    Muted("Курс: ${vm.rates.source}")
    Spacer(Modifier.height(6.dp))
}

@Composable
fun HomeScreen(vm: AppVm) {
    val items by vm.items.collectAsState()
    val sup by vm.suppliers.collectAsState()
    val unsent by vm.unsent.collectAsState()
    val waiting by vm.waiting.collectAsState()
    val quotes by vm.quotes.collectAsState()
    val rfqs by vm.rfqs.collectAsState()
    val groups = remember(quotes, vm.vatMode) { Calc.group(quotes, vm.vatMode, vm.ruTax()) }
    val doubt = quotes.count { !it.confirmed && !Calc.eligible(it) }
    val offers = vm.siteOffers()
    H("Главная")
    val hero = groups.firstOrNull { it.best != null }
    val cheapSite = offers.minByOrNull { it.price }
    val unitText = if (vm.perKm) "за 1000 м" else "за метр"
    val shape = RoundedCornerShape(16.dp)
    if (hero != null || cheapSite != null) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).background(C.card)
                .border(BorderStroke(1.dp, C.acc), shape).clickable { vm.tab("compare") }.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted(if (hero != null) "Лучшая цена сейчас" else "Самая низкая цена на сайтах (ориентир)", Modifier.weight(1f))
                if (hero != null) Chip("лучшая", C.good, C.goodBg)
            }
            Spacer(Modifier.height(6.dp))
            if (hero != null) {
                Num(money(vm, hero.best!!.perM), color = C.acc, size = 26)
                Muted("$unitText · ${hero.itemName} · ${hero.best!!.row.supplierName}")
            } else {
                Num(money(vm, cheapSite!!.price), color = C.acc, size = 26)
                Muted("$unitText · ${cheapSite.name.take(40)}")
            }
        }
    } else if (sup.isEmpty() && rfqs.isEmpty()) {
        Empty(Icons.Filled.Search, "Начните с поиска поставщиков", "Найдите сайты с ценами за метр и почтой, добавьте их и отправьте запрос.", "Найти поставщиков") { vm.tab("search") }
    }
    val answered = rfqs.count { it.status == "answered" || it.status == "needs_review" }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Ответов", "$answered", C.good, Modifier.weight(1f), "из ${rfqs.size} запросов")
        Tile("1 USD", vm.rates.usdTjs?.let { Fmt.num(it, 4) } ?: "—", C.text, Modifier.weight(1f), "сомони, НБТ")
    }
    vm.newVersion?.let { v ->
        PCard(onClick = { vm.go("about") }) {
            Body("Доступно обновление $v", color = C.acc)
            Muted("Нажмите, чтобы открыть «О приложении» и установить.")
        }
    }
    if (vm.testMode) PCard {
        Chip("пробный режим", C.acc, C.accBg)
        Spacer(Modifier.height(6.dp))
        Muted("Письма не отправляются. Выключается в «Ещё → Почта».")
    }
    if (doubt > 0) PCard(onClick = { vm.go("requests") }) {
        Body("Нужно проверить цен: $doubt", color = C.bad)
        Muted("Неясные единицы или НДС. Откройте запросы и подтвердите вручную.")
    }
    PCard {
        Line("Позиций в списке", "${items.size}")
        Line("Поставщиков", "${sup.size}")
        Line("Ждут запроса", "$unsent")
        Line("Ждём ответа", "$waiting")
    }
    val bests = groups.filter { it.best != null }.take(5)
    if (bests.isNotEmpty()) {
        H("Лучшие цены сейчас")
        bests.forEach { g ->
            PCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Body(g.itemName, weight = FontWeight.Medium)
                        Muted(g.best!!.row.supplierName)
                    }
                    Num(money(vm, g.best!!.perM), color = C.good, size = 15)
                }
            }
        }
    }
    PBtn("Запросы поставщикам", { vm.go("requests") })
    PBtn("Поставщики", { vm.go("suppliers") }, primary = false)
}

@Composable
fun SearchScreen(vm: AppVm) {
    val items by vm.items.collectAsState()
    var query by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf(1) }
    var menu by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    var sortPrice by remember { mutableStateOf(true) }
    var onlyPriced by remember { mutableStateOf(false) }
    var cnt by remember { mutableStateOf(1) }
    val sctx = androidx.compose.ui.platform.LocalContext.current
    H("Поиск поставщиков")
    PCard {
        PField("Что искать", query, { query = it })
        Hints(vm.history + items.map { it.name }, query) { query = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PBtn(if (vm.searching) "Идёт поиск…" else "Найти", { vm.runSearch(query, pages) }) }
            SmallBtn(if (filters) "Фильтры ▴" else "Фильтры ▾", { filters = !filters })
        }
        if (vm.searching) {
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { vm.searchProgress }, color = C.acc, trackColor = C.line,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
            )
        }
        if (vm.searchStatus.isNotBlank()) { Spacer(Modifier.height(4.dp)); Muted(vm.searchStatus, size = 12) }
        if (vm.s.searchKey.isBlank() && vm.s.tavilyKey.isBlank()) Muted("Ключ поиска не указан: поиск идёт без ключа, он менее надёжен.", size = 11)
    }
    if (filters) PCard {
        Muted("Сортировка")
        Seg(listOf("Сначала дешёвые", "Сначала оптовые"), if (sortPrice) 0 else 1, { sortPrice = it == 0 })
        ToggleRow("Только с ценой на сайте", onlyPriced, { onlyPriced = it })
        Muted("Страниц выдачи")
        Seg(listOf("1", "2", "3"), pages - 1, { pages = it + 1 })
        Box {
            PBtn("Подставить позицию из списка", { menu = true }, primary = false)
            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                items.forEach { it2 ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { androidx.compose.material3.Text(it2.name) },
                        onClick = { query = "купить ${it2.name} оптом"; menu = false }
                    )
                }
            }
        }
        Muted("Искать сразу по позициям списка (первые 3 / 5 / 10)")
        Seg(listOf("3", "5", "10"), cnt, { cnt = it })
        PBtn("Искать по позициям списка", { vm.runSearchItems(listOf(3, 5, 10)[cnt]) }, primary = false)
        if (vm.found.isNotEmpty()) PBtn("Очистить список найденных", { vm.clearFound() }, primary = false)
    }
    val shown = vm.found.filter { !onlyPriced || it.price != null }.let { l ->
        if (sortPrice) l.sortedWith(compareBy<com.zardov.pricer.core.Candidate> { it.price == null }.thenBy { it.price ?: 0.0 }.thenByDescending { it.score })
        else l.sortedByDescending { it.score }
    }
    if (vm.found.isEmpty() && !vm.searching) {
        Empty(Icons.Filled.Search, "Пока нет кандидатов", "Введите запрос и нажмите «Найти». Сайты с ценой и почтой появятся здесь.")
    }
    shown.forEachIndexed { idx, c ->
        PCard(onClick = { openUrl(sctx, c.url) }) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Body(c.domain, weight = FontWeight.Medium)
                    Muted(c.title.take(60))
                    if (c.itemKey.isNotBlank()) Muted("позиция: " + (items.firstOrNull { it.key == c.itemKey }?.name ?: c.itemKey), size = 11)
                }
                Spacer(Modifier.width(8.dp))
                if (c.price != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Num(money(vm, c.price), color = C.acc, size = 16)
                        Muted(if (vm.perKm) "за 1000 м" else "за метр", size = 11)
                    }
                } else Muted("нет цены", size = 12)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (idx == 0 && sortPrice && c.price != null) Chip("дешевле всех", C.good, C.goodBg)
                    Chip("опт ${c.score}/6", if (c.score >= 3) C.acc else C.muted, if (c.score >= 3) C.accBg else C.grayBg)
                    c.optMin?.let { Chip("от $it м", C.soft, C.grayBg) }
                }
                SmallBtn("Сайт", { openUrl(sctx, c.url) })
                if (c.email.isNotBlank()) { Spacer(Modifier.width(6.dp)); SmallBtn("Добавить", { vm.addCandidate(c) }, primary = true) }
            }
            if (c.price != null) {
                Spacer(Modifier.height(4.dp))
                val fromList = c.priceNote.startsWith("прайс-лист") || c.priceNote.startsWith("таблица") || c.priceNote.startsWith("разметка")
                Muted("«" + c.priceNote + "»" + (if (fromList) "" else " (может быть розничной)"), size = 11)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (c.email.isBlank()) Muted("почта на сайте не найдена", size = 11, modifier = Modifier.weight(1f))
                else Num(c.email, size = 12, modifier = Modifier.weight(1f))
                Text("Убрать", color = C.muted, fontSize = 12.sp, modifier = Modifier.clickable { vm.dropCandidate(c) }.padding(6.dp))
            }
        }
    }
}

@Composable
fun CompareScreen(vm: AppVm) {
    val quotes by vm.quotes.collectAsState()
    val groups = remember(quotes, vm.vatMode) { Calc.group(quotes, vm.vatMode, vm.ruTax()) }
    H("Сравнение")
    DisplayControls(vm)
    val cctx = androidx.compose.ui.platform.LocalContext.current
    val offers = vm.siteOffers()
    if (offers.isNotEmpty()) {
        H("Цены с сайтов (ориентир)")
        val byKey = offers.groupBy { it.itemKey }
        val items by vm.items.collectAsState()
        byKey.forEach { (key, list) ->
            val title = items.firstOrNull { it.key == key }?.name ?: if (key.isBlank()) "Без позиции (любая цена за метр)" else key
            PCard {
                Body(title, weight = androidx.compose.ui.text.font.FontWeight.Medium)
                val max = list.maxOf { it.price }
                Spacer(Modifier.height(6.dp))
                list.sortedBy { it.price }.forEachIndexed { i, o ->
                    Row(Modifier.fillMaxWidth().clickable { openUrl(cctx, o.url) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text2(o.name, Modifier.weight(0.38f), if (i == 0) C.good else C.soft)
                        Box(Modifier.weight(0.34f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(C.grayBg)) {
                            Box(Modifier.fillMaxWidth((o.price / max).toFloat().coerceIn(0.03f, 1f)).fillMaxHeight().background(if (i == 0) C.good else C.acc))
                        }
                        Num(money(vm, o.price), Modifier.weight(0.28f), if (i == 0) C.good else C.text, 12)
                    }
                }
                Muted("Нажмите на строку, чтобы открыть сайт. Цены с сайта могут быть розничными.", size = 11)
            }
        }
        H("Ответы поставщиков")
    }
    if (groups.isEmpty()) {
        if (offers.isEmpty()) Empty(IconBars, "Пока нечего сравнивать", "Когда поставщики ответят или в поиске найдутся цены на сайтах, здесь появятся полосы цен.", "Найти поставщиков") { vm.tab("search") }
        else PCard { Body("Пока нет ответов с ценами."); Muted("Когда поставщики ответят, здесь появятся полосы цен.") }
        return
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    PBtn("Отправить таблицу (xlsx)", {
        val f = vm.exportCompare()
        if (f != null) {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
            val i = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(android.content.Intent.createChooser(i, "Сравнение цен"))
        }
    }, primary = false)
    groups.forEach { g ->
        PCard {
            Body(g.itemName, weight = androidx.compose.ui.text.font.FontWeight.Medium)
            val max = g.offers.mapNotNull { it.perM }.maxOrNull() ?: 1.0
            Spacer(Modifier.height(6.dp))
            g.offers.forEachIndexed { i, o ->
                val isBest = o === g.best
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text2(o.row.supplierName, Modifier.weight(0.38f), if (isBest) C.good else C.soft)
                    Box(Modifier.weight(0.34f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(C.grayBg)) {
                        val frac = if (o.perM == null) 0f else (o.perM / max).toFloat().coerceIn(0.03f, 1f)
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (isBest) C.good else if (o.perM == null) C.bad else C.acc))
                    }
                    Num(if (o.perM == null) "уточнить" else money(vm, o.perM), Modifier.weight(0.28f), if (isBest) C.good else if (o.perM == null) C.bad else C.text, 12)
                }
            }
        }
    }
}

@Composable
private fun Text2(t: String, m: Modifier, color: androidx.compose.ui.graphics.Color) {
    androidx.compose.material3.Text(t, color = color, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = m, maxLines = 1)
}

@Composable
fun MoreScreen(vm: AppVm) {
    H("Ещё")
    listOf(
        "Позиции для запросов" to "items",
        "Профиль и письмо" to "profile",
        "Адреса доставки" to "addresses",
        "Карточки ИП" to "ipcards",
        "Почта и рассылка" to "mail",
        "Курсы НБТ" to "rates",
        "Звуки и демо" to "sounds",
        "Ключи" to "keys",
        "О приложении" to "about"
    ).forEach { (t, r) ->
        PCard(onClick = { vm.go(r) }) { Body(t) }
    }
}

@Composable
fun SuppliersScreen(vm: AppVm) {
    val sup by vm.suppliers.collectAsState()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var ru by remember { mutableStateOf(true) }
    H("Поставщики")
    PCard {
        PField("Название", name, { name = it })
        Hints(sup.map { it.name }, name) { name = it }
        PField("Почта для запросов", email, { email = it }, keyboard = androidx.compose.ui.text.input.KeyboardType.Email)
        Seg(listOf("Россия", "Другая страна"), if (ru) 0 else 1, { ru = it == 0 })
        PBtn("Добавить", { vm.addSupplier(name, email, if (ru) "RU" else "OTHER"); name = ""; email = "" })
    }
    sup.sortedByDescending { it.optScore }.forEach { s ->
        PCard {
            Body(s.name)
            if (s.optScore >= 0) Chip("опт: ${s.optScore}/6", if (s.optScore >= 3) C.acc else C.muted, if (s.optScore >= 3) C.accBg else C.grayBg)
            Muted(s.email + "  ·  " + if (s.country == "RU") "Россия" else "другая страна")
            s.sitePrice?.let { Num("на сайте: от " + money(vm, it), color = C.acc, size = 13) }
            if (s.site.isNotBlank()) {
                val sc = androidx.compose.ui.platform.LocalContext.current
                PBtn("Открыть сайт", { openUrl(sc, s.site) }, primary = false)
            }
            PBtn(if (s.country == "RU") "Страна: Россия (сменить)" else "Страна: другая (сменить)", { vm.toggleSupplierCountry(s) }, primary = false)
            PBtn("Удалить", { vm.deleteSupplier(s.id) }, primary = false)
        }
    }
}

fun statusRu(s: String): Pair<String, Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>> = when (s) {
    "sent" -> "ждём ответа" to (C.acc to C.accBg)
    "answered" -> "есть цены" to (C.good to C.goodBg)
    "needs_review" -> "проверить ответ" to (C.bad to C.badBg)
    "planned" -> "отправляется" to (C.muted to C.grayBg)
    else -> "ошибка" to (C.bad to C.badBg)
}

@Composable
fun RequestsScreen(vm: AppVm) {
    val rfqs by vm.rfqs.collectAsState()
    val unsent by vm.unsent.collectAsState()
    LaunchedEffect(Unit) { vm.refreshLog() }
    val fmt = remember { java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US) }
    H("Запросы")
    PCard {
        Line("Не отправлено поставщикам", "$unsent")
        if (vm.testMode) Chip("пробный режим: письма не уходят", C.acc, C.accBg)
        if (vm.sendLog.isNotBlank()) { Spacer(Modifier.height(6.dp)); Muted(vm.sendLog) }
        if (vm.status.isNotBlank()) { Spacer(Modifier.height(6.dp)); Muted(vm.status) }
    }
    PCard(onClick = { vm.go("addresses") }) {
        Muted("Адрес доставки в письме")
        val cur = vm.addrs.getOrNull(vm.addrSel)
        if (cur != null) {
            Body(cur.label.ifBlank { cur.text.take(40) })
            Muted(cur.text, size = 12)
        } else Body("не задан, в письме только город «" + vm.s.city + "»", color = C.acc)
        Muted("Нажмите, чтобы выбрать или добавить адрес", size = 11)
    }
    PBtn("Показать письмо, которое уйдёт", { vm.previewLetter() }, primary = false)
    vm.preview?.let { p -> PCard { Muted(p, size = 13) ; PBtn("Скрыть", { vm.preview = null }, primary = false) } }
    PBtn("Начать рассылку", { vm.startSending() })
    PBtn("Остановить рассылку", { vm.stopSending() }, primary = false)
    PBtn(if (vm.busy) "Проверяю…" else "Проверить почту (ответы)", { if (!vm.busy) vm.checkMail() }, primary = false)
    H("Отправленные")
    if (rfqs.isEmpty()) Empty(Icons.Filled.Email, "Пока нет запросов", "Добавьте поставщиков и начните рассылку. Ответы появятся здесь.", "Найти поставщиков") { vm.tab("search") }
    rfqs.forEach { r ->
        val (label, cols) = statusRu(r.status)
        PCard(onClick = { vm.go("rfq", r.id) }) {
            Body(r.supplierName)
            Muted(r.email + "  ·  " + fmt.format(java.util.Date(r.sentAt)))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(label, cols.first, cols.second)
                if (r.quoteCount > 0) Chip("цен: ${r.quoteCount}", C.soft, C.grayBg)
                if (r.doubtCount > 0) Chip("проверить: ${r.doubtCount}", C.bad, C.badBg)
            }
        }
    }
}

@Composable
fun RfqScreen(vm: AppVm, id: Long) {
    val rows by vm.quotesFor(id).collectAsState(initial = emptyList())
    H("Ответ поставщика")
    if (rows.isEmpty()) PCard { Body("Цен в ответе не найдено."); Muted("Откройте письмо в почте и добавьте цены вручную позже.") }
    rows.forEach { r ->
        val ok = Calc.eligible(r) || r.confirmed
        PCard(onClick = { vm.go("answer", r.id) }) {
            Body(r.itemName)
            Num(Fmt.num(r.perM) + " ₽/м", color = if (ok) C.text else C.bad)
            Muted(
                when (r.vatStatus) {
                    VatStatus.WITH.name -> "с НДС ${r.vatRate.toInt()}%"
                    VatStatus.WITHOUT.name -> "без НДС"
                    else -> "НДС не указан"
                } + (if (r.confirmed) "  ·  подтверждено" else if (!r.confident) "  ·  единицы неясны" else "")
            )
            if (r.rawText.isNotBlank()) Muted("«" + r.rawText + "»")
        }
    }
}

@Composable
fun AnswerScreen(vm: AppVm, id: Long) {
    var row by remember { mutableStateOf<com.zardov.pricer.data.QuoteRow?>(null) }
    var price by remember { mutableStateOf("") }
    var vat by remember { mutableStateOf(2) }
    var rate by remember { mutableStateOf("22") }
    LaunchedEffect(id) {
        val r = vm.quote(id)
        row = r
        if (r != null) {
            price = r.perM.toString()
            vat = when (r.vatStatus) { "WITH" -> 0; "WITHOUT" -> 1; else -> 2 }
            rate = r.vatRate.toInt().toString()
        }
    }
    val r = row ?: return
    H("Проверка цены")
    PCard {
        Body(r.itemName)
        Muted(r.supplierName)
        Spacer(Modifier.height(6.dp))
        Muted("Текст из письма:")
        Body("«" + r.rawText + "»", size = 13)
    }
    PCard {
        PField("Цена за метр, ₽", price, { price = it }, keyboard = androidx.compose.ui.text.input.KeyboardType.Decimal)
        Seg(listOf("с НДС", "без НДС", "не указано"), vat, { vat = it })
        if (vat == 0) PField("Ставка НДС, %", rate, { rate = it }, keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
    }
    PBtn("Подтвердить", {
        val p = price.replace(",", ".").toDoubleOrNull()
        if (p != null && p > 0) {
            vm.confirmQuote(id, p, listOf("WITH", "WITHOUT", "UNKNOWN")[vat], rate.toDoubleOrNull() ?: 22.0)
            vm.back()
        }
    })
    PBtn("Это не цена, удалить", { vm.deleteQuote(id); vm.back() }, primary = false)
}
