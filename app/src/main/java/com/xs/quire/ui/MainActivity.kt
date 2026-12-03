package com.xs.quire.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xs.quire.QuireApp
import com.xs.quire.ui.doc.DocumentScreen
import com.xs.quire.ui.home.FolderScreen
import com.xs.quire.ui.home.HomeScreen
import com.xs.quire.ui.home.LibraryViewModel
import com.xs.quire.ui.home.SearchScreen
import com.xs.quire.ui.settings.BackupViewer
import com.xs.quire.ui.settings.BackupsScreen
import com.xs.quire.ui.settings.SettingsScreen
import com.xs.quire.ui.settings.SetupScreen
import com.xs.quire.ui.theme.Q
import com.xs.quire.ui.theme.QuireTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { QuireRoot() }
    }

    override fun onStop() {
        super.onStop()
        // Send anything typed as soon as the app goes to the background.
        val app = application as QuireApp
        if (app.prefs.apiBase != null) com.xs.quire.sync.SyncWorker.schedulePush(app)
    }
}

/** Which document is open, and where in it. */
data class OpenDoc(val docId: String, val pageId: String? = null, val blockId: String? = null, val term: String? = null, val nonce: Long = System.nanoTime())

@Composable
fun QuireRoot() {
    val app = LocalContext.current.applicationContext as QuireApp
    var serif by remember { mutableStateOf(app.prefs.serifFont) }
    var textScale by remember { mutableStateOf(app.prefs.textScale) }
    val apiBase by app.prefs.apiBaseFlow.collectAsState()
    QuireTheme(serif = serif, textScale = textScale) {
        if (apiBase == null) SetupScreen()
        else MainLayout(
            Appearance(serif, { serif = it; app.prefs.serifFont = it }, textScale, { textScale = it; app.prefs.textScale = it })
        )
    }
}

/** Reading settings passed down to Settings. */
data class Appearance(
    val serif: Boolean,
    val onSerif: (Boolean) -> Unit,
    val textScale: Float,
    val onTextScale: (Float) -> Unit,
)

@Composable
private fun MainLayout(look: Appearance) {
    val lib: LibraryViewModel = viewModel()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Unfolded Fold / tablets: a sidebar for the library, the rest for the document.
        val wide = maxWidth >= 720.dp
        val sidebarWidth = (maxWidth * 0.3f).coerceIn(280.dp, 360.dp)
        val nav = rememberNavController()
        var open by remember { mutableStateOf<OpenDoc?>(null) }
        var sidebar by rememberSaveable { mutableStateOf(true) }
        val shownWidth by animateDpAsState(if (sidebar || open == null) sidebarWidth else 0.dp, label = "sidebar")

        // Unfolding while a document is open moves it to the right-hand pane.
        androidx.compose.runtime.LaunchedEffect(wide) {
            val entry = nav.currentBackStackEntry ?: return@LaunchedEffect
            if (wide && entry.destination.route?.startsWith("doc/") == true) {
                val a = entry.arguments
                val id = Uri.decode(a?.getString("id") ?: "")
                nav.popBackStack()
                if (id.isNotEmpty()) open = OpenDoc(id, Uri.decode(a?.getString("page") ?: "").ifBlank { null })
            } else if (!wide) {
                open?.let { d -> open = null; nav.navigate(docRoute(d)) }
            }
        }

        val openDoc: (OpenDoc) -> Unit = { d ->
            if (wide) open = d
            else nav.navigate(docRoute(d))
        }
        val openFolder: (String) -> Unit = { id ->
            if (wide) sidebar = true
            nav.navigate("folder/${Uri.encode(id)}")
        }

        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(shownWidth).fillMaxHeight().clipToBounds()) {
                    // Keep the sidebar its full width and let the edge slide over it, like iPadOS.
                    Box(Modifier.wrapContentWidth(Alignment.End, unbounded = true).width(sidebarWidth).fillMaxHeight()) {
                        LibraryNav(nav, lib, look, openDoc, openFolder)
                    }
                }
                if (shownWidth > 0.dp) VerticalDivider(color = Q.c.separator)
                Box(Modifier.weight(1f).fillMaxHeight().background(Q.c.page)) {
                    val d = open
                    if (d == null) EmptyDetail()
                    else key(d.docId, d.nonce) {
                        DocumentScreen(d.docId, d.pageId, d.blockId, backLabel = null, onBack = null,
                            onShowBackups = { nav.navigate("backups?doc=${Uri.encode(it)}"); sidebar = true }, searchTerm = d.term,
                            sidebarVisible = sidebar, onToggleSidebar = { sidebar = !sidebar }, onOpenFolder = openFolder)
                    }
                }
            }
        } else {
            LibraryNav(nav, lib, look, openDoc, openFolder)
        }
    }
}

