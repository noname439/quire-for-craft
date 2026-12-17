package com.xs.quire.ui.doc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.xs.quire.data.CraftMd
import com.xs.quire.data.Node
import com.xs.quire.ui.common.TopBar
import com.xs.quire.ui.theme.Q
import com.xs.quire.ui.theme.blush
import com.xs.quire.ui.theme.skyWash
import com.xs.quire.ui.theme.rose
import com.xs.quire.ui.theme.bar
import com.xs.quire.ui.theme.chosen
import com.xs.quire.ui.theme.dsp
import java.io.File

/**
 * A document. Sub-pages open inside the same screen with their own back step, like Craft.
 */
@Composable
fun DocumentScreen(
    docId: String,
    startPageId: String?,
    focusBlockId: String?,
    backLabel: String?,
    onBack: (() -> Unit)?,
    onShowBackups: (String) -> Unit,
    searchTerm: String? = null,
    sidebarVisible: Boolean = true,
    onToggleSidebar: (() -> Unit)? = null,
    onOpenFolder: ((String) -> Unit)? = null,
) {
    val vm: DocViewModel = viewModel(key = "doc-$docId")
    LaunchedEffect(docId) { vm.load(docId) }
    var stack by rememberSaveable(docId) { mutableStateOf(listOf(startPageId ?: docId)) }
    var flashBlock by remember(docId) { mutableStateOf(focusBlockId) }
    var sheetTab by remember(docId) { mutableStateOf<SheetTab?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.flush() }

    BackHandler(enabled = stack.size > 1 || vm.focusedId != null || vm.findOpen || vm.selecting) {
        when {
            vm.selecting -> vm.clearSelection()
            vm.focusedId != null -> vm.clearFocus()
            vm.findOpen -> vm.closeFind()
            else -> stack = stack.dropLast(1)
        }
    }

    val version = vm.version // read so changes redraw
    val root = vm.root
    if (root == null) {
        Column(Modifier.fillMaxSize().background(Q.c.page)) {
            TopBar(backLabel, onBack)
            Text(if (vm.loaded) "This document hasn't downloaded yet. Connect to the internet and pull down on the home screen to sync."
                else "", color = Q.c.secondary, modifier = Modifier.padding(24.dp))
        }
        return
    }
    // Find in page: jump to the selected match, opening its sub-page if needed.
    LaunchedEffect(vm.findOpen, vm.findIndex, vm.findMatches) {
        if (!vm.findOpen) return@LaunchedEffect
        val (pg, blk) = vm.findMatches.getOrNull(vm.findIndex) ?: return@LaunchedEffect
        if (stack.last() != pg) stack = vm.pagePath(pg)
        flashBlock = blk
    }
    val pageId = stack.last()
    val page = vm.page(pageId) ?: root
    fun titleOf(n: Node?) = n?.let { CraftMd.plain(CraftMd.parse(it).body).ifBlank { "Untitled" } } ?: ""
    // Path from the folder down to this page; every part can be tapped.
    val path = remember(vm.version, page.id) { vm.pagePath(page.id) }
    val crumbs = buildList {
        vm.folderName?.let { name -> add(Crumb(name, folder = true) { vm.folderTarget?.let { onOpenFolder?.invoke(it) } }) }
        path.forEachIndexed { i, id ->
            add(Crumb(titleOf(vm.page(id))) {
                if (i < path.lastIndex) { vm.clearFocus(); vm.clearSelection(); stack = path.take(i + 1) }
            })
        }
    }

    PageView(
        vm = vm, page = page, version = version,
        crumbs = crumbs,
        sidebarVisible = sidebarVisible,
        onToggleSidebar = onToggleSidebar,
        onBack = if (stack.size > 1) ({ vm.clearFocus(); stack = stack.dropLast(1) }) else onBack,
        onOpenPage = { p -> vm.clearFocus(); stack = stack + p.id },
        flashBlock = flashBlock,
        onFlashDone = { flashBlock = null },
        onShowBackups = { onShowBackups(vm.docId) },
        term = if (vm.findOpen || sheetTab == SheetTab.Find) vm.findQuery else searchTerm,
        onOpenSheet = { tab ->
            vm.clearFocus()
            if (tab == SheetTab.Find && vm.findQuery.isBlank() && !searchTerm.isNullOrBlank()) vm.openFind(searchTerm)
            sheetTab = tab
        },
    )

    sheetTab?.let { tab ->
        DocSheet(
            vm = vm, root = root, tab = tab,
            onTab = { sheetTab = it },
            onClose = { sheetTab = null },
            onGoTo = { pg, blk ->
                sheetTab = null
                if (stack.last() != pg) stack = vm.pagePath(pg)
                flashBlock = blk
            },
            onPickFind = { i -> sheetTab = null; vm.pickFind(i) },
        )
    }
}

