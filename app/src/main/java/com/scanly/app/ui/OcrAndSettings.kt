package com.scanly.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.scanly.app.data.Filter
import com.scanly.app.data.Prefs
import com.scanly.app.data.Repo
import com.scanly.app.scan.Exporter
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun OcrScreen(nav: NavController, docId: String, pageId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val page = Repo.get(docId)?.pages?.firstOrNull { it.id == pageId }
    if (page == null) { nav.popBackStack(); return }
    var text by remember { mutableStateOf(page.ocr) }
    var script by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    fun run() {
        scope.launch {
            busy = true
            text = runCatching { Exporter.ocr(Repo.out(docId, pageId), script) }.getOrElse { "Recognition failed: ${it.message}" }
            busy = false
            Repo.updatePage(docId, Repo.get(docId)!!.pages.first { it.id == pageId }.copy(ocr = text))
        }
    }
    LaunchedEffect(pageId) { if (text.isBlank()) run() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({
                Repo.get(docId)?.pages?.firstOrNull { it.id == pageId }?.let { p -> scope.launch { Repo.updatePage(docId, p.copy(ocr = text)) } }
                nav.popBackStack()
            }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Text("Recognised text", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Latin", "Devanagari", "Chinese", "Japanese", "Korean").forEachIndexed { i, s -> FilterChip(script == i, { script = i }, { Text(s, fontSize = 12.sp) }) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else OutlinedTextField(text, { text = it }, Modifier.fillMaxSize(), placeholder = { Text("No text found") })
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({ run() }, Modifier.weight(1f)) { Text("Re-scan") }
            OutlinedButton({
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ocr", text))
                Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
            }, Modifier.weight(1f)) { Text("Copy") }
            Button({
                val f = File(ctx.cacheDir, "shared").also { it.mkdirs() }.let { File(it, "text.txt") }; f.writeText(text)
                Exporter.share(ctx, listOf(f), "text/plain")
            }, Modifier.weight(1f)) { Text("Share") }
        }
    }
}

@Composable
fun SettingsScreen() {
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 8.dp))

        Section("Appearance") {
            Chips("Theme", listOf("System", "Light", "Dark"), Prefs.theme) { Prefs.theme = it; Prefs.save() }
        }
        Section("Camera") {
            Toggle("Auto-capture", "Shoots when the page is steady and sharp", Prefs.autoCapture) { Prefs.autoCapture = it; Prefs.save() }
            Chips("Auto-capture speed", listOf("Fast", "Balanced", "Careful"), Prefs.speed) { Prefs.speed = it; Prefs.save() }
            Toggle("Grid overlay", null, Prefs.grid) { Prefs.grid = it; Prefs.save() }
            Toggle("Haptic feedback", null, Prefs.haptics) { Prefs.haptics = it; Prefs.save() }
        }
        Section("Scan & export") {
            Chips("Default filter", Filter.entries.map { it.label }, Prefs.defaultFilter.ordinal) { Prefs.defaultFilter = Filter.entries[it]; Prefs.save() }
            Chips("PDF page size", listOf("A4", "Letter", "Fit image"), Prefs.pageSize) { Prefs.pageSize = it; Prefs.save() }
            Chips("PDF quality", listOf("Small", "Medium", "High"), Prefs.pdfQuality) { Prefs.pdfQuality = it; Prefs.save() }
        }
        Section("Privacy") {
            Toggle("App lock", "Fingerprint, face or device PIN to open Scanly", Prefs.appLock) { Prefs.appLock = it; Prefs.save() }
            Text("All scans, OCR and edge detection run on this device. Nothing is uploaded.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        content()
    }
}

@Composable
private fun Toggle(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Chips(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Text(title, fontSize = 14.sp)
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { i, o -> FilterChip(selected == i, { onSelect(i) }, { Text(o) }) }
        }
    }
}
