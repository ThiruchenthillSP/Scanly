package com.scanly.app.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.scanly.app.scan.Imaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object Prefs {
    private lateinit var sp: SharedPreferences
    var theme by mutableIntStateOf(0)          // 0 system, 1 light, 2 dark
    var autoCapture by mutableStateOf(true)
    var speed by mutableIntStateOf(1)          // 0 fast, 1 balanced, 2 careful
    var grid by mutableStateOf(false)
    var haptics by mutableStateOf(true)
    var appLock by mutableStateOf(false)
    var defaultFilter by mutableStateOf(Filter.MAGIC)
    var pageSize by mutableIntStateOf(0)       // 0 A4, 1 Letter, 2 fit image
    var pdfQuality by mutableIntStateOf(1)     // 0 low, 1 medium, 2 high
    var listView by mutableStateOf(false)
    var saveOriginals by mutableStateOf(true)

    fun init(c: Context) {
        sp = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        theme = sp.getInt("theme", 0); autoCapture = sp.getBoolean("auto", true); speed = sp.getInt("speed", 1)
        grid = sp.getBoolean("grid", false); haptics = sp.getBoolean("hap", true); appLock = sp.getBoolean("lock", false)
        defaultFilter = runCatching { Filter.valueOf(sp.getString("filter", "MAGIC")!!) }.getOrDefault(Filter.MAGIC)
        pageSize = sp.getInt("psize", 0); pdfQuality = sp.getInt("pq", 1); listView = sp.getBoolean("list", false)
        saveOriginals = sp.getBoolean("orig", true)
    }

    fun save() = sp.edit().putInt("theme", theme).putBoolean("auto", autoCapture).putInt("speed", speed)
        .putBoolean("grid", grid).putBoolean("hap", haptics).putBoolean("lock", appLock)
        .putString("filter", defaultFilter.name).putInt("psize", pageSize).putInt("pq", pdfQuality)
        .putBoolean("list", listView).putBoolean("orig", saveOriginals).apply()
}

object Repo {
    lateinit var root: File
    val docs = mutableStateListOf<Doc>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(c: Context) {
        root = File(c.filesDir, "docs").also { it.mkdirs() }
        val idx = File(root, "index.json")
        if (idx.exists()) runCatching {
            val a = JSONArray(idx.readText())
            docs.addAll(List(a.length()) { docFrom(a.getJSONObject(it)) })
        }
        reloadSignature()
    }

    fun newId() = UUID.randomUUID().toString().take(12)
    fun dir(d: String) = File(root, d).also { it.mkdirs() }
    fun orig(d: String, p: String) = File(dir(d), "$p.jpg")
    fun out(d: String, p: String) = File(dir(d), "$p.out.jpg")
    fun thumb(d: String, p: String) = File(dir(d), "$p.th.jpg")
    val signatureFile get() = File(root, "signature.png")
    fun reloadSignature() { Imaging.signatureBitmap = if (signatureFile.exists()) BitmapFactory.decodeFile(signatureFile.path) else null }

    fun get(id: String?) = docs.firstOrNull { it.id == id }

    /** Must be called on the main thread. */
    fun put(d: Doc) {
        val i = docs.indexOfFirst { it.id == d.id }
        val nd = d.copy(modified = System.currentTimeMillis())
        if (i >= 0) docs[i] = nd else docs.add(0, nd)
        persist()
    }

    fun createDoc(name: String? = null): Doc {
        val n = name ?: "Scan " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.getDefault()).format(java.util.Date())
        val d = Doc(newId(), n, System.currentTimeMillis(), System.currentTimeMillis())
        put(d); return d
    }

    fun persist() {
        val snap = docs.toList()
        scope.launch {
            synchronized(this@Repo) {
                val a = JSONArray(); snap.forEach { a.put(it.toJson()) }
                File(root, "index.json").writeText(a.toString())
            }
        }
    }

    suspend fun addPage(docId: String, p: Page) = withContext(Dispatchers.Main.immediate) {
        get(docId)?.let { put(it.copy(pages = it.pages + p)) }
    }

    suspend fun updatePage(docId: String, p: Page) = withContext(Dispatchers.Main.immediate) {
        get(docId)?.let { d -> put(d.copy(pages = d.pages.map { if (it.id == p.id) p else it })) }
    }

    /** Renders the full-resolution result and thumbnail to disk. Call off the main thread. */
    fun renderAndSave(docId: String, p: Page) {
        val src = Imaging.decode(orig(docId, p.id), 3200) ?: return
        val bmp = Imaging.render(src, p)
        save(bmp, out(docId, p.id), 92)
        save(Imaging.scaled(bmp, 520), thumb(docId, p.id), 80)
        src.recycle(); bmp.recycle()
    }

    private fun save(b: Bitmap, f: File, q: Int) = FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, q, it) }

    fun deletePageFiles(docId: String, pid: String) {
        orig(docId, pid).delete(); out(docId, pid).delete(); thumb(docId, pid).delete()
    }

    fun deleteDoc(id: String) {
        docs.removeAll { it.id == id }; File(root, id).deleteRecursively(); persist()
    }

    fun duplicatePage(docId: String, p: Page): Page {
        val np = p.copy(id = newId())
        listOf(orig(docId, p.id) to orig(docId, np.id), out(docId, p.id) to out(docId, np.id), thumb(docId, p.id) to thumb(docId, np.id))
            .forEach { (a, b) -> if (a.exists()) a.copyTo(b, true) }
        return np
    }

    /** Move a page (with files) to another document. */
    fun movePageFiles(from: String, to: String, pid: String) {
        listOf(orig(from, pid) to orig(to, pid), out(from, pid) to out(to, pid), thumb(from, pid) to thumb(to, pid))
            .forEach { (a, b) -> if (a.exists()) a.copyTo(b, true) }
    }
}