enum class SheetTab { Outline, Tasks, Attachments, Find }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageView(
    vm: DocViewModel,
    page: Node,
    version: Int,
    crumbs: List<Crumb>,
    sidebarVisible: Boolean,
    onToggleSidebar: (() -> Unit)?,
    onBack: (() -> Unit)?,
    onOpenPage: (Node) -> Unit,
    flashBlock: String?,
    onFlashDone: () -> Unit,
    onShowBackups: () -> Unit,
    term: String?,
    onOpenSheet: (SheetTab) -> Unit,
) {
    val c = Q.c
    val ctx = LocalContext.current
    val doc by vm.doc.collectAsState()
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    var blockMenu by remember { mutableStateOf<Node?>(null) }
    var confirmDelete by remember { mutableStateOf<Node?>(null) }
    var styleSheet by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<String?>(null) }
    var imageAnchor by remember { mutableStateOf<Node?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) vm.insertImage(page, imageAnchor, uri)
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) vm.insertImage(page, imageAnchor, Uri.fromFile(f))
    }
    var imageChooser by remember { mutableStateOf(false) }
    fun askImage(anchor: Node?) { imageAnchor = anchor; imageChooser = true }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    // Craft's "+": the add-block panel over the keyboard, or the chooser for a long-pressed block.
    var addPanel by remember { mutableStateOf(false) }
    var addBelow by remember { mutableStateOf<Node?>(null) }
    fun addBlock(after: Node?, kind: String) {
        addPanel = false; addBelow = null
        when (kind) {
            "page" -> { val id = vm.insertSubPage(page, after); page.find(id)?.let(onOpenPage) }
            "image" -> askImage(after)
            else -> vm.insertBlockAfter(page, after, kind)
        }
    }

    val blocks = page.children.toList()
    // Number consecutive numbered items per indent level, as Craft does.
    val numbers = remember(version, page.id) {
        val counters = IntArray(10)
        blocks.map { b ->
            if (b.listStyle == "numbered") {
                val l = b.indent.coerceIn(0, 9)
                counters[l]++
                for (k in l + 1..9) counters[k] = 0
                counters[l]
            } else {
                if (b.indent < 10) for (k in b.indent.coerceIn(0, 9)..9) counters[k] = 0
                0
            }
        }
    }

    LaunchedEffect(flashBlock, version) {
        val id = flashBlock ?: return@LaunchedEffect
        val i = blocks.indexOfFirst { it.id == id }
        if (i >= 0) {
            listState.animateScrollToItem(i + 1)
            kotlinx.coroutines.delay(1800)
            onFlashDone()
        }
    }

    Box(Modifier.fillMaxSize().background(c.page)) {
        Column(Modifier.fillMaxSize()) {
            if (vm.selecting) SelectTopBar(
                count = vm.selected.size,
                onSelectAll = { vm.selectAll(page) },
                onDone = { vm.clearSelection() },
            ) else DocTopBar(
                onBack = onBack,
                crumbs = crumbs,
                sidebarVisible = sidebarVisible,
                onToggleSidebar = onToggleSidebar,
                pending = doc?.hasLocalEdits == true,
                problem = doc?.conflict == true || doc?.syncError != null,
                onShare = { shareText(ctx, pageAsText(page)) },
                onMenu = { menu = true },
                menu = {
                    CraftMenu(expanded = menu, onDismiss = { menu = false }) {
                        CraftMenuItem("Find in Page") { menu = false; onOpenSheet(SheetTab.Find) }
                        CraftMenuItem("Table of Contents") { menu = false; onOpenSheet(SheetTab.Outline) }
                        CraftMenuDivider()
                        CraftMenuItem("Add Sub-page") { menu = false; onOpenPage(page.find(vm.insertSubPage(page, page.children.lastOrNull())) ?: page) }
                        CraftMenuItem("Add Image") { menu = false; askImage(page.children.lastOrNull()) }
                        CraftMenuDivider()
                        CraftMenuItem("Undo", enabled = vm.canUndo) { menu = false; vm.undo() }
                        CraftMenuItem("Redo", enabled = vm.canRedo) { menu = false; vm.redo() }
                        CraftMenuDivider()
                        CraftMenuItem("Copy Page as Text") { menu = false; copyText(ctx, pageAsText(page)) }
                        vm.craftWebLink()?.let { link -> CraftMenuItem("Open in Craft (web)") { menu = false; openUrl(ctx, link) } }
                        CraftMenuItem("Backups") { menu = false; onShowBackups() }
                    }
                },
            )

            // Sync problems are shown at the top of the document, with the choices.
            doc?.let { d ->
                if (d.conflict) Banner(
                    "This document changed in Craft after your edits here. Nothing has been overwritten. Both versions are saved in Backups.",
                    "Keep my edits" to { vm.keepMine(); Unit }, "Use Craft's version" to { vm.useCraft(); Unit },
                ) else if (d.syncError != null) Banner(
                    d.syncError,
                    "Retry" to { vm.retryFailed(); Unit }, "Discard my edits" to { vm.discardFailed(); Unit },
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 22.dp, end = 22.dp, bottom = 16.dp),
                ) {
                    item(key = "title") {
                        Column {
                            TitleField(vm, page)
                            HorizontalDivider(Modifier.padding(top = 14.dp, bottom = 8.dp), color = c.separator, thickness = 1.dp)
                        }
                    }
                    item(key = "gap") { Spacer(Modifier.height(6.dp)) }
                    itemsIndexed(blocks, key = { _, b -> b.id }) { i, b ->
                        BlockRow(
                            n = b, number = numbers.getOrElse(i) { 0 },
                            editing = vm.focusedId == b.id,
                            vm = vm,
                            highlight = flashBlock == b.id,
                            onOpenPage = onOpenPage,
                            onImage = { viewer = it },
                            onLongPress = { blockMenu = it },
                            onBlockLink = { url -> handleInternalLink(vm, url, onOpenPage, ctx) },
                            term = term,
                            selected = b.id in vm.selected,
                            selecting = vm.selecting,
                            onSwipeLeft = { if (b.id !in vm.selected) vm.startSelect(b) else vm.toggleSelect(b) },
                            onSwipeRight = if (b.isEditableText) ({ vm.setIndent(b, b.indent + 1) }) else null,
                            onTapSelect = { vm.toggleSelect(b) },
                            rev = vm.version,
                        )
                    }
                    item(key = "tail") {
                        // Tapping below the last block starts a new line, as in Craft.
                        Box(Modifier.fillMaxWidth().height(260.dp).clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                        ) { vm.appendBlock(page) })
                    }
                }
            }

            if (vm.focusedId != null) {
                if (styleSheet) StylePanel(vm, targets = { listOfNotNull(vm.focusedNode()) }, onClose = { styleSheet = false }, floating = false)
                if (addPanel) AddBlockPanel(onPick = { kind -> addBlock(vm.focusedNode(), kind) }, onClose = { addPanel = false })
                EditorBar(
                    onAdd = { styleSheet = false; addPanel = !addPanel },
                    canUndo = vm.canUndo, canRedo = vm.canRedo,
                    onUndo = { vm.undo() }, onRedo = { vm.redo() },
                    onStyle = { addPanel = false; styleSheet = !styleSheet },
                    onIndent = { vm.indentFocused(1) },
                    onOutdent = { vm.indentFocused(-1) },
                    onBullet = { vm.focusedNode()?.let { vm.setList(it, if (it.listStyle == "bullet") null else "bullet") } },
                    onTask = { vm.focusedNode()?.let { vm.setList(it, if (it.listStyle == "task") null else "task") } },
                    onWrap = { o, cl -> vm.wrapSelection(o, cl) },
                    onImage = { askImage(vm.focusedNode()) },
                    onSubPage = {
                        val after = vm.focusedNode()
                        val id = vm.insertSubPage(page, after)
                        page.find(id)?.let(onOpenPage)
                    },
                    onDone = { vm.clearFocus(); focusManager.clearFocus() },
                )
            }
        }

        LaunchedEffect(vm.focusedId) { if (vm.focusedId == null) { styleSheet = false; addPanel = false } }
        if (vm.selecting) {
            val sel = vm.selectedIn(page)
            val txt = sel.filter { it.isEditableText }
            fun all(pred: (Node) -> Boolean) = txt.isNotEmpty() && txt.all(pred)
            SelectToolbar(
                modifier = Modifier.align(Alignment.BottomCenter),
                singlePage = sel.singleOrNull()?.takeIf { it.isPage },
                todo = all { it.listStyle == "task" },
                bullets = all { it.listStyle == "bullet" },
                numbers = all { it.listStyle == "numbered" },
                canOutdent = txt.any { it.indent > 0 },
                // Craft's "+ Content": the selected line becomes a sub-page and opens, ready to type in it.
                onAddContent = sel.singleOrNull()?.takeIf { it.type == "text" || it.isPage }?.let { one ->
                    {
                        vm.clearSelection()
                        vm.addContentInside(one)?.let { (pg, line) -> onOpenPage(pg); vm.focus(line, 0) }
                    }
                },
                onGroup = { vm.groupSelected(page) },
                onUngroup = { sub -> vm.ungroup(page, sub) },
                onTodo = { vm.listNodes(vm.selectedIn(page), "task") },
                onBullets = { vm.listNodes(vm.selectedIn(page), "bullet") },
                onNumbers = { vm.listNodes(vm.selectedIn(page), "numbered") },
                onOutdent = { vm.indentNodes(vm.selectedIn(page), -1) },
                onIndent = { vm.indentNodes(vm.selectedIn(page), 1) },
                onCut = {
                    // Copies the text, then removes the blocks (asking first for sub-pages and images).
                    copyText(ctx, vm.selectedText(page))
                    android.widget.Toast.makeText(ctx, "Cut", android.widget.Toast.LENGTH_SHORT).show()
                    if (sel.any { it.isPage || it.children.isNotEmpty() || it.type == "image" }) confirmBulkDelete = true
                    else vm.bulkDelete(page)
                },
                onCopy = { copyText(ctx, vm.selectedText(page)); android.widget.Toast.makeText(ctx, "Copied", android.widget.Toast.LENGTH_SHORT).show() },
                onDelete = {
                    if (sel.any { it.isPage || it.children.isNotEmpty() || it.type == "image" }) confirmBulkDelete = true
                    else vm.bulkDelete(page)
                },
            )
        }

        // Craft's floating bars at the bottom of a document.
        if (vm.focusedId == null && !vm.selecting) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (vm.findOpen) {
                    FloatingPill {
                        PillIcon(Icons.Filled.KeyboardArrowUp, "Previous match") { vm.moveFind(-1) }
                        Text(
                            if (vm.findMatches.isEmpty()) "0" else "${vm.findIndex + 1} / ${vm.findMatches.size}",
                            color = c.text, fontSize = 15.sp, modifier = Modifier.clickable { onOpenSheet(SheetTab.Find) }.padding(horizontal = 4.dp),
                        )
                        PillIcon(Icons.Filled.KeyboardArrowDown, "Next match") { vm.moveFind(1) }
                        PillIcon(Icons.Filled.Close, "Close find") { vm.closeFind() }
                    }
                } else {
                    FloatingPill {
                        PillIcon(Icons.AutoMirrored.Filled.Undo, "Undo", enabled = vm.canUndo) { vm.undo() }
                        PillIcon(Icons.AutoMirrored.Filled.Redo, "Redo", enabled = vm.canRedo) { vm.redo() }
                        PillIcon(Icons.Filled.Search, "Find in Page") { onOpenSheet(SheetTab.Find) }
                    }
                }
                Spacer(Modifier.weight(1f))
                FloatingPill {
                    PillIcon(Icons.AutoMirrored.Filled.FormatListBulleted, "Table of Contents") { onOpenSheet(SheetTab.Outline) }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(c.text).clickable { vm.appendBlock(page) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, "Add block", tint = c.page, modifier = Modifier.size(24.dp)) }
                }
            }
        }
    }

    if (confirmBulkDelete) {
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = { Text("Delete ${vm.selected.size} blocks?") },
            text = { Text("This includes sub-pages or images, and everything inside them. You can undo it.") },
            confirmButton = { TextButton(onClick = { confirmBulkDelete = false; vm.bulkDelete(page) }) { Text("Delete", color = Color(0xFFE5484D)) } },
            dismissButton = { TextButton(onClick = { confirmBulkDelete = false }) { Text("Cancel") } },
        )
    }

    blockMenu?.let { n ->
        BlockMenu(
            n = n,
            onDismiss = { blockMenu = null },
            onDelete = {
                blockMenu = null
                if (n.isPage || n.children.isNotEmpty() || n.type == "image") confirmDelete = n else vm.delete(n)
            },
            onAddBlock = { blockMenu = null; addBelow = n },
            onAddPage = { blockMenu = null; val id = vm.insertSubPage(page, n); page.find(id)?.let(onOpenPage) },
            onAddImage = { blockMenu = null; askImage(n) },
            onCopy = { blockMenu = null; copyText(ctx, CraftMd.plainBlock(n)) },
            onOpen = if (n.isPage) ({ blockMenu = null; onOpenPage(n) }) else null,
            editable = n.isEditableText,
            onEdit = { blockMenu = null; if (n.type == "text") vm.focus(n) },
        )
    }

    addBelow?.let { n ->
        AlertDialog(
            onDismissRequest = { addBelow = null },
            title = { Text("Add block below", fontSize = 17.sp) },
            text = {
                Column {
                    addBlockKinds.forEach { k ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { addBlock(n, k.kind) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(k.icon, null, tint = c.text, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(14.dp))
                            Text(k.label, color = c.text, fontSize = 17.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addBelow = null }) { Text("Close") } },
        )
    }

    confirmDelete?.let { n ->
        val count = vm.subtree(n).size - 1
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(if (n.isPage) "Delete this sub-page?" else "Delete this block?") },
            text = {
                Text(
                    (if (count > 0) "It contains $count block${if (count == 1) "" else "s"}, which will be deleted too. " else "") +
                        "You can undo this, and Craft's version history keeps a copy."
                )
            },
            confirmButton = { TextButton(onClick = { vm.delete(n); confirmDelete = null }) { Text("Delete", color = Color(0xFFE5484D)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }

    if (imageChooser) {
        AlertDialog(
            onDismissRequest = { imageChooser = false },
            title = { Text("Add image") },
            confirmButton = {
                TextButton(onClick = {
                    imageChooser = false
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Photo library") }
            },
            dismissButton = {
                TextButton(onClick = {
                    imageChooser = false
                    val dir = File(ctx.filesDir, "camera").apply { mkdirs() }
                    val f = File(dir, "photo-${System.currentTimeMillis()}.jpg")
                    cameraFile = f
                    takePhoto.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f))
                }) { Text("Camera") }
            },
        )
    }

    viewer?.let { url -> ImageViewer(url) { viewer = null } }
}

/** One part of the path in the top bar. */
data class Crumb(val label: String, val folder: Boolean = false, val onClick: () -> Unit)

/** Craft's document bar: back chevron, a scrollable folder / page path, share and the ⋯ menu. */
@Composable
private fun DocTopBar(
    onBack: (() -> Unit)?,
    crumbs: List<Crumb>,
    sidebarVisible: Boolean,
    onToggleSidebar: (() -> Unit)?,
    pending: Boolean,
    problem: Boolean,
    onShare: () -> Unit,
    onMenu: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val c = Q.c
    val pathScroll = rememberScrollState()
    LaunchedEffect(crumbs.size, crumbs.lastOrNull()?.label) { pathScroll.animateScrollTo(pathScroll.maxValue) }
    // Faint blush-to-light-blue tint across the bar, Craft's pink and blue.
    val barBrush = androidx.compose.ui.graphics.Brush.horizontalGradient(
        listOf(if (c.dark) c.page else c.blush.copy(alpha = 0.7f), if (c.dark) c.page else c.skyWash.copy(alpha = 0.7f)))
    Column(Modifier.fillMaxWidth().background(c.page).background(barBrush)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onToggleSidebar != null) IconButton(onClick = onToggleSidebar) {
                Icon(Icons.Outlined.ViewSidebar, if (sidebarVisible) "Hide sidebar" else "Show sidebar",
                    tint = if (sidebarVisible) c.accent else c.text, modifier = Modifier.size(23.dp))
            }
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBackIosNew, "Back", tint = c.text, modifier = Modifier.size(22.dp))
            } else if (onToggleSidebar == null) Spacer(Modifier.width(12.dp))
            // The path scrolls sideways; tap any part to go there.
            Row(
                Modifier.weight(1f).padding(horizontal = 4.dp).horizontalScroll(pathScroll),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                crumbs.forEachIndexed { i, cr ->
                    if (i > 0) Text("/", color = c.tertiary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 5.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = cr.onClick).padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (cr.folder) { Icon(Icons.Outlined.Folder, null, tint = c.secondary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)) }
                        Text(cr.label, color = if (i == crumbs.lastIndex) c.text else c.secondary, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                    }
                }
            }
            SyncIcon(pending, problem)
            IconButton(onClick = onShare) { Icon(Icons.Outlined.IosShare, "Share", tint = c.text, modifier = Modifier.size(23.dp)) }
            Box {
                IconButton(onClick = onMenu) {
                    Box(Modifier.size(25.dp).border(1.6.dp, c.text, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MoreHoriz, "More", tint = c.text, modifier = Modifier.size(17.dp))
                    }
                }
                menu()
            }
        }
        HorizontalDivider(color = c.separator, thickness = 0.5.dp)
    }
}

