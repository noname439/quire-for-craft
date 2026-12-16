package com.xs.quire.sync

import android.util.Log
import com.xs.quire.data.ApiException
import com.xs.quire.data.CraftApi
import com.xs.quire.data.CraftMd
import com.xs.quire.data.Node
import com.xs.quire.data.QuireJson
import com.xs.quire.data.RemoteDoc
import com.xs.quire.data.Repository
import com.xs.quire.data.db.DocEntity
import com.xs.quire.data.db.FolderEntity
import com.xs.quire.data.db.OpEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

data class SyncState(
    val running: Boolean = false,
    val message: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val lastError: String? = null,
)

/**
 * Moves edits to Craft and new versions from Craft.
 *
 * Safety rules (see README):
 *  1. Never deletes a document; block deletes are only sent for blocks the user deleted here.
 *  2. Sends only the blocks that changed, never a whole document.
 *  3. Saves Craft's current version as a local backup before writing to a document.
 *  4. If Craft's copy changed since our last download, stops and asks instead of overwriting.
 */
class SyncEngine(private val repo: Repository) {
    private val dao = repo.dao
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state

    private fun api(): CraftApi? {
        val base = repo.prefs.apiBase ?: return null
        return CraftApi(base, repo.prefs.apiKey)
    }

    suspend fun sync(pull: Boolean = true): Boolean = mutex.withLock {
        val api = api() ?: return false
        _state.value = SyncState(running = true, message = "Sending edits…")
        try {
            push(api)
            if (pull) pull(api)
            repo.prefs.lastSync = System.currentTimeMillis()
            _state.value = SyncState(running = false, message = "Up to date")
            true
        } catch (e: Exception) {
            Log.w(TAG, "sync failed", e)
            _state.value = SyncState(running = false, message = "Offline", lastError = friendly(e))
            false
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is ApiException -> when (e.code) {
            401, 403 -> "Craft refused the API link. Check it in Settings."
            404 -> "Craft API link not found. It may have been deleted."
            429 -> "Craft is rate-limiting; will retry."
            else -> "Craft error ${e.code}"
        }
        is IOException -> "No connection to Craft"
        else -> e.message ?: e.javaClass.simpleName
    }

    // ======================= PUSH =======================

    private suspend fun push(api: CraftApi) {
        for (docId in dao.docsWithOps()) {
            pushDoc(api, docId)
        }
    }

    private suspend fun pushDoc(api: CraftApi, startId: String) {
        var docId = startId
        val doc = dao.doc(docId) ?: return
        if (doc.conflict) return // waiting for the user to choose
        val ops = dao.ops(docId)
        if (ops.isEmpty() || ops.any { it.failedReason != null }) return

        val isNew = ops.first().kind == "createDoc"
        var serverIds: Set<String>? = null
        if (!isNew) {
            // Rule 4: has Craft's copy changed since we downloaded it?
            val remote = remoteMeta(api, doc)
            if (remote == null) {
                dao.upsertDoc(doc.copy(syncError = "This document is no longer in Craft (deleted or moved to trash). Your version is kept here."))
                return
            }
            val server = api.blocks(docId)
            if (remote.lastModifiedAt != doc.baseModifiedAt) {
                repo.treeLock.withLock {
                    repo.saveBackup(docId, server, "conflict-server")
                    repo.loadTree(docId)?.let { repo.saveBackup(docId, it, "conflict-local") }
                }
                dao.upsertDoc(doc.copy(conflict = true, serverModifiedAt = remote.lastModifiedAt))
                return
            }
            // Rule 3: keep Craft's current version before we write anything.
            repo.saveBackup(docId, server, "before-sync")
            serverIds = mutableSetOf<String>().also { ids -> server.walk { n, _ -> ids += n.id } }
        }

        var progressed = false
        while (true) {
            val op = dao.ops(docId).firstOrNull() ?: break
            try {
                docId = applyOp(api, docId, op, serverIds)
                dao.deleteOp(op.seq)
                progressed = true
            } catch (e: ApiException) {
                if (!e.isPermanent) throw e
                dao.upsertOp(op.copy(failedReason = e.message))
                dao.doc(docId)?.let { dao.upsertDoc(it.copy(syncError = "Craft rejected an edit (${e.code}). Your text is kept here; see the document's sync menu.")) }
                return
            }
        }

        if (progressed && dao.ops(docId).isEmpty()) {
            // Show exactly what Craft now has.
            val fresh = api.blocks(docId)
            val d = dao.doc(docId) ?: return
            val meta = remoteMeta(api, d)
            repo.treeLock.withLock {
                if (dao.ops(docId).isEmpty()) {
                    repo.saveTree(docId, fresh) {
                        it.copy(hasLocalEdits = false, syncError = null, conflict = false,
                            baseModifiedAt = meta?.lastModifiedAt, serverModifiedAt = meta?.lastModifiedAt)
                    }
                }
            }
            cacheImages(api, fresh)
        }
    }

    /** Finds the document's current metadata in Craft by listing its folder or location. */
    private suspend fun remoteMeta(api: CraftApi, d: DocEntity): RemoteDoc? {
        val list = if (d.folderId != null) api.documents(folderId = d.folderId)
        else api.documents(location = d.location.takeIf { it != "folder" } ?: "unsorted")
        return list.firstOrNull { it.id == d.id }
    }

    /** Sends one queued edit. Returns the document id (which changes when a new doc is created). */
    private suspend fun applyOp(api: CraftApi, docId: String, op: OpEntity, serverIds: Set<String>?): String {
        val goneInCraft = serverIds != null && !op.target.startsWith(Node.TEMP_PREFIX) && op.target !in serverIds
        val payload = QuireJson.parseToJsonElement(op.payload).jsonObject
        when (op.kind) {
            "createDoc" -> {
                val title = (payload["title"] as? JsonPrimitive)?.contentOrNull ?: "Untitled"
                val folderId = (payload["folderId"] as? JsonPrimitive)?.contentOrNull
                val realId = api.createDocument(title, folderId)
                repo.treeLock.withLock { repo.replaceDocId(docId, realId) }
                return realId
            }
            "update" -> {
                val tree = repo.loadTree(docId) ?: return docId
                val node = tree.find(op.target) ?: return docId // deleted locally since; delete op handles it
                if (goneInCraft) {
                    // The block was deleted in Craft (user chose to keep their edits): re-create it
                    // instead of losing the text.
                    val ids = insertWithFallback(api, tree, node, insertFields(node), repo.positionFor(tree, node))
                    ids.firstOrNull()?.let { repo.treeLock.withLock { repo.replaceId(docId, op.target, it) } }
                    return docId
                }
                val keys = (payload["keys"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
                    ?: setOf("markdown")
                val full = fieldsFor(node, keys + "markdown")
                try {
                    api.updateBlocks(listOf(full))
                } catch (e: ApiException) {
                    // Some style fields may not be writable; the markdown carries the style too.
                    if (e.isPermanent && full.size > 2) api.updateBlocks(listOf(fieldsFor(node, setOf("markdown"))))
                    else throw e
                }
            }
            "insert" -> {
                val tree = repo.loadTree(docId) ?: return docId
                val node = tree.find(op.target) ?: return docId
                val pos = payload["position"] as? JsonObject ?: repo.positionFor(tree, node)
                val block = insertFields(node)
                val ids = insertWithFallback(api, tree, node, block, pos)
                ids.firstOrNull()?.let { repo.treeLock.withLock { repo.replaceId(docId, op.target, it) } }
                // A new sub-page's own children are sent as separate inserts.
            }
            "upload" -> {
                val file = File((payload["file"] as? JsonPrimitive)?.contentOrNull ?: return docId)
                if (!file.exists()) return docId
                val mime = (payload["mime"] as? JsonPrimitive)?.contentOrNull ?: "image/jpeg"
                val pos = payload["position"] as? JsonObject ?: return docId
                val (id, url) = try {
                    api.upload(file, mime, pos)
                } catch (e: ApiException) {
                    if (!e.isPermanent) throw e
                    val tree = repo.loadTree(docId) ?: throw e
                    val parent = tree.parentOf(op.target) ?: tree
                    api.upload(file, mime, buildJsonObject { put("position", "end"); put("pageId", parent.id) })
                }
                repo.treeLock.withLock { repo.replaceId(docId, op.target, id, url) }
                file.delete()
            }
            "delete" -> {
                if (goneInCraft) return docId
                try {
                    api.deleteBlocks(listOf(op.target))
                } catch (e: ApiException) {
                    if (e.code != 404) throw e // already gone is fine
                }
            }
        }
        return docId
    }

    private suspend fun insertWithFallback(api: CraftApi, tree: Node, node: Node, block: JsonObject, pos: JsonObject): List<String> {
        val minimal = JsonObject(block.filterKeys { it == "type" || it == "markdown" })
        val parentId = (tree.parentOf(node.id) ?: tree).id
        val endOfPage = buildJsonObject { put("position", "end"); put("pageId", parentId) }
        val attempts = listOf(block to pos, minimal to pos, block to endOfPage, minimal to endOfPage)
        var last: ApiException? = null
        for ((b, p) in attempts.distinct()) {
            try {
                return api.insertBlocks(listOf(b), p)
            } catch (e: ApiException) {
                if (!e.isPermanent) throw e
                last = e
            }
        }
        throw last!!
    }

    private val styleKeys = setOf("textStyle", "listStyle", "indentationLevel", "decorations", "taskInfo", "color", "colorDark")

    private fun fieldsFor(node: Node, keys: Set<String>): JsonObject {
        val m = linkedMapOf<String, kotlinx.serialization.json.JsonElement>("id" to JsonPrimitive(node.id))
        for (k in keys) {
            val v = node.fields[k]
            when {
                v != null -> m[k] = v
                k == "listStyle" -> m[k] = JsonPrimitive("none")
                k == "indentationLevel" -> m[k] = JsonPrimitive(0)
                k == "decorations" -> m[k] = JsonArray(emptyList())
                k == "textStyle" -> m[k] = JsonPrimitive("body")
            }
        }
        return JsonObject(m)
    }

    private fun insertFields(node: Node): JsonObject {
        val m = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()
        m["type"] = JsonPrimitive(if (node.type == "page") "page" else "text")
        m["markdown"] = JsonPrimitive(node.markdown)
        for (k in styleKeys) node.fields[k]?.let { m[k] = it }
        return JsonObject(m)
    }

    // ======================= PULL =======================

    private suspend fun pull(api: CraftApi) {
        _state.value = _state.value.copy(message = "Checking Craft for changes…")
        if (repo.prefs.spaceId == null) runCatching {
            val c = api.connection()
            val space = c["space"] as? JsonObject
            repo.prefs.spaceId = (space?.get("id") as? JsonPrimitive)?.contentOrNull
            repo.prefs.spaceName = (space?.get("name") as? JsonPrimitive)?.contentOrNull
        }

        val folders = api.folders()
        dao.replaceFolders(folders.mapIndexed { i, f -> FolderEntity(f.id, f.name, f.parentId, i, f.documentCount) })

        // Where each document lives. Folder listings include subfolders, so walk parents before
        // children and let the deepest folder win.
        val placement = linkedMapOf<String, Pair<RemoteDoc, Pair<String?, String>>>()
        var complete = true
        for (loc in listOf("unsorted", "daily_notes", "templates")) {
            val list = runCatching { api.documents(location = loc) }.getOrNull()
            if (list == null && loc != "templates") complete = false
            list?.forEach { placement[it.id] = it to (null to loc) }
        }
        val userFolders = folders.filter { it.id !in setOf("unsorted", "trash", "templates", "daily_notes") }
        for (f in userFolders) {
            api.documents(folderId = f.id).forEach { placement[it.id] = it to (f.id to "folder") }
        }

        val local = dao.docs().associateBy { it.id }
        for ((id, v) in placement) {
            val (rd, where) = v
            val old = local[id]
            dao.upsertDoc(
                (old ?: DocEntity(id = id, title = rd.title, folderId = null, location = "unsorted",
                    createdAt = rd.createdAt, serverModifiedAt = null, baseModifiedAt = null))
                    .copy(title = if (old?.hasLocalEdits == true) old.title else rd.title,
                        folderId = where.first, location = where.second,
                        createdAt = rd.createdAt, serverModifiedAt = rd.lastModifiedAt)
            )
        }
        // Remove local copies of documents that left Craft, unless they hold unsent edits.
        val withOps = dao.docsWithOps().toSet()
        if (complete) for (d in local.values) {
            if (d.id !in placement && d.id !in withOps && !d.id.startsWith(Node.TEMP_PREFIX)) repo.deleteLocalDoc(d.id)
        }

        val queue = dao.docs().filter { d ->
            d.id !in withOps && !d.conflict && d.serverModifiedAt != null &&
                (d.baseModifiedAt != d.serverModifiedAt)
        }.sortedWith(compareBy<DocEntity>({ it.baseModifiedAt != null }).thenByDescending { it.lastOpenedAt }.thenByDescending { it.serverModifiedAt })

        queue.forEachIndexed { i, d ->
            _state.value = _state.value.copy(message = "Downloading ${d.title}", done = i, total = queue.size)
            val tree = api.blocks(d.id)
            repo.treeLock.withLock {
                // An edit may have started while we were downloading; never overwrite it.
                if (dao.ops(d.id).isEmpty()) {
                    // Keep the phone's copy before Craft's newer version replaces it, so an
                    // unwanted change that came in by auto-sync can be restored from Backups.
                    if (d.baseModifiedAt != null) repo.loadTree(d.id)?.let { old ->
                        if (old.toJson() != tree.toJson()) repo.saveBackup(d.id, old, "before-pull")
                    }
                    repo.saveTree(d.id, tree) { it.copy(baseModifiedAt = d.serverModifiedAt, hasLocalEdits = false, syncError = null) }
                    repo.externalUpdates.tryEmit(d.id)
                }
            }
            cacheImages(api, tree)
        }
        _state.value = _state.value.copy(done = queue.size, total = queue.size)
    }

    private suspend fun cacheImages(api: CraftApi, root: Node) {
        val urls = mutableListOf<String>()
        root.walk { n, _ -> if (n.type == "image") n.url?.takeIf { it.startsWith("http") }?.let { urls += it } }
        for (u in urls) {
            val f = repo.mediaFile(u)
            if (!f.exists()) runCatching { api.download(u, f) }
        }
    }

    // ======================= Conflict choices =======================

    /** User chose to put their edits on top of Craft's newer version. */
    suspend fun keepMine(docId: String) {
        val d = dao.doc(docId) ?: return
        dao.upsertDoc(d.copy(conflict = false, baseModifiedAt = d.serverModifiedAt, syncError = null))
    }

    /** User chose Craft's version. Their local version stays in backups. */
    suspend fun useCraft(docId: String) {
        val d = dao.doc(docId) ?: return
        repo.treeLock.withLock {
            repo.loadTree(docId)?.let { repo.saveBackup(docId, it, "discarded-local") }
            dao.deleteOpsForDoc(docId)
            val serverCopy = dao.backups(docId).firstOrNull { it.reason == "conflict-server" }?.let { repo.loadBackup(it.id) }
            if (serverCopy != null) {
                repo.saveTree(docId, serverCopy) {
                    it.copy(conflict = false, hasLocalEdits = false, syncError = null, baseModifiedAt = null)
                }
            } else {
                dao.upsertDoc(d.copy(conflict = false, hasLocalEdits = false, syncError = null, baseModifiedAt = null))
            }
        }
    }

    /** Clears edits Craft rejected so the document syncs again. Text is kept in a backup. */
    suspend fun discardFailed(docId: String) {
        repo.treeLock.withLock {
            repo.loadTree(docId)?.let { repo.saveBackup(docId, it, "discarded-local") }
            dao.deleteOpsForDoc(docId)
            dao.doc(docId)?.let { dao.upsertDoc(it.copy(syncError = null, hasLocalEdits = false, baseModifiedAt = null)) }
        }
    }

    /** Retries edits Craft rejected (e.g. after an app update). */
    suspend fun retryFailed(docId: String) {
        dao.ops(docId).filter { it.failedReason != null }.forEach { dao.upsertOp(it.copy(failedReason = null)) }
        dao.doc(docId)?.let { dao.upsertDoc(it.copy(syncError = null)) }
    }

    companion object {
        private const val TAG = "QuireSync"
    }
}
