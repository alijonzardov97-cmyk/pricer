package com.zardov.pricer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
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
    val groups = remember(quotes, vm.vatMode) { Calc.group(quotes, vm.vatMode, vm.ruTax()) }
    val doubt = quotes.count { !it.confirmed && !Calc.eligible(it) }
    H("Главная")
    PCard {
        Line("Позиций в списке", "${items.size}")
        Line("Поставщиков", "${sup.size}")
        Line("Ждут запроса", "$unsent")
        Line("Ждём ответа", "$waiting")
        Line("Цен получено", "${quotes.size}")
        Line("Позиций с лучшей ценой", "${groups.count { it.best != null }}")
    }
    vm.newVersion?.let { v ->
        PCard(onClick = { vm.go("about") }) {
            Body("Доступно обновление $v", color = C.lime)
            Muted("Нажмите, чтобы открыть «О приложении» и установить.")
        }
    }
    if (vm.testMode) PCard {
        Chip("пробный режим", C.amber, C.amberBg)
        Spacer(Modifier.height(6.dp))
        Muted("Письма не отправляются. Выключается в «Ещё → Почта».")
    }
    if (doubt > 0) PCard(onClick = { vm.go("requests") }) {
        Body("Нужно проверить цен: $doubt", color = C.amber)
        Muted("Неясные единицы или НДС. Откройте запросы и подтвердите вручную.")
    }
    val bests = groups.filter { it.best != null }.take(5)
    if (bests.isNotEmpty()) {
        H("Лучшие цены сейчас")
        PCard {
            bests.forEach { g -> Line(g.itemName + " · " + g.best!!.row.supplierName, money(vm, g.best!!.perM)) }
        }
    }
    PBtn("Запросы поставщикам", { vm.go("requests") })
    PBtn("Поставщики", { vm.go("suppliers") }, primary = false)
}