/** Bar shown while blocks are selected. */
@Composable
private fun SelectTopBar(count: Int, onSelectAll: () -> Unit, onDone: () -> Unit) {
    val c = Q.c
    Column(Modifier.fillMaxWidth().background(c.page)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onSelectAll) { Text("Select All", color = c.accent, fontSize = 16.sp) }
            Text("$count selected", color = c.secondary, fontSize = 15.sp, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("Done", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(c.accent).clickable(onClick = onDone)
                    .padding(horizontal = 16.dp, vertical = 8.dp))
        }
        HorizontalDivider(color = c.separator, thickness = 0.5.dp)
    }
}

/** Action tiles for selected blocks: Group first, then lists and indent, as one row. */
@Composable
private fun SelectToolbar(
    modifier: Modifier,
    singlePage: Node?,
    todo: Boolean,
    bullets: Boolean,
    numbers: Boolean,
    canOutdent: Boolean,
    onAddContent: (() -> Unit)?,
    onGroup: () -> Unit,
    onUngroup: (Node) -> Unit,
    onTodo: () -> Unit,
    onBullets: () -> Unit,
    onNumbers: () -> Unit,
    onOutdent: () -> Unit,
    onIndent: () -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = Q.c
    val blue = c.accent
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp)
            .shadow(12.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
            .background(if (c.dark) Color(0xFF2A2A2E) else Color.White)
            .horizontalScroll(rememberScrollState()).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Craft's "+ Content": add content inside the selected line. First, as in Craft.
        if (onAddContent != null) Tile(null, Icons.Filled.Add, "+ Content", blue, onClick = onAddContent)
        if (singlePage != null) Tile(null, Icons.Outlined.FilterNone, "Ungroup", Color(0xFF16A394)) { onUngroup(singlePage) }
        else Tile(null, Icons.Outlined.FilterNone, "Group", Color(0xFF16A394), onClick = onGroup)
        Tile(null, Icons.AutoMirrored.Filled.FormatListBulleted, "Bullets", blue, active = bullets, onClick = onBullets)
        Tile(null, Icons.Filled.FormatListNumbered, "Numbers", blue, active = numbers, onClick = onNumbers)
        Tile(null, Icons.AutoMirrored.Filled.FormatIndentDecrease, "Outdent", blue, enabled = canOutdent, onClick = onOutdent)
        Tile(null, Icons.AutoMirrored.Filled.FormatIndentIncrease, "Indent", blue, onClick = onIndent)
        Tile(null, Icons.Outlined.CheckBoxOutlineBlank, "To-do", Color(0xFF2E9D4A), active = todo, onClick = onTodo)
        Tile(null, Icons.Outlined.ContentCut, "Cut", Color(0xFF5B6B85), onClick = onCut)
        Tile(null, Icons.Outlined.ContentCopy, "Copy", Color(0xFF5B6B85), onClick = onCopy)
        Tile(null, Icons.Outlined.Delete, "Delete", Color(0xFFE5484D), onClick = onDelete)
    }
}

