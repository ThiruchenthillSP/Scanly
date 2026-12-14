package com.scanly.app.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Filter
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.navigation.NavController
import com.scanly.app.data.Filter
import com.scanly.app.data.Page
import com.scanly.app.data.Repo
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Re-renders a page to disk off the UI thread, then publishes it so thumbnails refresh. */
fun commitPage(docId: String, p: Page) {
    Repo.scope.launch { Repo.renderAndSave(docId, p); Repo.updatePage(docId, p) }
}

@Composable
fun EditorScreen(nav: NavController, docId: String, pageId0: String) {
    val ctx = LocalContext.current
    val doc = Repo.get(docId)
    if (doc == null) { nav.popBackStack(); return }
    var idx by remember { mutableIntStateOf(doc.pages.indexOfFirst { it.id == pageId0 }.coerceAtLeast(0)) }
    val page = doc.pages.getOrNull(idx)
    if (page == null) { nav.popBackStack(); return }
    var draft by remember(page.id, page.corners, page.markup, page.noCrop) { mutableStateOf(page) }
    var tab by remember { mutableIntStateOf(0) }
    var applyAll by remember { mutableStateOf(false) }

    val small by produceState<Bitmap?>(null, page.id) { value = withContext(Dispatchers.Default) { Imaging.decode(Repo.orig(docId, page.id), 1300) } }
    val preview by produceState<Bitmap?>(null, small, draft) {
        val s = small ?: return@produceState
        delay(50)
        value = withContext(Dispatchers.Default) { Imaging.render(s, draft, 1300) }
    }
    val thumbs by produceState<List<Pair<Filter, Bitmap>>>(emptyList(), small, page.corners, draft.rotation) {
        val s = small ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val base = Imaging.render(s, page.copy(filter = Filter.ORIGINAL, brightness = 0, contrast = 0, markup = emptyList(), rotation = draft.rotation), 260)
            Filter.entries.map { f -> f to Imaging.render(base, Page("t", noCrop = true, filter = f), 260) }
        }
    }

    fun commit() {
        if (applyAll) doc.pages.forEach { commitPage(docId, if (it.id == draft.id) draft else it.copy(filter = draft.filter, brightness = draft.brightness, contrast = draft.contrast)) }
        else if (draft != page) commitPage(docId, draft)
    }
    fun leave() { commit(); nav.popBackStack() }
    BackHandler { leave() }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D14)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            IconButton({ if (idx > 0) { commit(); idx-- } }, enabled = idx > 0) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(if (idx > 0) 1f else 0.3f), modifier = Modifier.size(18.dp)) }
            Text("${idx + 1} / ${doc.pages.size}", color = Color.White, fontSize = 14.sp)
            IconButton({ if (idx < doc.pages.size - 1) { commit(); idx++ } }, enabled = idx < doc.pages.size - 1) { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White.copy(if (idx < doc.pages.size - 1) 1f else 0.3f), modifier = Modifier.size(18.dp)) }
            Box(Modifier.weight(1f))
            TextButton({ leave() }) { Text("Done", color = Mint, fontWeight = FontWeight.Bold) }
        }

        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val p = preview
            if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else CircularProgressIndicator(color = Mint)
        }

        // contextual panel
        Column(Modifier.fillMaxWidth().background(Color(0xFF151824)).padding(top = 10.dp)) {
            when (tab) {
                0 -> LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(thumbs) { (f, b) ->
                        val sel = draft.filter == f
                        Column(Modifier.clickable { draft = draft.copy(filter = f) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(b.asImageBitmap(), null, Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(8.dp)).border(if (sel) 2.dp else 0.dp, if (sel) Mint else Color.Transparent, RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                            Text(f.label, color = if (sel) Mint else Color.White.copy(0.75f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                1 -> Column(Modifier.padding(horizontal = 20.dp)) {
                    SliderRow("Brightness", draft.brightness) { draft = draft.copy(brightness = it) }
                    SliderRow("Contrast", draft.contrast) { draft = draft.copy(contrast = it) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(applyAll, { applyAll = it })
                Text("Apply look to all pages", color = Color.White.copy(0.8f), fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Tool(Icons.Default.Filter, "Filters", tab == 0) { tab = 0 }
                Tool(Icons.Default.Tune, "Adjust", tab == 1) { tab = 1 }
                Tool(Icons.Default.Crop, "Crop", false) { commit(); nav.navigate("crop/$docId/${page.id}") }
                Tool(Icons.Default.RotateRight, "Rotate", false) {
                    if (draft.markup.isNotEmpty()) Toast.makeText(ctx, "Markup cleared because the page was rotated", Toast.LENGTH_SHORT).show()
                    draft = draft.copy(rotation = (draft.rotation + 90) % 360, markup = emptyList())
                }
                Tool(Icons.Default.Draw, "Markup", false) { commit(); nav.navigate("markup/$docId/${page.id}") }
                Tool(Icons.Default.TextFields, "OCR", false) { commit(); nav.navigate("ocr/$docId/${page.id}") }
            }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.size(80.dp, 20.dp))
        Slider(value.toFloat(), { onChange(it.toInt()) }, valueRange = -100f..100f, modifier = Modifier.weight(1f))
        Text("$value", color = Color.White.copy(0.7f), fontSize = 12.sp, modifier = Modifier.size(34.dp, 20.dp))
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (selected) Mint else Color.White)
        Text(label, color = if (selected) Mint else Color.White, fontSize = 11.sp)
    }
}
