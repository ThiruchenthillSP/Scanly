package com.scanly.app.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.exifinterface.media.ExifInterface
import com.scanly.app.data.Filter
import com.scanly.app.data.Markup
import com.scanly.app.data.Page
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object Imaging {

    // ---------- decoding ----------

    fun decode(file: File, maxSide: Int = 3200): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        var bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val deg = when (runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
            6 -> 90; 3 -> 180; 8 -> 270; else -> 0
        }
        if (deg != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        val m = max(bmp.width, bmp.height)
        if (m > maxSide) {
            val f = maxSide.toFloat() / m
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
        }
        return bmp
    }

    fun scaled(b: Bitmap, maxSide: Int): Bitmap {
        val m = max(b.width, b.height)
        if (m <= maxSide) return b
        val f = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt(), (b.height * f).toInt(), true)
    }

    fun sharpness(b: Bitmap): Double {
        val m = Mat(); Utils.bitmapToMat(scaled(b, 1000), m)
        val g = Mat(); Imgproc.cvtColor(m, g, Imgproc.COLOR_RGBA2GRAY)
        val v = EdgeDetector.sharpness(g)
        m.release(); g.release()
        return v
    }

    // ---------- geometry ----------

    fun warp(src: Mat, c: List<Float>, maxOut: Int = 3000): Mat {
        val w = src.cols().toDouble(); val h = src.rows().toDouble()
        val p = List(4) { Point(c[it * 2] * w, c[it * 2 + 1] * h) }
        val wTop = hypot(p[1].x - p[0].x, p[1].y - p[0].y); val wBot = hypot(p[2].x - p[3].x, p[2].y - p[3].y)
        val hL = hypot(p[3].x - p[0].x, p[3].y - p[0].y); val hR = hypot(p[2].x - p[1].x, p[2].y - p[1].y)
        var ow = max(wTop, wBot); var oh = max(hL, hR)
        val k = min(1.0, maxOut / max(ow, oh))
        ow = max(16.0, ow * k); oh = max(16.0, oh * k)
        val srcPts = MatOfPoint2f(*p.toTypedArray())
        val dst = MatOfPoint2f(Point(0.0, 0.0), Point(ow - 1, 0.0), Point(ow - 1, oh - 1), Point(0.0, oh - 1))
        val m = Imgproc.getPerspectiveTransform(srcPts, dst)
        val out = Mat()
        Imgproc.warpPerspective(src, out, m, Size(ow, oh), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        return out
    }

    private fun rotate(m: Mat, deg: Int) {
        when (((deg % 360) + 360) % 360) {
            90 -> Core.rotate(m, m, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(m, m, Core.ROTATE_180)
            270 -> Core.rotate(m, m, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
    }

    // ---------- filters (input/output: 3-channel RGB) ----------

    private fun removeShadow(rgb: Mat): Mat {
        val planes = ArrayList<Mat>(); Core.split(rgb, planes)
        val out = ArrayList<Mat>()
        for (p in planes) {
            val small = Mat(); Imgproc.resize(p, small, Size(), 0.25, 0.25, Imgproc.INTER_AREA)
            Imgproc.dilate(small, small, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0)))
            Imgproc.medianBlur(small, small, 9)
            val bg = Mat(); Imgproc.resize(small, bg, p.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
            val diff = Mat(); Core.absdiff(p, bg, diff)
            Core.bitwise_not(diff, diff)
            Core.normalize(diff, diff, 0.0, 255.0, Core.NORM_MINMAX)
            out.add(diff); small.release(); bg.release(); p.release()
        }
        val r = Mat(); Core.merge(out, r); out.forEach { it.release() }
        return r
    }

    private fun gray3(rgb: Mat): Mat { val g = Mat(); Imgproc.cvtColor(rgb, g, Imgproc.COLOR_RGB2GRAY); return g }

    fun applyFilter(rgb: Mat, f: Filter): Mat {
        when (f) {
            Filter.ORIGINAL -> return rgb
            Filter.MAGIC -> {
                val s = removeShadow(rgb)
                s.convertTo(s, -1, 1.18, -14.0)
                val lab = Mat(); Imgproc.cvtColor(s, lab, Imgproc.COLOR_RGB2Lab)
                val ch = ArrayList<Mat>(); Core.split(lab, ch)
                Imgproc.createCLAHE(1.6, Size(8.0, 8.0)).apply(ch[0], ch[0])
                Core.merge(ch, lab); Imgproc.cvtColor(lab, s, Imgproc.COLOR_Lab2RGB)
                lab.release(); ch.forEach { it.release() }
                return s
            }
            Filter.NO_SHADOW -> return removeShadow(rgb)
            Filter.LIGHTEN -> {
                val s = removeShadow(rgb); s.convertTo(s, -1, 1.1, 28.0); return s
            }
            Filter.GRAY -> {
                val g = gray3(rgb); val o = Mat(); Imgproc.cvtColor(g, o, Imgproc.COLOR_GRAY2RGB); g.release(); return o
            }
            Filter.BW -> {
                val g = gray3(rgb)
                Imgproc.GaussianBlur(g, g, Size(3.0, 3.0), 0.0)
                val bin = Mat()
                Imgproc.adaptiveThreshold(g, bin, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 41, 14.0)
                val o = Mat(); Imgproc.cvtColor(bin, o, Imgproc.COLOR_GRAY2RGB); g.release(); bin.release(); return o
            }
            Filter.ECO -> {
                val s = removeShadow(rgb); val g = gray3(s)
                val lut = Mat(1, 256, CvType.CV_8UC1)
                for (i in 0..255) lut.put(0, i, byteArrayOf((if (i > 170) 255 else (i * 1.5).toInt().coerceAtMost(255)).toByte()))
                Core.LUT(g, lut, g)
                val o = Mat(); Imgproc.cvtColor(g, o, Imgproc.COLOR_GRAY2RGB); s.release(); g.release(); return o
            }
            Filter.SHARP -> {
                val b = Mat(); Imgproc.GaussianBlur(rgb, b, Size(0.0, 0.0), 3.0)
                val o = Mat(); Core.addWeighted(rgb, 1.7, b, -0.7, 0.0, o); b.release(); return o
            }
        }
    }

    // ---------- full pipeline ----------

    /** warp -> rotate -> filter -> brightness/contrast -> markup. */
    fun render(orig: Bitmap, p: Page, maxOut: Int = 3000): Bitmap {
        val rgba = Mat(); Utils.bitmapToMat(orig, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB); rgba.release()
        var m = if (p.noCrop) rgb else warp(rgb, p.corners, maxOut).also { rgb.release() }
        rotate(m, p.rotation)
        m = applyFilter(m, p.filter)
        if (p.brightness != 0 || p.contrast != 0) m.convertTo(m, -1, 1.0 + p.contrast / 100.0, p.brightness * 1.4)
        val out = Mat(); Imgproc.cvtColor(m, out, Imgproc.COLOR_RGB2RGBA)
        val bmp = Bitmap.createBitmap(out.cols(), out.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(out, bmp)
        m.release(); out.release()
        if (p.markup.isNotEmpty()) drawMarkup(Canvas(bmp), bmp.width.toFloat(), bmp.height.toFloat(), p.markup)
        return bmp
    }

    // ---------- markup ----------

    fun drawMarkup(c: Canvas, w: Float, h: Float, items: List<Markup>, stampLoader: (() -> Bitmap?)? = null) {
        val sig by lazy { stampLoader?.invoke() ?: signatureBitmap }
        for (it in items) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = it.color }
            when (it.kind) {
                "pen", "hl" -> {
                    paint.style = Paint.Style.STROKE; paint.strokeJoin = Paint.Join.ROUND
                    paint.strokeCap = if (it.kind == "pen") Paint.Cap.ROUND else Paint.Cap.SQUARE
                    paint.strokeWidth = it.size * w * (if (it.kind == "hl") 4f else 1f)
                    if (it.kind == "hl") paint.alpha = 95
                    val path = Path()
                    for (i in 0 until it.pts.size / 2) {
                        val x = it.pts[i * 2] * w; val y = it.pts[i * 2 + 1] * h
                        if (i == 0) { path.moveTo(x, y); path.lineTo(x + 0.1f, y + 0.1f) } else path.lineTo(x, y)
                    }
                    c.drawPath(path, paint)
                }
                "text" -> { paint.textSize = it.size * w; c.drawText(it.text, it.x * w, it.y * h, paint) }
                "wm" -> {
                    paint.textSize = it.size * w; paint.alpha = 70; paint.textAlign = Paint.Align.CENTER
                    c.save(); c.rotate(-30f, w / 2, h / 2); c.drawText(it.text, w / 2, h / 2, paint); c.restore()
                }
                "stamp" -> sig?.let { s ->
                    val dw = it.size * w; val dh = dw * s.height / s.width
                    c.drawBitmap(s, null, android.graphics.RectF(it.x * w - dw / 2, it.y * h - dh / 2, it.x * w + dw / 2, it.y * h + dh / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
        }
    }

    /** Set by Repo.init to the saved signature PNG (if any). */
    @Volatile var signatureBitmap: Bitmap? = null

    // ---------- helpers ----------

    fun composeId(front: Bitmap, back: Bitmap): Bitmap {
        val w = 2480; val h = 3508
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.WHITE)
        val cw = (w * 0.62f).toInt()
        fun put(b: Bitmap, top: Int) {
            val ch = (cw * b.height / b.width.toFloat()).toInt()
            c.drawBitmap(b, null, android.graphics.Rect((w - cw) / 2, top, (w + cw) / 2, top + ch), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        put(front, 520); put(back, 1900)
        return bmp
    }
}
