package com.scanly.app.scan

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Document boundary detector.
 *
 * Instead of relying on a single Canny pass (which fails on white-paper-on-light-table), it runs four
 * independent segmentation strategies, extracts quadrilateral candidates from each, and scores every
 * candidate on edge support along its sides, corner angles, opposite-side parallelism and area.
 * The best-scoring quad wins. Corners are then refined to sub-pixel accuracy.
 */
object EdgeDetector {

    class Result(val pts: List<Float>, val score: Double)
    private class Cand(val p: Array<Point>, val penalty: Double)

    fun detect(bmp: Bitmap, maxSide: Int = 800): Result? {
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        return try { detect(rgba, maxSide) } finally { rgba.release() }
    }

    fun detect(rgba: Mat, maxSide: Int = 800): Result? {
        val sc = min(1.0, maxSide.toDouble() / max(rgba.cols(), rgba.rows()))
        val small = Mat()
        if (sc < 1.0) Imgproc.resize(rgba, small, Size(), sc, sc, Imgproc.INTER_AREA) else rgba.copyTo(small)
        val rgb = Mat()
        Imgproc.cvtColor(small, rgb, Imgproc.COLOR_RGBA2RGB)
        val w = rgb.cols().toDouble()
        val h = rgb.rows().toDouble()

        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val eq = Mat()
        Imgproc.createCLAHE(2.5, Size(8.0, 8.0)).apply(gray, eq)
        val blur = Mat()
        Imgproc.GaussianBlur(eq, blur, Size(5.0, 5.0), 0.0)

        // Edge map used to score how well a candidate quad follows real image edges.
        val t = otsu(blur)
        val support = Mat()
        Imgproc.Canny(blur, support, max(12.0, t * 0.4), max(30.0, t * 0.9))
        Imgproc.dilate(support, support, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
        val sw = support.cols()
        val sdata = ByteArray(support.total().toInt())
        support.get(0, 0, sdata)

        val cands = ArrayList<Cand>()
        val maps = ArrayList<Mat>()
        maps.add(closeFill(support, 7))
        maps.add(channelEdges(rgb))
        maps.add(bgDistanceMask(rgb))
        maps.add(otsuMask(blur))
        for (m in maps) { quads(m, w, h, cands); m.release() }

        var best: Cand? = null
        var bestScore = 0.0
        for (c in cands) {
            val s = score(c, sdata, sw, support.rows(), w, h)
            if (s > bestScore) { bestScore = s; best = c }
        }

        val result = best?.takeIf { bestScore >= 0.42 }?.let { b ->
            val ordered = refine(order(b.p), gray)
            Result(ordered.flatMap { listOf((it.x / w).coerceIn(0.0, 1.0).toFloat(), (it.y / h).coerceIn(0.0, 1.0).toFloat()) }, bestScore)
        }
        listOf(small, rgb, gray, eq, blur, support).forEach { it.release() }
        return result
    }

    /** Laplacian variance, the standard focus measure. Higher = sharper. */
    fun sharpness(gray: Mat): Double {
        val lap = Mat()
        Imgproc.Laplacian(gray, lap, CvType.CV_64F)
        val m = org.opencv.core.MatOfDouble()
        val s = org.opencv.core.MatOfDouble()
        Core.meanStdDev(lap, m, s)
        val sd = s.get(0, 0)[0]
        lap.release()
        return sd * sd
    }

    // ---------- segmentation strategies ----------

    private fun otsu(g: Mat): Double {
        val t = Mat()
        val v = Imgproc.threshold(g, t, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
        t.release()
        return v
    }

    private fun closeFill(edges: Mat, k: Int): Mat {
        val closed = Mat()
        Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(k.toDouble(), k.toDouble())))
        return fillHoles(closed)
    }

    private fun fillHoles(m: Mat): Mat {
        val padded = Mat()
        Core.copyMakeBorder(m, padded, 1, 1, 1, 1, Core.BORDER_CONSTANT, Scalar(0.0))
        val ff = padded.clone()
        val mask = Mat.zeros(ff.rows() + 2, ff.cols() + 2, CvType.CV_8UC1)
        Imgproc.floodFill(ff, mask, Point(0.0, 0.0), Scalar(255.0))
        Core.bitwise_not(ff, ff)
        Core.bitwise_or(padded, ff, ff)
        val out = ff.submat(1, ff.rows() - 1, 1, ff.cols() - 1).clone()
        padded.release(); ff.release(); mask.release(); m.release()
        return out
    }

    /** Canny on each colour channel separately - catches coloured paper on similar-luminance backgrounds. */
    private fun channelEdges(rgb: Mat): Mat {
        val ch = ArrayList<Mat>()
        Core.split(rgb, ch)
        val acc = Mat.zeros(rgb.rows(), rgb.cols(), CvType.CV_8UC1)
        for (c in ch) {
            val b = Mat()
            Imgproc.GaussianBlur(c, b, Size(5.0, 5.0), 0.0)
            val t = otsu(b)
            val e = Mat()
            Imgproc.Canny(b, e, max(10.0, t * 0.35), max(25.0, t * 0.8))
            Core.bitwise_or(acc, e, acc)
            b.release(); e.release(); c.release()
        }
        return closeFill(acc, 9)
    }