@Composable
private fun Tile(
    text: String?, icon: ImageVector?, label: String, tint: Color,
    active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) {
    val c = Q.c
    val t = if (enabled) tint else c.tertiary
    Column(
        Modifier.size(width = 62.dp, height = 60.dp).clip(RoundedCornerShape(14.dp))
            .background(t.copy(alpha = if (active) (if (c.dark) 0.45f else 0.26f) else (if (c.dark) 0.20f else 0.09f)))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (text != null) Text(text, color = t, fontSize = 21.sp, fontWeight = FontWeight.Medium)
        if (icon != null) Icon(icon, null, tint = t, modifier = Modifier.size(24.dp))
        Text(label, color = t, fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/** White rounded popup menu like Craft's, instead of the tinted Material one. */
@Composable
private fun CraftMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = Q.c
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp), containerColor = c.card,
        shadowElevation = 14.dp, tonalElevation = 0.dp,
        modifier = Modifier.widthIn(min = 230.dp),
        content = content,
    )
}

@Composable
private fun CraftMenuItem(label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val c = Q.c
    DropdownMenuItem(
        text = { Text(label, fontSize = 17.sp, color = when { danger -> Color(0xFFE5484D); enabled -> c.text; else -> c.tertiary }) },
        onClick = onClick, enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 2.dp),
    )
}

