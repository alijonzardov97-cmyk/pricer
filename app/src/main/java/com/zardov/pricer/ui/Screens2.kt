package com.zardov.pricer.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zardov.pricer.BuildConfig
import com.zardov.pricer.core.*
import com.zardov.pricer.data.MailPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Поле, которое сразу пишет значение в настройки. */
@Composable
fun SField(label: String, get: () -> String, set: (String) -> Unit, keyboard: KeyboardType = KeyboardType.Text, password: Boolean = false) {
    var v by remember { mutableStateOf(get()) }
    PField(label, v, { v = it; set(it) }, keyboard = keyboard, password = password)
}

@Composable
fun ProfileScreen(vm: AppVm) {
    val s = vm.s
    var attach by remember { mutableStateOf(s.attachXlsx) }
    var prev by remember { mutableStateOf(false) }
    H("Профиль")
    PCard {
        SField("Ваше имя в подписи", { s.personName }, { s.personName = it })
        SField("Должность", { s.position }, { s.position = it })
        SField("Город доставки", { s.city }, { s.city = it })
        SField("Страна назначения", { s.countryTo }, { s.countryTo = it })
        SField("Телефон", { s.phone }, { s.phone = it }, KeyboardType.Phone)
        ToggleRow("Прикладывать таблицу xlsx", attach, { attach = it; s.attachXlsx = it })
    }
    PBtn(if (prev) "Скрыть письмо" else "Показать пример письма", { prev = !prev }, primary = false)
    if (prev) {
        val l = LetterBuilder.list(1, s.letterData("RU"), vm.items.value.size)
        PCard { Muted("Тема: " + l.subject, size = 13); Spacer(Modifier.height(6.dp)); Muted(l.body, size = 13) }
    }
}

@Composable
fun IpCardsScreen(vm: AppVm) {
    val s = vm.s
    var tax by remember { mutableStateOf(s.ipField("ru", "tax").ifBlank { "USN" }) }
    var sig by remember { mutableStateOf(s.signatureLevel) }
    H("Карточки ИП")
    Body("Россия", color = C.acc)
    PCard {
        SField("Название (ИП Иванов И.И.)", { s.ipField("ru", "name") }, { s.setIpField("ru", "name", it) })
        SField("ИНН", { s.ipField("ru", "inn") }, { s.setIpField("ru", "inn", it) }, KeyboardType.Number)
        SField("ОГРНИП", { s.ipField("ru", "ogrnip") }, { s.setIpField("ru", "ogrnip", it) }, KeyboardType.Number)
        SField("БИК", { s.ipField("ru", "bik") }, { s.setIpField("ru", "bik", it) }, KeyboardType.Number)
        SField("Корр. счёт", { s.ipField("ru", "corr") }, { s.setIpField("ru", "corr", it) }, KeyboardType.Number)
        Muted("Налоги ИП (для режима «авто» по НДС)")
        Seg(listOf("УСН", "ОСНО (платит НДС)"), if (tax == "OSNO") 1 else 0, {
            tax = if (it == 1) "OSNO" else "USN"; s.setIpField("ru", "tax", tax)
        })
    }
    Body("Таджикистан", color = C.acc)
    PCard {
        SField("Название ИП", { s.ipField("tj", "name") }, { s.setIpField("tj", "name", it) })
        SField("ИНН", { s.ipField("tj", "inn") }, { s.setIpField("tj", "inn", it) }, KeyboardType.Number)
        SField("Регистрационный номер", { s.ipField("tj", "regNo") }, { s.setIpField("tj", "regNo", it) })
        SField("Код банка", { s.ipField("tj", "bankCode") }, { s.setIpField("tj", "bankCode", it) })
        SField("SWIFT", { s.ipField("tj", "swift") }, { s.setIpField("tj", "swift", it) })
    }
    Body("Что писать в подписи письма", color = C.acc)
    Seg(listOf("Только имя", "ИНН и рег. №", "Всё"), sig, { sig = it; s.signatureLevel = it })
    Muted("Банковский счёт в первом письме не нужен: он нужен при заказе.")
}

