package com.zardov.pricer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zardov.pricer.PricerApp
import com.zardov.pricer.core.Currency
import com.zardov.pricer.core.Rates
import com.zardov.pricer.core.Candidate
import com.zardov.pricer.core.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.zardov.pricer.data.*
import com.zardov.pricer.work.Notifier
import com.zardov.pricer.work.SendWork
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class Route(val name: String, val arg: Long = 0)

class AppVm(app: Application) : AndroidViewModel(app) {
    val repo: Repo = (app as PricerApp).repo
    val s: Settings get() = repo.settings
    private val db = repo.db

    // навигация
    var stack by mutableStateOf(listOf(Route("home")))
        private set
    val route: Route get() = stack.last()
    fun go(name: String, arg: Long = 0) { stack = stack + Route(name, arg) }
    fun back(): Boolean { if (stack.size > 1) { stack = stack.dropLast(1); return true }; return false }
    fun tab(name: String) { stack = listOf(Route(name)) }

    // отображение
    var currency by mutableStateOf(s.currency)
    var perKm by mutableStateOf(s.perKm)
    var vatMode by mutableStateOf(s.vatMode)
    var testMode by mutableStateOf(s.testMode)
    var rates by mutableStateOf(Rates(null, null, "курс не загружен"))
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var sendLog by mutableStateOf(s.sendLog)
    var preview by mutableStateOf<String?>(null)
    var toast by mutableStateOf<Toast?>(null)

    fun chooseCurrency(c: Currency) { currency = c; s.currency = c }
    fun choosePerKm(v: Boolean) { perKm = v; s.perKm = v }
    fun chooseVatMode(m: String) { vatMode = m; s.vatMode = m }
    fun chooseTestMode(v: Boolean) { testMode = v; s.testMode = v }
    fun ruTax(): String = s.ipField("ru", "tax")

    // адреса доставки
    var addrs by mutableStateOf(s.addresses())
    var addrSel by mutableStateOf(s.addrSel)
    fun addAddress(label: String, text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        addrs = addrs + Addr(label.trim(), t)
        s.saveAddresses(addrs)
        if (addrs.size == 1) selectAddress(0)
    }
    fun deleteAddress(i: Int) {
        if (i !in addrs.indices) return
        addrs = addrs.filterIndexed { k, _ -> k != i }
        s.saveAddresses(addrs)
        selectAddress(if (addrSel > i) addrSel - 1 else if (addrSel == i) 0 else addrSel)
    }
    fun selectAddress(i: Int) { addrSel = i.coerceIn(0, maxOf(0, addrs.size - 1)); s.addrSel = addrSel }

    val items = db.items().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val suppliers = db.suppliers().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val unsent = db.suppliers().unsentCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val rfqs = db.rfqs().rows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val waiting = db.rfqs().waitingCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val quotes = db.quotes().allRows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun quotesFor(rfqId: Long): Flow<List<QuoteRow>> = db.quotes().rowsForRfq(rfqId)

    var newVersion by mutableStateOf<String?>(null)

