package com.scanly.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Size
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Grid3x3
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.scanly.app.data.Filter
import com.scanly.app.data.Page
import com.scanly.app.data.Prefs
import com.scanly.app.data.Repo
import com.scanly.app.scan.EdgeDetector
import com.scanly.app.scan.Exporter
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Live analysis state. The analyzer thread writes it, Compose reads it.
 *
 * Auto-capture fires only when ALL of these hold for a short hold-time:
 *   1. a document quad is detected and its corners have stopped moving,
 *   2. the gyroscope says the phone is not shaking,
 *   3. the centre of the frame is sharp relative to the best sharpness seen recently (focus lock),
 *   4. the previous page has been removed/changed (so a big document is not captured twice).
 */
class ScanState {
    var quad by mutableStateOf<List<Float>?>(null)
    var progress by mutableFloatStateOf(0f)
    var hint by mutableStateOf("Point at a document")
    var qr by mutableStateOf<String?>(null)

    @Volatile var gyro = 0f
    @Volatile var capturing = false
    @Volatile var waitChange = false
    @Volatile var mode = "batch"
    @Volatile var auto = true
    @Volatile var speed = 1
    @Volatile var triggerRequest = false
    @Volatile var sig: ByteArray? = null
    @Volatile var lastSig: ByteArray? = null
    @Volatile var barcodeBusy = false

    var lastQuad: List<Float>? = null
    var stable = 0
    var maxVar = 1.0
    var holdStart = 0L

    fun reset() { quad = null; progress = 0f; stable = 0; holdStart = 0; lastQuad = null }
}

private fun jump(a: List<Float>, b: List<Float>): Float {
    var m = 0f
    for (i in 0 until 4) m = max(m, hypot(a[i * 2] - b[i * 2], a[i * 2 + 1] - b[i * 2 + 1]))
    return m
}

private fun blend(a: List<Float>, b: List<Float>, k: Float) = List(8) { a[it] * (1 - k) + b[it] * k }

private fun analyze(proxy: ImageProxy, s: ScanState) {
    val bmp = proxy.toBitmap()
    val rot = proxy.imageInfo.rotationDegrees
    val mat = Mat()
    Utils.bitmapToMat(bmp, mat)
    when (rot) {
        90 -> Core.rotate(mat, mat, Core.ROTATE_90_CLOCKWISE)
        180 -> Core.rotate(mat, mat, Core.ROTATE_180)
        270 -> Core.rotate(mat, mat, Core.ROTATE_90_COUNTERCLOCKWISE)
    }

    if (s.mode == "qr") {
        if (!s.barcodeBusy) {
            s.barcodeBusy = true
            BarcodeScanning.getClient().process(InputImage.fromBitmap(bmp, rot))
                .addOnSuccessListener { r -> r.firstOrNull()?.rawValue?.let { s.qr = it } }
                .addOnCompleteListener { s.barcodeBusy = false }
        }
        mat.release(); return
    }

    val gray = Mat()
    Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGBA2GRAY)
    val cx = gray.cols() / 4; val cy = gray.rows() / 4
    val centre = gray.submat(cy, gray.rows() - cy, cx, gray.cols() - cx)
    val v = EdgeDetector.sharpness(centre)
    s.maxVar = max(v, s.maxVar * 0.992)
    val sharp = v >= s.maxVar * 0.55

    val tiny = Mat(); Imgproc.resize(gray, tiny, org.opencv.core.Size(24.0, 32.0), 0.0, 0.0, Imgproc.INTER_AREA)
    val sig = ByteArray(24 * 32); tiny.get(0, 0, sig); s.lastSig = sig

    val det = EdgeDetector.detect(mat, 480)
    val q = det?.pts
    val prev = s.lastQuad
    val motion = if (prev != null && q != null) jump(prev, q) else 1f
    val sm = when {
        q == null -> null
        prev == null || motion > 0.07f -> q
        else -> blend(prev, q, 0.5f)
    }
    s.lastQuad = sm
    s.stable = if (q != null && motion < 0.013f) s.stable + 1 else 0
    s.quad = sm

    if (s.waitChange) {
        val ref = s.sig
        var d = 0
        if (ref != null) for (i in sig.indices) d += abs((sig[i].toInt() and 255) - (ref[i].toInt() and 255))
        if (ref == null || q == null || d / sig.size > 14) s.waitChange = false
    }

    val need = intArrayOf(3, 5, 8)[s.speed]
    val steady = s.gyro < 0.33f
    var hint = "Point at a document"
    val ready = sm != null && s.stable >= need && steady && sharp && !s.waitChange && !s.capturing
    if (sm == null) hint = "Looking for a document…"
    else if (s.waitChange) hint = "Turn the page"
    else if (!steady) hint = "Hold steady"
    else if (!sharp) hint = "Focusing…"
    else if (s.stable < need) hint = "Hold steady"
    else hint = if (s.auto) "Capturing…" else "Tap the shutter"

    val now = System.currentTimeMillis()
    if (ready && s.auto) {
        if (s.holdStart == 0L) s.holdStart = now
        val hold = longArrayOf(250, 420, 650)[s.speed]
        s.progress = ((now - s.holdStart) / hold.toFloat()).coerceIn(0f, 1f)
        if (s.progress >= 1f) { s.triggerRequest = true; s.holdStart = 0L; s.progress = 0f }
    } else { s.holdStart = 0L; s.progress = 0f }
    s.hint = hint
    listOf(mat, gray, tiny).forEach { it.release() }
    centre.release()
}

