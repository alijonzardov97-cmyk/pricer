package com.zardov.pricer.data

import android.content.Context
import com.zardov.pricer.core.*
import com.zardov.pricer.mail.Attachment
import com.zardov.pricer.mail.MailClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

sealed class SendOutcome {
    object NoMore : SendOutcome()
    data class Sent(val supplier: String) : SendOutcome()
    data class Blocked(val reason: String) : SendOutcome()
    data class Failed(val message: String) : SendOutcome()
}

data class FetchResult(val messages: Int, val newReplies: Int, val quotes: Int, val review: Int, val error: String?)

class Repo(private val ctx: Context) {
    val db: AppDb = AppDb.get(ctx)
    val settings = Settings(ctx)

    suspend fun seedItems() = withContext(Dispatchers.IO) {
        if (db.items().count() > 0) return@withContext
        val rows = ctx.assets.open("positions.csv").bufferedReader().readLines().drop(1)
        val items = rows.mapNotNull { line ->
            val parts = line.split(",")
            val name = parts.getOrNull(0)?.trim().orEmpty()
            val qty = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 1000
            val key = Keys.norm(name) ?: return@mapNotNull null
            Item(name = name, key = key, qty = qty)
        }
        db.items().insertAll(items)
    }

    // ---------- рассылка ----------

    /** Текст письма для первого неотправленного поставщика, без отправки и без записи в базу. */
    suspend fun previewNext(): Pair<Supplier, Letter>? = withContext(Dispatchers.IO) {
        val sup = db.suppliers().unsent().firstOrNull() ?: return@withContext null
        val items = db.items().allOnce()
        val data = settings.letterData(if (sup.country == "RU") "RU" else "TJ")
        sup to LetterBuilder.list(0, data, items.size)
    }

