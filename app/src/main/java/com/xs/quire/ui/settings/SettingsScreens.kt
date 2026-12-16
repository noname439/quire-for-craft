package com.xs.quire.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xs.quire.QuireApp
import com.xs.quire.data.CraftApi
import com.xs.quire.data.CraftMd
import com.xs.quire.data.Node
import com.xs.quire.data.Prefs
import com.xs.quire.data.db.BackupEntity
import com.xs.quire.sync.SyncWorker
import com.xs.quire.ui.common.Group
import com.xs.quire.ui.common.GroupRow
import com.xs.quire.ui.common.LargeTitle
import com.xs.quire.ui.common.SectionHeader
import com.xs.quire.ui.common.TopBar
import com.xs.quire.ui.common.agoText
import com.xs.quire.ui.doc.BlockRow
import com.xs.quire.ui.home.LibraryViewModel
import com.xs.quire.ui.theme.Q
import com.xs.quire.ui.theme.wash
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.DateFormat
import java.util.Date

@Composable
fun SetupScreen() {
    val c = Q.c
    val app = LocalContext.current.applicationContext as QuireApp
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().background(c.wash).statusBarsPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp)) {
            Spacer(Modifier.height(36.dp))
            Text("Quire", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = c.text)
            Text("Your Craft documents, fully offline on Android.", fontSize = 17.sp, color = c.secondary)
            Spacer(Modifier.height(26.dp))
            Step(1, "In Craft (on your Mac, iPhone or the web app), open the Imagine tab.")
            Step(2, "Create an API connection with access to All Documents.")
            Step(3, "Copy its link and paste it below. Keep it private: it works like a password.")
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                link, { link = it; error = null }, label = { Text("Craft API link") },
                placeholder = { Text("https://connect.craft.do/links/…") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            if (showKey) OutlinedTextField(
                key, { key = it }, label = { Text("API key (only if Craft gave you one)") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            ) else TextButton(onClick = { showKey = true }) { Text("Craft also gave me an API key") }
            error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val base = Prefs.normalizeLink(link)
                    if (base == null) {
                        error = "That doesn't look like a Craft API link (connect.craft.do/links/…)."
                    } else {
                        busy = true
                        scope.launch {
                            try {
                                val conn = CraftApi(base, key.ifBlank { null }).connection()
                                val space = conn["space"] as? JsonObject
                                app.prefs.apiKey = key.ifBlank { null }
                                app.prefs.spaceId = (space?.get("id") as? JsonPrimitive)?.contentOrNull
                                app.prefs.spaceName = (space?.get("name") as? JsonPrimitive)?.contentOrNull
                                app.prefs.apiBase = base
                                SyncWorker.schedulePeriodic(app)
                                if (app.prefs.autoSync) app.startAutoSync() else app.syncInBackground()
                            } catch (e: Exception) {
                                error = "Couldn't reach Craft with that link: ${e.message ?: e.javaClass.simpleName}"
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                enabled = !busy && link.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent),
            ) {
                if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                else Text("Connect", fontSize = 17.sp)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Quire is an unofficial app. It talks to Craft only through Craft's API, keeps a full copy of your space " +
                    "on this phone, and never deletes documents. Before changing a document it saves Craft's current " +
                    "version as a backup on this phone.",
                fontSize = 13.sp, color = c.secondary, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val c = Q.c
    Row(Modifier.padding(vertical = 5.dp)) {
        Text("$n", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(c.accent).padding(horizontal = 8.dp, vertical = 2.dp))
        Text(text, color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
fun SettingsScreen(vm: LibraryViewModel, look: com.xs.quire.ui.Appearance, onBack: () -> Unit, onBackups: () -> Unit) {
    val serif = look.serif
    val onSerif = look.onSerif
    val c = Q.c
    val app = LocalContext.current.applicationContext as QuireApp
    val scope = rememberCoroutineScope()
    val sync by vm.sync.collectAsState()
    val pending by vm.pendingEdits.collectAsState()
    val last by vm.lastSync.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    val autoSync by app.prefs.autoSyncFlow.collectAsState()

    Column(Modifier.fillMaxSize().background(c.wash)) {
        TopBar("Home", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
            item { LargeTitle("Settings") }
            item { SectionHeader("Craft") }
            item {
                Group {
                    GroupRow(app.prefs.spaceName ?: "Connected space", subtitle = "Connected through the Craft API", chevron = false, onClick = {})
                    GroupRow(
                        if (sync.running) sync.message else "Sync now", icon = Icons.Outlined.CloudSync,
                        subtitle = "Last synced ${agoText(last)}" + (if (pending > 0) " · $pending edits waiting" else "") +
                            (sync.lastError?.let { " · $it" } ?: ""),
                        chevron = false,
                    ) { vm.syncNow() }
                    GroupRow("Sync automatically", icon = Icons.Outlined.Sync, chevron = false, showDivider = false,
                        subtitle = if (autoSync) "On open, every 2 minutes while open, and every 15 minutes in the background"
                            else "Only when you pull to refresh or tap Sync now (and hourly in the background)",
                        trailingContent = {
                            Switch(autoSync, onCheckedChange = { on ->
                                app.prefs.autoSync = on
                                SyncWorker.schedulePeriodic(app)
                                if (on) app.startAutoSync() else app.stopAutoSync()
                            })
                        }) {
                        app.prefs.autoSync = !autoSync
                        SyncWorker.schedulePeriodic(app)
                        if (!autoSync) app.startAutoSync() else app.stopAutoSync()
                    }
                }
            }
            item { SectionHeader("Reading") }
            item {
                Group {
                    GroupRow("Text size", icon = Icons.Outlined.FormatSize, chevron = false,
                        trailingContent = {
                            Row(Modifier.clip(RoundedCornerShape(9.dp)).background(c.grouped).padding(2.dp)) {
                                listOf(0.9f to "S", 1f to "M", 1.12f to "L").forEach { (v, label) ->
                                    val sel = kotlin.math.abs(look.textScale - v) < 0.01f
                                    Text(label, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = c.text,
                                        modifier = Modifier.clip(RoundedCornerShape(7.dp))
                                            .background(if (sel) c.card else Color.Transparent)
                                            .clickable { look.onTextScale(v) }
                                            .padding(horizontal = 14.dp, vertical = 5.dp))
                                }
                            }
                        }) {}
                    GroupRow("Serif font", icon = Icons.Outlined.FontDownload, chevron = false, showDivider = false,
                        trailingContent = { Switch(serif, onCheckedChange = onSerif) }) { onSerif(!serif) }
                }
            }
            item { SectionHeader("Safety") }
            item {
                Group {
                    GroupRow("Backups", icon = Icons.Outlined.Backup, subtitle = "Versions saved before every change Quire sends or receives", showDivider = false, onClick = onBackups)
                }
            }
            item { SectionHeader("Account") }
            item {
                Group {
                    GroupRow("Disconnect and erase this phone's copy", icon = Icons.Outlined.LinkOff, iconTint = Color(0xFFE5484D),
                        chevron = false, showDivider = false) { confirm = true }
                }
            }
            item {
                Text("Quire ${appVersion(app)} · unofficial client using Craft's public API",
                    fontSize = 12.sp, color = c.tertiary, modifier = Modifier.padding(36.dp))
            }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Erase this phone's copy?") },
        text = {
            Text(
                (if (pending > 0) "$pending edits haven't reached Craft yet and will be lost. " else "") +
                    "Your documents in Craft are not affected."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                scope.launch { app.stopAutoSync(); SyncWorker.cancelAll(app); app.repo.clearAll() }
            }) { Text("Erase", color = Color(0xFFE5484D)) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

private fun appVersion(app: QuireApp): String =
    runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "" }.getOrDefault("")

@Composable
fun BackupsScreen(vm: LibraryViewModel, docId: String?, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val c = Q.c
    val list by (if (docId == null) vm.repo.dao.allBackupsFlow() else vm.repo.dao.backupsFlow(docId)).collectAsState(initial = emptyList())
    Column(Modifier.fillMaxSize().background(c.wash)) {
        TopBar("Back", onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 80.dp)) {
            item { LargeTitle("Backups") }
            item {
                Text(
                    "Quire saves Craft's version of a document before sending your edits, and both versions when they clash. " +
                        "The 20 newest per document are kept. Craft's own version history is a second safety net.",
                    fontSize = 14.sp, color = c.secondary, modifier = Modifier.padding(horizontal = 36.dp), lineHeight = 19.sp,
                )
            }
            item { SectionHeader("${list.size} saved") }
            item {
                Group {
                    list.forEachIndexed { i, b ->
                        GroupRow(b.title, subtitle = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(b.createdAt)) +
                            " · " + reasonText(b), showDivider = i < list.lastIndex) { onOpen(b.id) }
                    }
                }
            }
        }
    }
}

private fun reasonText(b: BackupEntity) = when (b.reason) {
    "before-sync" -> "Craft's version before your edits were sent"
    "conflict-server" -> "Craft's version when edits clashed"
    "conflict-local" -> "Your version when edits clashed"
    "discarded-local" -> "Your version before discarding edits"
    "before-pull" -> "This phone's copy before a newer version came from Craft"
    else -> b.reason
}

@Composable
fun BackupViewer(vm: LibraryViewModel, backupId: Long, onBack: () -> Unit, onOpenDoc: (String) -> Unit) {
    val c = Q.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tree by remember { mutableStateOf<Node?>(null) }
    var entity by remember { mutableStateOf<BackupEntity?>(null) }
    LaunchedEffect(backupId) {
        entity = vm.repo.dao.backup(backupId)
        tree = vm.repo.loadBackup(backupId)
    }
    Column(Modifier.fillMaxSize().background(c.page)) {
        TopBar("Backups", onBack)
        val t = tree
        if (t == null) { Text("Loading…", color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                val text = buildString {
                    appendLine(CraftMd.plain(CraftMd.parse(t).body)); appendLine()
                    t.walk { n, _ -> if (n !== t) appendLine("  ".repeat(n.indent) + CraftMd.plainBlock(n)) }
                }
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Backup", text))
                android.widget.Toast.makeText(ctx, "Copied", android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("Copy all text") }
            TextButton(onClick = {
                scope.launch {
                    val d = entity?.let { vm.repo.dao.doc(it.docId) }
                    val id = vm.repo.restoreAsNewDocument(t, (entity?.title ?: "Document") + " (restored)", d?.folderId)
                    SyncWorker.schedulePush(ctx.applicationContext)
                    onOpenDoc(id)
                }
            }) { Text("Restore as new document") }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 80.dp)) {
            item { Text(CraftMd.plain(CraftMd.parse(t).body), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.padding(vertical = 10.dp)) }
            val flat = mutableListOf<Node>()
            t.walk { n, _ -> if (n !== t) flat += n }
            items(flat.size) { i ->
                BlockRow(flat[i], 0, editing = false, vm = null, highlight = false,
                    onOpenPage = {}, onImage = {}, onLongPress = {}, onBlockLink = {})
            }
        }
    }
}
