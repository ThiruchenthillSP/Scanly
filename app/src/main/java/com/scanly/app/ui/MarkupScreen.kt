package com.scanly.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.scanly.app.data.Markup
import com.scanly.app.data.Repo
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import kotlin.math.min

@Composable
fun MarkupScreen(nav: NavController, docId: String, pageId: String) {
    val page = Repo.get(docId)?.pages?.firstOrNull { it.id == pageId }
    if (page == null) { nav.popBackStack(); return }
    val base by produceState<Bitmap?>(null, pageId) {
        value = withContext(Dispatchers.Default) { Imaging.decode(Repo.orig(docId, pageId), 1600)?.let { Imaging.render(it, page.copy(markup = emptyList()), 1600) } }
    }
    val items = remember { mutableStateListOf<Markup>().also { it.addAll(page.markup) } }
    var tool by remember { mutableStateOf("pen") }
    var color by remember { mutableStateOf(0xFF1E40AF.toInt()) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var textDialog by remember { mutableStateOf(false) }
    var wmDialog by remember { mutableStateOf(false) }
    var sigDialog by remember { mutableStateOf(false) }
    var stroke by remember { mutableStateOf<List<Float>>(emptyList()) }

    fun save() { commitPage(docId, page.copy(markup = items.toList())); nav.popBackStack() }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D14)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            Text("Markup", color = Color.White, modifier = Modifier.weight(1f))
            IconButton({ if (items.isNotEmpty()) items.removeAt(items.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.Undo, null, tint = Color.White) }
            Button({ save() }) { Text("Save") }
        }

        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { box = it }) {
            val b = base
            if (b != null && box.width > 0) {
                val s = min(box.width / b.width.toFloat(), box.height / b.height.toFloat())
                val dw = b.width * s; val dh = b.height * s
                val ox = (box.width - dw) / 2; val oy = (box.height - dh) / 2
                val img = remember(b) { b.asImageBitmap() }
                fun norm(o: Offset) = Offset(((o.x - ox) / dw).coerceIn(0f, 1f), ((o.y - oy) / dh).coerceIn(0f, 1f))
                Canvas(Modifier.fillMaxSize().pointerInput(tool, color) {
                    detectDragGestures(
                        onDragStart = { o -> if (tool == "pen" || tool == "hl") { val n = norm(o); stroke = listOf(n.x, n.y) } },
                        onDragEnd = {
                            if (stroke.size >= 2) { items.add(Markup(tool, color, if (tool == "pen") 0.004f else 0.006f, pts = stroke)); stroke = emptyList() }
                        },
                    ) { change, drag ->
                        change.consume()
                        val n = norm(change.position)
                        when (tool) {
                            "pen", "hl" -> stroke = stroke + listOf(n.x, n.y)
                            else -> { // move the most recent text / signature
                                val i = items.indexOfLast { it.kind == tool }
                                if (i >= 0) items[i] = items[i].copy(x = n.x, y = n.y)
                            }
                        }
                    }
                }) {
                    drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize(dw.toInt(), dh.toInt()))
                    drawIntoCanvas { c ->
                        val n = c.nativeCanvas
                        n.save(); n.translate(ox, oy)
                        val live = if (stroke.size >= 2) items + Markup(tool, color, if (tool == "pen") 0.004f else 0.006f, pts = stroke) else items.toList()
                        Imaging.drawMarkup(n, dw, dh, live)
                        n.restore()
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Color(0xFF151824)).padding(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                listOf(0xFF1E40AF, 0xFFD32F2F, 0xFF2E7D32, 0xFF000000, 0xFFF9A825, 0xFFFFFFFF).forEach { c ->
                    val ci = c.toInt()
                    Box(Modifier.padding(6.dp).size(28.dp).clip(CircleShape).background(Color(ci)).border(if (color == ci) 3.dp else 1.dp, if (color == ci) Mint else Color.Gray, CircleShape).clickable { color = ci })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MTool(Icons.Default.Create, "Pen", tool == "pen") { tool = "pen" }
                MTool(Icons.Default.Brush, "Highlight", tool == "hl") { tool = "hl" }
                MTool(Icons.Default.TextFields, "Text", tool == "text") { tool = "text"; textDialog = true }
                MTool(Icons.Default.Gesture, "Sign", tool == "stamp") { tool = "stamp"; sigDialog = true }
                MTool(Icons.Default.WaterDrop, "Watermark", false) { wmDialog = true }
            }
        }
    }

    if (textDialog) TextPrompt("Add text", "", { textDialog = false }) { t ->
        textDialog = false
        if (t.isNotBlank()) items.add(Markup("text", color, 0.045f, text = t, x = 0.3f, y = 0.5f))
    }
    if (wmDialog) TextPrompt("Watermark text", "CONFIDENTIAL", { wmDialog = false }) { t ->
        wmDialog = false
        items.removeAll { it.kind == "wm" }
        if (t.isNotBlank()) items.add(Markup("wm", 0xFF888888.toInt(), 0.11f, text = t))
    }
    if (sigDialog) SignatureDialog({ sigDialog = false }) {
        sigDialog = false
        items.add(Markup("stamp", 0, 0.3f, x = 0.7f, y = 0.85f))
    }
}

@Composable
private fun MTool(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (selected) Mint else Color.White)
        Text(label, color = if (selected) Mint else Color.White, fontSize = 11.sp)
    }
}

/** Draw a signature once; it is saved and can be stamped on any page afterwards. */
@Composable
private fun SignatureDialog(onDismiss: () -> Unit, onUse: () -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var cur by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val hasSaved = Repo.signatureFile.exists()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Signature") }, text = {
        Column {
            Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).onSizeChanged { size = it }
                .pointerInput(Unit) {
                    detectDragGestures(onDragStart = { cur = listOf(it) }, onDragEnd = { strokes.add(cur); cur = emptyList() }) { c, _ -> c.consume(); cur = cur + c.position }
                }) {
                Canvas(Modifier.fillMaxSize()) {
                    (strokes + listOf(cur)).forEach { s ->
                        val p = Path(); s.forEachIndexed { i, o -> if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
                        drawPath(p, Color.Black, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                if (strokes.isEmpty() && cur.isEmpty()) Text("Sign here", color = Color.LightGray, modifier = Modifier.align(Alignment.Center))
            }
            if (hasSaved) OutlinedButton({ onUse() }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Use saved signature") }
        }
    }, confirmButton = {
        TextButton({
            if (strokes.isNotEmpty() && size.width > 0) {
                val bmp = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(bmp)
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE; strokeWidth = 7f; color = android.graphics.Color.BLACK
                    strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                }
                strokes.forEach { s -> val p = android.graphics.Path(); s.forEachIndexed { i, o -> if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }; cv.drawPath(p, paint) }
                FileOutputStream(Repo.signatureFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                Repo.reloadSignature()
                onUse()
            }
        }) { Text("Save & place") }
    }, dismissButton = { TextButton({ strokes.clear() }) { Text("Clear") } })
}