    private fun dayStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** Отправляет одно письмо, если позволяют лимиты и окно времени. */
    suspend fun sendNext(): SendOutcome = withContext(Dispatchers.IO) {
        val s = settings
        if (s.testMode) return@withContext SendOutcome.Blocked("включён пробный режим, письма не отправляются")
        if (s.mailAddress.isBlank() || s.mailPassword.isBlank()) {
            return@withContext SendOutcome.Blocked("не настроена почта")
        }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour < s.windowFrom || hour >= s.windowTo) {
            return@withContext SendOutcome.Blocked("сейчас вне окна отправки ${s.windowFrom}:00–${s.windowTo}:00")
        }
        if (db.rfqs().sentSince(dayStart()) >= s.dailyLimit) {
            return@withContext SendOutcome.Blocked("достигнут лимит ${s.dailyLimit} писем за сутки")
        }
        val sup = db.suppliers().unsent().firstOrNull() ?: return@withContext SendOutcome.NoMore
        val items = db.items().allOnce()
        val ipCountry = if (sup.country == "RU") "RU" else "TJ"
        val rfqId = db.rfqs().insert(Rfq(supplierId = sup.id, ipCountry = ipCountry, sentAt = System.currentTimeMillis(), status = "planned"))
        try {
            val letter = LetterBuilder.list(rfqId, s.letterData(ipCountry), items.size)
            val att = if (s.attachXlsx) {
                Attachment("zapros_cen.xlsx", Xlsx.write(LetterBuilder.xlsxRows(items.map { it.name to it.qty })))
            } else null
            val mid = MailClient(s).send(sup.email, letter.subject, letter.body, att)
            db.rfqs().setMessageId(rfqId, mid)
            db.rfqs().setStatus(rfqId, "sent")
            SendOutcome.Sent(sup.name)
        } catch (e: Exception) {
            db.rfqs().delete(rfqId)
            SendOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Тестовое письмо на собственный адрес: проверка отправки без риска для поставщиков. */
    suspend fun sendTestToSelf(): String = withContext(Dispatchers.IO) {
        val s = settings
        if (s.mailAddress.isBlank() || s.mailPassword.isBlank()) return@withContext "Сначала укажите адрес почты и пароль приложения."
        try {
            val items = db.items().allOnce()
            val letter = LetterBuilder.list(0, s.letterData("RU"), items.size)
            val att = if (s.attachXlsx) Attachment("zapros_cen.xlsx", Xlsx.write(LetterBuilder.xlsxRows(items.map { it.name to it.qty }))) else null
            MailClient(s).send(s.mailAddress, "ТЕСТ " + letter.subject, letter.body, att)
            "Тестовое письмо отправлено на ${s.mailAddress}. Проверьте входящие и «Спам»."
        } catch (e: Exception) {
            "Не удалось отправить: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    suspend fun hasMoreToSend(): Boolean = withContext(Dispatchers.IO) { db.suppliers().unsent().isNotEmpty() }

    // ---------- ответы ----------

    suspend fun fetchReplies(): FetchResult = withContext(Dispatchers.IO) {
        val s = settings
        if (s.mailAddress.isBlank() || s.mailPassword.isBlank()) {
            return@withContext FetchResult(0, 0, 0, 0, "не настроена почта")
        }
        val incoming = try {
            MailClient(s).fetch()
        } catch (e: Exception) {
            return@withContext FetchResult(0, 0, 0, 0, e.message ?: e.javaClass.simpleName)
        }
        var newReplies = 0
        var totalQuotes = 0
        var review = 0
        for (m in incoming) {
            if (db.replies().countUid(m.uid) > 0) continue
            val rfqId = Regex("RFQ-(\\d+)").find(m.subject)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            if (db.rfqs().byId(rfqId) == null) continue
            var quotes: List<ParsedQuote> = emptyList()
            for (x in m.xlsx) {
                quotes = quotes + runCatching { Xlsx.parseQuotes(Xlsx.read(x)) }.getOrDefault(emptyList())
            }
            if (quotes.isEmpty()) quotes = QuoteText.parseText(m.body)
            var saved = 0
            for (q in quotes) {
                val item = db.items().byKey(q.key) ?: continue
                db.quotes().upsert(
                    Quote(
                        rfqId = rfqId, itemId = item.id, perM = q.perM, vatStatus = q.vat.status.name,
                        vatRate = q.vat.rate, confident = q.confident, rawText = q.raw.take(300),
                        lead = q.lead, note = q.note, receivedAt = m.receivedAt
                    )
                )
                saved++
            }
            db.replies().insert(Reply(rfqId = rfqId, uid = m.uid, subject = m.subject, receivedAt = m.receivedAt, parsed = saved, body = m.body.take(5000)))
            db.rfqs().setStatus(rfqId, if (saved > 0) "answered" else "needs_review")
            newReplies++
            totalQuotes += saved
            if (saved == 0) review++
        }
        FetchResult(incoming.size, newReplies, totalQuotes, review, null)
    }

    // ---------- курсы ----------

    suspend fun loadRates(refresh: Boolean): Rates = withContext(Dispatchers.IO) {
        val mu = settings.manualUsd.replace(",", ".").toDoubleOrNull()
        val mr = settings.manualRub.replace(",", ".").toDoubleOrNull()
        if (mu != null && mr != null && mu > 0 && mr > 0) return@withContext Rates(mu, mr, "введён вручную")
        var err = ""
        if (refresh) {
            try {
                val r = Nbt.fetch()
                if (r != null) {
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    db.rates().upsert(RateRow(day, r.usdTjs, r.rubTjs, "nbt.tj"))
                    return@withContext Rates(r.usdTjs, r.rubTjs, "НБТ, $day")
                }
            } catch (e: Exception) {
                err = " Не удалось обновить: ${e.message ?: e.javaClass.simpleName}."
            }
        }
        val saved = db.rates().latest()
        if (saved != null) Rates(saved.usd, saved.rub, "НБТ, сохранён ${saved.day} (может быть устаревшим).$err")
        else Rates(null, null, "курс недоступен: обновите или введите вручную.$err")
    }
}
