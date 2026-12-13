package com.zardov.pricer.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zardov.pricer.PricerApp
import com.zardov.pricer.R
import com.zardov.pricer.data.Settings
import java.util.Calendar

/** Звуки и уведомления: свой звук на каждое событие, переключатели звука, вибрации и тихие часы. */
object Notifier {
    enum class Kind(val key: String, val label: String, val raw: Int) {
        REPLY("reply", "Ответы поставщиков", R.raw.reply),
        DONE("done", "Поиск завершён", R.raw.done),
        ERROR("error", "Ошибки", R.raw.error)
    }

    fun settings(ctx: Context): Settings = (ctx.applicationContext as PricerApp).repo.settings

    fun isQuiet(s: Settings): Boolean {
        if (!s.quietOn) return false
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val a = s.quietFrom
        val b = s.quietTo
        return if (a <= b) h in a until b else (h >= a || h < b)
    }

    /** У канала Android звук задаётся при создании, поэтому на каждое сочетание звук/вибрация свой канал. */
    private fun channelId(ctx: Context, kind: Kind, sound: Boolean, vibro: Boolean): String {
        val id = kind.key + "_" + (if (sound) "s" else "x") + (if (vibro) "v" else "x")
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("replies")
        if (nm.getNotificationChannel(id) == null) {
            val imp = if (sound || vibro) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW
            val ch = NotificationChannel(id, kind.label + (if (sound) "" else ", без звука"), imp)
            if (sound) {
                ch.setSound(
                    Uri.parse("android.resource://" + ctx.packageName + "/" + kind.raw),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
            } else ch.setSound(null, null)
            ch.enableVibration(vibro)
            if (vibro) ch.vibrationPattern = longArrayOf(0, 200, 100, 200)
            nm.createNotificationChannel(ch)
        }
        return id
    }

    /** Уведомление в шторке. Для проверки можно игнорировать тихие часы. */
    fun notify(ctx: Context, kind: Kind, title: String, text: String, nid: Int, ignoreQuiet: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val s = settings(ctx)
        val quiet = !ignoreQuiet && isQuiet(s)
        val id = channelId(ctx, kind, s.soundOn && !quiet, s.vibroOn && !quiet)
        val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val pi = android.app.PendingIntent.getActivity(ctx, 0, intent, android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, id)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true).build()
        NotificationManagerCompat.from(ctx).notify(nid, n)
    }

    /** Звук и вибрация внутри открытого приложения. */
    fun play(ctx: Context, kind: Kind, ignoreQuiet: Boolean = false) {
        try {
            val s = settings(ctx)
            if (!ignoreQuiet && isQuiet(s)) return
            if (s.soundOn) {
                val mp = MediaPlayer.create(ctx, kind.raw)
                if (mp != null) {
                    mp.setOnCompletionListener { it.release() }
                    mp.start()
                }
            }
            if (s.vibroOn) {
                val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
                    ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
                else ctx.getSystemService(Vibrator::class.java)
                vib?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (e: Exception) { }
    }
}