@Composable
fun SearchScreen(vm: AppVm) {
    val items by vm.items.collectAsState()
    var query by remember { mutableStateOf("кабель оптом со склада") }
    var pages by remember { mutableStateOf(1) }
    var menu by remember { mutableStateOf(false) }
    H("Поиск поставщиков")
    PCard {
        PField("Что искать", query, { query = it })
        androidx.compose.foundation.layout.Box {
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
        Muted("Страниц выдачи")
        Seg(listOf("1", "2", "3"), pages - 1, { pages = it + 1 })
        PBtn(if (vm.searching) "Идёт поиск…" else "Найти", { vm.runSearch(query, pages) })
        var cnt by remember { mutableStateOf(1) }
        Muted("Или искать сразу по позициям списка (первые 3 / 5 / 10)")
        Seg(listOf("3", "5", "10"), cnt, { cnt = it })
        PBtn("Искать по позициям списка", { vm.runSearchItems(listOf(3, 5, 10)[cnt]) }, primary = false)
        if (vm.found.isNotEmpty()) PBtn("Очистить список найденных", { vm.clearFound() }, primary = false)
        if (vm.s.searchKey.isBlank() && vm.s.tavilyKey.isBlank()) Muted("Ключ Яндекса не указан: поиск идёт без ключа, он менее надёжен.")
        if (vm.searchStatus.isNotBlank()) Muted(vm.searchStatus, size = 13)
    }
    val sctx = androidx.compose.ui.platform.LocalContext.current
    var sortPrice by remember { mutableStateOf(true) }
    var onlyPriced by remember { mutableStateOf(false) }
    if (vm.found.isNotEmpty()) {
        Seg(listOf("Сначала дешёвые", "Сначала оптовые"), if (sortPrice) 0 else 1, { sortPrice = it == 0 })
        ToggleRow("Только с ценой на сайте", onlyPriced, { onlyPriced = it })
    }
    val shown = vm.found.filter { !onlyPriced || it.price != null }.let { l ->
        if (sortPrice) l.sortedWith(compareBy<com.zardov.pricer.core.Candidate> { it.price == null }.thenBy { it.price ?: 0.0 }.thenByDescending { it.score })
        else l.sortedByDescending { it.score }
    }
    shown.forEach { c ->
        PCard(onClick = { openUrl(sctx, c.url) }) {
            Body(c.title.take(70))
            Muted(c.domain)
            if (c.itemKey.isNotBlank()) Muted("позиция: " + (items.firstOrNull { it.key == c.itemKey }?.name ?: c.itemKey), size = 12)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("опт: ${c.score}/6", if (c.score >= 3) C.lime else C.muted, if (c.score >= 3) C.limeBg else C.grayBg)
                c.optMin?.let { Chip("от $it м", C.cyan, C.grayBg) }
            }
            Spacer(Modifier.height(4.dp))
            if (c.price != null) {
                Num("на сайте: от " + money(vm, c.price), color = C.lime, size = 13)
                Muted("«" + c.priceNote + "» (может быть розничной)", size = 11)
            } else Muted("цена на сайте не найдена", size = 12)
            if (c.email.isBlank()) Muted("почта не найдена на сайте", size = 13)
            else Num(c.email, size = 13)
            if (c.email.isNotBlank()) PBtn("Добавить в поставщики", { vm.addCandidate(c) })
            PBtn("Открыть сайт", { openUrl(sctx, c.url) }, primary = false)
            PBtn("Убрать", { vm.dropCandidate(c) }, primary = false)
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
                        Text2(o.name, Modifier.weight(0.38f), if (i == 0) C.lime else C.soft)
                        Box(Modifier.weight(0.34f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(C.grayBg)) {
                            Box(Modifier.fillMaxWidth((o.price / max).toFloat().coerceIn(0.03f, 1f)).fillMaxHeight().background(if (i == 0) C.lime else C.cyan))
                        }
                        Num(money(vm, o.price), Modifier.weight(0.28f), if (i == 0) C.lime else C.text, 12)
                    }
                }
                Muted("Нажмите на строку, чтобы открыть сайт. Цены с сайта могут быть розничными.", size = 11)
            }
        }
        H("Ответы поставщиков")
    }
    if (groups.isEmpty()) {
        PCard { Body("Пока нет ответов с ценами."); Muted("Когда поставщики ответят, здесь появятся полосы цен.") }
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
                    Text2(o.row.supplierName, Modifier.weight(0.38f), if (isBest) C.lime else C.soft)
                    Box(Modifier.weight(0.34f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(C.grayBg)) {
                        val frac = if (o.perM == null) 0f else (o.perM / max).toFloat().coerceIn(0.03f, 1f)
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (isBest) C.lime else if (o.perM == null) C.amber else C.cyan))
                    }
                    Num(if (o.perM == null) "уточнить" else money(vm, o.perM), Modifier.weight(0.28f), if (isBest) C.lime else if (o.perM == null) C.amber else C.text, 12)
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
        "Карточки ИП" to "ipcards",
        "Почта и рассылка" to "mail",
        "Курсы НБТ" to "rates",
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
        PField("Почта для запросов", email, { email = it }, keyboard = androidx.compose.ui.text.input.KeyboardType.Email)
        Seg(listOf("Россия", "Другая страна"), if (ru) 0 else 1, { ru = it == 0 })
        PBtn("Добавить", { vm.addSupplier(name, email, if (ru) "RU" else "OTHER"); name = ""; email = "" })
    }
    sup.sortedByDescending { it.optScore }.forEach { s ->
        PCard {
            Body(s.name)
            if (s.optScore >= 0) Chip("опт: ${s.optScore}/6", if (s.optScore >= 3) C.lime else C.muted, if (s.optScore >= 3) C.limeBg else C.grayBg)
            Muted(s.email + "  ·  " + if (s.country == "RU") "Россия" else "другая страна")
            s.sitePrice?.let { Num("на сайте: от " + money(vm, it), color = C.lime, size = 13) }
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
    "sent" -> "ждём ответа" to (C.cyan to C.grayBg)
    "answered" -> "есть цены" to (C.lime to C.limeBg)
    "needs_review" -> "проверить ответ" to (C.amber to C.amberBg)
    "planned" -> "отправляется" to (C.muted to C.grayBg)
    else -> "ошибка" to (C.pink to C.pinkBg)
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
        if (vm.testMode) Chip("пробный режим: письма не уходят", C.amber, C.amberBg)
        if (vm.sendLog.isNotBlank()) { Spacer(Modifier.height(6.dp)); Muted(vm.sendLog) }
        if (vm.status.isNotBlank()) { Spacer(Modifier.height(6.dp)); Muted(vm.status) }
    }
    PBtn("Показать письмо, которое уйдёт", { vm.previewLetter() }, primary = false)
    vm.preview?.let { p -> PCard { Muted(p, size = 13) ; PBtn("Скрыть", { vm.preview = null }, primary = false) } }
    PBtn("Начать рассылку", { vm.startSending() })
    PBtn("Остановить рассылку", { vm.stopSending() }, primary = false)
    PBtn(if (vm.busy) "Проверяю…" else "Проверить почту (ответы)", { if (!vm.busy) vm.checkMail() }, primary = false)
    H("Отправленные")
    rfqs.forEach { r ->
        val (label, cols) = statusRu(r.status)
        PCard(onClick = { vm.go("rfq", r.id) }) {
            Body(r.supplierName)
            Muted(r.email + "  ·  " + fmt.format(java.util.Date(r.sentAt)))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(label, cols.first, cols.second)
                if (r.quoteCount > 0) Chip("цен: ${r.quoteCount}", C.soft, C.grayBg)
                if (r.doubtCount > 0) Chip("проверить: ${r.doubtCount}", C.amber, C.amberBg)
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
            Num(Fmt.num(r.perM) + " ₽/м", color = if (ok) C.text else C.amber)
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