@Composable
private fun CraftMenuDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), color = Q.c.separator, thickness = 0.5.dp)
}

@Composable
private fun FloatingPill(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val c = Q.c
    Row(
        Modifier.shadow(10.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
            .background(if (c.dark) Color(0xFF2A2A2E) else Color.White).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
private fun PillIcon(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Q.c
    Box(
        Modifier.size(42.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (enabled) c.text else c.tertiary, modifier = Modifier.size(25.dp)) }
}

/**
 * Craft's page panel: document header, then Outline, To-dos, Attachments and Find tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocSheet(
    vm: DocViewModel,
    root: Node,
    tab: SheetTab,
    onTab: (SheetTab) -> Unit,
    onClose: () -> Unit,
    onGoTo: (pageId: String, blockId: String) -> Unit,
    onPickFind: (Int) -> Unit,
) {
    val c = Q.c
    val doc by vm.doc.collectAsState()
    val sheetBg = if (c.dark) Color(0xFF1C1C1E) else Color(0xFFF4F4F6)
    ModalBottomSheet(onDismissRequest = onClose, containerColor = sheetBg) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f).padding(horizontal = 18.dp)) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                PageThumb(root, vm, 34, 44)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(CraftMd.plain(CraftMd.parse(root).body).ifBlank { "Untitled" }, fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("In ${vm.spaceName}" + (doc?.serverModifiedAt?.let { " • " + com.xs.quire.ui.common.friendlyDate(it) } ?: ""),
                        fontSize = 14.sp, color = c.secondary, maxLines = 1)
                }
                Box(Modifier.size(30.dp).clip(CircleShape).background(c.tertiary.copy(alpha = 0.5f)).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            // Segmented tabs
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp))
                    .background(if (c.dark) Color(0xFF2C2C30) else Color(0xFFE6E6EB)).padding(3.dp)
            ) {
                listOf(
                    SheetTab.Outline to Icons.AutoMirrored.Filled.FormatListBulleted,
                    SheetTab.Tasks to Icons.Outlined.CheckCircle,
                    SheetTab.Attachments to Icons.Outlined.AttachFile,
                    SheetTab.Find to Icons.Filled.Search,
                ).forEach { (t, icon) ->
                    val sel = t == tab
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp))
                            .background(if (sel) (if (c.dark) Color(0xFF48484E) else Color.White) else Color.Transparent)
                            .clickable { onTab(t) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, t.name, tint = if (sel) c.text else c.secondary, modifier = Modifier.size(22.dp)) }
                }
            }
            Spacer(Modifier.height(14.dp))
            when (tab) {
                SheetTab.Find -> FindTab(vm, onPickFind)
                SheetTab.Outline -> {
                    val items = remember(vm.version) { vm.outline() }
                    EntryList(items, "No headings or sub-pages yet.") { e ->
                        Row(Modifier.fillMaxWidth().clickable { onGoTo(e.pageId, e.node.id) }
                            .padding(start = (e.level * 16).dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (e.node.isPage) { PageThumb(e.node, vm, 18, 24); Spacer(Modifier.width(10.dp)) }
                            Text(CraftMd.plainBlock(e.node).ifBlank { "Untitled" }, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontSize = 16.sp, fontWeight = if (e.node.textStyle in setOf("h1", "h2")) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                SheetTab.Tasks -> {
                    val items = remember(vm.version) { vm.tasks() }
                    EntryList(items, "No to-dos in this document.") { e ->
                        Row(Modifier.fillMaxWidth().clickable { onGoTo(e.pageId, e.node.id) }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val done = e.node.taskDone
                            Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(if (done) c.accent else Color.Transparent)
                                .border(1.5.dp, if (done) c.accent else c.tertiary, RoundedCornerShape(6.dp))
                                .clickable { vm.toggleTask(e.node) }, contentAlignment = Alignment.Center) {
                                if (done) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                            Text(CraftMd.plainBlock(e.node).ifBlank { "To-do" }, color = if (done) c.secondary else c.text, fontSize = 16.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                SheetTab.Attachments -> {
                    val items = remember(vm.version) { vm.attachments() }
                    EntryList(items, "No images or files in this document.") { e ->
                        Row(Modifier.fillMaxWidth().clickable { onGoTo(e.pageId, e.node.id) }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (e.node.type == "image") {
                                CraftImage(e.node.url, vm, androidx.compose.ui.layout.ContentScale.Crop,
                                    Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(c.code))
                            } else {
                                Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(c.code), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.AttachFile, null, tint = c.accent)
                                }
                            }
                            Text(if (e.node.type == "image") "Image" else e.node.str("fileName") ?: "File", color = c.text, fontSize = 16.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryList(items: List<DocViewModel.Entry>, empty: String, row: @Composable (DocViewModel.Entry) -> Unit) {
    val c = Q.c
    if (items.isEmpty()) { Text(empty, color = c.secondary, modifier = Modifier.padding(top = 10.dp)); return }
    LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).padding(horizontal = 14.dp)) {
        itemsIndexed(items) { i, e ->
            row(e)
            if (i < items.lastIndex) HorizontalDivider(color = c.separator, thickness = 0.5.dp)
        }
    }
}

@Composable
private fun FindTab(vm: DocViewModel, onPick: (Int) -> Unit) {
    val c = Q.c
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Find", color = c.secondary, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (vm.findQuery.isNotBlank()) Text("${vm.findMatches.size} result${if (vm.findMatches.size == 1) "" else "s"}",
            color = c.secondary, fontSize = 14.sp)
    }
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(c.card)
            .border(1.dp, c.separator, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = vm.findQuery, onValueChange = vm::updateFind, singleLine = true,
            textStyle = TextStyle(fontSize = 17.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.weight(1f).padding(start = 10.dp).focusRequester(fr),
            decorationBox = { inner -> if (vm.findQuery.isEmpty()) Text("Find text on page", color = c.tertiary, fontSize = 17.sp); inner() },
        )
        if (vm.findQuery.isNotEmpty()) Icon(Icons.Filled.Close, "Clear", tint = c.secondary,
            modifier = Modifier.size(20.dp).clickable { vm.updateFind("") })
    }
    Spacer(Modifier.height(12.dp))
    val root = vm.root ?: return
    val matches = vm.findMatches
    if (matches.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card)) {
            itemsIndexed(matches) { i, (pg, blk) ->
                val n = root.find(blk)
                val text = n?.let { CraftMd.plainBlock(it) } ?: ""
                val where = if (pg == root.id) null else root.find(pg)?.let { CraftMd.plain(CraftMd.parse(it).body) }
                Column(Modifier.fillMaxWidth().clickable { onPick(i) }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(androidx.compose.ui.text.AnnotatedString(findSnippet(text, vm.findQuery)).withTerm(vm.findQuery, c.highlight),
                        color = c.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (where != null) Text("in $where", color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (i < matches.lastIndex) HorizontalDivider(Modifier.padding(start = 14.dp), color = c.separator, thickness = 0.5.dp)
            }
        }
    }
}

private fun findSnippet(text: String, q: String): String {
    val i = text.lowercase().indexOf(q.trim().lowercase())
    return if (i > 50) "…" + text.substring(i - 30) else text
}

private fun shareText(ctx: Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(send, "Share page").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun TitleField(vm: DocViewModel, page: Node) {
    val c = Q.c
    val body = CraftMd.parse(page).body
    var text by remember(page.id) { mutableStateOf(body) }
    LaunchedEffect(body) { if (body != text) text = body }
    BasicTextField(
        value = text,
        onValueChange = { v -> text = v.replace("\n", ""); vm.setTitle(page, text) },
        textStyle = TextStyle(fontSize = dsp(26f), lineHeight = dsp(32f), fontWeight = FontWeight.Bold, color = c.text, fontFamily = Q.body),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        decorationBox = { inner ->
            if (text.isEmpty()) Text("Untitled", fontSize = dsp(26f), fontWeight = FontWeight.Bold, color = c.tertiary)
            inner()
        },
    )
}

@Composable
private fun SyncIcon(pending: Boolean, problem: Boolean) {
    val c = Q.c
    val (icon, tint) = when {
        problem -> Icons.Filled.Warning to c.warning
        pending -> Icons.Filled.CloudUpload to c.secondary
        else -> Icons.Filled.CloudDone to c.tertiary
    }
    Icon(icon, null, tint = tint, modifier = Modifier.padding(horizontal = 6.dp).size(20.dp))
}

@Composable
private fun Banner(text: String, a: Pair<String, () -> Unit>, b: Pair<String, () -> Unit>) {
    val c = Q.c
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(c.warning.copy(alpha = 0.14f)).padding(14.dp)
    ) {
        Text(text, color = c.text, fontSize = 14.sp, lineHeight = 19.sp)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = a.second) { Text(a.first, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = b.second) { Text(b.first) }
        }
    }
}

/** Craft's keyboard bar: style, indent, lists, inline formats, image, sub-page. */
@Composable
private fun EditorBar(
    onAdd: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onStyle: () -> Unit,
    onIndent: () -> Unit,
    onOutdent: () -> Unit,
    onBullet: () -> Unit,
    onTask: () -> Unit,
    onWrap: (String, String) -> Unit,
    onImage: () -> Unit,
    onSubPage: () -> Unit,
    onDone: () -> Unit,
) {
    val c = Q.c
    Column(Modifier.fillMaxWidth().background(c.grouped).imePadding().navigationBarsPadding()) {
        HorizontalDivider(color = c.separator, thickness = 0.5.dp)
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                // Craft's "+": add a block under this line.
                IconButton(onClick = onAdd) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, "Add block below", tint = c.page, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(onClick = onUndo, enabled = canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (canUndo) c.text else c.tertiary, modifier = Modifier.size(22.dp))
                }
                IconButton(onClick = onRedo, enabled = canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (canRedo) c.text else c.tertiary, modifier = Modifier.size(22.dp))
                }
                BarButton(Icons.Outlined.TextFields, "Style", onStyle)
                BarButton(Icons.AutoMirrored.Filled.FormatIndentIncrease, "Indent", onIndent)
                BarButton(Icons.AutoMirrored.Filled.FormatIndentDecrease, "Outdent", onOutdent)
                BarButton(Icons.AutoMirrored.Filled.FormatListBulleted, "Bullet list", onBullet)
                BarButton(Icons.Filled.CheckBox, "To-do", onTask)
                BarButton(Icons.Filled.FormatBold, "Bold") { onWrap("**", "**") }
                BarButton(Icons.Filled.FormatItalic, "Italic") { onWrap("*", "*") }
                BarButton(Icons.Filled.FormatStrikethrough, "Strikethrough") { onWrap("~~", "~~") }
                BarButton(Icons.Outlined.BorderColor, "Highlight") { onWrap("==", "==") }
                BarButton(Icons.Filled.Code, "Code") { onWrap("`", "`") }
                BarButton(Icons.Outlined.Image, "Image", onImage)
                BarButton(Icons.AutoMirrored.Outlined.NoteAdd, "Sub-page", onSubPage)
            }
            BarButton(Icons.Filled.KeyboardHide, "Done", onDone)
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, label, tint = Q.c.text, modifier = Modifier.size(22.dp)) }
}