@Composable
fun MailScreen(vm: AppVm) {
    val s = vm.s
    var prov by remember { mutableStateOf(s.mailProvider) }
    H("Почта и рассылка")
    PCard {
        Seg(MailPresets.list.map { it.name }, prov, { prov = it; s.mailProvider = it })
        SField("Адрес почты для запросов", { s.mailAddress }, { s.mailAddress = it.trim() }, KeyboardType.Email)
        SField("Пароль приложения", { s.mailPassword }, { s.mailPassword = it.trim() }, password = true)
        SField("Имя отправителя", { s.fromName }, { s.fromName = it })
        Muted("Нужен отдельный ящик для рассылки и пароль приложения из настроек почты (не основной пароль).")
    }
    PBtn(if (vm.busy) "Подождите…" else "Отправить тестовое письмо себе", { if (!vm.busy) vm.testToSelf() }, primary = false)
    if (vm.status.isNotBlank()) Muted(vm.status, size = 13)
    H("Лимиты")
    PCard {
        SField("Писем в сутки", { s.dailyLimit.toString() }, { s.dailyLimit = it.toIntOrNull()?.coerceIn(1, 200) ?: 15 }, KeyboardType.Number)
        SField("Пауза между письмами, мин", { s.pauseMin.toString() }, { s.pauseMin = it.toIntOrNull()?.coerceIn(0, 120) ?: 3 }, KeyboardType.Number)
        SField("Отправлять с часа", { s.windowFrom.toString() }, { s.windowFrom = it.toIntOrNull()?.coerceIn(0, 23) ?: 10 }, KeyboardType.Number)
        SField("Отправлять до часа", { s.windowTo.toString() }, { s.windowTo = it.toIntOrNull()?.coerceIn(1, 24) ?: 17 }, KeyboardType.Number)
        ToggleRow("Пробный режим (письма не уходят)", vm.testMode, { vm.chooseTestMode(it) })
        var auto by remember { mutableStateOf(s.autoCheck) }
        ToggleRow("Раз в 15 минут проверять ответы и уведомлять", auto, {
            auto = it; s.autoCheck = it
            com.zardov.pricer.work.MailWork.schedule(vm.getApplication(), it)
        })
    }
}

@Composable
fun ItemsScreen(vm: AppVm) {
    val items by vm.items.collectAsState()
    var name by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1000") }
    H("Позиции для запросов")
    PCard {
        PField("Название (например, КГ 4х10)", name, { name = it })
        Hints(vm.history, name) { name = it }
        PField("Количество, м", qty, { qty = it }, keyboard = KeyboardType.Number)
        PBtn("Добавить позицию", { vm.addItem(name, qty.toIntOrNull() ?: 1000); name = "" })
        Muted("Разбор цен из текста писем лучше всего работает для кабелей КГ, ПВС, ПуГВ. Для других товаров цены можно подтверждать вручную.", size = 11)
    }
    items.forEach { it2 ->
        PCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Body(it2.name)
                    Muted("${it2.qty} м")
                }
                Text("Удалить", color = C.bad, fontSize = 13.sp, modifier = Modifier.clickable { vm.deleteItem(it2.id) }.padding(8.dp))
            }
        }
    }
}

@Composable
fun KeysScreen(vm: AppVm) {
    val s = vm.s
    H("Ключи")
    PCard {
        Muted("Tavily: бесплатный поиск, 1000 запросов в месяц (tavily.com). Если ключ указан, поиск идёт через него.")
        SField("Ключ Tavily", { s.tavilyKey }, { s.tavilyKey = it.trim() }, password = true)
    }
    PCard {
        Muted("Для автопоиска (следующий этап)")
        SField("Ключ API поиска", { s.searchKey }, { s.searchKey = it.trim() }, password = true)
        SField("Идентификатор каталога", { s.searchFolder }, { s.searchFolder = it.trim() })
    }
    PCard {
        Muted("Для проверки обновлений из закрытого репозитория GitHub")
        SField("Токен GitHub (только чтение)", { s.githubToken }, { s.githubToken = it.trim() }, password = true)
    }
}

@Composable
fun RatesScreen(vm: AppVm) {
    val s = vm.s
    H("Курсы НБТ")
    PCard {
        Line("Сомони за 1 USD", vm.rates.usdTjs?.let { Fmt.num(it, 4) } ?: "—")
        Line("Сомони за 1 ₽", vm.rates.rubTjs?.let { Fmt.num(it, 4) } ?: "—")
        Muted(vm.rates.source)
    }
    PBtn("Обновить с сайта НБТ", { vm.refreshRates(true) })
    H("Ввести вручную")
    PCard {
        SField("Сомони за 1 USD", { s.manualUsd }, { s.manualUsd = it }, KeyboardType.Decimal)
        SField("Сомони за 1 ₽", { s.manualRub }, { s.manualRub = it }, KeyboardType.Decimal)
        Muted("Пустые поля: курс берётся с сайта.")
    }
    PBtn("Применить", { vm.refreshRates(false) }, primary = false)
}

