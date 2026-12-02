package com.xs.quire.data

import android.content.Context
import androidx.sqlite.db.SimpleSQLiteQuery
import com.xs.quire.data.db.BackupEntity
import com.xs.quire.data.db.DocEntity
import com.xs.quire.data.db.OpEntity
import com.xs.quire.data.db.QuireDb
import com.xs.quire.data.db.SearchHit
import com.xs.quire.data.db.SearchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest

/**
 * Local source of truth: the offline copy of every document, the search index, and the queue of
 * edits waiting to be sent to Craft. The UI only ever talks to this class.
 */
class Repository(private val ctx: Context, val db: QuireDb, val prefs: Prefs) {
    val dao = db.dao()

    /** Serialises every read-modify-write of a document's local tree. */
    val treeLock = Mutex()

    private val docsDir = File(ctx.filesDir, "docs").apply { mkdirs() }
    private val backupDir = File(ctx.filesDir, "backups").apply { mkdirs() }
    val mediaDir = File(ctx.filesDir, "media").apply { mkdirs() }
    val pendingDir = File(ctx.filesDir, "pending").apply { mkdirs() }

    // ---------- Files ----------

    private fun docFile(id: String) = File(docsDir, "${safe(id)}.json")
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun mediaFile(url: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(mediaDir, h)
    }

    /** Local file to show for an image block, if we have one. */
    fun localImage(url: String?): File? {
        if (url == null) return null
        if (url.startsWith("file://")) return File(url.removePrefix("file://")).takeIf { it.exists() }
        return mediaFile(url).takeIf { it.exists() }
    }

    suspend fun loadTree(docId: String): Node? = withContext(Dispatchers.IO) {
        val f = docFile(docId)
        if (!f.exists()) null else runCatching { Node.parse(f.readText()) }.getOrNull()
    }

    /** Writes the local tree, refreshes search, title and preview. */
    suspend fun saveTree(docId: String, root: Node, extra: (DocEntity) -> DocEntity = { it }) = withContext(Dispatchers.IO) {
        val f = docFile(docId)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(root.toJson().toString())
        tmp.renameTo(f)
        reindex(docId, root)
        val title = CraftMd.parse(root).body.ifBlank { "Untitled" }
        val preview = root.children.asSequence().map { CraftMd.plainBlock(it) }.filter { it.isNotBlank() }
            .take(3).joinToString("  ").take(160)
        val d = dao.doc(docId)
        if (d != null) dao.upsertDoc(extra(d.copy(title = title, preview = preview, localVersion = d.localVersion + 1)))
    }

    suspend fun deleteLocalDoc(docId: String) = withContext(Dispatchers.IO) {
        docFile(docId).delete()
        dao.clearSearch(docId)
        dao.deleteDoc(docId)
    }

    private suspend fun reindex(docId: String, root: Node) {
        val rows = mutableListOf<SearchRow>()
        var pos = 0
        fun add(n: Node, pageId: String, text: String, isTitle: Boolean) {
            val t = text.trim()
            if (t.isEmpty()) return
            rows += SearchRow(docId = docId, blockId = n.id, pageId = pageId, text = t.take(2000), lower = t.lowercase(), isTitle = isTitle, position = pos++)
        }
        add(root, root.id, CraftMd.plainBlock(root), true)
        fun walk(page: Node) {
            for (c in page.children) {
                add(c, page.id, CraftMd.plainBlock(c), false)
                if (c.isPage) walk(c) else if (c.children.isNotEmpty()) walkInline(c, page.id, ::add)
            }
        }
        walk(root)
        dao.replaceSearch(docId, rows)
    }

    private fun walkInline(n: Node, pageId: String, add: (Node, String, String, Boolean) -> Unit) {
        for (c in n.children) {
            add(c, pageId, CraftMd.plainBlock(c), false)
            walkInline(c, pageId, add)
        }
    }

    // ---------- Search ----------

