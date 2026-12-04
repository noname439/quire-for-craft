package com.xs.quire.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xs.quire.data.db.DocEntity
import com.xs.quire.data.db.FolderEntity
import com.xs.quire.ui.common.Group
import com.xs.quire.ui.common.GroupRow
import com.xs.quire.ui.common.LargeTitle
import com.xs.quire.ui.common.SectionHeader
import com.xs.quire.ui.common.TopBar
import com.xs.quire.ui.common.agoText
import com.xs.quire.ui.common.friendlyDate
import com.xs.quire.ui.theme.Q
import com.xs.quire.ui.theme.wash
import com.xs.quire.ui.theme.velvet
import kotlinx.coroutines.launch

/** Built-in places, shown as "folders" with fixed ids. */
object Places {
    const val ALL = "@all"
    const val UNSORTED = "@unsorted"
    const val DAILY = "@daily_notes"
    const val TEMPLATES = "@templates"
    const val RECENT = "@recent"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: LibraryViewModel,
    onOpenFolder: (String) -> Unit,
    onOpenDoc: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    val c = Q.c
    val folders by vm.folders.collectAsState()
    val docs by vm.docs.collectAsState()
    val sync by vm.sync.collectAsState()
    val pending by vm.pendingEdits.collectAsState()
    val last by vm.lastSync.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    var newDoc by remember { mutableStateOf(false) }

    val userFolders = folders.filter { it.id !in setOf("unsorted", "trash", "templates", "daily_notes") }
    val byParent = userFolders.groupBy { it.parentId }
    val recent = docs.filter { it.lastOpenedAt > 0 }.sortedByDescending { it.lastOpenedAt }.take(5)
    val problems = docs.filter { it.conflict || it.syncError != null }

    Box(Modifier.fillMaxSize().background(c.wash)) {
        PullToRefreshBox(isRefreshing = sync.running, onRefresh = { vm.syncNow() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 140.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { vm.syncNow() }) {
                            if (sync.running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                            else Icon(Icons.Filled.Sync, "Sync", tint = c.accent)
                        }
                        IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings", tint = c.accent) }
                    }
                    LargeTitle(vm.prefs.spaceName ?: "Craft")
                    SearchPill(onSearch)
                }
                if (problems.isNotEmpty()) {
                    item { SectionHeader("Needs attention") }
                    item {
                        Group {
                            problems.forEachIndexed { i, d ->
                                GroupRow(d.title, icon = Icons.Outlined.Warning, iconTint = c.warning,
                                    subtitle = if (d.conflict) "Changed in Craft and here" else d.syncError,
                                    showDivider = i < problems.lastIndex) { onOpenDoc(d.id) }
                            }
                        }
                    }
                }
                item { SectionHeader("Library") }
                item {
                    Group {
                        GroupRow("All Documents", icon = Icons.AutoMirrored.Outlined.LibraryBooks, trailing = docs.count { it.location != "templates" }.toString()) { onOpenFolder(Places.ALL) }
                        GroupRow("Unsorted", icon = Icons.Outlined.Inbox, trailing = docs.count { it.location == "unsorted" }.toString()) { onOpenFolder(Places.UNSORTED) }
                        GroupRow("Daily Notes", icon = Icons.Outlined.CalendarMonth, trailing = docs.count { it.location == "daily_notes" }.toString()) { onOpenFolder(Places.DAILY) }
                        val t = docs.count { it.location == "templates" }
                        GroupRow("Templates", icon = Icons.Outlined.DashboardCustomize, trailing = t.toString(), showDivider = false) { onOpenFolder(Places.TEMPLATES) }
                    }
                }
                if (userFolders.isNotEmpty()) {
                    item { SectionHeader("Folders") }
                    item {
                        Group {
                            val rows = mutableListOf<Pair<FolderEntity, Int>>()
                            fun walk(parent: String?, depth: Int) {
                                byParent[parent].orEmpty().forEach { f ->
                                    rows += f to depth
                                    if (f.id in expanded) walk(f.id, depth + 1)
                                }
                            }
                            walk(null, 0)
                            rows.forEachIndexed { i, (f, depth) ->
                                val hasKids = byParent[f.id].orEmpty().isNotEmpty()
                                GroupRow(
                                    f.name, icon = Icons.Outlined.Folder, indent = depth,
                                    trailing = docs.count { it.folderId == f.id }.toString(),
                                    showDivider = i < rows.lastIndex,
                                    leading = {
                                        Box(Modifier.size(22.dp).clip(CircleShape).clickable(enabled = hasKids) {
                                            expanded = if (f.id in expanded) expanded - f.id else expanded + f.id
                                        }, contentAlignment = Alignment.Center) {
                                            if (hasKids) Icon(if (f.id in expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                                        }
                                        Spacer(Modifier.size(4.dp))
                                    },
                                ) { onOpenFolder(f.id) }
                            }
                        }
                    }
                }
                if (recent.isNotEmpty()) {
                    item { SectionHeader("Recently opened") }
                    item {
                        Group {
                            recent.forEachIndexed { i, d ->
                                GroupRow(d.title, icon = Icons.Outlined.History, iconTint = c.secondary, showDivider = i < recent.lastIndex) { onOpenDoc(d.id) }
                            }
                        }
                    }
                }
                item {
                    val status = when {
                        sync.running -> sync.message + if (sync.total > 0) " (${sync.done}/${sync.total})" else ""
                        sync.lastError != null -> sync.lastError!! + " · last synced ${agoText(last)}"
                        else -> "Synced ${agoText(last)}"
                    }
                    Text(
                        status + if (pending > 0) " · $pending edit${if (pending == 1) "" else "s"} waiting to send" else "",
                        color = c.secondary, fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 18.dp),
                    )
                }
            }
        }
        NewDocButton(Modifier.align(Alignment.BottomEnd)) { newDoc = true }
    }

    if (newDoc) NewDocDialog(vm, folderId = null, onDismiss = { newDoc = false }, onCreated = { newDoc = false; onOpenDoc(it) })
}