@Composable
fun AddressesScreen(vm: AppVm) {
    var label by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    H("Адреса доставки")
    Muted("Выбранный адрес подставляется в письмо поставщику: «условия и стоимость доставки по адресу …». Если адресов нет, пишется только город из профиля.", size = 13)
    Spacer(Modifier.height(8.dp))
    vm.addrs.forEachIndexed { i, a ->
        PCard(onClick = { vm.selectAddress(i) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Body(a.label.ifBlank { "Адрес ${i + 1}" }, weight = androidx.compose.ui.text.font.FontWeight.Medium)
                    Muted(a.text, size = 13)
                }
                if (i == vm.addrSel) Chip("используется", C.acc, C.accBg)
            }
            Text("Удалить", color = C.muted, fontSize = 12.sp, modifier = Modifier.clickable { vm.deleteAddress(i) }.padding(top = 6.dp, bottom = 2.dp))
        }
    }
    if (vm.addrs.isEmpty()) Muted("Пока нет адресов.", size = 13)
    H("Новый адрес")
    PCard {
        PField("Название (например, Склад в Москве)", label, { label = it })
        PField("Адрес полностью", text, { text = it }, singleLine = false)
        PBtn("Добавить адрес", { if (text.isNotBlank()) { vm.addAddress(label, text); label = ""; text = "" } })
    }
}

@Composable
fun SoundsScreen(vm: AppVm) {
    val s = vm.s
    var snd by remember { mutableStateOf(s.soundOn) }
    var vib by remember { mutableStateOf(s.vibroOn) }
    var quiet by remember { mutableStateOf(s.quietOn) }
    H("Звуки и демо")
    PCard {
        ToggleRow("Звук", snd, { snd = it; s.soundOn = it })
        ToggleRow("Вибрация", vib, { vib = it; s.vibroOn = it })
        ToggleRow("Тихие часы (без звука и вибрации)", quiet, { quiet = it; s.quietOn = it })
        if (quiet) {
            SField("С часа", { s.quietFrom.toString() }, { s.quietFrom = it.toIntOrNull()?.coerceIn(0, 23) ?: 22 }, KeyboardType.Number)
            SField("До часа", { s.quietTo.toString() }, { s.quietTo = it.toIntOrNull()?.coerceIn(0, 23) ?: 8 }, KeyboardType.Number)
        }
        Muted("Почта проверяется раз в 15 минут: это самый частый интервал, который разрешает Android в фоне.", size = 11)
    }
    H("Проверка")
    PBtn("Проверить звук и уведомление", { vm.demoNotify() })
    PBtn("Проиграть все звуки", { vm.demoSounds() }, primary = false)
    H("Демо-данные")
    PCard {
        Muted("Три выдуманных поставщика с ценами, чтобы посмотреть сравнение и главную. Письма им не уходят, адреса вида demo1@demo.invalid. Кнопка очистки удаляет только их.", size = 13)
    }
    PBtn("Загрузить демо-данные", { vm.demoLoad() })
    PBtn("Очистить демо-данные", { vm.demoClear() }, primary = false)
    if (vm.status.isNotBlank()) Muted(vm.status, size = 13)
}