    /** Distance of every pixel from the estimated background colour (taken from the frame border). */
    private fun bgDistanceMask(rgb: Mat): Mat {
        val lab = Mat()
        Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
        val w = lab.cols()
        val h = lab.rows()
        val b = max(4, (min(w, h) * 0.04).toInt())
        val strips = listOf(lab.submat(0, b, 0, w), lab.submat(h - b, h, 0, w), lab.submat(0, h, 0, b), lab.submat(0, h, w - b, w))
        val means = strips.map { Core.mean(it).`val` }
        val bg = DoubleArray(3) { i -> means.map { it[i] }.sorted().let { (it[1] + it[2]) / 2 } }
        val ref = Mat(lab.size(), lab.type(), Scalar(bg[0], bg[1], bg[2]))
        val diff = Mat()
        Core.absdiff(lab, ref, diff)
        val ch = ArrayList<Mat>()
        Core.split(diff, ch)
        val dist = Mat()
        Core.addWeighted(ch[0], 0.6, ch[1], 1.0, 0.0, dist)
        Core.addWeighted(dist, 1.0, ch[2], 1.0, 0.0, dist)
        val blur = Mat()
        Imgproc.GaussianBlur(dist, blur, Size(7.0, 7.0), 0.0)
        val mask = Mat()
        Imgproc.threshold(blur, mask, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, k)
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, k)
        listOf(lab, ref, diff, dist, blur).forEach { it.release() }
        ch.forEach { it.release() }
        strips.forEach { it.release() }
        return fillHoles(mask)
    }

    private fun otsuMask(blur: Mat): Mat {
        val m = Mat()
        Imgproc.threshold(blur, m, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
        // documents are normally framed near the centre - make that the foreground
        if (m.get(m.rows() / 2, m.cols() / 2)[0] == 0.0) Core.bitwise_not(m, m)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(11.0, 11.0))
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_OPEN, k)
        Imgproc.morphologyEx(m, m, Imgproc.MORPH_CLOSE, k)
        return fillHoles(m)
    }

    // ---------- candidate extraction ----------

    private fun quads(bin: Mat, w: Double, h: Double, out: MutableList<Cand>) {
        val cs = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin.clone(), cs, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        cs.sortByDescending { Imgproc.contourArea(it) }
        for (c in cs.take(5)) {
            if (Imgproc.contourArea(c) < w * h * 0.08) break
            val hull = MatOfInt()
            Imgproc.convexHull(c, hull)
            val pts = c.toArray()
            val hp = hull.toArray().map { pts[it] }.toTypedArray()
            val h2f = MatOfPoint2f(*hp)
            val peri = Imgproc.arcLength(h2f, true)
            var q: Array<Point>? = null
            for (eps in doubleArrayOf(0.015, 0.02, 0.03, 0.04, 0.055)) {
                val ap = MatOfPoint2f()
                Imgproc.approxPolyDP(h2f, ap, eps * peri, true)
                if (ap.total() == 4L) { q = ap.toArray(); break }
            }
            if (q != null) {
                out.add(Cand(q, 0.0))
            } else {
                val r = Imgproc.minAreaRect(h2f)
                val box = Array(4) { Point() }
                r.points(box)
                out.add(Cand(box, 0.12))
            }
        }
    }

    private fun order(p: Array<Point>): List<Point> {
        val tl = p.minByOrNull { it.x + it.y }!!
        val br = p.maxByOrNull { it.x + it.y }!!
        val tr = p.minByOrNull { it.y - it.x }!!
        val bl = p.maxByOrNull { it.y - it.x }!!
        return listOf(tl, tr, br, bl)
    }

    private fun refine(q: List<Point>, gray: Mat): List<Point> = try {
        val corners = MatOfPoint2f(*q.map { Point(it.x.coerceIn(3.0, gray.cols() - 4.0), it.y.coerceIn(3.0, gray.rows() - 4.0)) }.toTypedArray())
        Imgproc.cornerSubPix(gray, corners, Size(4.0, 4.0), Size(-1.0, -1.0), TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, 20, 0.03))
        corners.toArray().toList()
    } catch (e: Exception) { q }

    // ---------- scoring ----------

    private fun score(c: Cand, edge: ByteArray, ew: Int, eh: Int, w: Double, h: Double): Double {
        val q = order(c.p)
        val ratio = Imgproc.contourArea(MatOfPoint(*q.toTypedArray())) / (w * h)
        if (ratio < 0.08 || ratio > 0.985) return 0.0

        var dev = 0.0
        for (i in 0 until 4) {
            val a = q[(i + 3) % 4]; val b = q[i]; val n = q[(i + 1) % 4]
            val v1x = a.x - b.x; val v1y = a.y - b.y; val v2x = n.x - b.x; val v2y = n.y - b.y
            val cos = (v1x * v2x + v1y * v2y) / (sqrt(v1x * v1x + v1y * v1y) * sqrt(v2x * v2x + v2y * v2y) + 1e-9)
            dev += abs(Math.toDegrees(acos(cos.coerceIn(-1.0, 1.0))) - 90.0)
        }
        val angle = 1.0 - min(1.0, dev / 4.0 / 32.0)

        fun d(a: Point, b: Point) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        val s0 = d(q[0], q[1]); val s1 = d(q[1], q[2]); val s2 = d(q[2], q[3]); val s3 = d(q[3], q[0])
        val parallel = (min(s0, s2) / (max(s0, s2) + 1e-9) + min(s1, s3) / (max(s1, s3) + 1e-9)) / 2

        var hit = 0
        var tot = 0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]
            for (s in 0 until 40) {
                val t = s / 39.0
                val x = (a.x + (b.x - a.x) * t).roundToInt().coerceIn(0, ew - 1)
                val y = (a.y + (b.y - a.y) * t).roundToInt().coerceIn(0, eh - 1)
                tot++
                if (edge[y * ew + x].toInt() != 0) hit++
            }
        }
        val support = hit.toDouble() / tot

        var s = 0.38 * support + 0.24 * angle + 0.14 * parallel + 0.24 * min(1.0, sqrt(ratio) / 0.75)
        if (ratio > 0.95) s *= 0.7
        return s - c.penalty
    }
}