@Composable
fun SearchPill(onClick: () -> Unit) {
    val c = Q.c
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (c.dark) c.card else Color.White.copy(alpha = 0.85f)).clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(20.dp))
        Text("Search all documents", color = c.secondary, fontSize = 17.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
fun NewDocButton(modifier: Modifier, onClick: () -> Unit) {
    val c = Q.c
    Box(
        modifier.navigationBarsPadding().padding(22.dp).size(58.dp).shadow(8.dp, CircleShape).clip(CircleShape)
            .background(c.velvet).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Add, "New document", tint = Color.White, modifier = Modifier.size(28.dp)) }
}

@Composable
fun NewDocDialog(vm: LibraryViewModel, folderId: String?, onDismiss: () -> Unit, onCreated: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New document") },
        text = { OutlinedTextField(title, { title = it }, singleLine = true, placeholder = { Text("Title") }) },
        confirmButton = { TextButton(onClick = { scope.launch { onCreated(vm.newDocument(title, folderId)) } }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun FolderScreen(
    vm: LibraryViewModel,
    folderId: String,
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenDoc: (String) -> Unit,
) {
    val c = Q.c
    val folders by vm.folders.collectAsState()
    val docs by vm.docs.collectAsState()
    var newDoc by remember { mutableStateOf(false) }
    val folder = folders.firstOrNull { it.id == folderId }
    val title = when (folderId) {
        Places.ALL -> "All Documents"; Places.UNSORTED -> "Unsorted"; Places.DAILY -> "Daily Notes"
        Places.TEMPLATES -> "Templates"; else -> folder?.name ?: "Folder"
    }
    val subfolders = folders.filter { it.parentId == folderId }
    val list: List<DocEntity> = when (folderId) {
        Places.ALL -> docs.filter { it.location != "templates" }
        Places.UNSORTED -> docs.filter { it.location == "unsorted" }
        Places.DAILY -> docs.filter { it.location == "daily_notes" }.sortedByDescending { it.title }
        Places.TEMPLATES -> docs.filter { it.location == "templates" }
        else -> docs.filter { it.folderId == folderId }
    }.let { l -> if (folderId == Places.DAILY) l else l.sortedByDescending { it.serverModifiedAt ?: "9" } }
    val canCreate = folderId == Places.UNSORTED || folderId == Places.ALL || folder != null

    Box(Modifier.fillMaxSize().background(c.wash)) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Home", onBack)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 140.dp)) {
                item { LargeTitle(title) }
                if (subfolders.isNotEmpty()) {
                    item { SectionHeader("Folders") }
                    item {
                        Group {
                            subfolders.forEachIndexed { i, f ->
                                GroupRow(f.name, icon = Icons.Outlined.Folder, trailing = docs.count { it.folderId == f.id }.toString(),
                                    showDivider = i < subfolders.lastIndex) { onOpenFolder(f.id) }
                            }
                        }
                    }
                }
                item { SectionHeader("${list.size} document${if (list.size == 1) "" else "s"}") }
                if (list.isEmpty()) item {
                    Text("Nothing here yet.", color = c.secondary, modifier = Modifier.padding(horizontal = 36.dp))
                } else item {
                    Group {
                        list.forEachIndexed { i, d -> DocRow(d, i < list.lastIndex) { onOpenDoc(d.id) } }
                    }
                }
            }
        }
        if (canCreate) NewDocButton(Modifier.align(Alignment.BottomEnd)) { newDoc = true }
    }
    if (newDoc) NewDocDialog(vm, folderId = folder?.id, onDismiss = { newDoc = false }, onCreated = { newDoc = false; onOpenDoc(it) })
}

