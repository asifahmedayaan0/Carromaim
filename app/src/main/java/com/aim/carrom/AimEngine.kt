package com.aim.carrom

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * একটি সম্ভাব্য শটের পূর্ণ জ্যামিতিক পরিকল্পনা।
 */
data class ShotPlan(
    val strikerStartX: Float,
    val strikerStartY: Float,
    val dragEndX: Float,
    val dragEndY: Float,
    val targetBall: DetectedCircle,
    val pocket: DetectedCircle,
    val power: Float,
    val score: Double
)

/**
 * শনাক্ত করা বল ও পকেটের অবস্থান দেখে সবচেয়ে পরিষ্কার ও সরল শট নির্বাচন করে।
 */
class AimEngine {

    companion object {
        // সর্বনিম্ন অ্যালাইনমেন্ট কোসাইন (বড় কাট অ্যাঙ্গেল বাদ দিতে)
        private const val MIN_CUT_COSINE = 0.35
        // পকেট ও টার্গেটের মাঝে সর্বনিম্ন ফাঁকা জায়গা
        private const val BLOCKER_MARGIN_FACTOR = 1.9f
    }

    /**
     * সেরা শটটি বের করে। কোনো গ্রহণযোগ্য শট না পেলে null ফেরত দেয়।
     */
    fun computeBestShot(result: DetectionResult): ShotPlan? {
        if (result.pockets.isEmpty()) return null

        // লাল কুইনকে অগ্রাধিকারসহ সব টার্গেট বল সংগ্রহ
        val targets = buildList {
            result.redBall?.let { add(it) }
            addAll(result.whiteBalls)
            addAll(result.colorBalls)
        }
        if (targets.isEmpty()) return null

        val board = result.boardRect
        val strikerX = result.striker?.x ?: (board.x + board.width * 0.5f)
        val strikerY = result.striker?.y ?: (board.y + board.height * 0.80f)
        val ballR = result.estimatedBallRadius

        val allBlockers = result.whiteBalls + result.colorBalls + listOfNotNull(result.redBall)
        var bestPlan: ShotPlan? = null

        for (target in targets) {
            for (pocket in result.pockets) {
                val tpDx = pocket.x - target.x
                val tpDy = pocket.y - target.y
                val tpDist = hypot(tpDx, tpDy)
                if (tpDist < ballR * 1.5f) continue

                val tpUx = tpDx / tpDist
                val tpUy = tpDy / tpDist

                // ঘোস্ট বল পয়েন্ট: টার্গেট বলের ঠিক পেছনে যেখানে স্ট্রাইকার ধাক্কা দেবে
                val ghostX = target.x - tpUx * (ballR * 2.0f)
                val ghostY = target.y - tpUy * (ballR * 2.0f)

                val sgDx = ghostX - strikerX
                val sgDy = ghostY - strikerY
                val sgDist = hypot(sgDx, sgDy)
                if (sgDist < ballR * 2.0f) continue

                val sgUx = sgDx / sgDist
                val sgUy = sgDy / sgDist

                // কাট অ্যাঙ্গেল যাচাই
                val cutCos = (sgUx * tpUx + sgUy * tpUy).toDouble()
                if (cutCos < MIN_CUT_COSINE) continue

                // পথে অন্য কোনো বল বাধা সৃষ্টি করছে কিনা যাচাই
                val strikerPathClear = isSegmentClear(
                    strikerX, strikerY, ghostX, ghostY,
                    allBlockers, exclude = target, clearance = ballR * BLOCKER_MARGIN_FACTOR
                )
                val targetPathClear = isSegmentClear(
                    target.x, target.y, pocket.x, pocket.y,
                    allBlockers, exclude = target, clearance = ballR * BLOCKER_MARGIN_FACTOR
                )
                if (!strikerPathClear || !targetPathClear) continue

                // স্কোরিং: ভালো অ্যালাইনমেন্ট ও ছোট দূরত্ব বেশি স্কোর পাবে
                val queenBonus = if (target.kind == BallKind.RED) 0.25 else 0.0
                val normDist = (sgDist + tpDist) / max(1f, board.width.toFloat())
                val score = cutCos * 1.8 - normDist * 0.6 + queenBonus

                if (bestPlan == null || score > bestPlan.score) {
                    // টেনে নেওয়ার দূরত্ব (শটের বিপরীত দিকে pull-back)
                    val desiredPower = (0.45f + normDist * 0.48f).coerceIn(0.45f, 0.96f)
                    val maxDragPx = board.width * 0.30f
                    val dragLen = maxDragPx * desiredPower

                    val dragEndX = (strikerX - sgUx * dragLen)
                        .coerceIn(12f, result.screenWidth - 12f)
                    val dragEndY = (strikerY - sgUy * dragLen)
                        .coerceIn(12f, result.screenHeight - 12f)

                    bestPlan = ShotPlan(
                        strikerStartX = strikerX,
                        strikerStartY = strikerY,
                        dragEndX = dragEndX,
                        dragEndY = dragEndY,
                        targetBall = target,
                        pocket = pocket,
                        power = desiredPower,
                        score = score
                    )
                }
            }
        }

        return bestPlan
    }

    /**
     * (ax, ay) -> (bx, by) রেখাংশের আশেপাশে কোনো বাধা বল আছে কিনা পরীক্ষা করে।
     */
    private fun isSegmentClear(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        balls: List<DetectedCircle>,
        exclude: DetectedCircle,
        clearance: Float
    ): Boolean {
        val abx = bx - ax
        val aby = by - ay
        val abLenSq = abx * abx + aby * aby
        if (abLenSq < 1f) return true

        for (ball in balls) {
            if (abs(ball.x - exclude.x) < 2f && abs(ball.y - exclude.y) < 2f) continue

            val apx = ball.x - ax
            val apy = ball.y - ay
            val t = ((apx * abx + apy * aby) / abLenSq).coerceIn(0f, 1f)
            if (t <= 0.04f || t >= 0.96f) continue

            val projX = ax + abx * t
            val projY = ay + aby * t
            val dist = hypot(ball.x - projX, ball.y - projY)
            if (dist < min(clearance, ball.radius * 2.15f)) {
                return false
            }
        }
        return true
    }
}
