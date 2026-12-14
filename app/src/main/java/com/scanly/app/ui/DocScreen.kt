package com.scanly.app.ui

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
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
import com.scanly.app.data.Markup
import com.scanly.app.data.Prefs
import com.scanly.app.data.Repo
import com.scanly.app.scan.Exporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocScreen(nav: NavController, docId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val doc = Repo.get(docId)
    if (doc == null) { nav.popBackStack(); return }
    val selected = remember { mutableStateListOf<Int>() }
    var rename by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    var wm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    val selecting = selected.isNotEmpty()

    fun reorder(from: Int, to: Int) {
        if (to !in doc.pages.indices) return
        val l = doc.pages.toMutableList(); val p = l.removeAt(from); l.add(to, p)
        Repo.put(doc.copy(pages = l)); selected.clear(); selected.add(to)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (selecting) selected.clear() else nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Column(Modifier.weight(1f).clickable { if (!selecting) rename = true }) {
                Text(if (selecting) "${selected.size} selected" else doc.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${doc.pages.size} pages", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selecting) {
                if (selected.size == 1) {
                    IconButton({ reorder(selected[0], selected[0] - 1) }) { Icon(Icons.Default.ArrowBack, null) }
                    IconButton({ reorder(selected[0], selected[0] + 1) }) { Icon(Icons.Default.ArrowForward, null) }
                }
                IconButton({
                    val l = doc.pages.toMutableList(); selected.sortedDescending().forEach { i -> l.add(i + 1, Repo.duplicatePage(doc.id, l[i])) }
                    Repo.put(doc.copy(pages = l)); selected.clear()
                }) { Icon(Icons.Default.ContentCopy, null) }
                IconButton({
                    val gone = selected.map { doc.pages[it] }
                    Repo.put(doc.copy(pages = doc.pages.filterIndexed { i, _ -> i !in selected })); gone.forEach { Repo.deletePageFiles(doc.id, it.id) }; selected.clear()
                }) { Icon(Icons.Default.Delete, null, tint = Color(0xFFE53935)) }
            } else {
                IconButton({ export = true }) { Icon(Icons.Default.Share, null) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Rename") }, { rename = true; menu = false })
                        DropdownMenuItem({ Text(if (doc.fav) "Remove favourite" else "Add to favourites") }, { Repo.put(doc.copy(fav = !doc.fav)); menu = false })
                        DropdownMenuItem({ Text("Add watermark") }, { wm = true; menu = false })
                        DropdownMenuItem({ Text("Remove watermark") }, {
                            val np = doc.pages.map { p -> p.copy(markup = p.markup.filter { it.kind != "wm" }) }
                            np.forEach { commitPage(doc.id, it) }; menu = false
                        })
                        DropdownMenuItem({ Text("Move to trash") }, { Repo.put(doc.copy(trashed = true)); menu = false; nav.popBackStack() })
                    }
                }
            }
        }
        if (busy != null) { Text(busy!!, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp)); LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }

        Box(Modifier.weight(1f)) {
            LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 110.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(doc.pages, key = { _, p -> p.id }) { i, p ->
                    val sel = i in selected
                    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                        .border(if (sel) 3.dp else 0.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(14.dp))
                        .combinedClickable(onClick = { if (selecting) { if (sel) selected.remove(i) else selected.add(i) } else nav.navigate("edit/${doc.id}/${p.id}") },
                            onLongClick = { if (!sel) selected.add(i) })) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            FileImage(Repo.thumb(doc.id, p.id), Modifier.fillMaxSize(), ContentScale.Fit, doc.modified)
                            if (sel) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(3.dp))
                        }
                        Text("${i + 1}", Modifier.padding(8.dp).align(Alignment.CenterHorizontally), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // bottom action bar
            Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp).navigationBarsPadding(), shape = RoundedCornerShape(28.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BarButton(Icons.Default.AddAPhoto, "Add") { nav.navigate("camera/batch?doc=${doc.id}") }
                    BarButton(Icons.Default.PictureAsPdf, "PDF") {
                        scope.launch { busy = "Building PDF…"; val f = withContext(Dispatchers.Default) { Exporter.pdf(ctx, doc, size = Prefs.pageSize, quality = Prefs.pdfQuality) }; busy = null; Exporter.share(ctx, listOf(f), "application/pdf") }
                    }
                    BarButton(Icons.Default.TextFields, "Text") {
                        if (doc.pages.isNotEmpty()) nav.navigate("ocr/${doc.id}/${doc.pages.first().id}")
                    }
                    BarButton(Icons.Default.Download, "Export") { export = true }
                }
            }
        }
    }

    if (rename) TextPrompt("Rename document", doc.name, { rename = false }) { Repo.put(doc.copy(name = it.ifBlank { doc.name })); rename = false }
    if (wm) TextPrompt("Watermark text", "CONFIDENTIAL", { wm = false }) { t ->
        wm = false
        doc.pages.forEach { p -> commitPage(doc.id, p.copy(markup = p.markup.filter { it.kind != "wm" } + Markup("wm", 0xFF888888.toInt(), 0.11f, text = t))) }
    }
    if (export) ExportDialog(doc.id, selected.toList().ifEmpty { null }, { export = false }, { busy = it })
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun ExportDialog(docId: String, sel: List<Int>?, onClose: () -> Unit, busy: (String?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableIntStateOf(Prefs.pageSize) }
    var quality by remember { mutableIntStateOf(Prefs.pdfQuality) }
    val doc = Repo.get(docId) ?: return
    val pages = sel?.map { doc.pages[it] } ?: doc.pages
    fun run(label: String, work: suspend () -> Unit) { onClose(); scope.launch { busy(label); try { work() } finally { busy(null) } } }

    AlertDialog(onDismissRequest = onClose, confirmButton = {}, dismissButton = { TextButton(onClose) { Text("Close") } },
        title = { Text("Export" + if (sel != null) " (${pages.size} pages)" else "") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Page size", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("A4", "Letter", "Fit").forEachIndexed { i, s -> FilterChip(size == i, { size = i }, { Text(s) }) } }
                Text("PDF quality", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Small", "Medium", "High").forEachIndexed { i, s -> FilterChip(quality == i, { quality = i }, { Text(s) }) } }
                Spacer(Modifier.size(4.dp))
                Button({ run("Building PDF…") { val f = withContext(Dispatchers.Default) { Exporter.pdf(ctx, doc, pages, size, quality) }; Exporter.share(ctx, listOf(f), "application/pdf") } }, Modifier.fillMaxWidth()) { Text("Share PDF") }
                OutlinedButton({ run("Saving PDF…") { val f = withContext(Dispatchers.Default) { Exporter.pdf(ctx, doc, pages, size, quality) }
                    val ok = Exporter.saveToDownloads(ctx, f, "application/pdf"); Toast.makeText(ctx, if (ok) "Saved to Downloads/Scanly" else "Could not save", Toast.LENGTH_SHORT).show() } }, Modifier.fillMaxWidth()) { Text("Save PDF to Downloads") }
                OutlinedButton({ run("Preparing images…") { val f = withContext(Dispatchers.IO) { Exporter.images(ctx, doc, pages) }; Exporter.share(ctx, f, "image/jpeg") } }, Modifier.fillMaxWidth()) { Text("Share as images") }
                OutlinedButton({ run("Saving…") { val f = withContext(Dispatchers.IO) { Exporter.images(ctx, doc, pages) }
                    val ok = Exporter.saveImagesToGallery(ctx, f); Toast.makeText(ctx, if (ok) "Saved to Pictures/Scanly" else "Could not save", Toast.LENGTH_SHORT).show() } }, Modifier.fillMaxWidth()) { Text("Save images to gallery") }
                OutlinedButton({ run("Preparing print…") { val f = withContext(Dispatchers.Default) { Exporter.pdf(ctx, doc, pages, size, quality) }; Exporter.print(ctx, f) } }, Modifier.fillMaxWidth()) { Text("Print") }
                if (pages.any { it.ocr.isNotBlank() }) OutlinedButton({ run("Preparing text…") { Exporter.share(ctx, listOf(Exporter.text(ctx, doc)), "text/plain") } }, Modifier.fillMaxWidth()) { Text("Share recognised text") }
            }
        })
}
