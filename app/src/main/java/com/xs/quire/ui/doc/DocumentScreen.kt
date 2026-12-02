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
) {
    val vm: DocViewModel = viewModel(key = "doc-$docId")
    LaunchedEffect(docId) { vm.load(docId) }
    var stack by rememberSaveable(docId) { mutableStateOf(listOf(startPageId ?: docId)) }
    var flashBlock by remember(docId) { mutableStateOf(focusBlockId) }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { vm.flush() }

    BackHandler(enabled = stack.size > 1 || vm.focusedId != null || vm.findOpen) {
        when {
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
    // Find in document: jump to the selected match, opening its sub-page if needed.
    LaunchedEffect(vm.findOpen, vm.findIndex, vm.findMatches) {
        if (!vm.findOpen) return@LaunchedEffect
        val (pg, blk) = vm.findMatches.getOrNull(vm.findIndex) ?: return@LaunchedEffect
        if (stack.last() != pg) stack = vm.pagePath(pg)
        flashBlock = blk
    }
    val pageId = stack.last()
    val page = vm.page(pageId) ?: root
    val parentTitle = if (stack.size > 1) vm.page(stack[stack.size - 2])?.let { CraftMd.plain(CraftMd.parse(it).body) } else backLabel

    PageView(
        vm = vm, page = page, version = version,
        backLabel = parentTitle?.ifBlank { "Back" },
        onBack = if (stack.size > 1) ({ vm.clearFocus(); stack = stack.dropLast(1) }) else onBack,
        onOpenPage = { p -> vm.clearFocus(); stack = stack + p.id },
        flashBlock = flashBlock,
        onFlashDone = { flashBlock = null },
        onShowBackups = { onShowBackups(vm.docId) },
        term = if (vm.findOpen) vm.findQuery else searchTerm,
        onOpenFind = {
            vm.openFind(vm.findQuery.ifBlank { searchTerm ?: "" })
            vm.selectFindOnPage(stack.last())
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageView(
    vm: DocViewModel,
    page: Node,
    version: Int,
    backLabel: String?,
    onBack: (() -> Unit)?,
    onOpenPage: (Node) -> Unit,
    flashBlock: String?,
    onFlashDone: () -> Unit,
    onShowBackups: () -> Unit,
    term: String?,
    onOpenFind: () -> Unit,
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
            listState.scrollToItem(i + 2)
            kotlinx.coroutines.delay(1800)
            onFlashDone()
        }
    }

    Column(Modifier.fillMaxSize().background(c.page)) {
        TopBar(backLabel, onBack) {
            IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, "Undo", tint = if (vm.canUndo) c.accent else c.tertiary)
            }
            IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) {
                Icon(Icons.AutoMirrored.Filled.Redo, "Redo", tint = if (vm.canRedo) c.accent else c.tertiary)
            }
            IconButton(onClick = onOpenFind) { Icon(Icons.Filled.Search, "Find in document", tint = c.accent) }
            SyncIcon(doc?.hasLocalEdits == true, doc?.conflict == true || doc?.syncError != null)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreHoriz, null, tint = c.accent) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Add sub-page") }, onClick = { menu = false; onOpenPage(page.find(vm.insertSubPage(page, page.children.lastOrNull())) ?: page) })
                    DropdownMenuItem(text = { Text("Add image") }, onClick = { menu = false; askImage(page.children.lastOrNull()) })
                    DropdownMenuItem(text = { Text("Copy page as text") }, onClick = {
                        menu = false; copyText(ctx, pageAsText(page))
                    })
                    vm.craftWebLink()?.let { link ->
                        DropdownMenuItem(text = { Text("Open in Craft (web)") }, onClick = { menu = false; openUrl(ctx, link) })
                    }
                    DropdownMenuItem(text = { Text("Backups of this document") }, onClick = { menu = false; onShowBackups() })
                }
            }
        }

        if (vm.findOpen) FindBar(vm)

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
                item(key = "title") { TitleField(vm, page) }
                item(key = "gap") { Spacer(Modifier.height(10.dp)) }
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
            EditorBar(
                canUndo = vm.canUndo, canRedo = vm.canRedo,
                onUndo = { vm.undo() }, onRedo = { vm.redo() },
                onStyle = { styleSheet = true },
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

    if (styleSheet) {
        val n = vm.focusedNode()
        if (n == null) styleSheet = false else
        ModalBottomSheet(onDismissRequest = { styleSheet = false }, containerColor = c.grouped) {
            StyleSheet(vm, n)
        }
    }

    blockMenu?.let { n ->
        BlockMenu(
            n = n,
            onDismiss = { blockMenu = null },
            onDelete = {
                blockMenu = null
                if (n.isPage || n.children.isNotEmpty() || n.type == "image") confirmDelete = n else vm.delete(n)
            },
            onAddPage = { blockMenu = null; val id = vm.insertSubPage(page, n); page.find(id)?.let(onOpenPage) },
            onAddImage = { blockMenu = null; askImage(n) },
            onCopy = { blockMenu = null; copyText(ctx, CraftMd.plainBlock(n)) },
            onOpen = if (n.isPage) ({ blockMenu = null; onOpenPage(n) }) else null,
            editable = n.isEditableText,
            onEdit = { blockMenu = null; if (n.type == "text") vm.focus(n) },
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
                        "Craft can restore it from the document's version history; a copy is also kept in Backups at the next sync."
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

@Composable
private fun TitleField(vm: DocViewModel, page: Node) {
    val c = Q.c
    val body = CraftMd.parse(page).body
    var text by remember(page.id) { mutableStateOf(body) }
    LaunchedEffect(body) { if (body != text) text = body }
    BasicTextField(
        value = text,
        onValueChange = { v -> text = v.replace("\n", ""); vm.setTitle(page, text) },
        textStyle = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = c.text, fontFamily = Q.body),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        decorationBox = { inner ->
            if (text.isEmpty()) Text("Untitled", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = c.tertiary)
            inner()
        },
    )
}

/** Find bar under the navigation bar: matches across the whole document, including sub-pages. */
@Composable
private fun FindBar(vm: DocViewModel) {
    val c = Q.c
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().background(c.page).padding(start = 12.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp)).background(c.grouped).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
            BasicTextField(
                value = vm.findQuery, onValueChange = vm::setFindQuery, singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.weight(1f).padding(start = 6.dp).focusRequester(fr),
                decorationBox = { inner -> if (vm.findQuery.isEmpty()) Text("Find in document", color = c.secondary, fontSize = 16.sp); inner() },
            )
            val n = vm.findMatches.size
            Text(if (vm.findQuery.isBlank()) "" else if (n == 0) "0" else "${vm.findIndex + 1}/$n",
                color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
        IconButton(onClick = { vm.moveFind(-1) }) { Icon(Icons.Filled.KeyboardArrowUp, "Previous", tint = c.accent) }
        IconButton(onClick = { vm.moveFind(1) }) { Icon(Icons.Filled.KeyboardArrowDown, "Next", tint = c.accent) }
        TextButton(onClick = { vm.closeFind() }) { Text("Done", color = c.accent) }
    }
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

/** The "Aa" panel. */
@Composable
private fun StyleSheet(vm: DocViewModel, n: Node) {
    val c = Q.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
        Text("Text style", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("h1" to "Title", "h2" to "Subtitle", "h3" to "Heading", "h4" to "Strong", "body" to "Body", "caption" to "Caption")
                .forEach { (k, label) ->
                    val selected = (n.textStyle ?: "body") == k
                    Chip(label, selected, when (k) { "h1" -> 20; "h2" -> 18; "h3" -> 16; "caption" -> 12; else -> 15 },
                        bold = k in setOf("h1", "h2", "h4")) { vm.setTextStyle(n, k) }
                }
        }
        Text("List", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "None", "bullet" to "• Bullet", "numbered" to "1. Numbered", "task" to "☐ To-do").forEach { (k, label) ->
                Chip(label, n.listStyle == k, 15) { vm.setList(n, k) }
            }
        }
        Text("Block", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("▍Focus", n.isQuote, 15) { vm.toggleDecoration(n, "quote") }
            Chip("▢ Block", n.isCallout, 15) { vm.toggleDecoration(n, "callout") }
            Chip("→ Indent", false, 15) { vm.setIndent(n, n.indent + 1) }
            Chip("← Outdent", false, 15) { vm.setIndent(n, n.indent - 1) }
        }
    }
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
    n: Node, onDismiss: () -> Unit, onDelete: () -> Unit, onAddPage: () -> Unit, onAddImage: () -> Unit,
    onCopy: () -> Unit, onOpen: (() -> Unit)?, editable: Boolean, onEdit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(CraftMd.plainBlock(n).take(60).ifBlank { n.type.replaceFirstChar { it.uppercase() } }, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp) },
        text = {
            Column {
                if (onOpen != null) MenuLine("Open", onOpen)
                if (editable && n.type == "text") MenuLine("Edit", onEdit)
                MenuLine("Add sub-page below", onAddPage)
                MenuLine("Add image below", onAddImage)
                MenuLine("Copy text", onCopy)
                MenuLine("Delete", onDelete, danger = true)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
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