/**
 * Craft's "Aa" style panel. It doesn't cover or dim the page: each tap restyles [targets]
 * (the selected blocks, or the block being typed in) and the change shows right away.
 */
@Composable
private fun StylePanel(
    vm: DocViewModel,
    targets: () -> List<Node>,
    onClose: () -> Unit,
    floating: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Q.c
    check(vm.version >= 0) // redraw whenever the blocks change
    val text = targets().filter { it.isEditableText }
    fun all(pred: (Node) -> Boolean) = text.isNotEmpty() && text.all(pred)
    var more by remember { mutableStateOf(false) }
    val panelBg = if (c.dark) Color(0xFF242428) else Color.White
    val outer = if (floating) modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 10.dp)
        .shadow(14.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
        else modifier.fillMaxWidth().background(c.grouped).padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
    Column(outer.background(panelBg).padding(horizontal = 10.dp, vertical = 6.dp)) {
        // Handle: tap to close.
        Box(Modifier.fillMaxWidth().height(16.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 34.dp, height = 4.dp).clip(CircleShape).background(c.tertiary))
        }
        PanelRow {
            PanelSeg("Heading", all { it.textStyle == "h3" }) { vm.styleNodes(targets(), "h3") }
            PanelSeg("Body", all { !it.isPage && (it.textStyle == null || it.textStyle == "body") }) { vm.styleNodes(targets(), "body") }
            PanelSeg("Page", all { it.isPage }, icon = Icons.Outlined.Description) { vm.toPages(targets()) }
            PanelSeg("More…", more) { more = !more }
        }
        if (more) PanelRow {
            PanelSeg("Title", all { it.textStyle == "h1" }) { vm.styleNodes(targets(), "h1") }
            PanelSeg("Subtitle", all { it.textStyle == "h2" }) { vm.styleNodes(targets(), "h2") }
            PanelSeg("Strong", all { it.textStyle == "h4" }) { vm.styleNodes(targets(), "h4") }
            PanelSeg("Caption", all { it.textStyle == "caption" }) { vm.styleNodes(targets(), "caption") }
        }
        PanelRow {
            PanelIcon(Icons.Outlined.CheckBoxOutlineBlank, "To-do", all { it.listStyle == "task" }) { vm.listNodes(targets(), "task") }
            PanelIcon(Icons.AutoMirrored.Filled.FormatListBulleted, "Bullets", all { it.listStyle == "bullet" }) { vm.listNodes(targets(), "bullet") }
            PanelIcon(Icons.Filled.FormatListNumbered, "Numbers", all { it.listStyle == "numbered" }) { vm.listNodes(targets(), "numbered") }
            PanelIcon(Icons.AutoMirrored.Filled.FormatIndentDecrease, "Outdent", false, enabled = text.any { it.indent > 0 }) { vm.indentNodes(targets(), -1) }
            PanelIcon(Icons.AutoMirrored.Filled.FormatIndentIncrease, "Indent", false) { vm.indentNodes(targets(), 1) }
        }
        PanelRow {
            PanelSeg("▍ Focus", all { it.isQuote }) { vm.decoNodes(targets(), "quote") }
            PanelSeg("Block", all { it.isCallout }) { vm.decoNodes(targets(), "callout") }
        }
    }
}

