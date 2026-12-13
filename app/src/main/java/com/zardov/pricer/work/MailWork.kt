package com.zardov.pricer.work

import android.content.Context
import androidx.work.*
import com.zardov.pricer.PricerApp
import java.util.concurrent.TimeUnit

/** Раз в 15 минут проверяет почту и сообщает, если пришли ответы с ценами. */
class MailWork(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as PricerApp).repo
        if (repo.settings.mailAddress.isBlank() || repo.settings.mailPassword.isBlank()) return Result.success()
        val r = repo.fetchReplies()
        if (r.newReplies > 0) Notifier.notify(applicationContext, Notifier.Kind.REPLY, "Пришли ответы поставщиков: ${r.newReplies}", "Цен найдено: ${r.quotes}, на проверку: ${r.review}", 1001)
        return Result.success()
    }

    companion object {
        private const val NAME = "check_mail"

        fun schedule(ctx: Context, on: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            if (!on) { wm.cancelUniqueWork(NAME); return }
            val req = PeriodicWorkRequestBuilder<MailWork>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
