package com.zardov.pricer.work

import android.content.Context
import androidx.work.*
import com.zardov.pricer.PricerApp
import com.zardov.pricer.data.SendOutcome
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Отправляет по одному письму и ставит в очередь следующее с паузой из настроек.
 * Так рассылка идёт в фоне, пока приложение закрыто, и не упирается в ограничения Android на долгую работу.
 */
class SendWork(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as PricerApp).repo
        val s = repo.settings
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        when (val r = repo.sendNext()) {
            is SendOutcome.Sent -> {
                s.sendLog = "$time отправлено: ${r.supplier}"
                if (repo.hasMoreToSend()) enqueue(applicationContext, s.pauseMin)
                else s.sendLog += ". Все поставщики обработаны"
            }
            is SendOutcome.NoMore -> s.sendLog = "$time все поставщики уже получили запрос"
            is SendOutcome.Blocked -> s.sendLog = "$time остановлено: ${r.reason}"
            is SendOutcome.Failed -> s.sendLog = "$time ошибка отправки: ${r.message}"
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "send_rfq"

        fun enqueue(ctx: Context, delayMinutes: Int) {
            val req = OneTimeWorkRequestBuilder<SendWork>()
                .setInitialDelay(delayMinutes.toLong().coerceAtLeast(0), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME)
        }
    }
}