    suspend fun search(query: String): List<SearchHit> {
        val terms = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }.take(6)
        if (terms.isEmpty()) return emptyList()
        val where = terms.joinToString(" AND ") { "s.lower LIKE ? ESCAPE '\\'" }
        val args = terms.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
        val sql = """
            SELECT s.docId AS docId, s.blockId AS blockId, s.pageId AS pageId, s.text AS text,
                   s.isTitle AS isTitle, d.title AS title
            FROM search_text s JOIN docs d ON d.id = s.docId
            WHERE $where
            ORDER BY s.isTitle DESC, d.serverModifiedAt DESC, s.position
            LIMIT 300
        """.trimIndent()
        return dao.search(SimpleSQLiteQuery(sql, args.toTypedArray()))
    }

    // ---------- Backups ----------

    suspend fun saveBackup(docId: String, root: Node, reason: String) = withContext(Dispatchers.IO) {
        val name = "${safe(docId)}-${System.currentTimeMillis()}-$reason.json"
        File(backupDir, name).writeText(root.toJson().toString())
        dao.insertBackup(
            BackupEntity(docId = docId, title = CraftMd.parse(root).body.ifBlank { "Untitled" },
                createdAt = System.currentTimeMillis(), reason = reason, fileName = name)
        )
        // Keep the 20 newest backups per document.
        dao.backups(docId).drop(20).forEach { old ->
            File(backupDir, old.fileName).delete(); dao.deleteBackup(old.id)
        }
    }

    suspend fun loadBackup(id: Long): Node? = withContext(Dispatchers.IO) {
        val b = dao.backup(id) ?: return@withContext null
        runCatching { Node.parse(File(backupDir, b.fileName).readText()) }.getOrNull()
    }

    // ---------- Recording edits ----------

    private fun keysOf(payload: String): Set<String> =
        runCatching {
            QuireJson.parseToJsonElement(payload).jsonObject["keys"]?.jsonArray
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet()
        }.getOrNull() ?: emptySet()

    private fun keysPayload(keys: Set<String>) =
        JsonObject(mapOf("keys" to JsonArray(keys.sorted().map { JsonPrimitive(it) }))).toString()

    private suspend fun markEdited(docId: String) {
        dao.doc(docId)?.let { if (!it.hasLocalEdits) dao.upsertDoc(it.copy(hasLocalEdits = true)) }
    }

    /** Records that [keys] of block [blockId] changed. Values are read from the local tree at send time. */
    suspend fun recordUpdate(docId: String, blockId: String, keys: Set<String>) {
        val ops = dao.ops(docId)
        // A block that hasn't been created in Craft yet is sent whole when it is created.
        if (ops.any { (it.kind == "insert" || it.kind == "upload") && it.target == blockId }) return
        val existing = ops.lastOrNull { it.kind == "update" && it.target == blockId && it.failedReason == null }
        if (existing != null) {
            dao.upsertOp(existing.copy(payload = keysPayload(keysOf(existing.payload) + keys)))
        } else {
            dao.insertOp(OpEntity(docId = docId, kind = "update", target = blockId, payload = keysPayload(keys)))
        }
        markEdited(docId)
    }

    suspend fun recordInsert(docId: String, blockId: String, position: JsonObject) {
        dao.insertOp(OpEntity(docId = docId, kind = "insert", target = blockId,
            payload = buildJsonObject { put("position", position) }.toString()))
        markEdited(docId)
    }

    suspend fun recordUpload(docId: String, blockId: String, position: JsonObject, file: File, mime: String) {
        dao.insertOp(OpEntity(docId = docId, kind = "upload", target = blockId,
            payload = buildJsonObject {
                put("position", position); put("file", file.absolutePath); put("mime", mime)
            }.toString()))
        markEdited(docId)
    }

    /**
     * Records deletion of [subtreeIds] (the block and everything inside it). Blocks that only exist
     * locally are simply dropped from the queue; for blocks that exist in Craft, one delete is sent
     * for the top block.
     */
    suspend fun recordDelete(docId: String, topId: String, subtreeIds: Set<String>) {
        val ops = dao.ops(docId)
        val ownInsert = ops.firstOrNull { (it.kind == "insert" || it.kind == "upload") && it.target == topId }
        // Anything positioned relative to the removed block takes over its position instead.
        if (ownInsert != null) {
            val ownPos = positionOf(ownInsert.payload)
            ops.filter { (it.kind == "insert" || it.kind == "upload") && it.target != topId }.forEach { op ->
                val pos = positionOf(op.payload)
                if (pos?.get("siblingId")?.let { (it as? JsonPrimitive)?.contentOrNull } == topId && ownPos != null) {
                    val m = QuireJson.parseToJsonElement(op.payload).jsonObject.toMutableMap()
                    m["position"] = ownPos
                    dao.upsertOp(op.copy(payload = JsonObject(m).toString()))
                }
            }
        }
        ops.filter { it.target in subtreeIds && it.kind != "createDoc" }.forEach { dao.deleteOp(it.seq) }
        if (!topId.startsWith(Node.TEMP_PREFIX)) {
            dao.insertOp(OpEntity(docId = docId, kind = "delete", target = topId, payload = "{}"))
        }
        markEdited(docId)
    }

    fun positionOf(payload: String): JsonObject? =
        runCatching { QuireJson.parseToJsonElement(payload).jsonObject["position"] as? JsonObject }.getOrNull()

    /** Creates a new document locally; it is created in Craft on the next sync. */
    suspend fun createDocument(title: String, folderId: String?): String {
        val id = Node.newTempId()
        val root = Node(id, buildJsonObject {
            put("type", "page"); put("textStyle", "page"); put("markdown", title)
        })
        val bodyId = Node.newTempId()
        root.children += Node(bodyId, buildJsonObject { put("type", "text"); put("markdown", "") })
        dao.upsertDoc(DocEntity(id = id, title = title, folderId = folderId,
            location = if (folderId == null) "unsorted" else "folder", createdAt = null,
            serverModifiedAt = null, baseModifiedAt = null, hasLocalEdits = true,
            lastOpenedAt = System.currentTimeMillis()))
        treeLock.withLock { saveTree(id, root) }
        dao.insertOp(OpEntity(docId = id, kind = "createDoc", target = id,
            payload = buildJsonObject { put("title", title); if (folderId != null) put("folderId", folderId) }.toString()))
        recordInsert(id, bodyId, positionFor(root, root.children[0]))
        return id
    }

    /**
     * Restores a backup as a brand-new document (never over the existing one). Every block is
     * re-created through the normal edit queue.
     */
    suspend fun restoreAsNewDocument(backup: Node, title: String, folderId: String?): String {
        val id = createDocument(title, folderId)
        treeLock.withLock {
            val tree = loadTree(id) ?: return@withLock
            fun copy(n: Node): Node = Node(Node.newTempId(), n.fields, n.children.map { copy(it) }.toMutableList())
            val kids = backup.children.map { copy(it) }
            tree.children.addAll(kids)
            saveTree(id, tree)
            val order = mutableListOf<Node>()
            kids.forEach { k -> k.walk { n, _ -> order += n } }
            for (n in order) recordInsert(id, n.id, positionFor(tree, n))
        }
        return id
    }

    /** Where to insert [node] in Craft, based on its neighbours in the local tree. */
    fun positionFor(root: Node, node: Node): JsonObject {
        val parent = root.parentOf(node.id) ?: root
        val i = parent.children.indexOfFirst { it.id == node.id }
        val prev = parent.children.getOrNull(i - 1)
        return when {
            prev != null -> buildJsonObject { put("position", "after"); put("siblingId", prev.id) }
            else -> buildJsonObject { put("position", "start"); put("pageId", parent.id) }
        }
    }

    // ---------- Id replacement after Craft creates something ----------

    /** Temp id -> real id, for edits made while Craft was creating the block. */
    val idAliases = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** (docId, oldId, newId) whenever a temp id is replaced; open editors follow it. */
    val renames = MutableSharedFlow<Triple<String, String, String>>(extraBufferCapacity = 256)

    /** Emits a doc id when sync replaced it with a newer version from Craft (not our own echo). */
    val externalUpdates = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Removes a queued (unsent) delete of [blockId]. True if there was one. */
    suspend fun cancelDelete(docId: String, blockId: String): Boolean {
        val op = dao.ops(docId).firstOrNull { it.kind == "delete" && it.target == blockId && it.failedReason == null } ?: return false
        dao.deleteOp(op.seq)
        return true
    }

    fun resolve(id: String): String {
        var cur = id
        repeat(5) { cur = idAliases[cur] ?: return cur }
        return cur
    }

    /** Replaces a temp id with the real id everywhere: local tree, queued ops, search. */
    suspend fun replaceId(docId: String, oldId: String, newId: String, newUrl: String? = null) {
        val tree = loadTree(docId)
        if (tree != null) {
            tree.walk { n, _ ->
                if (n.id == oldId) {
                    n.id = newId
                    if (newUrl != null) {
                        // Keep the photo we uploaded as the offline copy of the new image URL.
                        val local = n.url?.takeIf { it.startsWith("file://") }?.removePrefix("file://")?.let(::File)
                        if (local != null && local.exists()) local.copyTo(mediaFile(newUrl), overwrite = true)
                        n.setStr("url", newUrl)
                    }
                }
            }
            saveTree(docId, tree)
        }
        for (op in dao.ops(docId)) {
            if (op.target == oldId || op.payload.contains(oldId)) {
                dao.upsertOp(op.copy(target = if (op.target == oldId) newId else op.target,
                    payload = op.payload.replace(oldId, newId)))
            }
        }
        idAliases[oldId] = newId
        renames.tryEmit(Triple(docId, oldId, newId))
    }

    /** A document created here got its real id from Craft. */
    suspend fun replaceDocId(oldId: String, newId: String) = withContext(Dispatchers.IO) {
        val d = dao.doc(oldId) ?: return@withContext
        val tree = loadTree(oldId)
        dao.upsertDoc(d.copy(id = newId))
        dao.renameOpsDoc(oldId, newId)
        dao.deleteDoc(oldId)
        dao.clearSearch(oldId)
        docFile(oldId).delete()
        if (tree != null) {
            tree.id = newId
            saveTree(newId, tree)
        }
        for (op in dao.ops(newId)) {
            if (op.target == oldId || op.payload.contains(oldId)) {
                dao.upsertOp(op.copy(target = if (op.target == oldId) newId else op.target,
                    payload = op.payload.replace(oldId, newId)))
            }
        }
        docIdRenames[oldId] = newId
        idAliases[oldId] = newId
        renames.tryEmit(Triple(oldId, oldId, newId))
    }

    /** Lets open screens follow a document whose temp id was replaced. */
    val docIdRenames = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        db.clearAllTables()
        ctx.filesDir.listFiles()?.forEach { if (it.isDirectory) it.deleteRecursively() }
        listOf(docsDir, backupDir, mediaDir, pendingDir).forEach { it.mkdirs() }
        prefs.clear()
    }
}
