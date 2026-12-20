package com.sinucaarena.mobile.engine

import com.sinucaarena.mobile.model.BallGroup
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

data class BotShotPlan(
    val placeCueX: Float?,
    val placeCueY: Float?,
    val angleRad: Float,
    val power01: Float,
    val spinX: Float,
    val spinY: Float
)

/**
 * Adversário IA para partidas rápidas 1v1 valendo 50 moedas quando o jogador quiser jogar offline.
 */
object BotOpponent {
    private val pockets = arrayOf(
        floatArrayOf(44f, 44f),
        floatArrayOf(500f, 41f),
        floatArrayOf(956f, 44f),
        floatArrayOf(44f, 456f),
        floatArrayOf(500f, 459f),
        floatArrayOf(956f, 456f)
    )

    private const val BALL_R = 13.8f

    private fun isSpotFree(ballsBuffer: FloatArray, x: Float, y: Float): Boolean {
        for (i in 1..15) {
            if (ballsBuffer[i * 5 + 4] > 0.5f) {
                if (hypot(ballsBuffer[i * 5] - x, ballsBuffer[i * 5 + 1] - y) < BALL_R * 2.15f) {
                    return false
                }
            }
        }
        return true
    }

    fun planShot(
        ballsBuffer: FloatArray,
        botGroup: BallGroup,
        ballInHand: Boolean,
        isOpeningBreak: Boolean
    ): BotShotPlan {
        if (isOpeningBreak) {
            val jitter = (Random.nextFloat() - 0.5f) * 0.05f
            return BotShotPlan(
                placeCueX = 230f,
                placeCueY = 250f + (Random.nextFloat() - 0.5f) * 30f,
                angleRad = jitter,
                power01 = 0.94f,
                spinX = 0f,
                spinY = 0.2f
            )
        }

        // Identificar quais bolas são candidatas válidas para o Bot
        val candidateBalls = mutableListOf<Int>()
        when (botGroup) {
            BallGroup.SOLIDS -> {
                for (i in 1..7) if (ballsBuffer[i * 5 + 4] > 0.5f) candidateBalls.add(i)
                if (candidateBalls.isEmpty() && ballsBuffer[8 * 5 + 4] > 0.5f) candidateBalls.add(8)
            }
            BallGroup.STRIPES -> {
                for (i in 9..15) if (ballsBuffer[i * 5 + 4] > 0.5f) candidateBalls.add(i)
                if (candidateBalls.isEmpty() && ballsBuffer[8 * 5 + 4] > 0.5f) candidateBalls.add(8)
            }
            BallGroup.OPEN -> {
                for (i in 1..15) {
                    if (i != 8 && ballsBuffer[i * 5 + 4] > 0.5f) candidateBalls.add(i)
                }
                if (candidateBalls.isEmpty() && ballsBuffer[8 * 5 + 4] > 0.5f) candidateBalls.add(8)
            }
        }

        var cueX = ballsBuffer[0]
        var cueY = ballsBuffer[1]
        var placedX: Float? = null
        var placedY: Float? = null

        if (ballInHand && candidateBalls.isNotEmpty()) {
            // Tentar posicionar a branca alinhada atrás da primeira bola candidata disponível
            val targetIdx = candidateBalls.first()
            val tx = ballsBuffer[targetIdx * 5]
            val ty = ballsBuffer[targetIdx * 5 + 1]
            val p = pockets.minByOrNull { hypot(tx - it[0], ty - it[1]) } ?: pockets[0]
            val dx = tx - p[0]
            val dy = ty - p[1]
            val len = hypot(dx, dy).coerceAtLeast(1f)
            val candX = (tx + (dx / len) * 110f).coerceIn(70f, 930f)
            val candY = (ty + (dy / len) * 110f).coerceIn(70f, 430f)
            if (isSpotFree(ballsBuffer, candX, candY)) {
                placedX = candX
                placedY = candY
                cueX = candX
                cueY = candY
            }
        }

        var bestScore = -1e9f
        var bestAngle = 0f
        var bestPower = 0.58f

        for (bIdx in candidateBalls) {
            val bx = ballsBuffer[bIdx * 5]
            val by = ballsBuffer[bIdx * 5 + 1]

            for (p in pockets) {
                val toPocketX = p[0] - bx
                val toPocketY = p[1] - by
                val distPocket = hypot(toPocketX, toPocketY)
                if (distPocket < 1f) continue

                val nx = toPocketX / distPocket
                val ny = toPocketY / distPocket

                // Posição da bola fantasma
                val gx = bx - nx * (2f * BALL_R)
                val gy = by - ny * (2f * BALL_R)

                val shotDx = gx - cueX
                val shotDy = gy - cueY
                val distCue = hypot(shotDx, shotDy)
                if (distCue < 5f) continue

                val sdx = shotDx / distCue
                val sdy = shotDy / distCue

                // Ângulo de corte (cosTheta precisa ser positivo para não bater por trás)
                val cosCut = sdx * nx + sdy * ny
                if (cosCut < 0.22f) continue

                val score = cosCut * 220f - (distCue + distPocket) * 0.18f
                if (score > bestScore) {
                    bestScore = score
                    bestAngle = atan2(shotDy, shotDx)
                    bestPower = (0.38f + (distCue + distPocket) / 1450f / cosCut.coerceAtLeast(0.45f))
                        .coerceIn(0.35f, 0.88f)
                }
            }
        }

        if (bestScore < -1e8f && candidateBalls.isNotEmpty()) {
            // Caso não haja caçapa direta limpa, mirar no centro de uma bola válida
            val fallback = candidateBalls.first()
            val bx = ballsBuffer[fallback * 5]
            val by = ballsBuffer[fallback * 5 + 1]
            bestAngle = atan2(by - cueY, bx - cueX)
            bestPower = 0.55f
        }

        // Leve imprecisão humana natural
        val humanNoise = (Random.nextFloat() - 0.5f) * 0.024f
        return BotShotPlan(
            placeCueX = placedX,
            placeCueY = placedY,
            angleRad = bestAngle + humanNoise,
            power01 = bestPower,
            spinX = 0f,
            spinY = (Random.nextFloat() - 0.5f) * 0.25f
        )
    }
}
