package com.zardov.pricer

import android.app.Application
import com.zardov.pricer.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PricerApp : Application() {
    lateinit var repo: Repo
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            try {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                java.io.File(filesDir, "crash.txt").writeText(
                    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "\n" + sw.toString().take(6000)
                )
            } catch (x: Exception) { }
            old?.uncaughtException(th, e)
        }
        repo = Repo(this)
        scope.launch { repo.seedItems() }
        com.zardov.pricer.work.MailWork.schedule(this, repo.settings.autoCheck)
    }
}