private fun docRoute(d: OpenDoc) =
    "doc/${Uri.encode(d.docId)}?page=${Uri.encode(d.pageId ?: "")}&block=${Uri.encode(d.blockId ?: "")}&q=${Uri.encode(d.term ?: "")}"

@Composable
private fun LibraryNav(
    nav: NavHostController,
    lib: LibraryViewModel,
    look: Appearance,
    openDoc: (OpenDoc) -> Unit,
    openFolder: (String) -> Unit,
) {
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(lib,
                onOpenFolder = { nav.navigate("folder/${Uri.encode(it)}") },
                onOpenDoc = { openDoc(OpenDoc(it)) },
                onSearch = { nav.navigate("search") },
                onSettings = { nav.navigate("settings") })
        }
        composable("folder/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            val id = Uri.decode(e.arguments?.getString("id") ?: "")
            FolderScreen(lib, id, onBack = { nav.popBackStack() },
                onOpenFolder = { nav.navigate("folder/${Uri.encode(it)}") },
                onOpenDoc = { openDoc(OpenDoc(it)) })
        }
        composable("search") {
            SearchScreen(lib, onBack = { nav.popBackStack() }) { docId, pageId, blockId ->
                // Back from the result returns here, to the same results.
                openDoc(OpenDoc(docId, pageId.takeIf { it != docId }, blockId, lib.query.value))
            }
        }
        composable("settings") {
            SettingsScreen(lib, look, onBack = { nav.popBackStack() }, onBackups = { nav.navigate("backups?doc=") })
        }
        composable("backups?doc={doc}", arguments = listOf(navArgument("doc") { type = NavType.StringType; defaultValue = "" })) { e ->
            val doc = Uri.decode(e.arguments?.getString("doc") ?: "").ifBlank { null }
            BackupsScreen(lib, doc, onBack = { nav.popBackStack() }, onOpen = { nav.navigate("backup/$it") })
        }
        composable("backup/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { e ->
            BackupViewer(lib, e.arguments?.getLong("id") ?: 0L, onBack = { nav.popBackStack() },
                onOpenDoc = { openDoc(OpenDoc(it)) })
        }
        composable(
            "doc/{id}?page={page}&block={block}&q={q}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("page") { type = NavType.StringType; defaultValue = "" },
                navArgument("block") { type = NavType.StringType; defaultValue = "" },
                navArgument("q") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { e ->
            val id = Uri.decode(e.arguments?.getString("id") ?: "")
            val page = Uri.decode(e.arguments?.getString("page") ?: "").ifBlank { null }
            val block = Uri.decode(e.arguments?.getString("block") ?: "").ifBlank { null }
            val q = Uri.decode(e.arguments?.getString("q") ?: "").ifBlank { null }
            DocumentScreen(id, page, block, backLabel = null, onBack = { nav.popBackStack() },
                onShowBackups = { nav.navigate("backups?doc=${Uri.encode(it)}") }, searchTerm = q,
                onOpenFolder = openFolder)
        }
    }
}

@Composable
private fun EmptyDetail() {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Icon(Icons.Outlined.Description, null, tint = Q.c.tertiary, modifier = Modifier.size(56.dp))
        Text("Select a document", color = Q.c.secondary, modifier = Modifier.padding(top = 10.dp))
    }
}
