package com.scanly.app.data

import org.json.JSONArray
import org.json.JSONObject

enum class Filter(val label: String) {
    ORIGINAL("Original"), MAGIC("Magic"), BW("B&W"), GRAY("Gray"),
    LIGHTEN("Lighten"), NO_SHADOW("No shadow"), SHARP("Sharpen"), ECO("Eco ink")
}

/** One markup item. All coordinates are normalised (0..1) relative to the page image. */
data class Markup(
    val kind: String,                 // pen | hl | text | stamp | wm
    val color: Int = 0xFF1E40AF.toInt(),
    val size: Float = 0.006f,         // fraction of page width
    val pts: List<Float> = emptyList(),
    val text: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
)

data class Page(
    val id: String,
    val corners: List<Float> = FULL,  // tl, tr, br, bl as x,y pairs (normalised)
    val filter: Filter = Filter.MAGIC,
    val rotation: Int = 0,            // 0, 90, 180, 270
    val brightness: Int = 0,          // -100..100
    val contrast: Int = 0,            // -100..100
    val noCrop: Boolean = false,
    val ocr: String = "",
    val markup: List<Markup> = emptyList(),
) {
    companion object {
        val FULL = listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
    }
}

data class Doc(
    val id: String,
    val name: String,
    val created: Long,
    val modified: Long,
    val pages: List<Page> = emptyList(),
    val fav: Boolean = false,
    val trashed: Boolean = false,
    val folder: String = "",
)

// ---------- JSON ----------

private fun List<Float>.toJson() = JSONArray().also { a -> forEach { a.put(it.toDouble()) } }
private fun JSONArray.floats() = List(length()) { getDouble(it).toFloat() }

fun Markup.toJson() = JSONObject().put("k", kind).put("c", color).put("s", size.toDouble())
    .put("p", pts.toJson()).put("t", text).put("x", x.toDouble()).put("y", y.toDouble())

fun markupFrom(j: JSONObject) = Markup(
    j.getString("k"), j.getInt("c"), j.getDouble("s").toFloat(),
    j.optJSONArray("p")?.floats() ?: emptyList(), j.optString("t"),
    j.optDouble("x", 0.5).toFloat(), j.optDouble("y", 0.5).toFloat(),
)

fun Page.toJson() = JSONObject().put("id", id).put("c", corners.toJson()).put("f", filter.name)
    .put("r", rotation).put("b", brightness).put("ct", contrast).put("nc", noCrop).put("o", ocr)
    .put("m", JSONArray().also { a -> markup.forEach { a.put(it.toJson()) } })

fun pageFrom(j: JSONObject) = Page(
    id = j.getString("id"),
    corners = j.getJSONArray("c").floats(),
    filter = runCatching { Filter.valueOf(j.getString("f")) }.getOrDefault(Filter.MAGIC),
    rotation = j.optInt("r"), brightness = j.optInt("b"), contrast = j.optInt("ct"),
    noCrop = j.optBoolean("nc"), ocr = j.optString("o"),
    markup = j.optJSONArray("m")?.let { a -> List(a.length()) { markupFrom(a.getJSONObject(it)) } } ?: emptyList(),
)

fun Doc.toJson() = JSONObject().put("id", id).put("n", name).put("cr", created).put("md", modified)
    .put("fv", fav).put("tr", trashed).put("fo", folder)
    .put("pg", JSONArray().also { a -> pages.forEach { a.put(it.toJson()) } })

fun docFrom(j: JSONObject) = Doc(
    id = j.getString("id"), name = j.getString("n"), created = j.getLong("cr"), modified = j.getLong("md"),
    fav = j.optBoolean("fv"), trashed = j.optBoolean("tr"), folder = j.optString("fo"),
    pages = j.getJSONArray("pg").let { a -> List(a.length()) { pageFrom(a.getJSONObject(it)) } },
)
