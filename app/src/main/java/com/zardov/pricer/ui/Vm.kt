package com.zardov.pricer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zardov.pricer.PricerApp
import com.zardov.pricer.core.Currency
import com.zardov.pricer.core.Rates
import com.zardov.pricer.data.*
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

    fun chooseCurrency(c: Currency) { currency = c; s.currency = c }
    fun choosePerKm(v: Boolean) { perKm = v; s.perKm = v }
    fun chooseVatMode(m: String) { vatMode = m; s.vatMode = m }
    fun chooseTestMode(v: Boolean) { testMode = v; s.testMode = v }
    fun ruTax(): String = s.ipField("ru", "tax")

    val items = db.items().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val suppliers = db.suppliers().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val unsent = db.suppliers().unsentCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val rfqs = db.rfqs().rows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val waiting = db.rfqs().waitingCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val quotes = db.quotes().allRows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun quotesFor(rfqId: Long): Flow<List<QuoteRow>> = db.quotes().rowsForRfq(rfqId)

    init { refreshRates(false) }

    fun refreshRates(net: Boolean) = viewModelScope.launch {
        rates = repo.loadRates(net)
    }

    fun addSupplier(name: String, email: String, country: String) = viewModelScope.launch {
        val e = email.trim().lowercase()
        if (e.contains("@")) db.suppliers().insert(Supplier(name = name.trim().ifBlank { e }, email = e, country = country))
    }

    fun deleteSupplier(id: Long) = viewModelScope.launch { db.suppliers().delete(id) }

    fun checkMail() = viewModelScope.launch {
        busy = true; status = "Проверяю почту…"
        val r = repo.fetchReplies()
        status = if (r.error != null) "Ошибка: ${r.error}"
        else "Писем: ${r.messages}, новых ответов: ${r.newReplies}, цен найдено: ${r.quotes}, на проверку: ${r.review}"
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
}
