package com.xs.quire.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xs.quire.QuireApp
import com.xs.quire.data.db.DocEntity
import com.xs.quire.data.db.FolderEntity
import com.xs.quire.data.db.SearchHit
import com.xs.quire.sync.SyncState
import com.xs.quire.sync.SyncWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val qa = app as QuireApp
    val repo = qa.repo
    val prefs = qa.prefs

    val folders: StateFlow<List<FolderEntity>> = repo.dao.foldersFlow().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val docs: StateFlow<List<DocEntity>> = repo.dao.docsFlow().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val pendingEdits: StateFlow<Int> = repo.dao.opCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val sync: StateFlow<SyncState> = qa.sync.state
    val lastSync = prefs.lastSyncFlow

    fun syncNow() = qa.syncInBackground()

    suspend fun newDocument(title: String, folderId: String?): String {
        val id = repo.createDocument(title.ifBlank { "Untitled" }, folderId)
        SyncWorker.schedulePush(qa)
        return id
    }

    // ---- Search ----
    val results = MutableStateFlow<List<SearchHit>>(emptyList())
    val query = MutableStateFlow("")
    private var searchJob: Job? = null

    fun search(q: String) {
        query.value = q
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(150)
            results.value = if (q.isBlank()) emptyList() else repo.search(q)
        }
    }
}
