package com.aim.carrom

import android.graphics.Bitmap
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

data class Blob(val x: Float, val y: Float, val area: Double, val kind: String, val hue: Float)

class ShotDetector {

    private var scale = 1.0f

    fun detect(bmp: Bitmap): List<Blob> {
        val rgb = Mat()
        org.opencv.android.Utils.bitmapToMat(bmp, rgb)
        val hsv = Mat()
        Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV)
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        Imgproc.medianBlur(gray, gray, 3)

        scale = bmp.width / 1080f
        val out = ArrayList<Blob>()

        val circles = Mat()
        val minR = (3.0 * scale).toInt().coerceAtLeast(3)
        val maxR = (14.0 * scale).toInt().coerceAtLeast(8)
        Imgproc.HoughCircles(
            gray, circles, Imgproc.HOUGH_GRADIENT,
            1.2, 22.0, 120.0, 30.0, minR, maxR
        )

        if (!circles.empty()) {
            for (i in 0 until circles.cols()) {
                val data = circles.get(0, i) ?: continue
                if (data.size < 3) continue
                val cx = data[0]
                val cy = data[1]
                val r = data[2]
                val s = sampleHue(hsv, cx.toInt(), cy.toInt())
                val v = s[2]
                val sat = s[1]
                val kind = when {
                    sat < 55 && v > 120 -> "white"
                    sat >= 55 -> "color"
                    v < 70 -> "pocket"
                    else -> "other"
                }
                if (kind == "other") continue
                out.add(Blob(cx.toFloat(), cy.toFloat(), Math.PI * r * r, kind, s[0].toFloat()))
            }
        }

        rgb.release(); hsv.release(); gray.release(); circles.release()
        return out
    }

    private fun sampleHue(hsv: Mat, x: Int, y: Int): DoubleArray {
        val p = DoubleArray(3)
        val yc = y.coerceIn(0, hsv.rows() - 1)
        val xc = x.coerceIn(0, hsv.cols() - 1)
        hsv.get(yc, xc, p)
        return p
    }

    fun pickShot(blobs: List<Blob>): Shot? {
        val whites = blobs.filter { it.kind == "white" }
        val colors = blobs.filter { it.kind == "color" }
        val pocks = blobs.filter { it.kind == "pocket" }
        if (whites.isEmpty() || colors.isEmpty() || pocks.isEmpty()) return null
        val w = whites.maxByOrNull { it.area }!!
        var best: Shot? = null
        for (c in colors) {
            for (p in pocks) {
                val dx = p.x - c.x
                val dy = p.y - c.y
                val L = kotlin.math.hypot(dx, dy)
                if (L < 40 * scale) continue
                val ux = dx / L
                val uy = dy / L
                val perp = Math.abs((w.x - c.x) * uy - (w.y - c.y) * ux)
                if (perp > 18 * scale) continue
                val along = (w.x - c.x) * ux + (w.y - c.y) * uy
                if (along >= 0) continue
                val score = (L - perp * 3).toDouble()
                if (best == null || score > best!!.score) best = Shot(c, p, L.toDouble(), score)
            }
        }
        return best
    }
}

data class Shot(val color: Blob, val pocket: Blob, val dist: Double, val score: Double)
