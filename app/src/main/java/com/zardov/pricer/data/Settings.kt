package com.zardov.pricer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.zardov.pricer.core.Currency
import com.zardov.pricer.core.LetterData
import org.json.JSONArray
import org.json.JSONObject

/** Адрес доставки: короткое название и полный адрес. */
data class Addr(val label: String, val text: String)

/** Пара «хост + порт» почтового сервиса. */
data class MailPreset(val name: String, val smtpHost: String, val smtpPort: Int, val imapHost: String)

object MailPresets {
    val list = listOf(
        MailPreset("Яндекс", "smtp.yandex.ru", 465, "imap.yandex.ru"),
        MailPreset("Gmail", "smtp.gmail.com", 465, "imap.gmail.com"),
        MailPreset("Mail.ru", "smtp.mail.ru", 465, "imap.mail.ru")
    )
}

/** Настройки и секреты. Пароли и реквизиты лежат в зашифрованном хранилище Android. */
class Settings(ctx: Context) {
    private val p: SharedPreferences = try {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "pricer_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        // на редких прошивках хранилище ключей не работает: тогда обычные настройки приложения
        ctx.getSharedPreferences("pricer_plain", Context.MODE_PRIVATE)
    }

    fun str(k: String, d: String = ""): String = p.getString(k, d) ?: d
    fun int(k: String, d: Int): Int = p.getInt(k, d)
    fun bool(k: String, d: Boolean): Boolean = p.getBoolean(k, d)
    fun put(k: String, v: String) = p.edit().putString(k, v).apply()
    fun put(k: String, v: Int) = p.edit().putInt(k, v).apply()
    fun put(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()

    // профиль
    var personName: String get() = str("personName"); set(v) = put("personName", v)
    var position: String get() = str("position"); set(v) = put("position", v)
    var city: String get() = str("city"); set(v) = put("city", v)
    var countryTo: String get() = str("countryTo", "Таджикистан"); set(v) = put("countryTo", v)
    var phone: String get() = str("phone"); set(v) = put("phone", v)
    var attachXlsx: Boolean get() = bool("attachXlsx", true); set(v) = put("attachXlsx", v)

    // почта
    var mailProvider: Int get() = int("mailProvider", 0); set(v) = put("mailProvider", v)
    var mailAddress: String get() = str("mailAddress"); set(v) = put("mailAddress", v)
    var mailPassword: String get() = str("mailPassword"); set(v) = put("mailPassword", v)
    var fromName: String get() = str("fromName"); set(v) = put("fromName", v)
    var dailyLimit: Int get() = int("dailyLimit", 15); set(v) = put("dailyLimit", v)
    var pauseMin: Int get() = int("pauseMin", 3); set(v) = put("pauseMin", v)
    var windowFrom: Int get() = int("windowFrom", 10); set(v) = put("windowFrom", v)
    var windowTo: Int get() = int("windowTo", 17); set(v) = put("windowTo", v)
    var testMode: Boolean get() = bool("testMode", true); set(v) = put("testMode", v)
    var autoCheck: Boolean get() = bool("autoCheck", true); set(v) = put("autoCheck", v)
    var soundOn: Boolean get() = bool("soundOn", true); set(v) = put("soundOn", v)
    var vibroOn: Boolean get() = bool("vibroOn", true); set(v) = put("vibroOn", v)
    var quietOn: Boolean get() = bool("quietOn", false); set(v) = put("quietOn", v)
    var quietFrom: Int get() = int("quietFrom", 22); set(v) = put("quietFrom", v)
    var quietTo: Int get() = int("quietTo", 8); set(v) = put("quietTo", v)
    var queryHistory: String get() = str("queryHistory"); set(v) = put("queryHistory", v)
    fun history(): List<String> = queryHistory.split("\n").filter { it.isNotBlank() }
    fun addHistory(q: String) {
        val t = q.trim()
        if (t.isBlank()) return
        queryHistory = (listOf(t) + history().filter { !it.equals(t, true) }).take(40).joinToString("\n")
    }
    var addrJson: String get() = str("addrJson"); set(v) = put("addrJson", v)
    var addrSel: Int get() = int("addrSel", 0); set(v) = put("addrSel", v)
    var tavilyKey: String get() = str("tavilyKey"); set(v) = put("tavilyKey", v)
    var foundJson: String get() = str("foundJson"); set(v) = put("foundJson", v)
    var sendLog: String get() = str("sendLog"); set(v) = put("sendLog", v)

    // карточки ИП: ru и tj
    fun ipField(card: String, f: String): String = str("ip_${card}_$f")
    fun setIpField(card: String, f: String, v: String) = put("ip_${card}_$f", v)
    var signatureLevel: Int get() = int("signatureLevel", 1); set(v) = put("signatureLevel", v)

    // поиск и обновления
    var searchKey: String get() = str("searchKey"); set(v) = put("searchKey", v)
    var searchFolder: String get() = str("searchFolder"); set(v) = put("searchFolder", v)
    var githubToken: String get() = str("githubToken"); set(v) = put("githubToken", v)

    // отображение
    var currency: Currency
        get() = runCatching { Currency.valueOf(str("currency", "RUB")) }.getOrDefault(Currency.RUB)
        set(v) = put("currency", v.name)
    var perKm: Boolean get() = bool("perKm", false); set(v) = put("perKm", v)
    var vatMode: String get() = str("vatMode", "WITHOUT"); set(v) = put("vatMode", v)   // WITH, WITHOUT, AUTO

    // ручной курс НБТ (если сайт недоступен)
    var manualUsd: String get() = str("manualUsd"); set(v) = put("manualUsd", v)
    var manualRub: String get() = str("manualRub"); set(v) = put("manualRub", v)

    fun addresses(): List<Addr> = try {
        val a = JSONArray(addrJson.ifBlank { "[]" })
        (0 until a.length()).map { val o = a.getJSONObject(it); Addr(o.optString("l"), o.optString("t")) }
    } catch (e: Exception) { emptyList() }

    fun saveAddresses(list: List<Addr>) {
        val a = JSONArray()
        for (x in list) a.put(JSONObject().put("l", x.label).put("t", x.text))
        addrJson = a.toString()
    }

    /** Выбранный адрес доставки для письма; пустая строка, если адресов нет. */
    fun deliveryAddress(): String = addresses().getOrNull(addrSel)?.text.orEmpty()

    fun mailPreset(): MailPreset = MailPresets.list.getOrElse(mailProvider) { MailPresets.list[0] }

    /** Данные письма для поставщика из выбранной страны (RU — карточка России, иначе Таджикистана). */
    fun letterData(ipCountry: String): LetterData {
        val card = if (ipCountry == "RU") "ru" else "tj"
        val regField = if (card == "ru") "ogrnip" else "regNo"
        val level = signatureLevel
        val extra = if (level >= 2) {
            if (card == "ru") listOf(
                ipField(card, "bik").let { if (it.isBlank()) "" else "БИК $it" },
                ipField(card, "corr").let { if (it.isBlank()) "" else "Корр. счёт $it" }
            ) else listOf(
                ipField(card, "bankCode").let { if (it.isBlank()) "" else "Код банка $it" },
                ipField(card, "swift").let { if (it.isBlank()) "" else "SWIFT $it" }
            )
        } else emptyList()
        return LetterData(
            ipName = ipField(card, "name"),
            inn = ipField(card, "inn"),
            regNo = ipField(card, regField).let {
                if (it.isBlank()) "" else (if (card == "ru") "ОГРНИП $it" else "рег. № $it")
            },
            showInn = level >= 1,
            showRegNo = level >= 1,
            personName = personName,
            position = position,
            city = city,
            countryTo = countryTo,
            phone = phone,
            email = mailAddress,
            extraLines = extra.filter { it.isNotBlank() },
            address = deliveryAddress()
        )
    }
}