    init {
        loadFound()
        if (s.githubToken.isNotBlank()) viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { com.zardov.pricer.core.Updater.check(com.zardov.pricer.BuildConfig.VERSION_CODE, s.githubToken) }
            if (r is com.zardov.pricer.core.UpdateCheck.Newer) newVersion = r.release.tag
        }
        viewModelScope.launch {
            rates = repo.loadRates(false)
            rates = repo.loadRates(true)
        }
    }

    fun refreshRates(net: Boolean) = viewModelScope.launch {
        if (net) rates = Rates(rates.usdTjs, rates.rubTjs, "Обновляю с сайта НБТ, до 40 секунд…")
        val r = repo.loadRates(net)
        rates = if (net && r.source == "введён вручную") Rates(r.usdTjs, r.rubTjs, "введён вручную. Чтобы взять курс с сайта, очистите ручные поля и нажмите «Применить», потом «Обновить»") else r
    }

    fun toggleSupplierCountry(sp: Supplier) = viewModelScope.launch {
        db.suppliers().setCountry(sp.id, if (sp.country == "RU") "OTHER" else "RU")
    }

    fun addSupplier(name: String, email: String, country: String) = viewModelScope.launch {
        val e = email.trim().lowercase()
        if (e.contains("@")) db.suppliers().insert(Supplier(name = name.trim().ifBlank { e }, email = e, country = country))
    }

    fun deleteSupplier(id: Long) = viewModelScope.launch { db.suppliers().delete(id) }

    /** Звук вместе с заметной подписью, чтобы было понятно, к какому событию он относится. */
    private fun announce(kind: Notifier.Kind, text: String, ignoreQuiet: Boolean = false) {
        toast = Toast(text)
        Notifier.play(getApplication(), kind, ignoreQuiet)
    }

    fun checkMail() = viewModelScope.launch {
        busy = true; status = "Проверяю почту…"
        val r = repo.fetchReplies()
        status = if (r.error != null) "Ошибка: ${r.error}"
        else "Писем: ${r.messages}, новых ответов: ${r.newReplies}, цен найдено: ${r.quotes}, на проверку: ${r.review}"
        if (r.error != null) announce(Notifier.Kind.ERROR, "Ошибка проверки почты")
        else if (r.newReplies > 0) announce(Notifier.Kind.REPLY, "Новых ответов от поставщиков: ${r.newReplies}")
        else announce(Notifier.Kind.DONE, "Почта проверена, новых ответов нет")
        busy = false
    }

    fun previewLetter() = viewModelScope.launch {
        val p = repo.previewNext()
        preview = if (p == null) "Нет поставщиков, которым ещё не отправляли запрос."
        else "Кому: ${p.first.name} <${p.first.email}>\nТема: ${p.second.subject}\n\n${p.second.body}"
    }

    fun startSending() {
        if (s.testMode) { status = "Включён пробный режим: письма не отправляются. Выключите его в настройках почты."; return }
        SendWork.enqueue(getApplication(), 0)
        status = "Рассылка запущена. Письма уходят по одному с паузой ${s.pauseMin} мин."
    }

    fun stopSending() { SendWork.cancel(getApplication()); status = "Рассылка остановлена." }

    fun refreshLog() { sendLog = s.sendLog }

    fun confirmQuote(id: Long, perM: Double, vat: String, rate: Double) = viewModelScope.launch {
        db.quotes().confirm(id, perM, vat, rate)
    }

    fun deleteQuote(id: Long) = viewModelScope.launch { db.quotes().delete(id) }

    suspend fun quote(id: Long) = db.quotes().rowById(id)

    // ---------- автопоиск ----------
    val found = mutableStateListOf<Candidate>()
    var searchStatus by mutableStateOf("")
    var history by mutableStateOf(s.history())
    var searching by mutableStateOf(false)
    var searchProgress by mutableStateOf(0f)

    fun runSearch(query: String, pages: Int) {
        if (query.isBlank()) { toast = Toast("Введите, что искать"); return }
        s.addHistory(query)
        history = s.history()
        val key = com.zardov.pricer.core.Keys.norm(query)
        val jobs = arrayListOf<Pair<String, String?>>(query to key)
        // для известной позиции добавляем запросы, которые выводят на самые низкие цены
        if (key != null) {
            jobs.add("$key цена за метр" to key)
            jobs.add("$key завод производитель прайс" to key)
        }
        searchRun(jobs, pages)
    }

    /** Поиск по первым N позициям списка: для каждой свой запрос и своя цена с сайта. */
    fun runSearchItems(count: Int) {
        val jobs = items.value.take(count).flatMap {
            listOf("купить ${it.name} оптом" to it.key, "${it.name} цена за метр" to it.key, "${it.name} завод производитель прайс" to it.key, "${it.name} прайс-лист скачать xlsx" to it.key)
        }
        if (jobs.isEmpty()) { searchStatus = "Список позиций пуст."; return }
        searchRun(jobs, 1)
    }

    private fun searchRun(jobs: List<Pair<String, String?>>, pages: Int) {
        if (searching) return
        val tvKey = s.tavilyKey.ifBlank { s.searchKey.takeIf { it.startsWith("tvly-") } ?: "" }
        val useTavily = tvKey.isNotBlank()
        val useKey = !useTavily && s.searchKey.isNotBlank() && s.searchFolder.isNotBlank()
        searching = true; searchProgress = 0f; searchStatus = if (useTavily) "Ищу через Tavily…" else if (useKey) "Ищу через Яндекс…" else "Ищу без ключа (DuckDuckGo)…"
        viewModelScope.launch {
            try {
                val known = suppliers.value.map { it.email }.toSet()
                val seen = found.map { it.domain + "|" + it.itemKey }.toMutableSet()
                var checked = 0
                var jobNo = 0
                withContext(Dispatchers.IO) {
                    for ((query, itemKey) in jobs) {
                        jobNo++
                        searchProgress = (jobNo - 1f) / jobs.size
                        try {
                            for (page in 0 until pages) {
                                val hits = (if (useTavily) (if (page == 0) Search.tavily(tvKey, query, pages) else emptyList()) else if (useKey) Search.web(s.searchKey, s.searchFolder, query, page) else Search.free(query, page))
                                    .filter { !Search.skipped(it.domain) && it.domain.isNotBlank() }
                                for (h in hits) {
                                    if (!seen.add(h.domain + "|" + (itemKey ?: ""))) continue
                                    checked++
                                    searchStatus = "Запрос $jobNo из ${jobs.size}, сайтов проверено: $checked (${h.domain})"
                                    val c = Search.inspect(h, itemKey) ?: continue
                                    if (c.email.isNotBlank() && c.email in known) continue
                                    withContext(Dispatchers.Main) { found.add(c); saveFound() }
                                }
                            }
                        } catch (e: Exception) {
                            if (jobs.size == 1) throw e
                            searchStatus = "Запрос $jobNo: ${e.message ?: e.javaClass.simpleName}"
                            kotlinx.coroutines.delay(2000)
                        }
                    }
                }
                searchProgress = 1f
                searchStatus = "Готово. Проверено сайтов: $checked, кандидатов в списке: ${found.size}"
                announce(Notifier.Kind.DONE, "Поиск завершён: кандидатов ${found.size}")
            } catch (e: Exception) {
                searchStatus = "Ошибка поиска: ${e.message ?: e.javaClass.simpleName}"
                announce(Notifier.Kind.ERROR, "Ошибка поиска")
            }
            searching = false
        }
    }

    fun saveFound() {
        val arr = org.json.JSONArray()
        for (c in found.takeLast(150)) arr.put(org.json.JSONObject().apply {
            put("d", c.domain); put("t", c.title); put("u", c.url); put("e", c.email); put("s", c.score)
            put("o", c.optMin ?: -1); put("n", c.note); put("p", c.price ?: -1.0); put("pn", c.priceNote); put("k", c.itemKey)
        })
        s.foundJson = arr.toString()
    }

    private fun loadFound() {
        try {
            val arr = org.json.JSONArray(s.foundJson.ifBlank { "[]" })
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                found.add(Candidate(
                    o.getString("d"), o.getString("t"), o.getString("u"), o.getString("e"), o.getInt("s"),
                    o.getInt("o").takeIf { it >= 0 }, o.getString("n"), o.getDouble("p").takeIf { it >= 0 }, o.getString("pn"), o.getString("k")
                ))
            }
        } catch (e: Exception) { }
    }

    fun clearFound() { found.clear(); saveFound() }

    fun addCandidate(c: Candidate) = viewModelScope.launch {
        if (c.email.isBlank()) return@launch
        val id = db.suppliers().insert(Supplier(name = c.title.take(80), email = c.email, country = "RU", notes = c.note, optScore = c.score,
            site = c.url, sitePrice = c.price, sitePriceNote = c.priceNote, sitePriceKey = c.itemKey))
        found.remove(c); saveFound()
        val undo: (() -> Unit)? = if (id > 0) ({
            viewModelScope.launch { db.suppliers().delete(id); found.add(c); saveFound() }
            Unit
        }) else null
        toast = Toast(if (id > 0) "Поставщик добавлен" else "Такой поставщик уже есть", undo)
    }

    fun dropCandidate(c: Candidate) { found.remove(c); saveFound() }

    /** Сводная таблица сравнения в xlsx для отправки/сохранения. Возвращает файл в кэше. */
    fun exportCompare(): java.io.File? {
        val groups = Calc.group(quotes.value, vatMode, ruTax())
        if (groups.isEmpty()) return null
        val cur = currency
        val rows = ArrayList<List<Any?>>()
        rows.add(listOf("Позиция", "Поставщик", "Цена (${cur.label}${if (perKm) " за 1000 м" else " за м"})", "Основа", "Лучшая", "Текст из письма"))
        for (g in groups) for (o in g.offers) {
            val v = o.perM?.let { rates.fromRub(it, cur) }?.let { if (perKm) it * 1000 else it }
            rows.add(listOf(g.itemName, o.row.supplierName, v ?: "уточнить", if (o.withVat) "с НДС" else "без НДС", if (o === g.best) "да" else "", o.row.rawText))
        }
        val dir = java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
        val f = java.io.File(dir, "sravnenie.xlsx")
        f.writeBytes(com.zardov.pricer.core.Xlsx.write(rows))
        return f
    }

    /** Цены с сайтов: из найденных в поиске и из добавленных поставщиков (без повторов по сайту). */
    fun siteOffers(): List<SiteOffer> {
        val out = ArrayList<SiteOffer>()
        val seen = HashSet<String>()
        for (c in found) if (c.price != null && seen.add(c.domain)) out.add(SiteOffer(c.title, c.url, c.price, c.priceNote, c.itemKey))
        for (s in suppliers.value) {
            val price = s.sitePrice ?: continue
            val key = com.zardov.pricer.core.Search.domainOf(s.site).ifBlank { s.email }
            if (seen.add(key)) out.add(SiteOffer(s.name, s.site, price, s.sitePriceNote, s.sitePriceKey))
        }
        return out
    }

    // ---------- позиции ----------
    fun addItem(name: String, qty: Int) = viewModelScope.launch {
        val n = name.trim()
        if (n.isBlank()) return@launch
        val key = com.zardov.pricer.core.Keys.norm(n) ?: n.lowercase()
        db.items().insert(com.zardov.pricer.data.Item(name = n, key = key, qty = qty.coerceAtLeast(1)))
    }
    fun deleteItem(id: Long) = viewModelScope.launch { db.items().delete(id) }
    fun setItemQty(id: Long, qty: Int) = viewModelScope.launch { db.items().setQty(id, qty.coerceAtLeast(1)) }

    // ---------- проверка звуков и демо-данные ----------
    fun demoNotify() {
        val app = getApplication<Application>()
        Notifier.notify(app, Notifier.Kind.REPLY, "Ответил Элкаб", "КГ 4х10: 905 ₽/м, на 5,6% ниже следующей цены (демо)", 1002, ignoreQuiet = true)
        announce(Notifier.Kind.REPLY, "Звук: ответ поставщика (пример)", ignoreQuiet = true)
        status = "Уведомление и звук отправлены. Если ничего не слышно, проверьте громкость уведомлений и разрешение на уведомления для Прайсера."
    }

    fun demoSounds() = viewModelScope.launch {
        val app = getApplication<Application>()
        status = "Играю: ответ, поиск завершён, ошибка"
        for (k in Notifier.Kind.values()) {
            val name = when (k) {
                Notifier.Kind.REPLY -> "Звук: ответ поставщика"
                Notifier.Kind.DONE -> "Звук: поиск завершён"
                Notifier.Kind.ERROR -> "Звук: ошибка"
            }
            announce(k, name, ignoreQuiet = true)
            kotlinx.coroutines.delay(1500)
        }
        status = "Звуки проиграны."
    }

    fun demoLoad() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            if (db.items().count() == 0) repo.seedItems()
            val its = db.items().allOnce().take(3)
            val now = System.currentTimeMillis()
            val names = listOf("Демо: Элкаб", "Демо: КабельТорг", "Демо: ЭТМ")
            val factors = listOf(1.0, 1.06, 1.20)
            for ((i, n) in names.withIndex()) {
                val sid = db.suppliers().insert(Supplier(name = n, email = "demo${i + 1}@demo.invalid", country = "RU", optScore = 5 - i))
                if (sid <= 0) continue
                val rid = db.rfqs().insert(Rfq(supplierId = sid, ipCountry = "RU", sentAt = now - 86_400_000L * (i + 1), status = if (i == 2) "sent" else "answered"))
                if (i == 2) continue
                for ((j, it2) in its.withIndex()) {
                    val base = when (j) { 0 -> 905.0; 1 -> 27.32; else -> 150.0 }
                    db.quotes().upsert(Quote(rfqId = rid, itemId = it2.id, perM = Math.round(base * factors[i] * 100) / 100.0, vatStatus = "WITHOUT", vatRate = 22.0,
                        confident = true, rawText = "демо: цена из выдуманного письма", receivedAt = now - 3_600_000L * (i + 1)))
                }
            }
        }
        status = "Демо-данные загружены: три выдуманных поставщика с ценами. Письма им не уходят."
        announce(Notifier.Kind.DONE, "Демо-данные загружены")
    }

    fun demoClear() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            db.quotes().deleteDemo()
            db.rfqs().deleteDemo()
            db.suppliers().deleteDemo()
        }
        status = "Демо-данные удалены. Остальные данные не тронуты."
    }

    // ---------- тестовое письмо себе ----------
    fun testToSelf() = viewModelScope.launch {
        busy = true; status = "Отправляю тестовое письмо…"
        status = repo.sendTestToSelf()
        busy = false
    }
}

data class SiteOffer(val name: String, val url: String, val price: Double, val note: String, val itemKey: String)
