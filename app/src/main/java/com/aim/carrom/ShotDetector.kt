package com.aim.carrom

import android.graphics.Bitmap
import android.util.Log
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * ডিটেক্ট করা প্রতিটি বল/পকেটের অবস্থান ও ব্যাসার্ধ।
 */
data class DetectedCircle(
    val x: Float,
    val y: Float,
    val radius: Float,
    val kind: BallKind
)

enum class BallKind {
    WHITE,
    COLOR,
    RED,
    STRIKER,
    POCKET
}

/**
 * একটি স্ক্রিন ফ্রেম বিশ্লেষণের পূর্ণ ফলাফল।
 */
data class DetectionResult(
    val boardRect: Rect,
    val screenWidth: Int,
    val screenHeight: Int,
    val whiteBalls: List<DetectedCircle>,
    val colorBalls: List<DetectedCircle>,
    val redBall: DetectedCircle?,
    val pockets: List<DetectedCircle>,
    val striker: DetectedCircle?,
    val estimatedBallRadius: Float,
    val processingMs: Long
) {
    val totalColorCount: Int
        get() = colorBalls.size + if (redBall != null) 1 else 0

    fun debugSummary(): String {
        val strikerText = striker?.let { "(${it.x.toInt()},${it.y.toInt()})" } ?: "none"
        return "white=${whiteBalls.size} | color=$totalColorCount | pocket=${pockets.size} | striker=$strikerText"
    }
}

/**
 * OpenCV 4.9.0 ব্যবহার করে ক্যারম বোর্ড, পকেট, সাদা বল, রঙিন/কালো বল,
 * লাল কুইন এবং স্ট্রাইকার শনাক্ত করে।
 */
class ShotDetector {

    companion object {
        const val DEBUG_TAG = "CarromAimDebug"
    }

    /**
     * logcat আউটপুট দেখে সহজেই টিউন করার জন্য HSV ও জ্যামিতিক থ্রেশহোল্ডসমূহ।
     */
    object Thresholds {
        // সাদা বল (কম saturation, উচ্চ brightness)
        val whiteLower = Scalar(0.0, 0.0, 185.0)
        val whiteUpper = Scalar(180.0, 58.0, 255.0)

        // লাল কুইন বল (HSV এর দুটি রেঞ্জ)
        val redLower1 = Scalar(0.0, 110.0, 80.0)
        val redUpper1 = Scalar(12.0, 255.0, 255.0)
        val redLower2 = Scalar(165.0, 110.0, 80.0)
        val redUpper2 = Scalar(180.0, 255.0, 255.0)

        // কালো/গাঢ় রঙিন বল (কম value)
        val darkLower = Scalar(0.0, 0.0, 0.0)
        val darkUpper = Scalar(180.0, 255.0, 72.0)

        // উজ্জ্বল রঙিন বল (নীল/সবুজ/কমলা/হলুদ থিমের ক্যারম বল)
        val saturatedColorLower = Scalar(13.0, 105.0, 80.0)
        val saturatedColorUpper = Scalar(164.0, 255.0, 255.0)

        // পকেট (অত্যন্ত গাঢ় বৃত্তাকার কোণা)
        val pocketLower = Scalar(0.0, 0.0, 0.0)
        val pocketUpper = Scalar(180.0, 255.0, 48.0)

        // বল ও পকেটের আপেক্ষিক আকার (বোর্ডের প্রস্থের অনুপাতে)
        const val BALL_MIN_RADIUS_RATIO = 0.017f
        const val BALL_MAX_RADIUS_RATIO = 0.044f
        const val STRIKER_MIN_RADIUS_RATIO = 0.032f
        const val STRIKER_MAX_RADIUS_RATIO = 0.068f
        const val POCKET_MIN_RADIUS_RATIO = 0.035f
        const val POCKET_MAX_RADIUS_RATIO = 0.082f

        const val MIN_CIRCULARITY = 0.42
        const val BOARD_TOP_RATIO_FALLBACK = 0.22
        const val BOARD_SIDE_MARGIN_RATIO = 0.03
    }

    /**
     * একটি Bitmap ফ্রেমে সব বল ও পকেট শনাক্ত করে DetectionResult ফেরত দেয়।
     */
    fun detect(bitmap: Bitmap, verboseLog: Boolean = false): DetectionResult {
        val startNs = System.nanoTime()
        val rgba = Mat()
        val bgr = Mat()
        val hsv = Mat()

        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)