@Composable
fun AboutScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<Release?>(null) }
    var busy by remember { mutableStateOf(false) }
    H("О приложении")
    PCard {
        Body("Прайсер", size = 18, color = C.acc)
        Spacer(Modifier.height(4.dp))
        Line("Версия", BuildConfig.VERSION_NAME)
        Line("Сборка", "${BuildConfig.VERSION_CODE}")
        Line("Разработчик", "Zardov A.N", mono = false)
    }
    PCard {
        Body("Что нового", color = C.acc)
        Spacer(Modifier.height(4.dp))
        Muted("• Автопоиск поставщиков с ценой и порогом опта с сайта\n• Сравнение: цены с сайтов и ответы поставщиков\n• Курс НБТ обновляется при запуске\n• Позиции можно добавлять и удалять\n• Тестовое письмо себе в настройках почты\n• Проверка почты раз в 15 минут, звуки и тихие часы, кнопка демо", size = 13)
    }
    val crashFile = remember { java.io.File(ctx.filesDir, "crash.txt") }
    var crash by remember { mutableStateOf(if (crashFile.exists()) crashFile.readText() else "") }
    if (crash.isNotBlank()) {
        PCard {
            Body("Последний сбой приложения", color = C.bad)
            Muted(crash.take(1500), size = 11)
            PBtn("Поделиться текстом", {
                val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, crash)
                ctx.startActivity(android.content.Intent.createChooser(i, "Сбой Прайсера"))
            }, primary = false)
            PBtn("Очистить", { crashFile.delete(); crash = "" }, primary = false)
        }
    }
    PBtn(if (busy) "Подождите…" else "Проверить обновления", {
        if (busy) return@PBtn
        busy = true; msg = "Проверяю…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { Updater.check(BuildConfig.VERSION_CODE, vm.s.githubToken) }
            when (r) {
                is UpdateCheck.Newer -> { release = r.release; msg = "Доступна версия ${r.release.tag}" }
                is UpdateCheck.UpToDate -> { release = null; msg = "Установлена последняя версия" }
                is UpdateCheck.Error -> { release = null; msg = "Ошибка: ${r.message}" }
            }
            busy = false
        }
    })
    if (msg.isNotBlank()) Muted(msg, size = 13)
    release?.let { rel ->
        PBtn("Скачать и установить", {
            if (busy) return@PBtn
            busy = true; msg = "Скачиваю…"
            scope.launch {
                try {
                    val f = withContext(Dispatchers.IO) { Updater.download(ctx, rel, vm.s.githubToken) }
                    val ok = Updater.install(ctx, f)
                    msg = if (ok) "Откроется установщик Android" else "Разрешите установку из этого приложения и нажмите снова"
                } catch (e: Exception) {
                    msg = "Ошибка: ${e.message}"
                }
                busy = false
            }
        })
    }
}

private val titles = mapOf("home" to "Главная", "search" to "Поиск", "compare" to "Сравнение", "more" to "Ещё")

@Composable
fun AppRoot() {
    val vm: AppVm = viewModel()
    BackHandler(enabled = vm.stack.size > 1) { vm.back() }
    val r = vm.route
    val top = r.name in titles.keys
    Column(Modifier.fillMaxSize().background0().systemBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp)) {
            if (!top) Text("‹ Назад", color = C.acc, fontSize = 14.sp, modifier = Modifier.clickable { vm.back() }.padding(vertical = 6.dp))
            when (r.name) {
                "home" -> HomeScreen(vm)
                "search" -> SearchScreen(vm)
                "compare" -> CompareScreen(vm)
                "more" -> MoreScreen(vm)
                "suppliers" -> SuppliersScreen(vm)
                "requests" -> RequestsScreen(vm)
                "rfq" -> RfqScreen(vm, r.arg)
                "answer" -> AnswerScreen(vm, r.arg)
                "items" -> ItemsScreen(vm)
                "profile" -> ProfileScreen(vm)
                "ipcards" -> IpCardsScreen(vm)
                "mail" -> MailScreen(vm)
                "keys" -> KeysScreen(vm)
                "rates" -> RatesScreen(vm)
                "about" -> AboutScreen(vm)
                "sounds" -> SoundsScreen(vm)
                "addresses" -> AddressesScreen(vm)
            }
            Spacer(Modifier.height(16.dp))
        }
        ToastBar(vm)
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(C.line))
        Row(Modifier.fillMaxWidth().background1().padding(top = 6.dp, bottom = 8.dp)) {
            titles.forEach { (k, t) ->
                val on = (vm.stack.first().name == k)
                val col = if (on) C.acc else C.muted
                val icon = when (k) {
                    "home" -> Icons.Filled.Home
                    "search" -> Icons.Filled.Search
                    "compare" -> IconBars
                    else -> Icons.Filled.Menu
                }
                Column(Modifier.weight(1f).clickable { vm.tab(k) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Icon(icon, contentDescription = t, tint = col, modifier = Modifier.size(24.dp))
                    Text(t, color = col, fontSize = 11.sp)
                }
            }
        }
    }
}

private fun Modifier.background0(): Modifier = this.then(Modifier.background(C.bg))
private fun Modifier.background1(): Modifier = this.then(Modifier.background(C.card))
