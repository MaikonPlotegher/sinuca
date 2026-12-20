package com.sinucaarena.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
import com.sinucaarena.mobile.audio.BilliardSoundEngine
import com.sinucaarena.mobile.engine.BotOpponent
import com.sinucaarena.mobile.engine.EightBallRules
import com.sinucaarena.mobile.engine.NativeBridge
import com.sinucaarena.mobile.model.BallGroup
import com.sinucaarena.mobile.model.CueCatalog
import com.sinucaarena.mobile.model.CueProgress
import com.sinucaarena.mobile.model.CueSpec
import com.sinucaarena.mobile.model.GameMode
import com.sinucaarena.mobile.network.OnlineMatchClient
import com.sinucaarena.mobile.storage.SecureWalletStore
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class PoolTableView(
    context: Context,
    private val wallet: SecureWalletStore,
    private val soundEngine: BilliardSoundEngine,
    private val onOpenSettings: (onChanged: () -> Unit) -> Unit,
    private val onExitToMenu: (summaryMessage: String?) -> Unit
) : View(context) {

    private data class PocketDropAnim(
        val ballNum: Int,
        val startX: Float,
        val startY: Float,
        val pocketX: Float,
        val pocketY: Float,
        var elapsed: Float = 0f
    )

    private val pocketCoords = arrayOf(
        floatArrayOf(43f, 43f, 25f),
        floatArrayOf(500f, 40f, 22f),
        floatArrayOf(957f, 43f, 25f),
        floatArrayOf(43f, 457f, 25f),
        floatArrayOf(500f, 460f, 22f),
        floatArrayOf(957f, 457f, 25f)
    )

    private var mode: GameMode = GameMode.TIME_ATTACK
    private var cueSpec: CueSpec = wallet.getEquippedSpec()
    private var cueProgress: CueProgress = wallet.getEquippedProgress()

    private val ballsBuf = FloatArray(16 * 5)
    private val prevActive = BooleanArray(16) { true }
    private val prevPosX = FloatArray(16)
    private val prevPosY = FloatArray(16)
    private val pocketAnims = mutableListOf<PocketDropAnim>()

    private val aimGuideBuf = FloatArray(10)
    private val rules = EightBallRules()

    // Controle da tacada
    private var aimAngleRad: Float = 0f
    private var pullPower01: Float = 0f
    private var cueStrikeAnim: Float = 0f
    private var spinX: Float = 0f
    private var spinY: Float = 0f
    private var spinOverlayOpen: Boolean = false
    private var ballsMoving: Boolean = false
    private var lastFrameNanos: Long = 0L

    // Cronômetros e alerta dos 3 segundos finais
    private var turnTimeLeftSec: Float = 30f
    private var turnDurationSec: Float = 30f
    private var timeAttackLeftSec: Float = 60f
    private var timeAttackScore: Int = 0
    private var timeAttackBallsCleared: Int = 0
    private var timeAttackCombo: Int = 0
    private var lastCountdownBeepSec: Int = -1

    // Jogadores e anúncios na tela
    private var playerNames = arrayOf("Jogador 1", "Jogador 2")
    private var localPlayerSlot: Int = 0
    private var groupSplashTitle: String = ""
    private var groupSplashSubtitle: String = ""
    private var groupSplashTimerSec: Float = 0f

    // Tela de Resultado
    private var matchFinished: Boolean = false
    private var showResultOverlay: Boolean = false
    private var resultTitle: String = ""
    private var resultSubtitle: String = ""
    private var resultWinnerSlot: Int = 0
    private var resultPotAmount: Int = 0
    private var resultAnimElapsed: Float = 0f
    private var lastCoinClinkCount: Int = 0
    private var botThinkTimerSec: Float = -1f

    // Multiplayer Online
    private var onlineClient: OnlineMatchClient? = null
    private var waitingForOnlineOpponent: Boolean = false
    private var waitingForServerShotResult: Boolean = false

    // Regiões táteis da tela
    private val settingsBtnRect = RectF()
    private val spinBtnCenter = floatArrayOf(0f, 0f, 0f)
    private val spinModalRect = RectF()
    private val spinModalBallCenter = floatArrayOf(0f, 0f, 0f)
    private val spinModalResetRect = RectF()
    private val resultModalRect = RectF()
    private val resultRematchBtnRect = RectF()
    private val resultMenuBtnRect = RectF()
    private val powerTrackRect = RectF()
    private val fineWheelRect = RectF()
    private val tableOuterRect = RectF()
    private val bottomBarRect = RectF()
    private var topStripH: Float = 62f
    private var tableScale: Float = 1f

    // Gestos
    private enum class TouchTarget {
        NONE, SETTINGS_BTN, SPIN_BTN, SPIN_MODAL_BALL, SPIN_MODAL_RESET,
        RESULT_REMATCH, RESULT_MENU,
        POWER_TRACK, FINE_WHEEL, DRAG_CUE_BALL, TABLE_AIM
    }
    private var activeTouch: TouchTarget = TouchTarget.NONE
    private var touchDownX: Float = 0f
    private var touchDownY: Float = 0f
    private var powerTouchStartY: Float = 0f
    private var lastWheelY: Float = 0f
    private var fineWheelScroll: Float = 0f
    private var aimDragged: Boolean = false
    private var lastTouchAngleToCue: Float = 0f
    private var lastAimSentMs: Long = 0L

    // Escala base de mira: 100% nas configurações equivale a 25% da velocidade bruta anterior
    private val baseAimSensScale: Float = 0.25f

    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    // Paints reutilizáveis
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val solidAimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
    }
    private val reusablePath = Path()

    fun refreshFromSettings() {
        if (!wallet.soundEnabled) {
            soundEngine.stopRollingSound()
        }
        computeLayoutRects(width.toFloat(), height.toFloat())
        invalidate()
    }

    fun startMode(selectedMode: GameMode, onlineWsUrl: String? = null) {
        mode = selectedMode
        cueSpec = wallet.getEquippedSpec()
        cueProgress = wallet.getEquippedProgress()
        aimAngleRad = 0f
        pullPower01 = 0f
        cueStrikeAnim = 0f
        spinX = 0f
        spinY = 0f
        spinOverlayOpen = false
        ballsMoving = false
        matchFinished = false
        showResultOverlay = false
        resultAnimElapsed = 0f
        lastCoinClinkCount = 0
        botThinkTimerSec = -1f
        groupSplashTimerSec = 0f
        lastCountdownBeepSec = -1
        pocketAnims.clear()
        waitingForOnlineOpponent = false
        waitingForServerShotResult = false
        soundEngine.stopRollingSound()
        onlineClient?.disconnect()
        onlineClient = null

        NativeBridge.nativeResetRack(false)
        NativeBridge.nativeGetBallsState(ballsBuf)
        syncPrevBallSnapshots()
        rules.resetMatch()

        turnDurationSec = cueProgress.turnDurationSeconds().toFloat()
        turnTimeLeftSec = turnDurationSec

        when (mode) {
            GameMode.TIME_ATTACK -> {
                timeAttackLeftSec = cueProgress.timeAttackStartSeconds().toFloat()
                timeAttackScore = 0
                timeAttackBallsCleared = 0
                timeAttackCombo = 0
                playerNames = arrayOf(wallet.playerName, "Relógio")
            }
            GameMode.PASS_AND_PLAY -> {
                playerNames = arrayOf("Jogador 1", "Jogador 2")
            }
            GameMode.ARENA_1V1_BOT -> {
                playerNames = arrayOf(wallet.playerName, "Bot Mestre")
            }
            GameMode.ARENA_1V1_ONLINE -> {
                playerNames = arrayOf(wallet.playerName, "Buscando...")
                waitingForOnlineOpponent = true
                connectOnlineMatch(onlineWsUrl ?: wallet.serverUrl)
            }
        }

        lastFrameNanos = System.nanoTime()
        postInvalidateOnAnimation()
    }

    private fun syncPrevBallSnapshots() {
        for (i in 0..15) {
            prevPosX[i] = ballsBuf[i * 5]
            prevPosY[i] = ballsBuf[i * 5 + 1]
            prevActive[i] = ballsBuf[i * 5 + 4] > 0.5f
        }
    }

    private fun detectAndSpawnPocketAnimations() {
        for (i in 0..15) {
            val nowActive = ballsBuf[i * 5 + 4] > 0.5f
            if (prevActive[i] && !nowActive) {
                val pIdx = ballsBuf[i * 5 + 2].toInt().coerceIn(0, 5)
                val pk = pocketCoords[pIdx]
                pocketAnims.add(
                    PocketDropAnim(
                        ballNum = i,
                        startX = prevPosX[i],
                        startY = prevPosY[i],
                        pocketX = pk[0],
                        pocketY = pk[1],
                        elapsed = 0f
                    )
                )
            }
            if (nowActive) {
                prevPosX[i] = ballsBuf[i * 5]
                prevPosY[i] = ballsBuf[i * 5 + 1]
            }
            prevActive[i] = nowActive
        }
    }

    private fun connectOnlineMatch(wsUrl: String) {
        val client = OnlineMatchClient { type, json ->
            handleOnlineEvent(type, json)
        }
        onlineClient = client
        client.connectAndJoinQueue(
            wsUrl = wsUrl,
            playerId = wallet.playerId,
            playerName = wallet.playerName,
            coins = wallet.coins,
            cueId = cueSpec.id,
            forceLevel = cueProgress.forceLevel,
            spinLevel = cueProgress.spinLevel,
            tempoLevel = cueProgress.tempoLevel
        )
    }

    private fun handleOnlineEvent(type: String, json: JSONObject) {
        when (type) {
            "waiting" -> {
                waitingForOnlineOpponent = true
            }
            "wallet_sync" -> {
                wallet.syncAuthoritativeCoins(json.optInt("coins", wallet.coins))
            }
            "match_start" -> {
                waitingForOnlineOpponent = false
                waitingForServerShotResult = false
                localPlayerSlot = json.optInt("yourSlot", 0)
                playerNames = arrayOf(
                    json.optString("p0Name", "Jogador 1"),
                    json.optString("p1Name", "Jogador 2")
                )
                wallet.syncAuthoritativeCoins(json.optInt("yourCoins", wallet.coins))
                turnDurationSec = json.optDouble("turnSeconds", 30.0).toFloat()
                turnTimeLeftSec = turnDurationSec
                lastCountdownBeepSec = -1

                json.optJSONArray("balls")?.let { arr ->
                    OnlineMatchClient.jsonArrayToBallsBuffer(arr, ballsBuf)
                    NativeBridge.nativeSetBallsState(ballsBuf)
                    syncPrevBallSnapshots()
                }
                rules.syncStateFromServer(
                    turn = json.optInt("currentTurn", 0),
                    p0Group = BallGroup.OPEN,
                    p1Group = BallGroup.OPEN,
                    inHand = true,
                    opening = true
                )
            }
            "opponent_aim" -> {
                if (rules.currentPlayer != localPlayerSlot && !ballsMoving) {
                    aimAngleRad = json.optDouble("angle", 0.0).toFloat()
                }
            }
            "cue_placed" -> {
                val x = json.optDouble("x", 235.0).toFloat()
                val y = json.optDouble("y", 250.0).toFloat()
                NativeBridge.nativePlaceCueBall(x, y, rules.isOpeningBreak)
                NativeBridge.nativeGetBallsState(ballsBuf)
                syncPrevBallSnapshots()
            }
            "shot_broadcast" -> {
                waitingForServerShotResult = true
                spinOverlayOpen = false
                val angle = json.optDouble("angle", 0.0).toFloat()
                val power = json.optDouble("power", 0.5).toFloat()
                val sx = json.optDouble("spinX", 0.0).toFloat()
                val sy = json.optDouble("spinY", 0.0).toFloat()
                val fLvl = json.optInt("forceLevel", 3)
                val sLvl = json.optInt("spinLevel", 3)
                aimAngleRad = angle
                NativeBridge.nativeShoot(angle, power, sx, sy, fLvl, sLvl)
                ballsMoving = true
                soundEngine.playCueStrike(wallet.soundEnabled, power)
                hapticTick(18)
            }
            "turn_state" -> {
                val prevP0 = rules.playerGroups[0]
                ballsMoving = false
                waitingForServerShotResult = false
                soundEngine.stopRollingSound()
                json.optJSONArray("balls")?.let { arr ->
                    OnlineMatchClient.jsonArrayToBallsBuffer(arr, ballsBuf)
                    NativeBridge.nativeSetBallsState(ballsBuf)
                    syncPrevBallSnapshots()
                }
                val p0g = parseGroup(json.optString("p0Group", "OPEN"))
                val p1g = parseGroup(json.optString("p1Group", "OPEN"))
                rules.syncStateFromServer(
                    turn = json.optInt("currentTurn", 0),
                    p0Group = p0g,
                    p1Group = p1g,
                    inHand = json.optBoolean("ballInHand", false),
                    opening = json.optBoolean("isOpeningBreak", false)
                )
                if (prevP0 == BallGroup.OPEN && p0g != BallGroup.OPEN) {
                    showGroupDefinedSplash(p0g, p1g)
                }
                turnDurationSec = json.optDouble("turnSeconds", 30.0).toFloat()
                turnTimeLeftSec = turnDurationSec
                lastCountdownBeepSec = -1
            }
            "match_over" -> {
                ballsMoving = false
                soundEngine.stopRollingSound()
                matchFinished = true
                val winnerSlot = json.optInt("winnerSlot", 0).coerceIn(0, 1)
                if (json.has("yourCoins")) {
                    wallet.syncAuthoritativeCoins(json.optInt("yourCoins", wallet.coins))
                }
                val msg = json.optString("reason", "Fim de partida!")
                openResultOverlay(
                    title = if (winnerSlot == localPlayerSlot) "VITÓRIA!" else "DERROTA",
                    subtitle = msg,
                    winnerSlot = winnerSlot,
                    potAmount = CueCatalog.ARENA_POT_COINS
                )
            }
            "error" -> {
                soundEngine.stopRollingSound()
                onlineClient?.disconnect()
                onExitToMenu(null)
            }
        }
        invalidate()
    }

    private fun showGroupDefinedSplash(p0Group: BallGroup, p1Group: BallGroup) {
        val c0 = if (p0Group == BallGroup.SOLIDS) "VERMELHAS" else "AMARELAS"
        val c1 = if (p1Group == BallGroup.SOLIDS) "VERMELHAS" else "AMARELAS"
        groupSplashTitle = "CORES DEFINIDAS"
        groupSplashSubtitle = "${playerNames[0]}: $c0   •   ${playerNames[1]}: $c1"
        groupSplashTimerSec = 2.6f
    }

    private fun openResultOverlay(title: String, subtitle: String, winnerSlot: Int, potAmount: Int) {
        soundEngine.stopRollingSound()
        spinOverlayOpen = false
        showResultOverlay = true
        resultTitle = title
        resultSubtitle = subtitle
        resultWinnerSlot = winnerSlot
        resultPotAmount = potAmount
        resultAnimElapsed = 0f
        lastCoinClinkCount = 0
        invalidate()
    }

    private fun handleRematchClick() {
        when (mode) {
            GameMode.ARENA_1V1_BOT -> {
                if (!wallet.spendCoins(CueCatalog.ARENA_BET_COINS)) {
                    resultSubtitle = "Moedas insuficientes (50 necessárias). Volte ao Menu!"
                    invalidate()
                    return
                }
                startMode(GameMode.ARENA_1V1_BOT)
            }
            GameMode.ARENA_1V1_ONLINE -> {
                if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
                    resultSubtitle = "Moedas insuficientes (50 necessárias). Volte ao Menu!"
                    invalidate()
                    return
                }
                startMode(GameMode.ARENA_1V1_ONLINE, wallet.serverUrl)
            }
            GameMode.PASS_AND_PLAY -> startMode(GameMode.PASS_AND_PLAY)
            GameMode.TIME_ATTACK -> startMode(GameMode.TIME_ATTACK)
        }
    }

    private fun parseGroup(raw: String): BallGroup = when (raw) {
        "SOLIDS" -> BallGroup.SOLIDS
        "STRIPES" -> BallGroup.STRIPES
        else -> BallGroup.OPEN
    }

    fun cleanup() {
        soundEngine.stopRollingSound()
        onlineClient?.disconnect()
        onlineClient = null
    }

    private fun hapticTick(ms: Long) {
        if (!wallet.vibrationEnabled) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(ms)
            }
        } catch (_: Exception) {
        }
    }

    private fun checkThreeSecondWarning(remainingSec: Float) {
        val secInt = ceil(remainingSec.toDouble()).toInt()
        if (secInt in 1..3) {
            if (secInt != lastCountdownBeepSec) {
                lastCountdownBeepSec = secInt
                soundEngine.playCountdownTick(wallet.soundEnabled)
                hapticTick(16)
            }
        } else if (secInt > 3) {
            lastCountdownBeepSec = -1
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayoutRects(w.toFloat(), h.toFloat())
    }

    private fun computeLayoutRects(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val safeX = max(dp(10f), w * 0.016f)
        val safeY = max(dp(6f), h * 0.015f)
        val powerRight = wallet.powerBarOnRight

        // Botão de Efeito no CANTO SUPERIOR ESQUERDO e Config no CANTO SUPERIOR DIREITO
        val cfgSize = min(dp(44f), h * 0.118f)
        val spinR = cfgSize * 0.54f
        spinBtnCenter[0] = safeX + spinR + dp(2f)
        spinBtnCenter[1] = safeY + spinR + dp(2f)
        spinBtnCenter[2] = spinR

        settingsBtnRect.set(w - safeX - cfgSize, safeY + dp(2f), w - safeX, safeY + dp(2f) + cfgSize)
        topStripH = max(settingsBtnRect.bottom, spinBtnCenter[1] + spinBtnCenter[2]) + dp(4f)

        // Barra inferior compacta em dp
        val bottomH = min(dp(48f), h * 0.132f)
        bottomBarRect.set(safeX, h - safeY - bottomH, w - safeX, h - safeY)

        // Colunas laterais acomodam Efeito/Config no topo e Barra de Força/Roda de Mira abaixo, liberando o topo da mesa!
        val barW = min(dp(40f), w * 0.058f)
        val wheelW = min(dp(36f), w * 0.052f)
        val cornerControlW = max(spinR * 2f + dp(4f), cfgSize)
        val sideSpan = safeX + max(max(barW, wheelW), cornerControlW) + dp(8f)

        // Mesa significativamente ampliada aproveitando a faixa superior livre entre os dois cantos
        val tableTopMin = if (waitingForOnlineOpponent) topStripH else (safeY + dp(4f))
        val availW = (w - sideSpan * 2f).coerceAtLeast(dp(200f))
        val availH = (bottomBarRect.top - dp(5f) - tableTopMin).coerceAtLeast(dp(100f))
        tableScale = min(availW / 1000f, availH / 500f)
        val drawW = 1000f * tableScale
        val drawH = 500f * tableScale
        val tLeft = sideSpan + (availW - drawW) * 0.5f
        val tTop = tableTopMin + (availH - drawH) * 0.5f
        tableOuterRect.set(tLeft, tTop, tLeft + drawW, tTop + drawH)

        // Barra de Força e Roda de Mira posicionadas abaixo dos botões de canto, sem sobreposição
        val sideControlsMinTop = max(settingsBtnRect.bottom, spinBtnCenter[1] + spinBtnCenter[2]) + dp(8f)
        val sideControlsMaxBottom = h - safeY - dp(8f)
        val availSideH = (sideControlsMaxBottom - sideControlsMinTop).coerceAtLeast(dp(100f))
        val sideCenterY = (sideControlsMinTop + sideControlsMaxBottom) * 0.5f

        val barH = min(drawH * 0.72f, availSideH)
        val barLeft = if (powerRight) (w - safeX - barW) else safeX
        powerTrackRect.set(barLeft, sideCenterY - barH * 0.5f, barLeft + barW, sideCenterY + barH * 0.5f)

        val wheelH = min(drawH * 0.68f, availSideH)
        val wheelLeft = if (powerRight) safeX else (w - safeX - wheelW)
        fineWheelRect.set(wheelLeft, sideCenterY - wheelH * 0.5f, wheelLeft + wheelW, sideCenterY + wheelH * 0.5f)

        // Aba central ampliada de Efeito em dp
        val modalW = min(w * 0.52f, dp(310f))
        val modalH = min(h * 0.80f, dp(290f))
        spinModalRect.set(
            w * 0.5f - modalW * 0.5f,
            h * 0.5f - modalH * 0.5f,
            w * 0.5f + modalW * 0.5f,
            h * 0.5f + modalH * 0.5f
        )
        val bigSpinR = min(modalW * 0.33f, modalH * 0.31f)
        spinModalBallCenter[0] = spinModalRect.centerX()
        spinModalBallCenter[1] = spinModalRect.centerY() - dp(4f)
        spinModalBallCenter[2] = bigSpinR

        spinModalResetRect.set(
            spinModalRect.centerX() - dp(58f),
            spinModalRect.bottom - dp(42f),
            spinModalRect.centerX() + dp(58f),
            spinModalRect.bottom - dp(10f)
        )

        // Tela de Resultado ampla em dp reais (não fica pequena em telas 2400x1080!)
        val resW = min(w * 0.82f, dp(540f))
        val resH = min(h * 0.86f, dp(310f))
        resultModalRect.set(
            w * 0.5f - resW * 0.5f,
            h * 0.5f - resH * 0.5f,
            w * 0.5f + resW * 0.5f,
            h * 0.5f + resH * 0.5f
        )
        val btnW = min(resW * 0.40f, dp(195f))
        val btnH = dp(44f)
        val btnTop = resultModalRect.bottom - btnH - dp(16f)
        resultRematchBtnRect.set(
            resultModalRect.centerX() - btnW - dp(10f),
            btnTop,
            resultModalRect.centerX() - dp(10f),
            btnTop + btnH
        )
        resultMenuBtnRect.set(
            resultModalRect.centerX() + dp(10f),
            btnTop,
            resultModalRect.centerX() + btnW + dp(10f),
            btnTop + btnH
        )
    }

    private fun tableToScreenX(tx: Float): Float = tableOuterRect.left + tx * tableScale
    private fun tableToScreenY(ty: Float): Float = tableOuterRect.top + ty * tableScale
    private fun screenToTableX(sx: Float): Float = (sx - tableOuterRect.left) / tableScale
    private fun screenToTableY(sy: Float): Float = (sy - tableOuterRect.top) / tableScale

    private fun canLocalHumanAct(): Boolean {
        if (matchFinished || ballsMoving || waitingForOnlineOpponent || waitingForServerShotResult) return false
        return when (mode) {
            GameMode.TIME_ATTACK, GameMode.PASS_AND_PLAY -> true
            GameMode.ARENA_1V1_BOT -> rules.currentPlayer == 0
            GameMode.ARENA_1V1_ONLINE -> rules.currentPlayer == localPlayerSlot
        }
    }

    private fun isForbiddenTargetBall(ballNum: Int): Boolean {
        if (ballNum <= 0 || mode == GameMode.TIME_ATTACK) return false
        val shooter = rules.currentPlayer
        val group = rules.playerGroups[shooter]
        return when (group) {
            BallGroup.OPEN -> !rules.isOpeningBreak && ballNum == 8
            BallGroup.SOLIDS -> {
                val rem = rules.countRemainingInGroup(ballsBuf, BallGroup.SOLIDS)
                if (rem == 0) ballNum != 8 else ballNum !in 1..7
            }
            BallGroup.STRIPES -> {
                val rem = rules.countRemainingInGroup(ballsBuf, BallGroup.STRIPES)
                if (rem == 0) ballNum != 8 else ballNum !in 9..15
            }
        }
    }

    private fun updateSimulation(dt: Float) {
        if (cueStrikeAnim > 0f) {
            cueStrikeAnim = (cueStrikeAnim - dt * 8f).coerceAtLeast(0f)
        }
        if (groupSplashTimerSec > 0f) {
            groupSplashTimerSec = (groupSplashTimerSec - dt).coerceAtLeast(0f)
        }
        val it = pocketAnims.iterator()
        while (it.hasNext()) {
            val anim = it.next()
            anim.elapsed += dt
            if (anim.elapsed >= 0.18f) {
                it.remove()
            }
        }

        if (showResultOverlay) {
            resultAnimElapsed += dt
            if (resultPotAmount > 0) {
                val coinsTotal = 14
                var landed = 0
                for (c in 0 until coinsTotal) {
                    val launchT = 0.20f + c * 0.085f
                    if (resultAnimElapsed >= launchT + 0.55f) landed++
                }
                if (landed > lastCoinClinkCount) {
                    lastCoinClinkCount = landed
                    soundEngine.playCoinClink(wallet.soundEnabled)
                    hapticTick(10)
                }
            }
            return
        }

        if (matchFinished || waitingForOnlineOpponent) return

        if (ballsMoving) {
            val stepMask = NativeBridge.nativeStepPhysics(dt)
            val stillMoving = (stepMask and 1) != 0
            val ballHit = (stepMask ushr 1) and 0xff
            val railHit = (stepMask ushr 9) and 0xff
            val pocketedNow = ((stepMask ushr 17) and 1) != 0
            val maxSpeed = ((stepMask ushr 18) and 0xfff).toFloat()

            if (ballHit > 10) {
                soundEngine.playBallCollision(wallet.soundEnabled, ballHit / 255f)
            }
            if (railHit > 12) {
                soundEngine.playRailBounce(wallet.soundEnabled, railHit / 255f)
            }
            if (pocketedNow) {
                soundEngine.playPocketDrop(wallet.soundEnabled)
                hapticTick(16)
            }
            soundEngine.updateRollingSound(wallet.soundEnabled, if (stillMoving) maxSpeed else 0f)

            NativeBridge.nativeGetBallsState(ballsBuf)
            detectAndSpawnPocketAnimations()

            if (!stillMoving && pocketAnims.isEmpty()) {
                ballsMoving = false
                soundEngine.stopRollingSound()
                if (mode != GameMode.ARENA_1V1_ONLINE) {
                    onLocalShotStopped()
                }
            }
            return
        }

        if (mode == GameMode.TIME_ATTACK) {
            timeAttackLeftSec -= dt
            checkThreeSecondWarning(timeAttackLeftSec)
            if (timeAttackLeftSec <= 0f) {
                timeAttackLeftSec = 0f
                matchFinished = true
                wallet.recordTimeAttackScore(timeAttackScore)
                val rewardCoins = (timeAttackBallsCleared * 3).coerceAtMost(45)
                if (rewardCoins > 0) wallet.addCoins(rewardCoins)
                openResultOverlay(
                    title = "TEMPO ESGOTADO!",
                    subtitle = "Pontos: $timeAttackScore  •  Bolas: $timeAttackBallsCleared",
                    winnerSlot = 0,
                    potAmount = rewardCoins
                )
            }
            return
        }

        turnTimeLeftSec -= dt
        if (canLocalHumanAct()) {
            checkThreeSecondWarning(turnTimeLeftSec)
        }
        if (turnTimeLeftSec <= 0f) {
            if (mode == GameMode.ARENA_1V1_ONLINE) {
                turnTimeLeftSec = 0f
            } else {
                rules.onTurnTimeout(playerNames)
                spinOverlayOpen = false
                if (ballsBuf[4] < 0.5f) {
                    NativeBridge.nativeRespawnCueBall()
                    NativeBridge.nativeGetBallsState(ballsBuf)
                    syncPrevBallSnapshots()
                }
                resetTurnClockForCurrentPlayer()
                scheduleBotIfNeeded()
            }
        }

        if (mode == GameMode.ARENA_1V1_BOT && rules.currentPlayer == 1 && botThinkTimerSec >= 0f) {
            botThinkTimerSec -= dt
            if (botThinkTimerSec <= 0f) {
                botThinkTimerSec = -1f
                executeBotTurn()
            }
        }
    }

    private fun resetTurnClockForCurrentPlayer() {
        turnDurationSec = if (mode == GameMode.ARENA_1V1_BOT && rules.currentPlayer == 1) {
            24f
        } else {
            cueProgress.turnDurationSeconds().toFloat()
        }
        turnTimeLeftSec = turnDurationSec
        lastCountdownBeepSec = -1
    }

    private fun scheduleBotIfNeeded() {
        if (mode == GameMode.ARENA_1V1_BOT && !matchFinished && rules.currentPlayer == 1) {
            botThinkTimerSec = 1.3f
        }
    }

    private fun executeBotTurn() {
        if (matchFinished || ballsMoving) return
        val plan = BotOpponent.planShot(
            ballsBuffer = ballsBuf,
            botGroup = rules.playerGroups[1],
            ballInHand = rules.ballInHand,
            isOpeningBreak = rules.isOpeningBreak
        )
        if (rules.ballInHand && plan.placeCueX != null && plan.placeCueY != null) {
            NativeBridge.nativePlaceCueBall(plan.placeCueX, plan.placeCueY, rules.isOpeningBreak)
            NativeBridge.nativeGetBallsState(ballsBuf)
            syncPrevBallSnapshots()
        }
        aimAngleRad = plan.angleRad
        NativeBridge.nativeShoot(plan.angleRad, plan.power01, plan.spinX, plan.spinY, 5, 5)
        ballsMoving = true
        soundEngine.playCueStrike(wallet.soundEnabled, plan.power01)
        hapticTick(15)
    }

    private fun onLocalShotStopped() {
        val firstHit = NativeBridge.nativeGetFirstHitBall()
        val pottedMask = NativeBridge.nativeGetPottedMask()

        if (mode == GameMode.TIME_ATTACK) {
            val cueFell = (pottedMask and 1) != 0
            var pottedCount = 0
            for (i in 1..15) {
                if ((pottedMask and (1 shl i)) != 0) pottedCount++
            }

            if (cueFell) {
                NativeBridge.nativeRespawnCueBall()
                NativeBridge.nativeGetBallsState(ballsBuf)
                syncPrevBallSnapshots()
                timeAttackCombo = 0
                timeAttackLeftSec = (timeAttackLeftSec - 5f).coerceAtLeast(1f)
            } else if (pottedCount > 0) {
                timeAttackCombo++
                val bonusSec = pottedCount * 5
                val gainedScore = pottedCount * 100 * timeAttackCombo
                timeAttackBallsCleared += pottedCount
                timeAttackScore += gainedScore
                timeAttackLeftSec += bonusSec
            } else {
                timeAttackCombo = 0
            }

            var remainingColored = 0
            for (i in 1..15) {
                if (ballsBuf[i * 5 + 4] > 0.5f) remainingColored++
            }
            if (remainingColored == 0) {
                NativeBridge.nativeResetRack(true)
                NativeBridge.nativeGetBallsState(ballsBuf)
                syncPrevBallSnapshots()
                timeAttackLeftSec += 15f
                timeAttackScore += 500
            }
            return
        }

        if ((pottedMask and 1) != 0) {
            NativeBridge.nativeRespawnCueBall()
            NativeBridge.nativeGetBallsState(ballsBuf)
            syncPrevBallSnapshots()
        }

        val res = rules.evaluateShot(firstHit, pottedMask, ballsBuf, playerNames)
        spinX = 0f
        spinY = 0f

        if (res.newlyDefinedShooterGroup != null) {
            showGroupDefinedSplash(rules.playerGroups[0], rules.playerGroups[1])
        }

        if (res.matchEnded) {
            matchFinished = true
            val winnerIdx = res.winnerIndex.coerceIn(0, 1)
            val pot = if (mode == GameMode.ARENA_1V1_BOT) CueCatalog.ARENA_POT_COINS else 0
            if (mode == GameMode.ARENA_1V1_BOT && winnerIdx == 0) {
                wallet.addCoins(CueCatalog.ARENA_POT_COINS)
            }
            val title = when {
                mode == GameMode.PASS_AND_PLAY -> "VENCEDOR: ${playerNames[winnerIdx].uppercase()}!"
                winnerIdx == 0 -> "VITÓRIA!"
                else -> "DERROTA"
            }
            openResultOverlay(
                title = title,
                subtitle = res.statusBanner,
                winnerSlot = winnerIdx,
                potAmount = pot
            )
            return
        }

        resetTurnClockForCurrentPlayer()
        scheduleBotIfNeeded()
    }

    private fun fireLocalPlayerShot(power: Float) {
        if (!canLocalHumanAct()) return
        spinOverlayOpen = false
        val clampedP = power.coerceIn(0.02f, 1.0f)

        if (mode == GameMode.ARENA_1V1_ONLINE) {
            waitingForServerShotResult = true
            onlineClient?.sendShot(aimAngleRad, clampedP, spinX, spinY)
            pullPower01 = 0f
            return
        }

        syncPrevBallSnapshots()
        NativeBridge.nativeShoot(
            angleRad = aimAngleRad,
            power01 = clampedP,
            spinX = spinX,
            spinY = spinY,
            forceLevel = cueProgress.forceLevel,
            spinLevel = cueProgress.spinLevel
        )
        cueStrikeAnim = 1f
        pullPower01 = 0f
        ballsMoving = true
        soundEngine.playCueStrike(wallet.soundEnabled, clampedP)
        hapticTick(22)
    }

    private fun computePulledPowerFromDelta(currentY: Float): Float {
        val pullSpan = (powerTrackRect.height() * 0.72f).coerceAtLeast(dp(90f))
        val deltaDown = (currentY - powerTouchStartY).coerceAtLeast(0f)
        return (deltaDown / pullSpan).coerceIn(0f, 1f)
    }

    private fun updateSpinFromModalTouch(x: Float, y: Float) {
        val r = spinModalBallCenter[2].coerceAtLeast(1f)
        var dx = (x - spinModalBallCenter[0]) / r
        var dy = -(y - spinModalBallCenter[1]) / r
        val len = hypot(dx, dy)
        if (len > 1f) {
            dx /= len
            dy /= len
        }
        spinX = dx
        spinY = dy
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        if (showResultOverlay) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activeTouch = when {
                        resultRematchBtnRect.contains(x, y) -> TouchTarget.RESULT_REMATCH
                        resultMenuBtnRect.contains(x, y) -> TouchTarget.RESULT_MENU
                        else -> TouchTarget.NONE
                    }
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    if (activeTouch == TouchTarget.RESULT_REMATCH && resultRematchBtnRect.contains(x, y)) {
                        handleRematchClick()
                    } else if (activeTouch == TouchTarget.RESULT_MENU && resultMenuBtnRect.contains(x, y)) {
                        cleanup()
                        onExitToMenu(null)
                    }
                    activeTouch = TouchTarget.NONE
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL -> {
                    activeTouch = TouchTarget.NONE
                }
            }
            return true
        }

        if (spinOverlayOpen) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!spinModalRect.contains(x, y)) {
                        spinOverlayOpen = false
                        activeTouch = TouchTarget.NONE
                        invalidate()
                        return true
                    }
                    if (spinModalResetRect.contains(x, y)) {
                        activeTouch = TouchTarget.SPIN_MODAL_RESET
                        return true
                    }
                    if (hypot(x - spinModalBallCenter[0], y - spinModalBallCenter[1]) <= spinModalBallCenter[2] * 1.15f) {
                        activeTouch = TouchTarget.SPIN_MODAL_BALL
                        updateSpinFromModalTouch(x, y)
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (activeTouch == TouchTarget.SPIN_MODAL_BALL) {
                        updateSpinFromModalTouch(x, y)
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (activeTouch == TouchTarget.SPIN_MODAL_RESET && spinModalResetRect.contains(x, y)) {
                        spinX = 0f
                        spinY = 0f
                    }
                    activeTouch = TouchTarget.NONE
                    invalidate()
                    return true
                }
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (settingsBtnRect.contains(x, y)) {
                    activeTouch = TouchTarget.SETTINGS_BTN
                    invalidate()
                    return true
                }
                if (hypot(x - spinBtnCenter[0], y - spinBtnCenter[1]) <= spinBtnCenter[2] * 1.25f) {
                    activeTouch = TouchTarget.SPIN_BTN
                    invalidate()
                    return true
                }
                if (!canLocalHumanAct()) return true

                if (powerTrackRect.contains(x, y)) {
                    activeTouch = TouchTarget.POWER_TRACK
                    powerTouchStartY = y
                    pullPower01 = 0f
                    invalidate()
                    return true
                }

                if (fineWheelRect.contains(x, y)) {
                    activeTouch = TouchTarget.FINE_WHEEL
                    lastWheelY = y
                    invalidate()
                    return true
                }

                if (mode != GameMode.TIME_ATTACK && rules.ballInHand && ballsBuf[4] > 0.5f) {
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    if (hypot(x - cueSx, y - cueSy) <= 46f * tableScale) {
                        activeTouch = TouchTarget.DRAG_CUE_BALL
                        return true
                    }
                }

                if (ballsBuf[4] > 0.5f && tableOuterRect.contains(x, y)) {
                    activeTouch = TouchTarget.TABLE_AIM
                    touchDownX = x
                    touchDownY = y
                    aimDragged = false
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    lastTouchAngleToCue = atan2(y - cueSy, x - cueSx)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (activeTouch) {
                    TouchTarget.POWER_TRACK -> {
                        pullPower01 = computePulledPowerFromDelta(y)
                    }
                    TouchTarget.FINE_WHEEL -> {
                        val dy = y - lastWheelY
                        lastWheelY = y
                        fineWheelScroll = (fineWheelScroll + dy) % dp(13f)
                        aimAngleRad += dy * (0.0020f * baseAimSensScale) * wallet.aimSensitivity
                        notifyOnlineAimThrottled()
                    }
                    TouchTarget.DRAG_CUE_BALL -> {
                        val tx = screenToTableX(x)
                        val ty = screenToTableY(y)
                        if (NativeBridge.nativePlaceCueBall(tx, ty, rules.isOpeningBreak)) {
                            NativeBridge.nativeGetBallsState(ballsBuf)
                            syncPrevBallSnapshots()
                            if (mode == GameMode.ARENA_1V1_ONLINE) {
                                onlineClient?.sendCuePlacement(ballsBuf[0], ballsBuf[1])
                            }
                        }
                    }
                    TouchTarget.TABLE_AIM -> {
                        if (!aimDragged && hypot(x - touchDownX, y - touchDownY) > dp(6f)) {
                            aimDragged = true
                        }
                        if (aimDragged) {
                            val cueSx = tableToScreenX(ballsBuf[0])
                            val cueSy = tableToScreenY(ballsBuf[1])
                            if (hypot(x - cueSx, y - cueSy) > dp(8f)) {
                                val curAng = atan2(y - cueSy, x - cueSx)
                                var delta = curAng - lastTouchAngleToCue
                                while (delta > Math.PI) delta -= (Math.PI * 2).toFloat()
                                while (delta < -Math.PI) delta += (Math.PI * 2).toFloat()
                                aimAngleRad += delta * baseAimSensScale * wallet.aimSensitivity
                                lastTouchAngleToCue = curAng
                                notifyOnlineAimThrottled()
                            }
                        }
                    }
                    else -> {}
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                when (activeTouch) {
                    TouchTarget.SETTINGS_BTN -> {
                        if (settingsBtnRect.contains(x, y)) {
                            onOpenSettings { refreshFromSettings() }
                        }
                    }
                    TouchTarget.SPIN_BTN -> {
                        if (hypot(x - spinBtnCenter[0], y - spinBtnCenter[1]) <= spinBtnCenter[2] * 1.35f) {
                            spinOverlayOpen = true
                        }
                    }
                    TouchTarget.TABLE_AIM -> {
                        if (!aimDragged && wallet.tapToAim && ballsBuf[4] > 0.5f) {
                            val cueSx = tableToScreenX(ballsBuf[0])
                            val cueSy = tableToScreenY(ballsBuf[1])
                            if (hypot(x - cueSx, y - cueSy) > dp(10f)) {
                                aimAngleRad = atan2(y - cueSy, x - cueSx)
                                notifyOnlineAimThrottled()
                            }
                        }
                    }
                    TouchTarget.POWER_TRACK -> {
                        if (event.actionMasked == MotionEvent.ACTION_UP && pullPower01 >= 0.035f) {
                            fireLocalPlayerShot(pullPower01)
                        } else {
                            pullPower01 = 0f
                        }
                    }
                    else -> {}
                }
                activeTouch = TouchTarget.NONE
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun notifyOnlineAimThrottled() {
        if (mode != GameMode.ARENA_1V1_ONLINE) return
        val now = System.currentTimeMillis()
        if (now - lastAimSentMs >= 65L) {
            lastAimSentMs = now
            onlineClient?.sendAimUpdate(aimAngleRad)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = now

        updateSimulation(dt)

        // 1. Fundo moderno Midnight Arena com vinheta suave
        fillPaint.shader = RadialGradient(
            width * 0.5f, height * 0.48f, max(width, height) * 0.72f,
            Color.parseColor("#131C2E"), Color.parseColor("#070B13"), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        fillPaint.shader = null

        // 2. Mesa profissional estilo campeonato (ébano fosco + cantoneiras metálicas escovadas + feltro esmeralda-turquesa)
        drawRealisticPoolTable(canvas)

        // 3. Queda suave na caçapa
        drawPocketDropAnimations(canvas)

        // 4. Mira contínua + prévia real do efeito + Taco inteiro
        if (!ballsMoving && !waitingForOnlineOpponent && !matchFinished && ballsBuf[4] > 0.5f) {
            drawAimAndCueStick(canvas)
        }

        // 5. Bolas ativas
        drawActiveBalls(canvas)

        // 6. Topo: Botões maiores de Efeito e Config
        drawTopStripControls(canvas)

        // 7. Laterais: Barra de Força e Roda de Mira
        drawCuePowerTrack(canvas)
        drawFineAimWheel(canvas)

        // 8. Base: Perfis juntos ao centro ao lado da Aposta
        drawBottomHudAndBetPlaque(canvas)

        // 9. Aviso de definição de cores
        if (groupSplashTimerSec > 0f) {
            drawGroupDefinedOverlay(canvas)
        }

        // 10. Aba central de Efeito
        if (spinOverlayOpen) {
            drawExpandedSpinOverlay(canvas)
        }

        // 11. Tela de Resultado ampliada com moedas voando
        if (showResultOverlay) {
            drawMatchResultOverlay(canvas)
        }

        postInvalidateOnAnimation()
    }

    private fun drawGlassPanel(canvas: Canvas, rect: RectF, radius: Float, borderHex: String = "#334155") {
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            Color.parseColor("#1A263D"), Color.parseColor("#0E1525"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 2.4f
        strokePaint.color = Color.parseColor(borderHex)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private fun drawTopStripControls(canvas: Canvas) {
        if (waitingForOnlineOpponent) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = true
            textPaint.textSize = dp(13.5f)
            textPaint.color = Color.parseColor("#38BDF8")
            canvas.drawText("Aguardando oponente online (50 moedas)...", width * 0.5f, settingsBtnRect.centerY() + dp(4.5f), textPaint)
        }

        // Botão Config no canto superior direito
        drawGlassPanel(canvas, settingsBtnRect, dp(12f), "#475569")
        val gx = settingsBtnRect.centerX()
        val gy = settingsBtnRect.centerY()
        val gr = settingsBtnRect.width() * 0.23f
        strokePaint.color = Color.parseColor("#E2E8F0")
        strokePaint.strokeWidth = dp(2.2f)
        canvas.drawCircle(gx, gy, gr, strokePaint)
        canvas.drawCircle(gx, gy, gr * 0.42f, strokePaint)
        for (k in 0 until 8) {
            val a = (k * Math.PI / 4.0).toFloat()
            canvas.drawLine(
                gx + cos(a) * gr * 1.02f, gy + sin(a) * gr * 1.02f,
                gx + cos(a) * gr * 1.38f, gy + sin(a) * gr * 1.38f,
                strokePaint
            )
        }

        // Botão Efeito no canto superior esquerdo
        val sx = spinBtnCenter[0]
        val sy = spinBtnCenter[1]
        val sr = spinBtnCenter[2]

        fillPaint.shader = RadialGradient(
            sx - sr * 0.3f, sy - sr * 0.3f, sr * 1.35f,
            Color.WHITE, Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(sx, sy, sr, fillPaint)
        fillPaint.shader = null

        strokePaint.color = if (spinOverlayOpen) Color.parseColor("#38BDF8") else Color.parseColor("#94A3B8")
        strokePaint.strokeWidth = dp(2.2f)
        canvas.drawCircle(sx, sy, sr, strokePaint)

        strokePaint.color = Color.argb(85, 15, 23, 42)
        strokePaint.strokeWidth = dp(1.3f)
        canvas.drawLine(sx - sr + dp(4f), sy, sx + sr - dp(4f), sy, strokePaint)
        canvas.drawLine(sx, sy - sr + dp(4f), sx, sy + sr - dp(4f), strokePaint)

        fillPaint.color = Color.parseColor("#EF4444")
        canvas.drawCircle(sx + spinX * sr * 0.72f, sy - spinY * sr * 0.72f, sr * 0.23f, fillPaint)
    }

    private fun drawExpandedSpinOverlay(canvas: Canvas) {
        fillPaint.color = Color.argb(170, 4, 7, 15)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)

        drawGlassPanel(canvas, spinModalRect, dp(18f), "#38BDF8")

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(15f)
        textPaint.color = Color.parseColor("#F8FAFC")
        canvas.drawText("EFEITO NA BOLA BRANCA", spinModalRect.centerX(), spinModalRect.top + dp(26f), textPaint)

        val bx = spinModalBallCenter[0]
        val by = spinModalBallCenter[1]
        val br = spinModalBallCenter[2]

        fillPaint.shader = RadialGradient(
            bx - br * 0.32f, by - br * 0.32f, br * 1.4f,
            Color.WHITE, Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(bx, by, br, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#475569")
        strokePaint.strokeWidth = dp(2.2f)
        canvas.drawCircle(bx, by, br, strokePaint)

        strokePaint.color = Color.argb(80, 15, 23, 42)
        strokePaint.strokeWidth = dp(1.5f)
        canvas.drawLine(bx - br + dp(8f), by, bx + br - dp(8f), by, strokePaint)
        canvas.drawLine(bx, by - br + dp(8f), bx, by + br - dp(8f), strokePaint)
        canvas.drawCircle(bx, by, br * 0.5f, strokePaint)

        val dotX = bx + spinX * br * 0.80f
        val dotY = by - spinY * br * 0.80f
        fillPaint.color = Color.parseColor("#EF4444")
        canvas.drawCircle(dotX, dotY, br * 0.14f, fillPaint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = dp(2f)
        canvas.drawCircle(dotX, dotY, br * 0.14f, strokePaint)

        drawGlassPanel(canvas, spinModalResetRect, dp(10f), "#64748B")
        textPaint.textSize = dp(12.5f)
        textPaint.color = Color.parseColor("#E2E8F0")
        canvas.drawText("Centralizar", spinModalResetRect.centerX(), spinModalResetRect.centerY() + dp(4.5f), textPaint)
    }

    private fun drawRealisticPoolTable(canvas: Canvas) {
        val shadowRect = RectF(
            tableOuterRect.left - 8f, tableOuterRect.top + 10f,
            tableOuterRect.right + 8f, tableOuterRect.bottom + 14f
        )
        fillPaint.color = Color.argb(150, 0, 0, 0)
        canvas.drawRoundRect(shadowRect, 28f * tableScale, 28f * tableScale, fillPaint)

        // Moldura moderna estilo Rasson / Predator (Ébano Carbono Escuro com filete dourado/metálico)
        fillPaint.shader = LinearGradient(
            tableOuterRect.left, tableOuterRect.top, tableOuterRect.left, tableOuterRect.bottom,
            Color.parseColor("#252D3D"), Color.parseColor("#131822"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tableOuterRect, 24f * tableScale, 24f * tableScale, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#475569")
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(tableOuterRect, 24f * tableScale, 24f * tableScale, strokePaint)

        // Feltro profissional Esmeralda-Royal iluminado
        val clothOuterL = tableToScreenX(34f)
        val clothOuterT = tableToScreenY(34f)
        val clothOuterR = tableToScreenX(966f)
        val clothOuterB = tableToScreenY(466f)

        fillPaint.shader = RadialGradient(
            tableToScreenX(500f), tableToScreenY(250f), 540f * tableScale,
            Color.parseColor("#109878"), Color.parseColor("#085845"), Shader.TileMode.CLAMP
        )
        canvas.drawRect(clothOuterL, clothOuterT, clothOuterR, clothOuterB, fillPaint)
        fillPaint.shader = null

        // Tabelas chanfradas
        fillPaint.color = Color.parseColor("#0D7A60")
        strokePaint.color = Color.parseColor("#053F31")
        strokePaint.strokeWidth = 2f

        fun drawCushionPoly(pts: FloatArray) {
            reusablePath.reset()
            reusablePath.moveTo(tableToScreenX(pts[0]), tableToScreenY(pts[1]))
            var i = 2
            while (i < pts.size) {
                reusablePath.lineTo(tableToScreenX(pts[i]), tableToScreenY(pts[i + 1]))
                i += 2
            }
            reusablePath.close()
            canvas.drawPath(reusablePath, fillPaint)
            canvas.drawPath(reusablePath, strokePaint)
        }

        drawCushionPoly(floatArrayOf(72f, 34f, 472f, 34f, 466f, 48f, 86f, 48f))
        drawCushionPoly(floatArrayOf(528f, 34f, 928f, 34f, 914f, 48f, 534f, 48f))
        drawCushionPoly(floatArrayOf(86f, 452f, 466f, 452f, 472f, 466f, 72f, 466f))
        drawCushionPoly(floatArrayOf(534f, 452f, 914f, 452f, 928f, 466f, 528f, 466f))
        drawCushionPoly(floatArrayOf(34f, 72f, 48f, 86f, 48f, 414f, 34f, 428f))
        drawCushionPoly(floatArrayOf(966f, 72f, 966f, 428f, 952f, 414f, 952f, 86f))

        val headX = tableToScreenX(48f + (904f * 0.24f))
        strokePaint.color = Color.argb(60, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawLine(headX, tableToScreenY(48f), headX, tableToScreenY(452f), strokePaint)

        // Diamantes metálicos prateados/dourados
        fillPaint.color = Color.parseColor("#CBD5E1")
        for (i in 1..7) {
            if (i == 4) continue
            val dx = tableToScreenX(48f + (904f * i) / 8f)
            drawDiamond(canvas, dx, tableToScreenY(17f), 3.8f * tableScale)
            drawDiamond(canvas, dx, tableToScreenY(483f), 3.8f * tableScale)
        }
        for (i in 1..3) {
            val dy = tableToScreenY(48f + (404f * i) / 4f)
            drawDiamond(canvas, tableToScreenX(17f), dy, 3.8f * tableScale)
            drawDiamond(canvas, tableToScreenX(983f), dy, 3.8f * tableScale)
        }

        // Cantoneiras em metal escovado + caçapas escuras
        for (idx in pocketCoords.indices) {
            val p = pocketCoords[idx]
            val px = tableToScreenX(p[0])
            val py = tableToScreenY(p[1])
            val pr = p[2] * tableScale

            fillPaint.color = Color.parseColor("#64748B")
            canvas.drawCircle(px, py, pr * 1.32f, fillPaint)
            fillPaint.color = Color.parseColor("#334155")
            canvas.drawCircle(px, py, pr * 1.15f, fillPaint)

            fillPaint.shader = RadialGradient(
                px + pr * 0.15f, py + pr * 0.15f, pr,
                Color.parseColor("#111827"), Color.parseColor("#030712"), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(px, py, pr, fillPaint)
            fillPaint.shader = null
        }
    }

    private fun drawDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        reusablePath.reset()
        reusablePath.moveTo(cx, cy - r)
        reusablePath.lineTo(cx + r, cy)
        reusablePath.lineTo(cx, cy + r)
        reusablePath.lineTo(cx - r, cy)
        reusablePath.close()
        canvas.drawPath(reusablePath, fillPaint)
    }

    private fun drawSingleBallVisual(canvas: Canvas, ballNum: Int, sx: Float, sy: Float, r: Float, alphaFactor: Float = 1f) {
        val alphaInt = (255 * alphaFactor).toInt().coerceIn(0, 255)

        fillPaint.color = Color.argb((90 * alphaFactor).toInt(), 0, 0, 0)
        canvas.drawCircle(sx + r * 0.16f, sy + r * 0.22f, r * 0.98f, fillPaint)

        val lightColor: Int
        val baseColor: Int
        val darkColor: Int
        when {
            ballNum == 0 -> {
                lightColor = Color.parseColor("#FFFFFF")
                baseColor = Color.parseColor("#EEF2F6")
                darkColor = Color.parseColor("#94A3B8")
            }
            ballNum == 8 -> {
                lightColor = Color.parseColor("#475569")
                baseColor = Color.parseColor("#0F172A")
                darkColor = Color.parseColor("#020617")
            }
            ballNum in 1..7 -> {
                lightColor = Color.parseColor("#FF8080")
                baseColor = Color.parseColor("#E11D48")
                darkColor = Color.parseColor("#881337")
            }
            else -> {
                lightColor = Color.parseColor("#FEF08A")
                baseColor = Color.parseColor("#F59E0B")
                darkColor = Color.parseColor("#92400E")
            }
        }

        fillPaint.shader = RadialGradient(
            sx - r * 0.32f, sy - r * 0.35f, r * 1.35f,
            intArrayOf(lightColor, baseColor, darkColor),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        fillPaint.alpha = alphaInt
        canvas.drawCircle(sx, sy, r, fillPaint)
        fillPaint.shader = null
        fillPaint.alpha = 255

        if (ballNum == 8) {
            fillPaint.color = Color.argb(alphaInt, 248, 250, 252)
            canvas.drawCircle(sx, sy, r * 0.48f, fillPaint)
            textPaint.color = Color.argb(alphaInt, 15, 23, 42)
            textPaint.textSize = r * 0.74f
            textPaint.isFakeBoldText = true
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("8", sx, sy + r * 0.26f, textPaint)
        } else if (ballNum == 0) {
            fillPaint.color = Color.argb((140 * alphaFactor).toInt(), 239, 68, 68)
            canvas.drawCircle(sx, sy, r * 0.11f, fillPaint)
        }

        fillPaint.color = Color.argb((105 * alphaFactor).toInt(), 255, 255, 255)
        canvas.drawCircle(sx - r * 0.34f, sy - r * 0.34f, r * 0.23f, fillPaint)
    }

    private fun drawPocketDropAnimations(canvas: Canvas) {
        val baseR = 13.8f * tableScale
        for (anim in pocketAnims) {
            val t = (anim.elapsed / 0.18f).coerceIn(0f, 1f)
            val curX = anim.startX + (anim.pocketX - anim.startX) * t
            val curY = anim.startY + (anim.pocketY - anim.startY) * t
            val scale = 1f - 0.42f * t
            val fade = 1f - 0.90f * t
            drawSingleBallVisual(
                canvas,
                anim.ballNum,
                tableToScreenX(curX),
                tableToScreenY(curY),
                baseR * scale,
                fade
            )
        }
    }

    private fun drawActiveBalls(canvas: Canvas) {
        val r = 13.8f * tableScale
        for (i in 0..15) {
            if (ballsBuf[i * 5 + 4] < 0.5f) continue
            drawSingleBallVisual(
                canvas,
                i,
                tableToScreenX(ballsBuf[i * 5]),
                tableToScreenY(ballsBuf[i * 5 + 1]),
                r,
                1f
            )
        }
    }

    private fun drawAimAndCueStick(canvas: Canvas) {
        NativeBridge.nativeComputeAimGuide(aimAngleRad, spinY, cueProgress.spinLevel, aimGuideBuf)
        val cx = tableToScreenX(aimGuideBuf[0])
        val cy = tableToScreenY(aimGuideBuf[1])
        val gx = tableToScreenX(aimGuideBuf[2])
        val gy = tableToScreenY(aimGuideBuf[3])
        val hitIdx = aimGuideBuf[4].toInt()
        val hitFlag = aimGuideBuf[9] > 0.5f

        val forbidden = hitFlag && isForbiddenTargetBall(hitIdx)
        val aimColor = if (forbidden) Color.parseColor("#EF4444") else Color.argb(235, 255, 255, 255)

        solidAimPaint.color = aimColor
        solidAimPaint.strokeWidth = 3.2f
        canvas.drawLine(cx, cy, gx, gy, solidAimPaint)

        solidAimPaint.strokeWidth = 2.6f
        canvas.drawCircle(gx, gy, 13.8f * tableScale, solidAimPaint)

        if (hitFlag) {
            if (forbidden) {
                val xr = 6f * tableScale
                canvas.drawLine(gx - xr, gy - xr, gx + xr, gy + xr, solidAimPaint)
                canvas.drawLine(gx + xr, gy - xr, gx - xr, gy + xr, solidAimPaint)
            } else {
                val ox = tableToScreenX(aimGuideBuf[5])
                val oy = tableToScreenY(aimGuideBuf[6])
                val safeIdx = hitIdx.coerceIn(1, 15)
                val tx = tableToScreenX(ballsBuf[safeIdx * 5])
                val ty = tableToScreenY(ballsBuf[safeIdx * 5 + 1])

                solidAimPaint.strokeWidth = 3.4f
                canvas.drawLine(tx, ty, ox, oy, solidAimPaint)

                // Prévia dinâmica do percurso da bola branca reagindo ao efeito!
                val dx = tableToScreenX(aimGuideBuf[7])
                val dy = tableToScreenY(aimGuideBuf[8])
                solidAimPaint.color = Color.argb(195, 56, 189, 248)
                solidAimPaint.strokeWidth = 2.6f
                canvas.drawLine(gx, gy, dx, dy, solidAimPaint)
            }
        }

        // Taco INTEIRO realista sobre a mesa
        val dirX = cos(aimAngleRad)
        val dirY = sin(aimAngleRad)
        val pullDist = (18f + pullPower01 * 64f - cueStrikeAnim * 12f) * tableScale
        val stickLen = 470f * tableScale

        val tipX = cx - dirX * pullDist
        val tipY = cy - dirY * pullDist
        val midX = tipX - dirX * (stickLen * 0.56f)
        val midY = tipY - dirY * (stickLen * 0.56f)
        val buttX = tipX - dirX * stickLen
        val buttY = tipY - dirY * stickLen

        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.color = Color.argb(75, 0, 0, 0)
        strokePaint.strokeWidth = 9.5f * tableScale
        canvas.drawLine(tipX + 3f, tipY + 5f, buttX + 3f, buttY + 5f, strokePaint)

        strokePaint.strokeWidth = 9.2f * tableScale
        strokePaint.shader = LinearGradient(
            midX, midY, buttX, buttY,
            cueSpec.primaryColor, Color.parseColor("#0F172A"), Shader.TileMode.CLAMP
        )
        canvas.drawLine(midX, midY, buttX, buttY, strokePaint)
        strokePaint.shader = null

        strokePaint.strokeWidth = 6.2f * tableScale
        strokePaint.shader = LinearGradient(
            tipX, tipY, midX, midY,
            Color.parseColor("#F5E4C8"), cueSpec.accentColor, Shader.TileMode.CLAMP
        )
        canvas.drawLine(tipX, tipY, midX, midY, strokePaint)
        strokePaint.shader = null

        strokePaint.color = Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = 8.4f * tableScale
        canvas.drawLine(midX, midY, midX - dirX * 6f * tableScale, midY - dirY * 6f * tableScale, strokePaint)

        strokePaint.color = Color.parseColor("#090D16")
        strokePaint.strokeWidth = 9.4f * tableScale
        canvas.drawLine(buttX, buttY, buttX + dirX * 8f * tableScale, buttY + dirY * 8f * tableScale, strokePaint)

        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 5.8f * tableScale
        canvas.drawLine(tipX, tipY, tipX - dirX * 8f * tableScale, tipY - dirY * 8f * tableScale, strokePaint)
        strokePaint.color = Color.parseColor("#38BDF8")
        canvas.drawPoint(tipX, tipY, strokePaint)
    }

    private fun drawCuePowerTrack(canvas: Canvas) {
        drawGlassPanel(canvas, powerTrackRect, dp(10f), "#475569")

        val pad = dp(5f)
        val innerL = powerTrackRect.left + pad
        val innerR = powerTrackRect.right - pad
        val innerT = powerTrackRect.top + dp(20f)
        val innerB = powerTrackRect.bottom - dp(8f)
        val segCount = 10
        val segGap = dp(2.5f)
        val segH = (innerB - innerT - segGap * (segCount - 1)) / segCount

        val segColors = intArrayOf(
            Color.parseColor("#10B981"),
            Color.parseColor("#22C55E"),
            Color.parseColor("#4ADE80"),
            Color.parseColor("#A3E635"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#FB923C"),
            Color.parseColor("#F97316"),
            Color.parseColor("#EF4444"),
            Color.parseColor("#DC2626")
        )

        val activeSegs = if (pullPower01 >= 0.035f) max(1, (pullPower01 * segCount + 0.45f).toInt()) else 0
        for (i in 0 until segCount) {
            val top = innerT + i * (segH + segGap)
            val r = RectF(innerL, top, innerR, top + segH)
            fillPaint.color = segColors[i]
            fillPaint.alpha = if (i < activeSegs) 245 else 65
            canvas.drawRoundRect(r, dp(3f), dp(3f), fillPaint)
        }
        fillPaint.alpha = 255

        val stickX = powerTrackRect.centerX()
        val tipY = innerT + dp(4f) + pullPower01 * (innerB - innerT - dp(10f))
        val buttY = min(tipY + (innerB - innerT) * 0.85f, powerTrackRect.bottom - dp(4f))

        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = dp(5.5f)
        strokePaint.shader = LinearGradient(
            stickX, tipY, stickX, buttY,
            Color.parseColor("#F3DEC0"), cueSpec.primaryColor, Shader.TileMode.CLAMP
        )
        canvas.drawLine(stickX, tipY, stickX, buttY, strokePaint)
        strokePaint.shader = null

        fillPaint.color = Color.parseColor("#38BDF8")
        canvas.drawCircle(stickX, tipY, dp(3f), fillPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = dp(9.5f)
        textPaint.isFakeBoldText = true
        textPaint.color = Color.parseColor("#CBD5E1")
        val pctText = if (pullPower01 >= 0.035f) "${(pullPower01 * 100).toInt()}%" else "FORÇA"
        canvas.drawText(pctText, stickX, powerTrackRect.top + dp(13.5f), textPaint)
    }

    private fun drawFineAimWheel(canvas: Canvas) {
        drawGlassPanel(canvas, fineWheelRect, dp(10f), if (activeTouch == TouchTarget.FINE_WHEEL) "#38BDF8" else "#475569")

        val pad = dp(5f)
        val inner = RectF(
            fineWheelRect.left + pad,
            fineWheelRect.top + dp(20f),
            fineWheelRect.right - pad,
            fineWheelRect.bottom - dp(8f)
        )

        fillPaint.shader = LinearGradient(
            inner.left, inner.top, inner.left, inner.bottom,
            intArrayOf(Color.parseColor("#090D16"), Color.parseColor("#1E293B"), Color.parseColor("#090D16")),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(inner, dp(6f), dp(6f), fillPaint)
        fillPaint.shader = null

        canvas.save()
        canvas.clipRect(inner)
        strokePaint.color = Color.parseColor("#94A3B8")
        strokePaint.strokeWidth = dp(1.8f)
        val step = dp(13f)
        var gy = inner.top - step + ((fineWheelScroll % step) + step) % step
        while (gy < inner.bottom + step) {
            canvas.drawLine(inner.left + dp(3f), gy, inner.right - dp(3f), gy, strokePaint)
            gy += step
        }
        canvas.restore()

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = dp(9.5f)
        textPaint.isFakeBoldText = true
        textPaint.color = Color.parseColor("#CBD5E1")
        canvas.drawText("MIRA", fineWheelRect.centerX(), fineWheelRect.top + dp(13.5f), textPaint)
    }

    private fun drawBottomHudAndBetPlaque(canvas: Canvas) {
        val cx = bottomBarRect.centerX()
        val cy = bottomBarRect.centerY()

        val plaqueW = min(bottomBarRect.width() * 0.18f, dp(122f))
        val plaqueH = min(bottomBarRect.height() * 0.90f, dp(46f))
        val plaqueRect = RectF(cx - plaqueW * 0.5f, cy - plaqueH * 0.5f, cx + plaqueW * 0.5f, cy + plaqueH * 0.5f)
        drawGlassPanel(canvas, plaqueRect, dp(10f), "#F59E0B")

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        if (mode == GameMode.TIME_ATTACK) {
            textPaint.textSize = dp(9.5f)
            textPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText("PONTOS", cx, plaqueRect.top + dp(13.5f), textPaint)
            textPaint.textSize = dp(15.5f)
            textPaint.color = Color.parseColor("#FACC15")
            canvas.drawText("$timeAttackScore", cx, plaqueRect.bottom - dp(7.5f), textPaint)

            val avSize = min(bottomBarRect.height() - dp(4f), dp(46f))
            val avRight = plaqueRect.left - dp(12f)
            val avRect = RectF(avRight - avSize, cy - avSize * 0.5f, avRight, cy + avSize * 0.5f)
            val ratio = (timeAttackLeftSec / 60f).coerceIn(0f, 1f)
            drawProfileSquareWithTimer(canvas, avRect, true, timeAttackLeftSec.toInt(), ratio)

            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = dp(13f)
            textPaint.color = Color.WHITE
            canvas.drawText(playerNames[0], avRect.left - dp(10f), cy - dp(2f), textPaint)
            textPaint.textSize = dp(11f)
            textPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText("Recorde: ${wallet.bestTimeAttackScore}", avRect.left - dp(10f), cy + dp(14f), textPaint)
            return
        }

        if (mode == GameMode.PASS_AND_PLAY) {
            textPaint.textSize = dp(9.5f)
            textPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText("MODO", cx, plaqueRect.top + dp(13.5f), textPaint)
            textPaint.textSize = dp(14f)
            textPaint.color = Color.parseColor("#38BDF8")
            canvas.drawText("2P LOCAL", cx, plaqueRect.bottom - dp(8f), textPaint)
        } else {
            textPaint.textSize = dp(9.5f)
            textPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText("APOSTA", cx, plaqueRect.top + dp(13.5f), textPaint)
            textPaint.textSize = dp(15.5f)
            textPaint.color = Color.parseColor("#FBBF24")
            canvas.drawText("● ${CueCatalog.ARENA_POT_COINS}", cx, plaqueRect.bottom - dp(7.5f), textPaint)
        }

        val maxAvailSide = (plaqueRect.left - bottomBarRect.left) - dp(12f)
        val compactSideW = min(maxAvailSide, dp(220f))

        drawPlayerProfileAndTray(
            canvas = canvas,
            areaLeft = plaqueRect.left - dp(12f) - compactSideW,
            areaWidth = compactSideW,
            centerY = cy,
            playerIdx = 0,
            isActive = rules.currentPlayer == 0,
            avatarNearCenter = true
        )
        drawPlayerProfileAndTray(
            canvas = canvas,
            areaLeft = plaqueRect.right + dp(12f),
            areaWidth = compactSideW,
            centerY = cy,
            playerIdx = 1,
            isActive = rules.currentPlayer == 1,
            avatarNearCenter = true
        )
    }

    private fun drawProfileSquareWithTimer(
        canvas: Canvas,
        rect: RectF,
        isActive: Boolean,
        secondsLeft: Int,
        progressRatio: Float
    ) {
        fillPaint.color = if (isActive) Color.parseColor("#1E293B") else Color.parseColor("#0F172A")
        canvas.drawRoundRect(rect, dp(10f), dp(10f), fillPaint)

        val cx = rect.centerX()
        val cy = rect.centerY() - dp(3f)
        val headR = rect.width() * 0.17f
        fillPaint.color = if (isActive) Color.parseColor("#F8FAFC") else Color.parseColor("#64748B")
        canvas.drawCircle(cx, cy - headR * 0.4f, headR, fillPaint)
        canvas.drawArc(
            RectF(cx - headR * 1.6f, cy + headR * 0.7f, cx + headR * 1.6f, cy + headR * 2.5f),
            180f, 180f, true, fillPaint
        )

        strokePaint.strokeWidth = dp(2f)
        strokePaint.color = Color.parseColor("#334155")
        canvas.drawRoundRect(rect, dp(10f), dp(10f), strokePaint)

        if (isActive) {
            val timerColor = when {
                secondsLeft <= 3 -> Color.parseColor("#EF4444")
                secondsLeft <= 10 -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#10B981")
            }

            strokePaint.strokeWidth = dp(2.5f)
            strokePaint.color = timerColor
            canvas.drawRoundRect(rect, dp(10f), dp(10f), strokePaint)

            val barH = dp(4.5f)
            val barRect = RectF(
                rect.left + dp(3f),
                rect.bottom - barH - dp(2.5f),
                rect.left + dp(3f) + (rect.width() - dp(6f)) * progressRatio,
                rect.bottom - dp(2.5f)
            )
            fillPaint.color = timerColor
            canvas.drawRoundRect(barRect, dp(2f), dp(2f), fillPaint)

            val badgeRect = RectF(rect.right - dp(26f), rect.top - dp(3f), rect.right + dp(3f), rect.top + dp(13f))
            fillPaint.color = timerColor
            canvas.drawRoundRect(badgeRect, dp(5f), dp(5f), fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = true
            textPaint.textSize = dp(9.5f)
            textPaint.color = Color.WHITE
            canvas.drawText("${secondsLeft}s", badgeRect.centerX(), badgeRect.bottom - dp(3f), textPaint)
        }
    }

    private fun drawPlayerProfileAndTray(
        canvas: Canvas,
        areaLeft: Float,
        areaWidth: Float,
        centerY: Float,
        playerIdx: Int,
        isActive: Boolean,
        avatarNearCenter: Boolean
    ) {
        val avSize = min(bottomBarRect.height() - dp(4f), dp(46f))
        val avatarOnRightEdge = if (playerIdx == 0) avatarNearCenter else !avatarNearCenter
        val avLeft = if (avatarOnRightEdge) (areaLeft + areaWidth - avSize) else areaLeft
        val avRect = RectF(avLeft, centerY - avSize * 0.5f, avLeft + avSize, centerY + avSize * 0.5f)

        val ratio = (turnTimeLeftSec / turnDurationSec.coerceAtLeast(1f)).coerceIn(0f, 1f)
        drawProfileSquareWithTimer(canvas, avRect, isActive, turnTimeLeftSec.toInt(), ratio)

        val gap = dp(8f)
        val contentLeft = if (avatarOnRightEdge) areaLeft else (avRect.right + gap)
        val contentW = (areaWidth - avSize - gap).coerceAtLeast(dp(70f))
        val group = rules.playerGroups[playerIdx]

        val rackH = dp(18f)
        val rackTop = centerY - rackH - dp(2f)
        val rackRect = RectF(contentLeft, rackTop, contentLeft + contentW, rackTop + rackH)
        drawGlassPanel(canvas, rackRect, dp(6f), if (isActive) "#10B981" else "#334155")

        val slotW = contentW / 7f
        val ballR = min(slotW * 0.36f, dp(7.5f))

        val remainingBalls = mutableListOf<Int>()
        when (group) {
            BallGroup.SOLIDS -> {
                for (n in 1..7) if (ballsBuf[n * 5 + 4] > 0.5f) remainingBalls.add(n)
                if (remainingBalls.isEmpty() && ballsBuf[8 * 5 + 4] > 0.5f) remainingBalls.add(8)
            }
            BallGroup.STRIPES -> {
                for (n in 9..15) if (ballsBuf[n * 5 + 4] > 0.5f) remainingBalls.add(n)
                if (remainingBalls.isEmpty() && ballsBuf[8 * 5 + 4] > 0.5f) remainingBalls.add(8)
            }
            BallGroup.OPEN -> {}
        }

        for (slot in 0 until 7) {
            val sx = contentLeft + slotW * (slot + 0.5f)
            val sy = rackTop + rackH * 0.5f
            fillPaint.color = Color.parseColor("#090D16")
            canvas.drawCircle(sx, sy, ballR * 0.90f, fillPaint)
            if (slot < remainingBalls.size) {
                drawSingleBallVisual(canvas, remainingBalls[slot], sx, sy - dp(0.5f), ballR, 1f)
            }
        }

        val textY = rackRect.bottom + dp(14f)
        val groupName: String
        val badgeColor: Int
        when (group) {
            BallGroup.SOLIDS -> {
                groupName = "VERMELHAS"
                badgeColor = Color.parseColor("#FB7185")
            }
            BallGroup.STRIPES -> {
                groupName = "AMARELAS"
                badgeColor = Color.parseColor("#FACC15")
            }
            BallGroup.OPEN -> {
                groupName = "ABERTA"
                badgeColor = Color.parseColor("#94A3B8")
            }
        }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.isFakeBoldText = isActive
        textPaint.textSize = dp(11.5f)
        textPaint.color = if (isActive) Color.WHITE else Color.parseColor("#94A3B8")
        canvas.drawText(playerNames[playerIdx], contentLeft + dp(2f), textY, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(10f)
        textPaint.color = badgeColor
        canvas.drawText("● $groupName", contentLeft + contentW - dp(2f), textY, textPaint)
    }

    private fun drawGroupDefinedOverlay(canvas: Canvas) {
        val boxW = min(width * 0.65f, dp(420f))
        val boxH = dp(72f)
        val rect = RectF(
            width * 0.5f - boxW * 0.5f,
            tableOuterRect.centerY() - boxH * 0.5f,
            width * 0.5f + boxW * 0.5f,
            tableOuterRect.centerY() + boxH * 0.5f
        )

        drawGlassPanel(canvas, rect, dp(16f), "#38BDF8")

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(17f)
        textPaint.color = Color.parseColor("#38BDF8")
        canvas.drawText(groupSplashTitle, rect.centerX(), rect.top + dp(28f), textPaint)

        textPaint.textSize = dp(13.5f)
        textPaint.color = Color.WHITE
        canvas.drawText(groupSplashSubtitle, rect.centerX(), rect.top + dp(53f), textPaint)
    }

    private fun drawMatchResultOverlay(canvas: Canvas) {
        fillPaint.color = Color.argb(200, 5, 8, 16)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)

        drawGlassPanel(canvas, resultModalRect, dp(22f), "#F59E0B")

        val cx = resultModalRect.centerX()
        val top = resultModalRect.top

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(24f)
        textPaint.color = if (resultTitle.contains("DERROTA")) Color.parseColor("#FB7185") else Color.parseColor("#FACC15")
        canvas.drawText(resultTitle, cx, top + dp(38f), textPaint)

        textPaint.isFakeBoldText = false
        textPaint.textSize = dp(12.5f)
        textPaint.color = Color.parseColor("#CBD5E1")
        val subClip = if (resultSubtitle.length > 68) resultSubtitle.take(66) + "..." else resultSubtitle
        canvas.drawText(subClip, cx, top + dp(60f), textPaint)

        val stageCy = resultModalRect.centerY() - dp(6f)
        val avSize = min(resultModalRect.height() * 0.30f, dp(86f))
        val sidePad = dp(42f)
        val p0Rect = RectF(
            resultModalRect.left + sidePad,
            stageCy - avSize * 0.5f,
            resultModalRect.left + sidePad + avSize,
            stageCy + avSize * 0.5f
        )
        val p1Rect = RectF(
            resultModalRect.right - sidePad - avSize,
            stageCy - avSize * 0.5f,
            resultModalRect.right - sidePad,
            stageCy + avSize * 0.5f
        )

        val p0Won = resultWinnerSlot == 0
        val p1Won = resultWinnerSlot == 1

        val coinsTotal = 14
        val transferRatio = if (resultPotAmount > 0) {
            ((resultAnimElapsed - 0.20f) / 1.65f).coerceIn(0f, 1f)
        } else {
            1f
        }
        val potRemaining = (resultPotAmount * (1f - transferRatio)).toInt()
        val winnerReceived = resultPotAmount - potRemaining

        val potW = min(resultModalRect.width() * 0.30f, dp(160f))
        val potH = dp(64f)
        val potRect = RectF(cx - potW * 0.5f, stageCy - potH * 0.5f, cx + potW * 0.5f, stageCy + potH * 0.5f)
        drawGlassPanel(canvas, potRect, dp(14f), "#F59E0B")

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(10.5f)
        textPaint.color = Color.parseColor("#94A3B8")
        val potLabel = if (resultPotAmount > 0) "PRÊMIO DA MESA" else "PARTIDA LOCAL"
        canvas.drawText(potLabel, cx, potRect.top + dp(20f), textPaint)

        textPaint.textSize = dp(21f)
        textPaint.color = Color.parseColor("#FBBF24")
        val potValueText = if (resultPotAmount > 0) "● $potRemaining" else "2P"
        canvas.drawText(potValueText, cx, potRect.bottom - dp(12f), textPaint)

        drawResultProfileBox(canvas, p0Rect, playerNames[0], p0Won, if (p0Won) winnerReceived else 0)
        drawResultProfileBox(canvas, p1Rect, playerNames[1], p1Won, if (p1Won) winnerReceived else 0)

        if (resultPotAmount > 0) {
            val targetRect = if (p0Won) p0Rect else p1Rect
            val destX = targetRect.centerX()
            val destY = targetRect.centerY()

            for (c in 0 until coinsTotal) {
                val launchT = 0.20f + c * 0.085f
                val flightDur = 0.55f
                val progress = (resultAnimElapsed - launchT) / flightDur
                if (progress <= 0f || progress >= 1f) continue

                val ease = progress * progress * (3f - 2f * progress)
                val arcHeight = dp(42f + (c % 4) * 12f) * sin(progress * Math.PI).toFloat()
                val coinX = cx + (destX - cx) * ease
                val coinY = stageCy + (destY - stageCy) * ease - arcHeight
                val coinR = dp(11f) * (1f - 0.12f * progress)

                fillPaint.color = Color.argb(95, 0, 0, 0)
                canvas.drawCircle(coinX + dp(2f), coinY + dp(3f), coinR, fillPaint)

                fillPaint.shader = RadialGradient(
                    coinX - dp(2.5f), coinY - dp(2.5f), coinR * 1.4f,
                    Color.parseColor("#FEF08A"), Color.parseColor("#D97706"), Shader.TileMode.CLAMP
                )
                canvas.drawCircle(coinX, coinY, coinR, fillPaint)
                fillPaint.shader = null

                strokePaint.color = Color.parseColor("#92400E")
                strokePaint.strokeWidth = dp(1.6f)
                canvas.drawCircle(coinX, coinY, coinR, strokePaint)

                textPaint.textAlign = Paint.Align.CENTER
                textPaint.isFakeBoldText = true
                textPaint.textSize = dp(11f)
                textPaint.color = Color.parseColor("#78350F")
                canvas.drawText("$", coinX, coinY + dp(3.8f), textPaint)
            }
        }

        fillPaint.shader = LinearGradient(
            resultRematchBtnRect.left, resultRematchBtnRect.top,
            resultRematchBtnRect.left, resultRematchBtnRect.bottom,
            Color.parseColor("#10B981"), Color.parseColor("#047857"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(resultRematchBtnRect, dp(12f), dp(12f), fillPaint)
        fillPaint.shader = null
        strokePaint.color = Color.parseColor("#6EE7B7")
        strokePaint.strokeWidth = dp(2f)
        canvas.drawRoundRect(resultRematchBtnRect, dp(12f), dp(12f), strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(14f)
        textPaint.color = Color.WHITE
        canvas.drawText("REVANCHE", resultRematchBtnRect.centerX(), resultRematchBtnRect.centerY() + dp(5f), textPaint)

        fillPaint.shader = LinearGradient(
            resultMenuBtnRect.left, resultMenuBtnRect.top,
            resultMenuBtnRect.left, resultMenuBtnRect.bottom,
            Color.parseColor("#25344D"), Color.parseColor("#162032"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(resultMenuBtnRect, dp(12f), dp(12f), fillPaint)
        fillPaint.shader = null
        strokePaint.color = Color.parseColor("#64748B")
        strokePaint.strokeWidth = dp(2f)
        canvas.drawRoundRect(resultMenuBtnRect, dp(12f), dp(12f), strokePaint)

        textPaint.color = Color.parseColor("#F1F5F9")
        canvas.drawText("VOLTAR AO MENU", resultMenuBtnRect.centerX(), resultMenuBtnRect.centerY() + dp(5f), textPaint)
    }

    private fun drawResultProfileBox(
        canvas: Canvas,
        rect: RectF,
        name: String,
        isWinner: Boolean,
        receivedCoins: Int
    ) {
        if (isWinner) {
            val pulse = dp(4f) + sin(resultAnimElapsed * 7f) * dp(2.2f)
            strokePaint.color = Color.argb(140, 250, 204, 21)
            strokePaint.strokeWidth = dp(3.5f)
            val glow = RectF(rect.left - pulse, rect.top - pulse, rect.right + pulse, rect.bottom + pulse)
            canvas.drawRoundRect(glow, dp(16f), dp(16f), strokePaint)
        }

        fillPaint.color = if (isWinner) Color.parseColor("#1E293B") else Color.parseColor("#0F172A")
        canvas.drawRoundRect(rect, dp(13f), dp(13f), fillPaint)

        val cx = rect.centerX()
        val cy = rect.centerY() - dp(4f)
        val headR = rect.width() * 0.17f
        fillPaint.color = if (isWinner) Color.parseColor("#FEF08A") else Color.parseColor("#64748B")
        canvas.drawCircle(cx, cy - headR * 0.3f, headR, fillPaint)
        canvas.drawArc(
            RectF(cx - headR * 1.6f, cy + headR * 0.8f, cx + headR * 1.6f, cy + headR * 2.6f),
            180f, 180f, true, fillPaint
        )

        strokePaint.strokeWidth = dp(2.8f)
        strokePaint.color = if (isWinner) Color.parseColor("#FACC15") else Color.parseColor("#334155")
        canvas.drawRoundRect(rect, dp(13f), dp(13f), strokePaint)

        if (isWinner) {
            val tagR = RectF(cx - dp(38f), rect.top - dp(10f), cx + dp(38f), rect.top + dp(8f))
            fillPaint.color = Color.parseColor("#F59E0B")
            canvas.drawRoundRect(tagR, dp(6f), dp(6f), fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.isFakeBoldText = true
            textPaint.textSize = dp(9.5f)
            textPaint.color = Color.parseColor("#0F172A")
            canvas.drawText("VENCEDOR", cx, tagR.bottom - dp(4.5f), textPaint)
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = dp(13.5f)
        textPaint.color = if (isWinner) Color.WHITE else Color.parseColor("#94A3B8")
        canvas.drawText(name, cx, rect.bottom + dp(18f), textPaint)

        if (isWinner && receivedCoins > 0) {
            textPaint.textSize = dp(13.5f)
            textPaint.color = Color.parseColor("#4ADE80")
            canvas.drawText("+$receivedCoins ●", cx, rect.bottom + dp(34f), textPaint)
        }
    }
}