@Composable
private fun PanelRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PanelSeg(
    label: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit,
) {
    val c = Q.c
    val selBg = c.chosen
    Row(
        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) selBg else Color.Transparent).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = c.text, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)) }
        Text(label, color = c.text, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PanelIcon(
    icon: ImageVector, label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit,
) {
    val c = Q.c
    val selBg = c.chosen
    Box(
        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) selBg else Color.Transparent).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (enabled) c.text else c.tertiary, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Chip(label: String, selected: Boolean, size: Int, bold: Boolean = false, onClick: () -> Unit) {
    val c = Q.c
    Text(
        label, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        color = if (selected) Color.White else c.text, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (selected) c.accent else c.card)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun BlockMenu(
    n: Node, onDismiss: () -> Unit, onDelete: () -> Unit, onAddBlock: () -> Unit, onAddPage: () -> Unit, onAddImage: () -> Unit,
    onCopy: () -> Unit, onOpen: (() -> Unit)?, editable: Boolean, onEdit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(CraftMd.plainBlock(n).take(60).ifBlank { n.type.replaceFirstChar { it.uppercase() } }, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp) },
        text = {
            Column {
                if (onOpen != null) MenuLine("Open", onOpen)
                if (editable && n.type == "text") MenuLine("Edit", onEdit)
                MenuLine("Add block below…", onAddBlock)
                MenuLine("Add sub-page below", onAddPage)
                MenuLine("Add image below", onAddImage)
                MenuLine("Copy text", onCopy)
                MenuLine("Delete", onDelete, danger = true)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** What Craft's "+" can add under a line. */
private class AddKind(val kind: String, val label: String, val icon: ImageVector)

private val addBlockKinds = listOf(
    AddKind("text", "Text", Icons.Outlined.TextFields),
    AddKind("heading", "Heading", Icons.Filled.Title),
    AddKind("task", "To-do", Icons.Outlined.CheckBoxOutlineBlank),
    AddKind("bullet", "Bullet list", Icons.AutoMirrored.Filled.FormatListBulleted),
    AddKind("numbered", "Numbered list", Icons.Filled.FormatListNumbered),
    AddKind("quote", "Focus", Icons.Filled.FormatQuote),
    AddKind("callout", "Block", Icons.Outlined.CropSquare),
    AddKind("page", "Sub-page", Icons.AutoMirrored.Outlined.NoteAdd),
    AddKind("image", "Image", Icons.Outlined.Image),
)

/** The add-block panel over the keyboard: one tap adds that kind of block under the current line. */
@Composable
private fun AddBlockPanel(onPick: (String) -> Unit, onClose: () -> Unit) {
    val c = Q.c
    val panelBg = if (c.dark) Color(0xFF242428) else Color.White
    Column(
        Modifier.fillMaxWidth().background(c.grouped).padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp)).background(panelBg).padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(16.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 34.dp, height = 4.dp).clip(CircleShape).background(c.tertiary))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            addBlockKinds.forEach { k ->
                Column(
                    Modifier.width(72.dp).clip(RoundedCornerShape(12.dp)).clickable { onPick(k.kind) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(c.chosen), contentAlignment = Alignment.Center) {
                        Icon(k.icon, null, tint = c.text, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(k.label, color = c.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MenuLine(label: String, onClick: () -> Unit, danger: Boolean = false) {
    Text(label, color = if (danger) Color(0xFFE5484D) else Q.c.text, fontSize = 17.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp))
}

@Composable
private fun ImageViewer(url: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            AsyncImage(model = if (url.startsWith("file://")) File(url.removePrefix("file://")) else url,
                contentDescription = null, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun handleInternalLink(vm: DocViewModel, url: String, onOpenPage: (Node) -> Unit, ctx: Context) {
    if (url.startsWith("block://")) {
        val id = url.removePrefix("block://")
        val target = vm.root?.find(id)
        if (target != null && target.isPage) onOpenPage(target)
        else Toast.makeText(ctx, "That link points to another document. Open it from search.", Toast.LENGTH_SHORT).show()
    }
}

private fun pageAsText(page: Node): String = buildString {
    appendLine(CraftMd.plain(CraftMd.parse(page).body))
    appendLine()
    page.children.forEach { b ->
        val t = CraftMd.plainBlock(b)
        val pre = "  ".repeat(b.indent) + when (b.listStyle) { "bullet" -> "• "; "task" -> if (b.taskDone) "☑ " else "☐ "; "numbered" -> "- "; else -> "" }
        appendLine(pre + t)
    }
}

private fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Quire", text))
}
