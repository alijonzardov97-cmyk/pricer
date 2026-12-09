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
        repo = Repo(this)
        scope.launch { repo.seedItems() }
        com.zardov.pricer.work.MailWork.schedule(this, repo.settings.autoCheck)
    }
}
