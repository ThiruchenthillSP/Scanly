package com.scanly.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.scanly.app.data.Doc
import com.scanly.app.data.Page
import com.scanly.app.data.Prefs
import com.scanly.app.data.Repo
import com.scanly.app.scan.EdgeDetector
import com.scanly.app.scan.Exporter
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavController) {
    var tab by remember { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (tab != 2) ExtendedFloatingActionButton(
                onClick = { nav.navigate("camera/batch") }, containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White, shape = RoundedCornerShape(20.dp),
            ) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text("Scan", fontWeight = FontWeight.Bold) }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Description, null) }, label = { Text("Docs") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.DashboardCustomize, null) }, label = { Text("Tools") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) { 0 -> DocsTab(nav); 1 -> ToolsTab(nav); else -> SettingsScreen() }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocsTab(nav: NavController) {
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }   // null = all, "★" favourites, "🗑" trash
    var sort by remember { mutableIntStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }
    var menuDoc by remember { mutableStateOf<Doc?>(null) }
    var rename by remember { mutableStateOf<Doc?>(null) }
    var move by remember { mutableStateOf<Doc?>(null) }

    val trash = folder == "🗑"
    val all = Repo.docs.toList()
    val folders = all.filter { !it.trashed && it.folder.isNotBlank() }.map { it.folder }.distinct()
    val shown = all.filter { d ->
        d.trashed == trash && (folder == null || trash || (folder == "★" && d.fav) || d.folder == folder) &&
            (query.isBlank() || d.name.contains(query, true) || d.pages.any { it.ocr.contains(query, true) })
    }.let { l -> when (sort) { 1 -> l.sortedBy { it.name.lowercase() }; 2 -> l.sortedByDescending { it.pages.size }; else -> l.sortedByDescending { it.modified } } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Scanly", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                Text("${all.count { !it.trashed }} documents", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { Prefs.listView = !Prefs.listView; Prefs.save() }) {
                Icon(if (Prefs.listView) Icons.Default.GridView else Icons.Default.ViewList, null)
            }
            Box {
                TextButton(onClick = { sortMenu = true }) { Text(listOf("Recent", "Name", "Pages")[sort]) }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    listOf("Recent", "Name", "Pages").forEachIndexed { i, s -> DropdownMenuItem({ Text(s) }, { sort = i; sortMenu = false }) }
                }
            }
        }
        OutlinedTextField(
            query, { query = it }, singleLine = true, placeholder = { Text("Search names and scanned text") },
            leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(50),
            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )
        androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = listOf<Pair<String?, String>>(null to "All", "★" to "Favourites") + folders.map { it to it } + listOf("🗑" to "Trash")
            items(chips) { (k, label) -> FilterChip(folder == k, { folder = k }, { Text(label) }) }
        }

        if (shown.isEmpty()) {
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(Icons.Default.Description, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outlineVariant)
                Text(if (trash) "Trash is empty" else "No documents yet", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                if (!trash) Text("Tap Scan to capture your first document", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (Prefs.listView) {
            LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.id }) { d -> DocRow(d, { nav.navigate("doc/${d.id}") }, { menuDoc = d }) }
            }
        } else {
            LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shown, key = { it.id }) { d -> DocCard(d, { nav.navigate("doc/${d.id}") }, { menuDoc = d }) }
            }
        }
    }

    menuDoc?.let { d ->
        AlertDialog(onDismissRequest = { menuDoc = null }, confirmButton = {}, title = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, text = {
            Column {
                if (!d.trashed) {
                    MenuItem(Icons.Default.Edit, "Rename") { rename = d; menuDoc = null }
                    MenuItem(if (d.fav) Icons.Default.StarBorder else Icons.Default.Star, if (d.fav) "Remove favourite" else "Favourite") { Repo.put(d.copy(fav = !d.fav)); menuDoc = null }
                    MenuItem(Icons.Default.Folder, "Move to folder") { move = d; menuDoc = null }
                    MenuItem(Icons.Default.DeleteForever, "Move to trash") { Repo.put(d.copy(trashed = true)); menuDoc = null }
                } else {
                    MenuItem(Icons.Default.Restore, "Restore") { Repo.put(d.copy(trashed = false)); menuDoc = null }
                    MenuItem(Icons.Default.DeleteForever, "Delete forever") { Repo.deleteDoc(d.id); menuDoc = null }
                }
            }
        })
    }
    rename?.let { d -> TextPrompt("Rename", d.name, { rename = null }) { Repo.put(d.copy(name = it.ifBlank { d.name })); rename = null } }
    move?.let { d -> TextPrompt("Folder name (blank = none)", d.folder, { move = null }) { Repo.put(d.copy(folder = it.trim())); move = null } }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp)); Text(label)
    }
}