@Composable
fun DocRow(d: DocEntity, divider: Boolean, onClick: () -> Unit) {
    val c = Q.c
    GroupRow(
        title = d.title,
        icon = Icons.Outlined.Description,
        subtitle = d.preview.ifBlank { if (d.baseModifiedAt == null && !d.hasLocalEdits) "Not downloaded yet" else "" },
        showDivider = divider,
        chevron = false,
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(friendlyDate(d.serverModifiedAt), fontSize = 13.sp, color = c.secondary)
                when {
                    d.conflict || d.syncError != null -> Icon(Icons.Outlined.Warning, null, tint = c.warning, modifier = Modifier.size(16.dp))
                    d.hasLocalEdits -> Icon(Icons.Outlined.CloudUpload, null, tint = c.secondary, modifier = Modifier.size(16.dp))
                }
            }
        },
        onClick = onClick,
    )
}

@Composable
fun SearchScreen(vm: LibraryViewModel, onBack: () -> Unit, onHit: (docId: String, pageId: String, blockId: String) -> Unit) {
    val c = Q.c
    val q by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Only pop the keyboard for a fresh search, not when coming back to the results.
    androidx.compose.runtime.LaunchedEffect(Unit) { if (vm.query.value.isBlank()) runCatching { fr.requestFocus() } }

    Column(Modifier.fillMaxSize().background(c.wash)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (c.dark) c.card else Color.White.copy(alpha = 0.85f)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(20.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = q, onValueChange = vm::search, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, color = c.text),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(c.accent),
                    modifier = Modifier.weight(1f).padding(start = 6.dp).focusRequester(fr),
                    decorationBox = { inner -> if (q.isEmpty()) Text("Search", color = c.secondary, fontSize = 17.sp); inner() },
                )
            }
            TextButton(onClick = onBack) { Text("Cancel", color = c.accent, fontSize = 17.sp) }
        }
        val grouped = results.groupBy { it.docId }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 80.dp)) {
            if (q.isNotBlank() && results.isEmpty()) item {
                Text("No matches in downloaded documents.", color = c.secondary, modifier = Modifier.padding(24.dp))
            }
            grouped.forEach { (docId, hits) ->
                item(key = docId) {
                    Column(Modifier.padding(top = 10.dp)) {
                        Text(hits.first().title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.secondary,
                            modifier = Modifier.padding(start = 36.dp, bottom = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Group {
                            hits.take(8).forEachIndexed { i, h ->
                                Column(Modifier.fillMaxWidth().clickable { onHit(h.docId, h.pageId, h.blockId) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(highlight(snippet(h.text, q), q, c.accent), fontSize = 16.sp, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (h.isTitle) FontWeight.SemiBold else FontWeight.Normal)
                                }
                                if (i < minOf(hits.size, 8) - 1) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 16.dp), color = c.separator, thickness = 0.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun snippet(text: String, q: String): String {
    val term = q.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return text
    val i = text.lowercase().indexOf(term)
    if (i < 60) return text
    return "…" + text.substring(i - 40)
}

private fun highlight(text: String, q: String, color: Color) = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    val lower = text.lowercase()
    q.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }.forEach { t ->
        var i = lower.indexOf(t)
        while (i >= 0) {
            addStyle(androidx.compose.ui.text.SpanStyle(color = color, fontWeight = FontWeight.Bold), i, i + t.length)
            i = lower.indexOf(t, i + t.length)
        }
    }
}