@Composable
fun CameraScreen(nav: NavController, docId: String?, mode0: String) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Camera access is needed to scan documents.", color = Color.White, fontSize = 16.sp)
            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(top = 16.dp)) { Text("Allow camera") }
        }
        return
    }
    CameraContent(nav, docId, mode0)
}

private val MODES = listOf("batch" to "Batch", "doc" to "Single", "id" to "ID Card", "book" to "Book", "board" to "Whiteboard", "qr" to "QR Code")

@Composable
private fun CameraContent(nav: NavController, docId: String?, mode0: String) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val state = remember { ScanState() }
    val exec = remember { Executors.newSingleThreadExecutor() }

    var mode by remember { mutableStateOf(mode0) }
    var curDoc by remember { mutableStateOf(docId) }
    var flash by remember { mutableIntStateOf(1) }          // 0 off, 1 auto, 2 on, 3 torch
    var grid by remember { mutableStateOf(Prefs.grid) }
    var auto by remember { mutableStateOf(Prefs.autoCapture) }
    var count by remember { mutableIntStateOf(0) }
    var pending by remember { mutableIntStateOf(0) }
    var lastThumb by remember { mutableStateOf<java.io.File?>(null) }
    var idFront by remember { mutableStateOf<Bitmap?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build())
            .build()
    }

    state.mode = mode; state.auto = auto; state.speed = Prefs.speed

    // ---- camera binding ----
    LaunchedEffect(Unit) {
        val provider = ProcessCameraProvider.getInstance(ctx).await()
        val ratio = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val preview = Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build()).build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(exec) { p -> try { analyze(p, state) } catch (_: Throwable) { } finally { p.close() } }
        provider.unbindAll()
        camera = provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, capture)
    }
    DisposableEffect(Unit) { onDispose { exec.shutdown(); runCatching { camera?.cameraControl?.enableTorch(false) } } }

    // ---- gyroscope: shake detection ----
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                state.gyro = state.gyro * 0.7f + m * 0.3f
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (gyro != null) sm.registerListener(l, gyro, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(l) }
    }

    LaunchedEffect(flash, camera) {
        val c = camera ?: return@LaunchedEffect
        capture.flashMode = when (flash) { 2 -> ImageCapture.FLASH_MODE_ON; 1 -> ImageCapture.FLASH_MODE_AUTO; else -> ImageCapture.FLASH_MODE_OFF }
        c.cameraControl.enableTorch(flash == 3)
    }
    LaunchedEffect(mode) { state.reset(); state.qr = null; idFront = null }

    // ---- page processing (runs in the background so the shutter is free for the next shot) ----
    fun filterFor(): Filter = if (mode == "board") Filter.NO_SHADOW else Prefs.defaultFilter

    suspend fun addProcessed(did: String, pg: Page) {
        withContext(Dispatchers.Default) { Repo.renderAndSave(did, pg) }
        Repo.addPage(did, pg)
        count++; lastThumb = Repo.thumb(did, pg.id)
    }

    suspend fun processShot(did: String, pid: String) {
        pending++
        try {
            val file = Repo.orig(did, pid)
            val work = withContext(Dispatchers.Default) {
                val bmp = Imaging.decode(file, 1800) ?: return@withContext null
                val det = EdgeDetector.detect(bmp, 960)
                Triple(det?.pts ?: Page.FULL, Imaging.sharpness(bmp), det != null)
            } ?: return
            val (corners, sharp, found) = work
            if (sharp < 25.0) note = "That shot looks blurry - retake it for best results"
            when (mode) {
                "id" -> {
                    val orig = withContext(Dispatchers.Default) { Imaging.decode(file, 2400) } ?: return
                    val card = withContext(Dispatchers.Default) { Imaging.render(orig, Page(pid, corners, Filter.MAGIC), 1800) }
                    file.delete()
                    val front = idFront
                    if (front == null) { idFront = card; note = "Now scan the BACK of the card" }
                    else {
                        val a4 = withContext(Dispatchers.Default) { Imaging.composeId(front, card) }
                        val npid = Repo.newId()
                        withContext(Dispatchers.IO) { java.io.FileOutputStream(Repo.orig(did, npid)).use { a4.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
                        addProcessed(did, Page(npid, noCrop = true, filter = Filter.ORIGINAL)); idFront = null
                        note = "ID card page added"
                    }
                }
                "book" -> {
                    val c = corners
                    val tm = listOf((c[0] + c[2]) / 2, (c[1] + c[3]) / 2); val bm = listOf((c[6] + c[4]) / 2, (c[7] + c[5]) / 2)
                    val left = listOf(c[0], c[1], tm[0], tm[1], bm[0], bm[1], c[6], c[7])
                    val right = listOf(tm[0], tm[1], c[2], c[3], c[4], c[5], bm[0], bm[1])
                    val p2 = Repo.newId()
                    withContext(Dispatchers.IO) { file.copyTo(Repo.orig(did, p2), true) }
                    addProcessed(did, Page(pid, left, filterFor())); addProcessed(did, Page(p2, right, filterFor()))
                }
                else -> {
                    val pg = Page(pid, corners, filterFor())
                    addProcessed(did, pg)
                    if (mode == "doc") {
                        if (docId == null) { nav.navigate("doc/$did") { popUpTo("home") }; nav.navigate("edit/$did/$pid") }
                        else { nav.popBackStack(); nav.navigate("edit/$did/$pid") }
                    }
                }
            }
            if (!found && mode != "id") note = "Edges not found - adjust the crop in the editor"
        } finally { pending-- }
    }

    fun shoot() {
        if (state.capturing || mode == "qr") return
        val did = curDoc ?: Repo.createDoc().id.also { curDoc = it }
        val pid = Repo.newId()
        state.capturing = true
        state.sig = state.lastSig
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(Repo.orig(did, pid)).build(), ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    state.capturing = false; state.waitChange = true; state.sig = state.lastSig
                    if (Prefs.haptics) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    scope.launch { processShot(did, pid) }
                }
                override fun onError(e: ImageCaptureException) {
                    state.capturing = false; Toast.makeText(ctx, "Capture failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            })
    }

    // the analyzer thread only raises a flag; capture itself is issued from the main thread
    LaunchedEffect(Unit) {
        while (true) { if (state.triggerRequest) { state.triggerRequest = false; shoot() }; delay(16) }
    }
    LaunchedEffect(note) { if (note != null) { delay(2600); note = null } }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val did = curDoc ?: Repo.createDoc().id.also { curDoc = it }
        scope.launch {
            for (u in uris) {
                val pid = Repo.newId()
                val ok = withContext(Dispatchers.IO) { Exporter.importImage(ctx, u, Repo.orig(did, pid)) }
                if (ok) { pending++; val corners = withContext(Dispatchers.Default) { Imaging.decode(Repo.orig(did, pid), 1800)?.let { EdgeDetector.detect(it, 960)?.pts } }
                    addProcessed(did, Page(pid, corners ?: Page.FULL, filterFor())); pending-- }
            }
        }
    }

    fun finish() {
        val did = curDoc
        when {
            did == null -> nav.popBackStack()
            docId != null -> nav.popBackStack()
            else -> nav.navigate("doc/$did") { popUpTo("home") }
        }
    }

    // ================= UI =================
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (count > 0) finish() else nav.popBackStack() }) { Icon(Icons.Default.Close, null, tint = Color.White) }
            Box(Modifier.weight(1f)) {}
            IconButton(onClick = { auto = !auto; Prefs.autoCapture = auto; Prefs.save() }) {
                Icon(Icons.Default.AutoMode, null, tint = if (auto) Mint else Color.White.copy(0.6f))
            }
            IconButton(onClick = { grid = !grid }) { Icon(Icons.Default.Grid3x3, null, tint = if (grid) Mint else Color.White.copy(0.6f)) }
            IconButton(onClick = { flash = (flash + 1) % 4 }) {
                Icon(when (flash) { 0 -> Icons.Default.FlashOff; 1 -> Icons.Default.FlashAuto; 2 -> Icons.Default.FlashOn; else -> Icons.Default.FlashlightOn },
                    null, tint = if (flash == 0) Color.White.copy(0.6f) else Color(0xFFFFD54F))
            }
        }

        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                .pointerInput(camera) {
                    detectTapGestures { o ->
                        val c = camera ?: return@detectTapGestures
                        focusAt = o
                        c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(previewView.meteringPointFactory.createPoint(o.x, o.y)).build())
                    }
                }
                .pointerInput(camera) {
                    detectTransformGestures { _, _, zoom, _ ->
                        val c = camera ?: return@detectTransformGestures
                        val z = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                        c.cameraControl.setZoomRatio(z * zoom)
                    }
                }
        ) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            val prog = state.progress
            val col = lerp(Color.White, Mint, prog)
            Canvas(Modifier.fillMaxSize()) {
                if (grid) for (i in 1..2) {
                    drawLine(Color.White.copy(0.25f), Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.5f)
                    drawLine(Color.White.copy(0.25f), Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.5f)
                }
                val q = state.quad
                if (q != null && mode != "qr") {
                    val pts = List(4) { Offset(q[it * 2] * size.width, q[it * 2 + 1] * size.height) }
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); for (i in 1..3) lineTo(pts[i].x, pts[i].y); close() }
                    drawPath(path, col.copy(alpha = 0.18f + 0.17f * prog))
                    drawPath(path, col, style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round))
                    pts.forEach { drawCircle(Color.White, 7.dp.toPx(), it); drawCircle(col, 5.dp.toPx(), it) }
                }
                focusAt?.let { drawCircle(Color.White, 34.dp.toPx(), it, style = Stroke(2.dp.toPx())) }
            }
            LaunchedEffect(focusAt) { if (focusAt != null) { delay(900); focusAt = null } }

            Surface(Modifier.align(Alignment.TopCenter).padding(top = 12.dp), shape = RoundedCornerShape(50), color = Color.Black.copy(0.55f)) {
                Text(note ?: if (mode == "qr") "Point at a QR code or barcode" else state.hint, color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
            }
            if (idFront != null) Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp), shape = RoundedCornerShape(12.dp), color = Brand) {
                Text("Front captured - scan the back", color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 13.sp)
            }
            state.qr?.let { value ->
                Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Scanned", fontWeight = FontWeight.Bold)
                        Text(value, modifier = Modifier.padding(vertical = 8.dp), maxLines = 4)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("scan", value)); Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                            }) { Text("Copy") }
                            if (value.startsWith("http")) Button(onClick = {
                                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(value)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            }) { Text("Open") }
                            Button(onClick = { state.qr = null }) { Text("Scan again") }
                        }
                    }
                }
            }
        }

        // ---- bottom controls ----
        Column(Modifier.fillMaxSize().navigationBarsPadding(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            LazyRow(contentPadding = PaddingValues0, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(MODES) { (id, label) ->
                    val sel = id == mode
                    Surface(onClick = { mode = id }, shape = RoundedCornerShape(50), color = if (sel) Color.White else Color.White.copy(0.12f)) {
                        Text(label, color = if (sel) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.size(52.dp)) {
                    Icon(Icons.Default.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                // shutter with auto-capture progress ring
                Box(Modifier.size(84.dp).clickable(enabled = mode != "qr") { shoot() }, contentAlignment = Alignment.Center) {
                    val p = state.progress
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(Color.White.copy(0.35f), size.minDimension / 2 - 3.dp.toPx(), style = Stroke(4.dp.toPx()))
                        drawArc(Mint, -90f, 360f * p, false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                        drawCircle(if (state.capturing) Color.White.copy(0.6f) else Color.White, size.minDimension / 2 - 12.dp.toPx())
                    }
                }
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    if (count > 0) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.DarkGray).clickable { finish() }) {
                            lastThumb?.let { FileImage(it, Modifier.fillMaxSize(), ContentScale.Crop, version = it.lastModified()) }
                            Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(22.dp).background(Brand.copy(0.85f), CircleShape))
                        }
                        Surface(Modifier.align(Alignment.TopEnd), shape = CircleShape, color = Mint) {
                            Text("$count", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
            }
            Text(if (pending > 0) "Processing $pending…" else if (mode == "batch") "Batch mode - pages are captured automatically" else " ",
                color = Color.White.copy(0.65f), fontSize = 12.sp)
        }
    }
}

private val PaddingValues0 = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
