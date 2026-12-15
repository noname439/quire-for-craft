package com.xs.quire

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = startAutoSync()
            override fun onStop(owner: LifecycleOwner) = stopAutoSync()
        })
    }

    private var autoJob: Job? = null

    /**
     * Automatic sync while the app is on screen: right away when it opens (unless it synced in the
     * last half minute), then every [AUTO_SYNC_MS]. Edits are also sent a few seconds after typing
     * stops (see SyncWorker.schedulePush), and WorkManager syncs in the background.
     * Every sync keeps the backup rules: Craft's version is saved before edits are sent, and the
     * phone's copy is saved before a newer version from Craft replaces it.
     */
    fun startAutoSync() {
        autoJob?.cancel()
        if (prefs.apiBase == null || !prefs.autoSync) return
        autoJob = appScope.launch {
            if (System.currentTimeMillis() - prefs.lastSync < 30_000) delay(AUTO_SYNC_MS)
            while (isActive) {
                sync.sync(pull = true)
                delay(AUTO_SYNC_MS)
            }
        }
    }

    fun stopAutoSync() {
        autoJob?.cancel()
        autoJob = null
    }

    /** App-lifetime scope, so a sync started from a screen survives leaving it. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    companion object {
        const val AUTO_SYNC_MS = 2 * 60_000L
    }

    fun syncInBackground(pull: Boolean = true) {
        appScope.launch { sync.sync(pull) }
    }
}