@Composable
fun TextPrompt(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, singleLine = true) },
        confirmButton = { TextButton({ onOk(v) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocCard(d: Doc, onClick: () -> Unit, onMenu: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface).combinedClickable(onClick = onClick, onLongClick = onMenu)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            d.pages.firstOrNull()?.let { FileImage(Repo.thumb(d.id, it.id), Modifier.fillMaxSize(), ContentScale.Crop, d.modified) }
            if (d.fav) Icon(Icons.Default.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(20.dp))
            Text("${d.pages.size}", color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .background(Color.Black.copy(0.55f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Column(Modifier.padding(12.dp)) {
            Text(d.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(d.modified)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocRow(d: Doc, onClick: () -> Unit, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
        .combinedClickable(onClick = onClick, onLongClick = onMenu).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp, 80.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            d.pages.firstOrNull()?.let { FileImage(Repo.thumb(d.id, it.id), Modifier.fillMaxSize(), ContentScale.Crop, d.modified) }
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(d.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${d.pages.size} pages  ·  " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(d.modified)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (d.folder.isNotBlank()) Text(d.folder, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        }
        if (d.fav) Icon(Icons.Default.Star, null, tint = Color(0xFFFFC107))
        IconButton(onMenu) { Icon(Icons.Default.Edit, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

// ------------------------------------------------------------------ Tools

@Composable
private fun ToolsTab(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val images = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val doc = Repo.createDoc()
            for (u in uris) {
                val pid = Repo.newId()
                if (withContext(Dispatchers.IO) { Exporter.importImage(ctx, u, Repo.orig(doc.id, pid)) }) {
                    val c = withContext(Dispatchers.Default) { Imaging.decode(Repo.orig(doc.id, pid), 1800)?.let { EdgeDetector.detect(it, 960)?.pts } }
                    val pg = Page(pid, c ?: Page.FULL, Prefs.defaultFilter)
                    withContext(Dispatchers.Default) { Repo.renderAndSave(doc.id, pg) }; Repo.addPage(doc.id, pg)
                }
            }
            nav.navigate("doc/${doc.id}")
        }
    }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val doc = Repo.createDoc("Imported PDF")
            val ids = ArrayList<String>()
            val n = withContext(Dispatchers.IO) { Exporter.importPdf(ctx, uri) { i -> Repo.newId().also { ids.add(it) }.let { Repo.orig(doc.id, it) } } }
            for (pid in ids.take(n)) {
                val pg = Page(pid, noCrop = true, filter = com.scanly.app.data.Filter.ORIGINAL)
                withContext(Dispatchers.Default) { Repo.renderAndSave(doc.id, pg) }; Repo.addPage(doc.id, pg)
            }
            nav.navigate("doc/${doc.id}")
        }
    }
    val tools = listOf(
        ToolItem(Icons.Default.CameraAlt, "Batch scan") { nav.navigate("camera/batch") },
        ToolItem(Icons.Default.Article, "Single scan") { nav.navigate("camera/doc") },
        ToolItem(Icons.Default.AccountBox, "ID card") { nav.navigate("camera/id") },
        ToolItem(Icons.Default.MenuBook, "Book scan") { nav.navigate("camera/book") },
        ToolItem(Icons.Default.Slideshow, "Whiteboard") { nav.navigate("camera/board") },
        ToolItem(Icons.Default.QrCodeScanner, "QR / barcode") { nav.navigate("camera/qr") },
        ToolItem(Icons.Default.Image, "Import images") { images.launch("image/*") },
        ToolItem(Icons.Default.PictureAsPdf, "Import PDF") { pdf.launch("application/pdf") },
    )
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        Text("Tools", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 8.dp))
        LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(tools) { (icon, label, action) ->
                Column(Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).clickable(onClick = action).padding(18.dp)) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private data class ToolItem(val icon: ImageVector, val label: String, val action: () -> Unit)
