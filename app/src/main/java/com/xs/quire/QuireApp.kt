package com.xs.quire

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.xs.quire.data.Prefs
import com.xs.quire.data.Repository
import com.xs.quire.data.db.QuireDb
import com.xs.quire.sync.SyncEngine
import com.xs.quire.sync.SyncWorker

class QuireApp : Application() {
    lateinit var prefs: Prefs
    lateinit var repo: Repository
    lateinit var sync: SyncEngine

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        repo = Repository(this, QuireDb.create(this), prefs)
        sync = SyncEngine(repo)
        if (prefs.apiBase != null) SyncWorker.schedulePeriodic(this)
    }

    /** App-lifetime scope, so a sync started from a screen survives leaving it. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun syncInBackground(pull: Boolean = true) {
        appScope.launch { sync.sync(pull) }
    }
}
