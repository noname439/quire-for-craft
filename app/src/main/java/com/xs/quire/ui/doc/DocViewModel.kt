package com.xs.quire.ui.doc

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xs.quire.QuireApp
import com.xs.quire.data.CraftMd
import com.xs.quire.data.Node
import com.xs.quire.data.Parsed
import com.xs.quire.data.db.DocEntity
import com.xs.quire.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/** Shared background scope for saving edits, so they finish even if the screen closes. */
private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class DocViewModel(app: Application) : AndroidViewModel(app) {
    private val qa = app as QuireApp
    private val repo = qa.repo

    var docId: String = ""
        private set

    var root by mutableStateOf<Node?>(null)
        private set
    /** Bumped on every change so Compose redraws the block list. */
    var version by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set

    private val _doc = MutableStateFlow<DocEntity?>(null)
    val doc: StateFlow<DocEntity?> = _doc

    // ---- Editing state ----
    var focusedId by mutableStateOf<String?>(null)
        private set
    var field by mutableStateOf(TextFieldValue(ZWSP))
        private set
    private var focusedParsed: Parsed? = null
    /** Block to focus after the next layout, with cursor position. */
    var pendingFocus by mutableStateOf<Pair<String, Int>?>(null)

    private val dirty = linkedMapOf<String, MutableSet<String>>()
    private var saveJob: Job? = null
    private val ops = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        saveScope.launch {
            for (job in ops) runCatching { job() }
        }
        viewModelScope.launch {
            repo.renames.collect { (d, old, new) ->
                if (d == docId || old == docId) applyRename(old, new)
            }
        }
        viewModelScope.launch {
            // A newer version arrived from Craft: old undo steps would undo someone else's changes.
            repo.externalUpdates.collect { id -> if (id == docId) clearHistory() }
        }
    }

    fun load(id: String) {
        if (docId == id && root != null) return
        docId = repo.docIdRenames[id] ?: id
        viewModelScope.launch {
            root = repo.loadTree(docId)
            loaded = true
            version++
            repo.dao.markOpened(docId, System.currentTimeMillis())
            folderTarget = repo.dao.doc(docId)?.let { d -> d.folderId ?: "@" + d.location }
            folderName = repo.dao.doc(docId)?.let { d ->
                d.folderId?.let { fid -> repo.dao.folders().firstOrNull { it.id == fid }?.name } ?: when (d.location) {
                    "daily_notes" -> "Daily Notes"; "templates" -> "Templates"; else -> "Unsorted"
                }
            }
        }
        viewModelScope.launch {
            var lastLocal = -1L
            repo.dao.docFlow(docId).collect { d ->
                _doc.value = d
                if (d != null && lastLocal >= 0 && d.localVersion != lastLocal) maybeReload()
                if (d != null) lastLocal = d.localVersion
            }
        }
    }

    /** Picks up a new version written by sync, unless the user is in the middle of an edit. */
    private suspend fun maybeReload() {
        if (focusedId != null || dirty.isNotEmpty()) return
        val fresh = repo.loadTree(docId) ?: return
        if (fresh.toJson() == root?.toJson()) return
        root = fresh
        version++
        if (findOpen) recomputeFind()
    }

    private fun applyRename(old: String, new: String) {
        if (old == docId) docId = new
        root?.walk { n, _ -> if (n.id == old) n.id = new }
        dirty.remove(old)?.let { dirty[new] = it }
        if (focusedId == old) focusedId = new
        version++
    }

    /** Page ids from the document root down to [pageId], for the back button. */
    fun pagePath(pageId: String): List<String> {
        val r = root ?: return listOf(pageId)
        val path = mutableListOf<String>()
        var cur: Node? = r.find(pageId) ?: return listOf(r.id)
        while (cur != null) {
            if (cur.isPage) path.add(0, cur.id)
            cur = r.parentOf(cur.id)
        }
        if (path.firstOrNull() != r.id) path.add(0, r.id)
        return path
    }

    /** Where the breadcrumb's folder opens (a folder id, or "@unsorted" etc.). */
    var folderTarget by mutableStateOf<String?>(null)
        private set

    /** Folder shown in the breadcrumb. */
    var folderName by mutableStateOf<String?>(null)
        private set

    val spaceName: String get() = qa.prefs.spaceName ?: "Craft"

    data class Entry(val pageId: String, val node: Node, val level: Int)

    /** Headings and sub-pages, for the outline tab. */
    fun outline(): List<Entry> {
        val r = root ?: return emptyList()
        val out = mutableListOf<Entry>()
        fun go(page: Node, depth: Int) {
            for (c in page.children) {
                val h = CraftMd.headingLevel(c.textStyle)
                if (c.isPage) { out += Entry(page.id, c, depth); go(c, depth + 1) }
                else if (h != null) out += Entry(page.id, c, depth + h - 1)
            }
        }
        go(r, 0)
        return out
    }

    /** All to-dos in the document, including sub-pages. */
    fun tasks(): List<Entry> = collect { it.listStyle == "task" }

    /** Images and files in the document. */
    fun attachments(): List<Entry> = collect { it.type == "image" || it.type == "file" }

    private fun collect(pred: (Node) -> Boolean): List<Entry> {
        val r = root ?: return emptyList()
        val out = mutableListOf<Entry>()
        fun go(page: Node) {
            for (c in page.children) {
                if (pred(c)) out += Entry(page.id, c, 0)
                if (c.isPage) go(c)
            }
        }
        go(r)
        return out
    }

    fun page(pageId: String?): Node? {
        val r = root ?: return null
        if (pageId == null || pageId == r.id) return r
        return r.find(repo.resolve(pageId)) ?: r.find(pageId)
    }

    // ================= Saving =================

    private fun touch(n: Node, vararg keys: String) {
        dirty.getOrPut(n.id) { mutableSetOf() }.addAll(keys)
        version++
        scheduleSave()
    }

    private fun scheduleSave(delayMs: Long = 600) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(delayMs)
            flush()
        }
    }

    /** Writes the tree and queues the changed blocks for Craft. Order of edits is preserved. */
    fun flush() {
        val r = root ?: return
        val snapshot = r.toJson().toString()
        val updates = dirty.mapValues { it.value.toSet() }
        dirty.clear()
        val d = docId
        ops.trySend {
            val docNow = repo.docIdRenames[d] ?: d
            repo.treeLock.withLock {
                val node = Node.parse(snapshot)
                node.walk { n, _ -> n.id = repo.resolve(n.id) }
                repo.saveTree(docNow, node)
            }
            for ((id, keys) in updates) repo.recordUpdate(docNow, repo.resolve(id), keys)
            SyncWorker.schedulePush(qa)
        }
    }

    /** Structural edits (insert, delete) are queued right away, after any pending text edits. */
    private fun structural(job: suspend (docId: String) -> Unit) {
        saveJob?.cancel()
        flush()
        val d = docId
        ops.trySend {
            job(repo.docIdRenames[d] ?: d)
            SyncWorker.schedulePush(qa)
        }
    }

    // ================= Undo / redo =================
    // Every change first saves a snapshot of the document. Undo restores the snapshot and queues
    // whatever edits make Craft match it again (cancelling unsent deletes where possible).

    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private var groupKey: String? = null
    private var groupAt = 0L
    /** True during one UI event after a step was saved, so nested edits don't save extra steps. */
    private var inAction = false
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun updateFlags() {
        canUndo = undoStack.isNotEmpty(); canRedo = redoStack.isNotEmpty()
    }

    private fun clearHistory() {
        undoStack.clear(); redoStack.clear(); groupKey = null; updateFlags()
    }

    /** Saves an undo step. Typing in the same block without a 1.5 s pause is one step. */
    private fun checkpoint(group: String? = null) {
        if (inAction) return
        val now = System.currentTimeMillis()
        if (group != null && group == groupKey && now - groupAt < 1500) { groupAt = now; return }
        val r = root ?: return
        undoStack.addLast(r.toJson().toString())
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        groupKey = group; groupAt = now
        updateFlags()
        inAction = true
        mainHandler.post { inAction = false }
    }

    fun undo() {
        val snap = undoStack.removeLastOrNull() ?: return
        val cur = root ?: return
        redoStack.addLast(cur.toJson().toString())
        restore(snap)
        groupKey = null
        updateFlags()
    }

    fun redo() {
        val snap = redoStack.removeLastOrNull() ?: return
        val cur = root ?: return
        undoStack.addLast(cur.toJson().toString())
        restore(snap)
        groupKey = null
        updateFlags()
    }

    private val styleKeys = listOf("textStyle", "listStyle", "indentationLevel", "decorations", "taskInfo", "color", "colorDark")

    private fun restore(json: String) {
        val cur = root ?: return
        saveJob?.cancel()
        flush()
        focusedId = null
        focusedParsed = null
        val tgt = Node.parse(json)
        tgt.walk { n, _ -> n.id = repo.resolve(n.id) }

        val curMap = HashMap<String, Node>(); val curParent = HashMap<String, String?>()
        cur.walk { n, p -> curMap[n.id] = n; curParent[n.id] = p?.id }
        val tgtMap = HashMap<String, Node>()
        tgt.walk { n, _ -> tgtMap[n.id] = n }

        val actions = mutableListOf<suspend (String) -> Unit>()

        // Blocks that exist now but not in the restored version: delete (top-most only).
        for ((id, n) in curMap) {
            val parent = curParent[id] ?: continue
            if (id !in tgtMap && parent in tgtMap) {
                val sub = subtree(n)
                actions.add { d -> repo.recordDelete(d, repo.resolve(id), sub.map { repo.resolve(it) }.toSet()) }
            }
        }
        // Blocks that come back: cancel the unsent delete, or create them again.
        val topAdded = mutableListOf<Node>()
        tgt.walk { n, p -> if (n.id !in curMap && p != null && p.id in curMap) topAdded += n }
        for (a in topAdded) {
            val sub = mutableListOf<Node>()
            a.walk { x, _ -> sub += x }
            val pos = sub.associate { it.id to repo.positionFor(tgt, it) }
            val files = sub.associate { it.id to localImageFile(it) }
            val aId = a.id
            val aTemp = a.isTemp
            val editable = sub.filter { it.isEditableText }.map { it.id to presentKeys(it) }
            actions.add { d ->
                if (!aTemp && repo.cancelDelete(d, repo.resolve(aId))) {
                    for ((id, keys) in editable) repo.recordUpdate(d, repo.resolve(id), keys)
                } else {
                    for (x in sub) {
                        val p = resolvePos(pos.getValue(x.id))
                        val f = files[x.id]
                        if (f != null) repo.recordUpload(d, x.id, p, f, "image/jpeg") else repo.recordInsert(d, x.id, p)
                    }
                }
            }
        }
        // Blocks in both: send back whatever text or style differs.
        for ((id, t) in tgtMap) {
            val c = curMap[id] ?: continue
            if (!t.isEditableText) continue
            val keys = (listOf("markdown") + styleKeys).filter { k -> c.fields[k] != t.fields[k] }.toSet()
            if (keys.isNotEmpty()) actions.add { d -> repo.recordUpdate(d, repo.resolve(id), keys) }
        }

        root = tgt
        version++
        if (findOpen) recomputeFind()
        flush()
        val d = docId
        ops.trySend {
            val docNow = repo.docIdRenames[d] ?: d
            for (a in actions) a(docNow)
            SyncWorker.schedulePush(qa)
        }
    }

    private fun presentKeys(n: Node): Set<String> = (listOf("markdown") + styleKeys).filter { n.fields[it] != null }.toSet()

    private fun localImageFile(n: Node): File? {
        if (n.type != "image") return null
        val u = n.url ?: return null
        if (!u.startsWith("file://")) return null
        return File(u.removePrefix("file://")).takeIf { it.exists() }
    }

    // ================= Find in document =================

    var findOpen by mutableStateOf(false)
        private set
    var findQuery by mutableStateOf("")
        private set
    /** (pageId, blockId) of each match, in reading order across all sub-pages. */
    var findMatches by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var findIndex by mutableIntStateOf(0)
        private set

    fun openFind(initial: String = findQuery) {
        updateFind(initial)
    }

    /** User picked a match: highlight stays on and the find pill appears. */
    fun pickFind(i: Int) {
        if (i in findMatches.indices) { findIndex = i; findOpen = true }
    }

    fun closeFind() {
        findOpen = false
    }

    fun updateFind(q: String) {
        findQuery = q
        recomputeFind()
        findIndex = 0
    }

    fun moveFind(delta: Int) {
        val n = findMatches.size
        if (n == 0) return
        findIndex = ((findIndex + delta) % n + n) % n
    }

    /** Selects the first match on [pageId], so opening Find doesn't jump away from the page. */
    fun selectFindOnPage(pageId: String) {
        val i = findMatches.indexOfFirst { it.first == pageId }
        if (i >= 0) findIndex = i
    }

    /** Jumps to the match for [blockId] if there is one (used when opening from search). */
    fun selectFindBlock(blockId: String) {
        val i = findMatches.indexOfFirst { it.second == blockId }
        if (i >= 0) findIndex = i
    }

    private fun recomputeFind() {
        val r = root
        val q = findQuery.trim().lowercase()
        if (r == null || q.isEmpty()) { findMatches = emptyList(); return }
        val out = mutableListOf<Pair<String, String>>()
        if (CraftMd.plainBlock(r).lowercase().contains(q)) out += r.id to r.id
        fun go(n: Node, page: String) {
            for (c in n.children) {
                if (CraftMd.plainBlock(c).lowercase().contains(q)) out += page to c.id
                go(c, if (c.isPage) c.id else page)
            }
        }
        go(r, r.id)
        findMatches = out
        if (findIndex >= out.size) findIndex = 0
    }

    override fun onCleared() {
        flush()
        ops.close()
        super.onCleared()
    }

    // ================= Focus & typing =================

    fun focus(n: Node, cursor: Int? = null) {
        if (!n.isEditableText) return
        if (focusedId == n.id) return
        val p = CraftMd.parse(n)
        focusedParsed = p
        focusedId = n.id
        val pos = (cursor ?: p.body.length).coerceIn(0, p.body.length) + 1
        field = TextFieldValue(ZWSP + p.body, TextRange(pos))
    }

    fun clearFocus() {
        focusedId = null
        focusedParsed = null
        flush()
    }

    fun focusedNode(): Node? = focusedId?.let { root?.find(it) }

    /**
     * Text typed into the block [blockId]. The keyboard can still send a late update from a block
     * that just lost the cursor (for example right after Enter split it). Those are ignored, or
     * they would land in the new block and copy the old text into it.
     */
    fun onFieldChange(blockId: String, input: TextFieldValue) {
        if (blockId != focusedId) return
        val n = focusedNode() ?: return
        var v = input
        if (!v.text.startsWith(ZWSP)) {
            if (v.text == field.text.removePrefix(ZWSP)) {
                // Only the zero-width marker was deleted: backspace at the very start of the block.
                backspaceAtStart(n, v.text.replace(ZWSP, ""))
                return
            }
            // Text was typed in front of the marker; put the marker back at the start.
            val clean = v.text.replace(ZWSP, "")
            v = TextFieldValue(ZWSP + clean, TextRange(v.selection.start + 1, v.selection.end + 1))
        }
        val text = v.text
        val body = text.substring(1).replace(ZWSP, "")
        val nl = body.indexOf('\n')
        if (nl >= 0 && n.type == "text") {
            val sel = (v.selection.start - 1).coerceAtLeast(0)
            split(n, body.substring(0, nl), body.substring(nl + 1), sel)
            return
        }
        val clean = if (n.isPage) body.replace("\n", " ") else body
        setBody(n, clean)
        val sel = TextRange(v.selection.start.coerceAtLeast(1), v.selection.end.coerceAtLeast(1))
        field = v.copy(text = ZWSP + clean, selection = sel)
    }

    private fun setBody(n: Node, body: String) {
        val p = focusedParsed?.takeIf { focusedId == n.id } ?: CraftMd.parse(n)
        val md = p.prefix + body + p.suffix
        if (md == n.markdown) return
        checkpoint("type:" + n.id)
        n.setStr("markdown", md)
        focusedParsed = p.copy(body = body)
        touch(n, "markdown")
    }

    fun setTitle(page: Node, title: String) {
        val p = CraftMd.parse(page)
        val md = p.prefix + title.replace("\n", " ") + p.suffix
        if (md == page.markdown) return
        checkpoint("title:" + page.id)
        page.setStr("markdown", md)
        touch(page, "markdown")
    }

    /** Enter key: ends this block and starts a new one carrying the same list style, like Craft. */
    private fun split(n: Node, before: String, after: String, cursor: Int) {
        checkpoint()
        val parent = root?.parentOf(n.id) ?: return
        // Enter on an empty list item ends the list instead.
        if (before.isEmpty() && after.isEmpty() && (n.listStyle != null || n.indent > 0)) {
            if (n.indent > 0) setIndent(n, n.indent - 1) else setList(n, null)
            field = TextFieldValue(ZWSP, TextRange(1))
            return
        }
        setBody(n, before)
        val fresh = Node(Node.newTempId(), buildJsonObject {
            put("type", "text")
        })
        n.listStyle?.let { fresh.setStr("listStyle", it) }
        if (n.indent > 0) fresh.set("indentationLevel", JsonPrimitive(n.indent))
        if (n.listStyle == "task") fresh.set("taskInfo", buildJsonObject { put("state", "todo") })
        if (n.isCallout) fresh.set("decorations", JsonArray(listOf(JsonPrimitive("callout"))))
        fresh.setStr("markdown", CraftMd.build(fresh, after))
        val idx = parent.children.indexOfFirst { it.id == n.id }
        parent.children.add(idx + 1, fresh)
        insertRecorded(fresh)
        focusedId = null
        focus(fresh, 0)
        version++
    }

    private fun backspaceAtStart(n: Node, rest: String) {
        checkpoint()
        val parent = root?.parentOf(n.id) ?: run { field = TextFieldValue(ZWSP + rest, TextRange(1)); return }
        // First remove styling, as Craft does: list -> indent -> plain.
        if (n.listStyle != null) { setList(n, null); refocus(n, 0); return }
        if (n.indent > 0) { setIndent(n, n.indent - 1); refocus(n, 0); return }
        if (n.textStyle != null && n.textStyle != "body" && !n.isPage) { setTextStyle(n, null); refocus(n, 0); return }
        if (n.isPage) { refocus(n, 0); return } // never merge away a sub-page
        val idx = parent.children.indexOfFirst { it.id == n.id }
        val prev = parent.children.getOrNull(idx - 1)
        if (prev == null || prev.type != "text" || prev.children.isNotEmpty()) {
            if (rest.isEmpty() && parent.children.size > 1) {
                delete(n)
                prev?.let { if (it.isEditableText) focus(it) } ?: clearFocus()
            } else refocus(n, 0)
            return
        }
        // Merge into the previous text block.
        val prevBody = CraftMd.parse(prev).body
        focusedId = null
        val prevParsed = CraftMd.parse(prev)
        prev.setStr("markdown", prevParsed.prefix + prevBody + rest + prevParsed.suffix)
        touch(prev, "markdown")
        delete(n)
        focus(prev, prevBody.length)
    }

    private fun refocus(n: Node, cursor: Int) {
        focusedId = null
        focus(n, cursor)
    }

    // ================= Block styles =================

    private fun restyle(n: Node, change: () -> Unit, vararg keys: String) {
        checkpoint()
        val body = CraftMd.parse(n).body
        change()
        n.setStr("markdown", CraftMd.build(n, body))
        if (focusedId == n.id) focusedParsed = CraftMd.parse(n)
        touch(n, "markdown", *keys)
    }

    fun setTextStyle(n: Node, style: String?) = restyle(n, {
        n.setStr("textStyle", style?.takeIf { it != "body" })
    }, "textStyle")

    fun setList(n: Node, list: String?) = restyle(n, {
        n.setStr("listStyle", list)
        if (list == "task") n.set("taskInfo", buildJsonObject { put("state", "todo") }) else n.set("taskInfo", null)
    }, "listStyle", "taskInfo")

    fun setIndent(n: Node, level: Int) = restyle(n, {
        val l = level.coerceIn(0, 8)
        n.set("indentationLevel", if (l == 0) null else JsonPrimitive(l))
    }, "indentationLevel")

    fun toggleDecoration(n: Node, deco: String) = restyle(n, {
        val cur = n.decorations.toMutableList()
        if (deco in cur) cur.remove(deco) else cur.add(deco)
        n.set("decorations", if (cur.isEmpty()) null else JsonArray(cur.map { JsonPrimitive(it) }))
    }, "decorations")

    fun toggleTask(n: Node) = restyle(n, {
        n.set("taskInfo", buildJsonObject { put("state", if (n.taskDone) "todo" else "done") })
    }, "taskInfo")

    /** Wraps the selection in the focused block with [open]/[close], or removes the wrap. */
    fun wrapSelection(open: String, close: String = open) {
        checkpoint()
        val n = focusedNode() ?: return
        val v = field
        val s = v.selection.min.coerceAtLeast(1)
        val e = v.selection.max.coerceAtLeast(1)
        val t = v.text
        val newText: String
        val sel: TextRange
        // The markers are hidden in the editor, so the selection may sit just inside or just
        // outside them. Look for an existing wrap in either place before adding a new one.
        val wrap = listOf(s - open.length, s).flatMap { a -> listOf(e, e - close.length).map { z -> a to z } }
            .firstOrNull { (a, z) -> a >= 1 && a + open.length <= z && z + close.length <= t.length &&
                t.startsWith(open, a) && t.startsWith(close, z) &&
                // "*" must not match half of "**".
                !(open == "*" && (t.startsWith("**", a) || t.getOrNull(a - 1) == '*')) }
        if (wrap != null) {
            val (a, z) = wrap
            newText = t.substring(0, a) + t.substring(a + open.length, z) + t.substring(z + close.length)
            sel = TextRange(a, z - open.length)
        } else {
            newText = t.substring(0, s) + open + t.substring(s, e) + close + t.substring(e)
            sel = if (s == e) TextRange(s + open.length) else TextRange(s + open.length, e + open.length)
        }
        onFieldChange(n.id, TextFieldValue(newText, sel))
        if (focusedNode() == n) field = TextFieldValue(field.text, sel)
    }

    // ================= Inserting & deleting =================

    private fun insertRecorded(n: Node) {
        val r = root ?: return
        val pos = repo.positionFor(r, n)
        val id = n.id
        structural { d ->
            repo.recordInsert(d, id, resolvePos(pos))
        }
    }

    private fun resolvePos(p: JsonObject): JsonObject = JsonObject(p.mapValues { (k, v) ->
        if ((k == "siblingId" || k == "pageId") && v is JsonPrimitive) JsonPrimitive(repo.resolve(v.content)) else v
    })

    /** Adds an empty body block at the end of [page] (tap below the last block). */
    fun appendBlock(page: Node) {
        val last = page.children.lastOrNull()
        if (last != null && last.type == "text" && CraftMd.parse(last).body.isEmpty() && last.listStyle == null) {
            focus(last); return
        }
        checkpoint()
        val n = Node(Node.newTempId(), buildJsonObject { put("type", "text"); put("markdown", "") })
        page.children.add(n)
        insertRecorded(n)
        focus(n, 0)
        version++
    }

    /**
     * Craft's "+" (add block): a new line of the given [kind] right under [after], at the same
     * indent, with the cursor in it. [kind] is one of text, heading, task, bullet, numbered,
     * quote, callout. Without [after] the block goes at the end of [page].
     */
    fun insertBlockAfter(page: Node, after: Node?, kind: String) {
        checkpoint()
        val n = Node(Node.newTempId(), buildJsonObject { put("type", "text") })
        when (kind) {
            "heading" -> n.setStr("textStyle", "h3")
            "task" -> { n.setStr("listStyle", "task"); n.set("taskInfo", buildJsonObject { put("state", "todo") }) }
            "bullet", "numbered" -> n.setStr("listStyle", kind)
            "quote", "callout" -> n.set("decorations", JsonArray(listOf(JsonPrimitive(kind))))
        }
        val indent = after?.indent ?: 0
        if (indent > 0) n.set("indentationLevel", JsonPrimitive(indent))
        n.setStr("markdown", CraftMd.build(n, ""))
        val parent = after?.let { root?.parentOf(it.id) } ?: page
        val idx = after?.let { a -> parent.children.indexOfFirst { it.id == a.id } } ?: (parent.children.size - 1)
        parent.children.add(idx + 1, n)
        insertRecorded(n)
        focusedId = null
        focus(n, 0)
        version++
    }

    /** New sub-page right after [after] (or at the end of [page]). Returns its id. */
    fun insertSubPage(page: Node, after: Node?): String {
        checkpoint()
        val n = Node(Node.newTempId(), buildJsonObject {
            put("type", "page"); put("textStyle", "page"); put("markdown", "Untitled")
        })
        after?.let { a ->
            if (a.indent > 0) {
                n.set("indentationLevel", JsonPrimitive(a.indent))
                n.setStr("markdown", CraftMd.build(n, "Untitled"))
            }
        }
        val parent = after?.let { root?.parentOf(it.id) } ?: page
        val idx = after?.let { a -> parent.children.indexOfFirst { it.id == a.id } } ?: (parent.children.size - 1)
        parent.children.add(idx + 1, n)
        insertRecorded(n)
        // Give the new page an empty line to type into.
        val body = Node(Node.newTempId(), buildJsonObject { put("type", "text"); put("markdown", "") })
        n.children.add(body)
        insertRecorded(body)
        clearFocus()
        version++
        return n.id
    }

    fun insertImage(page: Node, after: Node?, uri: Uri) {
        val ctx = getApplication<Application>()
        val tempId = Node.newTempId()
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { compressImage(ctx, uri, File(repo.pendingDir, "$tempId.jpg")) } ?: return@launch
            val n = Node(tempId, buildJsonObject {
                put("type", "image"); put("url", "file://" + file.absolutePath); put("markdown", "![Image](file://${file.absolutePath})")
            })
            checkpoint()
            val parent = after?.let { root?.parentOf(it.id) } ?: page
            val idx = after?.let { a -> parent.children.indexOfFirst { it.id == a.id } } ?: (parent.children.size - 1)
            parent.children.add(idx + 1, n)
            val r = root ?: return@launch
            val pos = repo.positionFor(r, n)
            version++
            structural { d -> repo.recordUpload(d, tempId, resolvePos(pos), file, "image/jpeg") }
        }
    }

    /** Ids of [n] and everything inside it. */
    fun subtree(n: Node): Set<String> {
        val s = mutableSetOf<String>()
        n.walk { x, _ -> s += x.id }
        return s
    }

    fun delete(n: Node) {
        checkpoint()
        val parent = root?.parentOf(n.id) ?: return
        val ids = subtree(n)
        parent.children.removeAll { it.id == n.id }
        ids.forEach { dirty.remove(it) }
        if (focusedId in ids) { focusedId = null; focusedParsed = null }
        val top = n.id
        structural { d -> repo.recordDelete(d, repo.resolve(top), ids.map { repo.resolve(it) }.toSet()) }
        version++
    }

    fun indentFocused(delta: Int) {
        val n = focusedNode() ?: return
        setIndent(n, n.indent + delta)
    }

    // ================= Selecting blocks (swipe left, like Craft) =================

    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    val selecting: Boolean get() = selected.isNotEmpty()

    fun startSelect(n: Node) {
        clearFocus()
        selected = selected + n.id
    }

    fun toggleSelect(n: Node) {
        selected = if (n.id in selected) selected - n.id else selected + n.id
    }

    fun selectAll(page: Node) { selected = page.children.map { it.id }.toSet() }

    fun clearSelection() { selected = emptySet() }

    /** Selected blocks of [page], in page order. */
    fun selectedIn(page: Node): List<Node> = page.children.filter { it.id in selected }

    // ---- Styling a list of blocks (selection or the block being typed in), one undo step each ----

    fun styleNodes(nodes: List<Node>, style: String?) {
        val t = nodes.filter { it.isEditableText && !it.isPage }
        if (t.isEmpty()) return
        checkpoint(); t.forEach { setTextStyle(it, style) }
    }

    /** Choosing the list style the blocks already all have removes it, as in Craft. */
    fun listNodes(nodes: List<Node>, list: String?) {
        val t = nodes.filter { it.isEditableText }
        if (t.isEmpty()) return
        val target = if (list != null && t.all { it.listStyle == list }) null else list
        checkpoint(); t.forEach { setList(it, target) }
    }

    fun indentNodes(nodes: List<Node>, delta: Int) {
        val t = nodes.filter { it.isEditableText }
        if (t.isEmpty()) return
        checkpoint(); t.forEach { setIndent(it, it.indent + delta) }
    }

    fun decoNodes(nodes: List<Node>, deco: String) {
        val t = nodes.filter { it.isEditableText && !it.isPage }
        if (t.isEmpty()) return
        val on = !t.all { deco in it.decorations }
        checkpoint(); t.forEach { if ((deco in it.decorations) != on) toggleDecoration(it, deco) }
    }

    /** "Page": turns text blocks into sub-pages titled with their text (re-created in Craft). */
    /**
     * Craft's "+ Content" on a selected block: adds content *inside* it. A text line becomes a
     * sub-page titled with its text (as in Craft); then an empty line inside it gets the cursor.
     * Returns the page to open and the line to focus once it is open, or null if [n] can't hold content.
     */
    fun addContentInside(n: Node): Pair<Node, Node>? {
        val page: Node = when {
            n.isPage -> n
            n.type == "text" -> {
                val parent = root?.parentOf(n.id) ?: return null
                val idx = parent.children.indexOfFirst { it.id == n.id }
                toPages(listOf(n))
                parent.children.getOrNull(idx)?.takeIf { it.isPage } ?: return null
            }
            else -> return null
        }
        clearFocus()
        val last = page.children.lastOrNull()
        val line = if (last != null && last.type == "text" && CraftMd.parse(last).body.isEmpty() && last.listStyle == null) last
        else {
            checkpoint()
            Node(Node.newTempId(), buildJsonObject { put("type", "text"); put("markdown", "") }).also {
                page.children.add(it)
                insertRecorded(it)
            }
        }
        version++
        return page to line
    }

    fun toPages(nodes: List<Node>) {
        val t = nodes.filter { it.type == "text" }
        if (t.isEmpty()) return
        checkpoint()
        clearFocus()
        for (n in t) {
            val parent = root?.parentOf(n.id) ?: continue
            val idx = parent.children.indexOfFirst { it.id == n.id }
            val body = CraftMd.parse(n).body.ifBlank { "Untitled" }
            val p = Node(Node.newTempId(), buildJsonObject {
                put("type", "page"); put("textStyle", "page"); put("markdown", body)
            })
            n.listStyle?.let { p.setStr("listStyle", it) }
            if (n.indent > 0) p.set("indentationLevel", JsonPrimitive(n.indent))
            if (n.listStyle == "task") n.fields["taskInfo"]?.let { p.set("taskInfo", it) }
            p.setStr("markdown", CraftMd.build(p, body))
            parent.children.add(idx, p)
            insertRecorded(p)
            delete(n)
            if (n.id in selected) selected = selected - n.id + p.id
        }
        version++
    }

    /** Applies [change] to every selected text block as one undo step. */
    private fun bulk(page: Node, change: (Node) -> Unit) {
        val nodes = selectedIn(page).filter { it.isEditableText }
        if (nodes.isEmpty()) return
        checkpoint()
        nodes.forEach(change)
    }

    fun bulkTextStyle(page: Node, style: String?) = bulk(page) { if (!it.isPage) setTextStyle(it, style) }

    /** Lists: all selected become [list]; choosing the list they already all have removes it. */
    fun bulkList(page: Node, list: String?) {
        val nodes = selectedIn(page).filter { it.isEditableText }
        val target = if (list != null && nodes.all { it.listStyle == list }) null else list
        bulk(page) { setList(it, target) }
    }

    fun bulkIndent(page: Node, delta: Int) = bulk(page) { setIndent(it, it.indent + delta) }

    fun bulkDecoration(page: Node, deco: String) {
        val nodes = selectedIn(page).filter { it.isEditableText && !it.isPage }
        val on = !nodes.all { deco in it.decorations }
        bulk(page) { n ->
            if (!n.isPage && (deco in n.decorations) != on) toggleDecoration(n, deco)
        }
    }

    fun bulkDelete(page: Node) {
        val nodes = selectedIn(page)
        if (nodes.isEmpty()) return
        checkpoint()
        nodes.forEach { delete(it) }
        clearSelection()
    }

    fun selectedText(page: Node): String = selectedIn(page).joinToString("\n") { b ->
        "  ".repeat(b.indent) + when (b.listStyle) { "bullet" -> "• "; "task" -> if (b.taskDone) "☑ " else "☐ "; "numbered" -> "- "; else -> "" } +
            CraftMd.plainBlock(b)
    }

    /**
     * Group, as in Craft: the first selected block becomes the title of a new sub-page and the
     * other selected blocks go inside it. Craft's API has no "move into page", so the blocks are
     * re-created inside the page and the originals removed (text and formatting are kept; links
     * pointing at those exact blocks are not).
     */
    fun groupSelected(page: Node): String? {
        val nodes = selectedIn(page)
        if (nodes.isEmpty()) return null
        checkpoint()
        val head = nodes.first()
        val rest = nodes.drop(1)
        val title = if (head.isEditableText) CraftMd.parse(head).body.ifBlank { "Untitled" } else "Untitled"
        val idx = page.children.indexOfFirst { it.id == head.id }
        val newPage = Node(Node.newTempId(), buildJsonObject {
            put("type", "page"); put("textStyle", "page"); put("markdown", title)
        })
        // The page keeps the heading's place in the list (bullet, indent).
        if (head.isEditableText) {
            head.listStyle?.let { newPage.setStr("listStyle", it) }
            if (head.indent > 0) newPage.set("indentationLevel", JsonPrimitive(head.indent))
            if (head.listStyle == "task") head.fields["taskInfo"]?.let { newPage.set("taskInfo", it) }
            newPage.setStr("markdown", CraftMd.build(newPage, title))
        }
        page.children.add(idx, newPage)
        insertRecorded(newPage)
        val minIndent = rest.minOfOrNull { it.indent } ?: 0
        for (n in rest) {
            val copy = copyTree(n)
            val lvl = n.indent - minIndent
            if (copy.isEditableText && lvl != n.indent) {
                val body = CraftMd.parse(n).body
                copy.set("indentationLevel", if (lvl == 0) null else JsonPrimitive(lvl))
                copy.setStr("markdown", CraftMd.build(copy, body))
            }
            newPage.children.add(copy)
            copy.walk { x, _ -> insertRecorded(x) }
        }
        // A sub-page heading keeps what was already inside it.
        if (head.isPage) for (child in head.children) {
            val copy = copyTree(child)
            newPage.children.add(copy)
            copy.walk { x, _ -> insertRecorded(x) }
        }
        nodes.forEach { delete(it) }
        clearSelection()
        version++
        return newPage.id
    }

    /** Ungroup: puts a sub-page's blocks back on this page, after where the sub-page was. */
    fun ungroup(page: Node, sub: Node) {
        if (!sub.isPage || page.children.none { it.id == sub.id }) return
        checkpoint()
        var at = page.children.indexOfFirst { it.id == sub.id }
        for (child in sub.children.toList()) {
            val copy = copyTree(child)
            if (copy.isEditableText && sub.indent > 0) {
                val body = CraftMd.parse(child).body
                copy.set("indentationLevel", JsonPrimitive(child.indent + sub.indent))
                copy.setStr("markdown", CraftMd.build(copy, body))
            }
            page.children.add(++at, copy)
            copy.walk { x, _ -> insertRecorded(x) }
        }
        delete(sub)
        clearSelection()
        version++
    }

    /** Copy of a block (and what's inside it) with fresh local ids. */
    private fun copyTree(n: Node): Node =
        Node(Node.newTempId(), n.fields, n.children.map { copyTree(it) }.toMutableList())

    // ================= Conflict actions =================

    fun keepMine() = viewModelScope.launch { qa.sync.keepMine(docId); SyncWorker.schedulePush(qa) }
    fun useCraft() = viewModelScope.launch {
        qa.sync.useCraft(docId)
        root = repo.loadTree(docId); version++
    }
    fun retryFailed() = viewModelScope.launch { qa.sync.retryFailed(docId); SyncWorker.schedulePush(qa) }
    fun discardFailed() = viewModelScope.launch {
        qa.sync.discardFailed(docId)
        root = repo.loadTree(docId); version++
    }

    fun craftWebLink(): String? {
        val space = qa.prefs.spaceId ?: return null
        if (docId.startsWith(Node.TEMP_PREFIX)) return null
        return "https://docs.craft.do/editor/d/$space/$docId"
    }

    fun mediaFor(url: String?): File? = repo.localImage(url)
}

/** Shrinks a photo to at most 2560 px and re-encodes it as JPEG for upload. */
internal fun compressImage(ctx: android.content.Context, uri: Uri, out: File): File? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2560) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val rotated = rotateIfNeeded(ctx, uri, bmp)
    out.parentFile?.mkdirs()
    out.outputStream().use { rotated.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    out
}.getOrNull()

private fun rotateIfNeeded(ctx: android.content.Context, uri: Uri, bmp: Bitmap): Bitmap {
    val deg = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use {
            when (androidx.exifinterface.media.ExifInterface(it).getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)
    if (deg == 0f) return bmp
    val m = android.graphics.Matrix().apply { postRotate(deg) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}
