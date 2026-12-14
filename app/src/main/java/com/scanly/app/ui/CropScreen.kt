package com.scanly.app.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.scanly.app.data.Page
import com.scanly.app.data.Repo
import com.scanly.app.scan.EdgeDetector
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.min

@Composable
fun CropScreen(nav: NavController, docId: String, pageId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val page = Repo.get(docId)?.pages?.firstOrNull { it.id == pageId }
    if (page == null) { nav.popBackStack(); return }
    val bmp by produceState<Bitmap?>(null, pageId) { value = withContext(Dispatchers.Default) { Imaging.decode(Repo.orig(docId, pageId), 1600) } }
    var pts by remember(pageId) { mutableStateOf(if (page.noCrop) Page.FULL else page.corners) }
    var active by remember { mutableIntStateOf(-1) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D14)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            Text("Adjust crop", color = Color.White, modifier = Modifier.weight(1f))
            Button({
                val p = page.copy(corners = pts, noCrop = false)
                scope.launch { withContext(Dispatchers.Default) { Repo.renderAndSave(docId, p) }; Repo.updatePage(docId, p) }
                nav.popBackStack()
            }) { Text("Apply") }
        }

        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { box = it }) {
            val b = bmp
            if (b != null && box.width > 0) {
                val s = min(box.width / b.width.toFloat(), box.height / b.height.toFloat())
                val dw = b.width * s; val dh = b.height * s
                val ox = (box.width - dw) / 2; val oy = (box.height - dh) / 2
                val img = remember(b) { b.asImageBitmap() }
                fun px(i: Int) = Offset(ox + pts[i * 2] * dw, oy + pts[i * 2 + 1] * dh)
                // handle positions: 0..3 corners, 4..7 edge midpoints
                fun handle(h: Int) = if (h < 4) px(h) else (px(h - 4) + px((h - 3) % 4)) / 2f

                Canvas(Modifier.fillMaxSize().pointerInput(pageId) {
                    detectDragGestures(
                        onDragStart = { o ->
                            var best = -1; var bd = 70.dp.toPx()
                            for (h in 0..7) { val d = hypot(handle(h).x - o.x, handle(h).y - o.y); if (d < bd) { bd = d; best = h } }
                            active = best
                        },
                        onDragEnd = { active = -1 }, onDragCancel = { active = -1 },
                    ) { change, drag ->
                        change.consume()
                        if (active < 0) return@detectDragGestures
                        val n = pts.toMutableList()
                        val idxs = if (active < 4) listOf(active) else listOf(active - 4, (active - 3) % 4)
                        for (i in idxs) {
                            n[i * 2] = (n[i * 2] + drag.x / dw).coerceIn(0f, 1f)
                            n[i * 2 + 1] = (n[i * 2 + 1] + drag.y / dh).coerceIn(0f, 1f)
                        }
                        pts = n
                    }
                }) {
                    drawImage(img, dstOffset = IntOffset(ox.toInt(), oy.toInt()), dstSize = IntSize(dw.toInt(), dh.toInt()))
                    val quad = Path().apply { moveTo(px(0).x, px(0).y); for (i in 1..3) lineTo(px(i).x, px(i).y); close() }
                    val shade = Path().apply { fillType = PathFillType.EvenOdd; addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)); addPath(quad) }
                    drawPath(shade, Color.Black.copy(0.55f))
                    drawPath(quad, Mint, style = Stroke(3.dp.toPx()))
                    for (h in 0..7) {
                        val c = handle(h)
                        if (h < 4) { drawCircle(Color.White, 13.dp.toPx(), c); drawCircle(Brand, 9.dp.toPx(), c) }
                        else drawCircle(Color.White, 7.dp.toPx(), c)
                    }
                    // magnifier loupe
                    if (active >= 0) {
                        val c = handle(active)
                        val r = 56.dp.toPx()
                        val lc = Offset(if (c.x < size.width / 2) size.width - r - 16.dp.toPx() else r + 16.dp.toPx(), r + 16.dp.toPx())
                        val nx = ((c.x - ox) / dw * b.width).toInt(); val ny = ((c.y - oy) / dh * b.height).toInt()
                        val half = 40
                        val sx = (nx - half).coerceIn(0, b.width - 2 * half); val sy = (ny - half).coerceIn(0, b.height - 2 * half)
                        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(lc, r)) }
                        clipPath(circle) {
                            drawImage(img, IntOffset(sx, sy), IntSize(2 * half, 2 * half), IntOffset((lc.x - r).toInt(), (lc.y - r).toInt()), IntSize((2 * r).toInt(), (2 * r).toInt()))
                        }
                        drawCircle(Color.White, r, lc, style = Stroke(3.dp.toPx()))
                        drawLine(Mint, Offset(lc.x - 10.dp.toPx(), lc.y), Offset(lc.x + 10.dp.toPx(), lc.y), 2.dp.toPx())
                        drawLine(Mint, Offset(lc.x, lc.y - 10.dp.toPx()), Offset(lc.x, lc.y + 10.dp.toPx()), 2.dp.toPx())
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                val b = bmp ?: return@OutlinedButton
                scope.launch {
                    val r = withContext(Dispatchers.Default) { EdgeDetector.detect(b, 1000) }
                    if (r != null) pts = r.pts else Toast.makeText(ctx, "No document edges found", Toast.LENGTH_SHORT).show()
                }
            }, Modifier.weight(1f)) { Text("Auto detect", color = Color.White) }
            OutlinedButton({ pts = Page.FULL }, Modifier.weight(1f)) { Text("Full page", color = Color.White) }
            OutlinedButton({ pts = if (page.noCrop) Page.FULL else page.corners }, Modifier.weight(1f)) { Text("Reset", color = Color.White) }
        }
    }
}