            val boardRect = detectBoardRect(bgr)
            val boardMat = Mat(bgr, boardRect)
            try {
                Imgproc.cvtColor(boardMat, hsv, Imgproc.COLOR_BGR2HSV)
                val boardW = boardRect.width.toFloat()
                val boardH = boardRect.height.toFloat()

                val minBallR = boardW * Thresholds.BALL_MIN_RADIUS_RATIO
                val maxBallR = boardW * Thresholds.BALL_MAX_RADIUS_RATIO
                val minStrikerR = boardW * Thresholds.STRIKER_MIN_RADIUS_RATIO
                val maxStrikerR = boardW * Thresholds.STRIKER_MAX_RADIUS_RATIO
                val minPocketR = boardW * Thresholds.POCKET_MIN_RADIUS_RATIO
                val maxPocketR = boardW * Thresholds.POCKET_MAX_RADIUS_RATIO

                // ১. পকেট শনাক্তকরণ (৪ কোণার গাঢ় বৃত্ত)
                val pocketsLocal = detectPockets(hsv, boardW, boardH, minPocketR, maxPocketR)

                // ২. সাদা বল ও স্ট্রাইকার শনাক্তকরণ
                val whiteMask = Mat()
                val whiteCandidates: List<DetectedCircle>
                try {
                    Core.inRange(hsv, Thresholds.whiteLower, Thresholds.whiteUpper, whiteMask)
                    applyMorphology(whiteMask, 3)
                    val rawWhite = extractCircularBlobs(
                        whiteMask,
                        minBallR,
                        maxStrikerR,
                        BallKind.WHITE
                    )
                    // স্ট্রাইকার সাধারণত নিচের বেসলাইনে থাকে ও একটু বড় হয়
                    val strikerCandidate = rawWhite
                        .filter { c ->
                            c.radius >= minStrikerR * 0.9f &&
                                c.y >= boardH * 0.68f &&
                                c.y <= boardH * 0.93f &&
                                c.x >= boardW * 0.12f &&
                                c.x <= boardW * 0.88f
                        }
                        .maxByOrNull { it.radius }

                    whiteCandidates = rawWhite.filter { c ->
                        val isStriker = strikerCandidate != null &&
                            hypot(c.x - strikerCandidate.x, c.y - strikerCandidate.y) < maxBallR * 1.1f
                        !isStriker && c.radius <= maxBallR
                    }.filterNotNearAny(pocketsLocal, maxPocketR * 0.95f)

                    val strikerGlobal = strikerCandidate?.let {
                        DetectedCircle(
                            x = it.x + boardRect.x,
                            y = it.y + boardRect.y,
                            radius = it.radius,
                            kind = BallKind.STRIKER
                        )
                    }

                    // ৩. লাল কুইন শনাক্তকরণ
                    val redMask = detectRedMask(hsv)
                    val redLocal = try {
                        applyMorphology(redMask, 3)
                        extractCircularBlobs(redMask, minBallR, maxBallR, BallKind.RED)
                            .filterNotNearAny(pocketsLocal, maxPocketR * 0.95f)
                            .maxByOrNull { it.radius }
                    } finally {
                        redMask.release()
                    }

                    // ৪. কালো ও গাঢ় রঙিন বল শনাক্তকরণ (পকেটের কোণা বাদে)
                    val colorMask = Mat()
                    val darkMask = Mat()
                    val satMask = Mat()
                    val colorLocal = try {
                        Core.inRange(hsv, Thresholds.darkLower, Thresholds.darkUpper, darkMask)
                        Core.inRange(
                            hsv,
                            Thresholds.saturatedColorLower,
                            Thresholds.saturatedColorUpper,
                            satMask
                        )
                        Core.bitwise_or(darkMask, satMask, colorMask)
                        applyMorphology(colorMask, 3)

                        extractCircularBlobs(colorMask, minBallR, maxBallR, BallKind.COLOR)
                            .filterNotNearAny(pocketsLocal, maxPocketR * 1.15f)
                            .filterNotNearAny(whiteCandidates, maxBallR * 0.9f)
                            .filterNotNearAny(listOfNotNull(redLocal), maxBallR * 0.9f)
                    } finally {
                        colorMask.release()
                        darkMask.release()
                        satMask.release()
                    }

                    val whiteGlobal = whiteCandidates.toGlobal(boardRect)
                    val colorGlobal = colorLocal.toGlobal(boardRect)
                    val redGlobal = redLocal?.toGlobal(boardRect)
                    val pocketsGlobal = pocketsLocal.toGlobal(boardRect)

                    val allRadii = (whiteGlobal + colorGlobal + listOfNotNull(redGlobal)).map { it.radius }
                    val estimatedRadius = if (allRadii.isNotEmpty()) {
                        allRadii.average().toFloat()
                    } else {
                        (minBallR + maxBallR) * 0.5f
                    }

                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                    val result = DetectionResult(
                        boardRect = boardRect,
                        screenWidth = bitmap.width,
                        screenHeight = bitmap.height,
                        whiteBalls = whiteGlobal,
                        colorBalls = colorGlobal,
                        redBall = redGlobal,
                        pockets = pocketsGlobal,
                        striker = strikerGlobal,
                        estimatedBallRadius = estimatedRadius,
                        processingMs = elapsedMs
                    )

                    if (verboseLog) {
                        logDetectionDebug(result)
                    }
                    return result
                } finally {
                    whiteMask.release()
                }
            } finally {
                boardMat.release()
            }
        } finally {
            rgba.release()
            bgr.release()
            hsv.release()
        }
    }

    /**
     * Carrom বোর্ডের বর্গাকার অংশ শনাক্ত করে। ব্যর্থ হলে মাঝখানের বর্গাকার ফ্রেম নেয়।
     */
    private fun detectBoardRect(bgr: Mat): Rect {
        val w = bgr.cols()
        val h = bgr.rows()
        val gray = Mat()
        val blurred = Mat()
        val edges = Mat()
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()

        try {
            Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(blurred, edges, 50.0, 150.0)
            applyMorphology(edges, 5, Imgproc.MORPH_CLOSE)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            val minSide = min(w, h) * 0.65
            val maxSide = min(w, h) * 0.99
            var bestRect: Rect? = null
            var bestArea = 0.0

            for (contour in contours) {
                val rect = Imgproc.boundingRect(contour)
                val aspect = rect.width.toDouble() / max(1, rect.height).toDouble()
                val area = rect.width.toDouble() * rect.height.toDouble()
                if (aspect in 0.85..1.18 &&
                    rect.width >= minSide &&
                    rect.width <= maxSide &&
                    area > bestArea
                ) {
                    bestArea = area
                    bestRect = rect
                }
                contour.release()
            }

            if (bestRect != null) {
                return clampRect(bestRect, w, h)
            }
        } finally {
            gray.release()
            blurred.release()
            edges.release()
            hierarchy.release()
        }

        // ফলোব্যাক: স্ক্রিনের প্রস্থ অনুযায়ী কেন্দ্রীয় বর্গাকার বোর্ড
        val margin = (w * Thresholds.BOARD_SIDE_MARGIN_RATIO).toInt()
        val side = min(w - margin * 2, h - 20)
        val top = ((h * Thresholds.BOARD_TOP_RATIO_FALLBACK).toInt()).coerceIn(0, max(0, h - side))
        return clampRect(Rect(margin, top, side, side), w, h)
    }

    /**
     * ৪ কোণার পকেট গাঢ় বৃত্ত দেখে শনাক্ত করে; কোনো কোণা না পাওয়া গেলে জ্যামিতিক কোণা নেয়।
     */
    private fun detectPockets(
        hsv: Mat,
        boardW: Float,
        boardH: Float,
        minPocketR: Float,
        maxPocketR: Float
    ): List<DetectedCircle> {
        val pocketMask = Mat()
        val found = try {
            Core.inRange(hsv, Thresholds.pocketLower, Thresholds.pocketUpper, pocketMask)
            applyMorphology(pocketMask, 5)
            extractCircularBlobs(pocketMask, minPocketR, maxPocketR, BallKind.POCKET)
        } finally {
            pocketMask.release()
        }

        val inset = boardW * 0.085f
        val expectedCorners = listOf(
            Point(inset.toDouble(), inset.toDouble()),
            Point((boardW - inset).toDouble(), inset.toDouble()),
            Point(inset.toDouble(), (boardH - inset).toDouble()),
            Point((boardW - inset).toDouble(), (boardH - inset).toDouble())
        )
        val defaultRadius = (minPocketR + maxPocketR) * 0.5f

        val resolved = ArrayList<DetectedCircle>(4)
        for (corner in expectedCorners) {
            val match = found
                .filter { hypot(it.x - corner.x.toFloat(), it.y - corner.y.toFloat()) <= boardW * 0.14f }
                .minByOrNull { hypot(it.x - corner.x.toFloat(), it.y - corner.y.toFloat()) }

            if (match != null) {
                resolved.add(match)
            } else {
                // ফলোব্যাক জ্যামিতিক পকেট কোণা (আংশিক ঢাকা থাকলেও শট হিসাব করা যায়)
                resolved.add(
                    DetectedCircle(
                        x = corner.x.toFloat(),
                        y = corner.y.toFloat(),
                        radius = defaultRadius,
                        kind = BallKind.POCKET
                    )
                )
            }
        }
        return resolved
    }

    private fun detectRedMask(hsv: Mat): Mat {
        val m1 = Mat()
        val m2 = Mat()
        val combined = Mat()
        try {
            Core.inRange(hsv, Thresholds.redLower1, Thresholds.redUpper1, m1)
            Core.inRange(hsv, Thresholds.redLower2, Thresholds.redUpper2, m2)
            Core.bitwise_or(m1, m2, combined)
        } finally {
            m1.release()
            m2.release()
        }
        return combined
    }

    private fun extractCircularBlobs(
        mask: Mat,
        minRadius: Float,
        maxRadius: Float,
        kind: BallKind
    ): List<DetectedCircle> {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        val circles = ArrayList<DetectedCircle>()

        try {
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            for (contour in contours) {
                try {
                    val area = Imgproc.contourArea(contour)
                    val minArea = Math.PI * minRadius * minRadius * 0.45
                    val maxArea = Math.PI * maxRadius * maxRadius * 1.45
                    if (area < minArea || area > maxArea) continue

                    val c2f = MatOfPoint2f(*contour.toArray())
                    try {
                        val perimeter = Imgproc.arcLength(c2f, true)
                        if (perimeter <= 1.0) continue
                        val circularity = 4.0 * Math.PI * area / (perimeter * perimeter)
                        if (circularity < Thresholds.MIN_CIRCULARITY) continue

                        val center = Point()
                        val radiusArr = FloatArray(1)
                        Imgproc.minEnclosingCircle(c2f, center, radiusArr)
                        val r = radiusArr[0]
                        if (r in minRadius..maxRadius) {
                            circles.add(
                                DetectedCircle(
                                    x = center.x.toFloat(),
                                    y = center.y.toFloat(),
                                    radius = r,
                                    kind = kind
                                )
                            )
                        }
                    } finally {
                        c2f.release()
                    }
                } finally {
                    contour.release()
                }
            }
        } finally {
            hierarchy.release()
        }

        // কাছাকাছি ডুপ্লিকেট বৃত্ত বাদ দেওয়া
        val deduplicated = ArrayList<DetectedCircle>()
        for (circle in circles.sortedByDescending { it.radius }) {
            val overlaps = deduplicated.any {
                hypot(circle.x - it.x, circle.y - it.y) < max(circle.radius, it.radius) * 0.85f
            }
            if (!overlaps) {
                deduplicated.add(circle)
            }
        }
        return deduplicated
    }

    private fun applyMorphology(
        mask: Mat,
        kernelSize: Int,
        op: Int = Imgproc.MORPH_OPEN
    ) {
        val kernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(kernelSize.toDouble(), kernelSize.toDouble())
        )
        try {
            Imgproc.morphologyEx(mask, mask, op, kernel)
        } finally {
            kernel.release()
        }
    }

    private fun clampRect(rect: Rect, width: Int, height: Int): Rect {
        val x = rect.x.coerceIn(0, max(0, width - 1))
        val y = rect.y.coerceIn(0, max(0, height - 1))
        val w = rect.width.coerceIn(1, width - x)
        val h = rect.height.coerceIn(1, height - y)
        return Rect(x, y, w, h)
    }

    private fun List<DetectedCircle>.filterNotNearAny(
        others: List<DetectedCircle>,
        minDist: Float
    ): List<DetectedCircle> {
        if (others.isEmpty()) return this
        return filter { c ->
            others.none { o -> hypot(c.x - o.x, c.y - o.y) < minDist }
        }
    }

    private fun DetectedCircle.toGlobal(board: Rect): DetectedCircle {
        return copy(x = x + board.x, y = y + board.y)
    }

    private fun List<DetectedCircle>.toGlobal(board: Rect): List<DetectedCircle> {
        return map { it.toGlobal(board) }
    }

    private fun logDetectionDebug(result: DetectionResult) {
        val b = result.boardRect
        Log.i(
            DEBUG_TAG,
            "COUNT => white=${result.whiteBalls.size}, color=${result.totalColorCount} " +
                "(dark/sat=${result.colorBalls.size}, red=${if (result.redBall != null) 1 else 0}), " +
                "pocket=${result.pockets.size}, striker=${if (result.striker != null) 1 else 0}, " +
                "board=[x=${b.x},y=${b.y},w=${b.width},h=${b.height}], time=${result.processingMs}ms"
        )
        if (result.whiteBalls.isNotEmpty()) {
            Log.d(
                DEBUG_TAG,
                "WHITE: " + result.whiteBalls.take(6)
                    .joinToString { "(${it.x.toInt()},${it.y.toInt()},r=${it.radius.toInt()})" }
            )
        }
        if (result.colorBalls.isNotEmpty() || result.redBall != null) {
            val allColors = result.colorBalls + listOfNotNull(result.redBall)
            Log.d(
                DEBUG_TAG,
                "COLOR: " + allColors.take(6)
                    .joinToString { "(${it.x.toInt()},${it.y.toInt()},r=${it.radius.toInt()},${it.kind})" }
            )
        }
        Log.d(
            DEBUG_TAG,
            "POCKETS: " + result.pockets
                .joinToString { "(${it.x.toInt()},${it.y.toInt()},r=${it.radius.toInt()})" }
        )
    }
}
