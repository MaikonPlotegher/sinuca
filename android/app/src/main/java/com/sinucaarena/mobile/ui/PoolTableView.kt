package com.sinucaarena.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class PoolTableView(
    context: Context,
    private val wallet: SecureWalletStore,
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
    private var ballsMoving: Boolean = false
    private var lastFrameNanos: Long = 0L

    // Cronômetros e placar
    private var turnTimeLeftSec: Float = 30f
    private var turnDurationSec: Float = 30f
    private var timeAttackLeftSec: Float = 60f
    private var timeAttackScore: Int = 0
    private var timeAttackBallsCleared: Int = 0
    private var timeAttackCombo: Int = 0

    // Jogadores e anúncios na tela
    private var playerNames = arrayOf("Jogador 1", "Jogador 2")
    private var localPlayerSlot: Int = 0
    private var bannerText: String = ""
    private var groupSplashTitle: String = ""
    private var groupSplashSubtitle: String = ""
    private var groupSplashTimerSec: Float = 0f
    private var matchFinished: Boolean = false
    private var botThinkTimerSec: Float = -1f

    // Multiplayer Online
    private var onlineClient: OnlineMatchClient? = null
    private var waitingForOnlineOpponent: Boolean = false
    private var waitingForServerShotResult: Boolean = false

    // Regiões táteis da tela
    private val homeBtnRect = RectF()
    private val settingsBtnRect = RectF()
    private val spinBtnCenter = floatArrayOf(0f, 0f, 0f)
    private val powerTrackRect = RectF()
    private val tableOuterRect = RectF()
    private val bottomBarRect = RectF()
    private var tableScale: Float = 1f

    // Gestos
    private enum class TouchTarget { NONE, HOME_BTN, SETTINGS_BTN, SPIN_PAD, POWER_TRACK, DRAG_CUE_BALL, TABLE_AIM }
    private var activeTouch: TouchTarget = TouchTarget.NONE
    private var powerTouchStartY: Float = 0f
    private var lastTouchAngleToCue: Float = 0f
    private var lastAimSentMs: Long = 0L

    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val toneGen = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 45)
    } catch (_: Exception) {
        null
    }

    // Paints reutilizáveis
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(215, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(15f, 11f), 0f)
    }
    private val reusablePath = Path()

    fun refreshFromSettings() {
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
        ballsMoving = false
        matchFinished = false
        botThinkTimerSec = -1f
        groupSplashTimerSec = 0f
        pocketAnims.clear()
        waitingForOnlineOpponent = false
        waitingForServerShotResult = false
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
                playerNames = arrayOf(wallet.playerName, "Contra o Tempo")
                bannerText = "Mate as bolas antes do relógio zerar! (+5s por bola)"
            }
            GameMode.PASS_AND_PLAY -> {
                playerNames = arrayOf("Jogador 1", "Jogador 2")
                bannerText = "Vez de Jogador 1 • Mesa Aberta"
            }
            GameMode.ARENA_1V1_BOT -> {
                playerNames = arrayOf(wallet.playerName, "Bot Mestre")
                bannerText = "Arena 1v1 (100 Moedas) • Sua vez!"
            }
            GameMode.ARENA_1V1_ONLINE -> {
                playerNames = arrayOf(wallet.playerName, "Aguardando...")
                waitingForOnlineOpponent = true
                bannerText = "Buscando oponente 1v1 (50 moedas)..."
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
                bannerText = json.optString("message", "Aguardando oponente 1v1...")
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
                bannerText = "Valendo 100 Moedas! Vez de ${playerNames[rules.currentPlayer]}"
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
                val angle = json.optDouble("angle", 0.0).toFloat()
                val power = json.optDouble("power", 0.5).toFloat()
                val sx = json.optDouble("spinX", 0.0).toFloat()
                val sy = json.optDouble("spinY", 0.0).toFloat()
                val fLvl = json.optInt("forceLevel", 3)
                val sLvl = json.optInt("spinLevel", 3)
                aimAngleRad = angle
                NativeBridge.nativeShoot(angle, power, sx, sy, fLvl, sLvl)
                ballsMoving = true
                hapticTick(18)
            }
            "turn_state" -> {
                val prevP0 = rules.playerGroups[0]
                ballsMoving = false
                waitingForServerShotResult = false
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
                bannerText = json.optString("banner", "")
            }
            "match_over" -> {
                ballsMoving = false
                matchFinished = true
                val winnerSlot = json.optInt("winnerSlot", -1)
                if (json.has("yourCoins")) {
                    wallet.syncAuthoritativeCoins(json.optInt("yourCoins", wallet.coins))
                }
                val msg = json.optString("reason", "Fim de partida!")
                val resultHeader = if (winnerSlot == localPlayerSlot) {
                    "VITÓRIA! +100 Moedas!\n$msg"
                } else {
                    "Fim de Jogo!\n$msg"
                }
                bannerText = resultHeader.replace("\n", " • ")
                postDelayed({ onExitToMenu(resultHeader) }, 2000)
            }
            "error" -> {
                val errMsg = json.optString("message", "Erro de conexão.")
                onlineClient?.disconnect()
                onExitToMenu("Servidor 1v1: $errMsg")
            }
        }
        invalidate()
    }

    private fun showGroupDefinedSplash(p0Group: BallGroup, p1Group: BallGroup) {
        val c0 = if (p0Group == BallGroup.SOLIDS) "VERMELHAS" else "AMARELAS"
        val c1 = if (p1Group == BallGroup.SOLIDS) "VERMELHAS" else "AMARELAS"
        groupSplashTitle = "CORES DEFINIDAS!"
        groupSplashSubtitle = "${playerNames[0]}: $c0   •   ${playerNames[1]}: $c1"
        groupSplashTimerSec = 2.8f
    }

    private fun parseGroup(raw: String): BallGroup = when (raw) {
        "SOLIDS" -> BallGroup.SOLIDS
        "STRIPES" -> BallGroup.STRIPES
        else -> BallGroup.OPEN
    }

    fun cleanup() {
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

    private fun playClackSound(impact: Int) {
        if (!wallet.soundEnabled || impact < 38) return
        try {
            val tone = if (impact >= 200) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP
            toneGen?.startTone(tone, 26)
        } catch (_: Exception) {
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayoutRects(w.toFloat(), h.toFloat())
    }

    private fun computeLayoutRects(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val sideW = max(86f, w * 0.088f)
        val bottomH = max(76f, h * 0.165f)
        val topMargin = max(10f, h * 0.022f)

        val powerRight = wallet.powerBarOnRight
        val navSideLeft = if (powerRight) 12f else (w - sideW + 6f)
        val navBtnSize = min(sideW - 18f, (h - bottomH) * 0.23f)

        homeBtnRect.set(navSideLeft, topMargin + 4f, navSideLeft + navBtnSize, topMargin + 4f + navBtnSize)
        settingsBtnRect.set(
            navSideLeft,
            homeBtnRect.bottom + 12f,
            navSideLeft + navBtnSize,
            homeBtnRect.bottom + 12f + navBtnSize
        )

        val spinR = navBtnSize * 0.46f
        spinBtnCenter[0] = homeBtnRect.centerX()
        spinBtnCenter[1] = settingsBtnRect.bottom + 24f + spinR
        spinBtnCenter[2] = spinR

        val trackLeft = if (powerRight) (w - sideW + 10f) else 12f
        val trackRight = if (powerRight) (w - 12f) else (sideW - 10f)
        powerTrackRect.set(trackLeft, topMargin + 4f, trackRight, h - 14f)

        bottomBarRect.set(sideW + 6f, h - bottomH, w - sideW - 6f, h)

        val availW = w - sideW * 2f - 16f
        val availH = h - bottomH - topMargin - 10f
        tableScale = min(availW / 1000f, availH / 500f)
        val drawW = 1000f * tableScale
        val drawH = 500f * tableScale
        val tLeft = sideW + 8f + (availW - drawW) * 0.5f
        val tTop = topMargin + (availH - drawH) * 0.5f
        tableOuterRect.set(tLeft, tTop, tLeft + drawW, tTop + drawH)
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

    private fun updateSimulation(dt: Float) {
        // Atualizar animações visuais (queda na caçapa, golpe do taco e banner de cores)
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
            if (anim.elapsed >= 0.30f) {
                it.remove()
            }
        }

        if (matchFinished || waitingForOnlineOpponent) return

        if (ballsMoving) {
            val stepMask = NativeBridge.nativeStepPhysics(dt)
            val stillMoving = (stepMask and 1) != 0
            val peakImpact = (stepMask ushr 8) and 0xff
            if (peakImpact > 42) {
                playClackSound(peakImpact)
            }
            NativeBridge.nativeGetBallsState(ballsBuf)
            detectAndSpawnPocketAnimations()

            if (!stillMoving && pocketAnims.isEmpty()) {
                ballsMoving = false
                if (mode != GameMode.ARENA_1V1_ONLINE) {
                    onLocalShotStopped()
                }
            }
            return
        }

        if (mode == GameMode.TIME_ATTACK) {
            timeAttackLeftSec -= dt
            if (timeAttackLeftSec <= 0f) {
                timeAttackLeftSec = 0f
                matchFinished = true
                val isRecord = wallet.recordTimeAttackScore(timeAttackScore)
                val rewardCoins = (timeAttackBallsCleared * 3).coerceAtMost(45)
                if (rewardCoins > 0) wallet.addCoins(rewardCoins)
                val recTag = if (isRecord) " (NOVO RECORDE!)" else ""
                val msg = "Tempo Esgotado! Pontos: $timeAttackScore$recTag • +$rewardCoins Moedas"
                bannerText = msg
                postDelayed({ onExitToMenu(msg) }, 1800)
            }
            return
        }

        turnTimeLeftSec -= dt
        if (turnTimeLeftSec <= 0f) {
            if (mode == GameMode.ARENA_1V1_ONLINE) {
                turnTimeLeftSec = 0f
            } else {
                val res = rules.onTurnTimeout(playerNames)
                bannerText = res.statusBanner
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
                bannerText = "Branca caiu! -5s"
            } else if (pottedCount > 0) {
                timeAttackCombo++
                val bonusSec = pottedCount * 5
                val gainedScore = pottedCount * 100 * timeAttackCombo
                timeAttackBallsCleared += pottedCount
                timeAttackScore += gainedScore
                timeAttackLeftSec += bonusSec
                bannerText = "+${bonusSec}s! Combo x$timeAttackCombo (+$gainedScore pts)"
            } else {
                timeAttackCombo = 0
                bannerText = "Mire rápido antes do tempo acabar!"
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
                bannerText = "MESA LIMPA! +15s Bônus!"
            }
            return
        }

        if ((pottedMask and 1) != 0) {
            NativeBridge.nativeRespawnCueBall()
            NativeBridge.nativeGetBallsState(ballsBuf)
            syncPrevBallSnapshots()
        }

        val res = rules.evaluateShot(firstHit, pottedMask, ballsBuf, playerNames)
        bannerText = res.statusBanner
        spinX = 0f
        spinY = 0f

        if (res.newlyDefinedShooterGroup != null) {
            showGroupDefinedSplash(rules.playerGroups[0], rules.playerGroups[1])
        }

        if (res.matchEnded) {
            matchFinished = true
            val finalMsg = if (mode == GameMode.ARENA_1V1_BOT) {
                if (res.winnerIndex == 0) {
                    wallet.addCoins(CueCatalog.ARENA_POT_COINS)
                    "VITÓRIA! Você ganhou +${CueCatalog.ARENA_POT_COINS} Moedas!\n${res.statusBanner}"
                } else {
                    "Fim de partida na Arena 1v1!\n${res.statusBanner}"
                }
            } else {
                "Fim de Partida!\n${res.statusBanner}"
            }
            postDelayed({ onExitToMenu(finalMsg) }, 2100)
            return
        }

        resetTurnClockForCurrentPlayer()
        scheduleBotIfNeeded()
    }

    private fun fireLocalPlayerShot(power: Float) {
        if (!canLocalHumanAct()) return
        val clampedP = power.coerceIn(0.04f, 1.0f)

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
        hapticTick(22)
        playClackSound(130)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (homeBtnRect.contains(x, y)) {
                    activeTouch = TouchTarget.HOME_BTN
                    invalidate()
                    return true
                }
                if (settingsBtnRect.contains(x, y)) {
                    activeTouch = TouchTarget.SETTINGS_BTN
                    invalidate()
                    return true
                }
                if (!canLocalHumanAct()) return true

                // Barra de puxar o taco (inicia em 0% onde o dedo encostou, puxa para baixo!)
                if (powerTrackRect.contains(x, y)) {
                    activeTouch = TouchTarget.POWER_TRACK
                    powerTouchStartY = y
                    pullPower01 = 0f
                    invalidate()
                    return true
                }

                // Seletor de efeito
                if (hypot(x - spinBtnCenter[0], y - spinBtnCenter[1]) <= spinBtnCenter[2] * 1.35f) {
                    activeTouch = TouchTarget.SPIN_PAD
                    updateSpinFromTouch(x, y)
                    invalidate()
                    return true
                }

                // Bola na mão: arrastar a bola branca
                if (mode != GameMode.TIME_ATTACK && rules.ballInHand && ballsBuf[4] > 0.5f) {
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    if (hypot(x - cueSx, y - cueSy) <= 46f * tableScale) {
                        activeTouch = TouchTarget.DRAG_CUE_BALL
                        return true
                    }
                }

                // Mira na mesa (suporta Clicar para Mirar + Arrastar com Sensibilidade!)
                if (ballsBuf[4] > 0.5f && tableOuterRect.contains(x, y)) {
                    activeTouch = TouchTarget.TABLE_AIM
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    val touchedAngle = atan2(y - cueSy, x - cueSx)
                    if (wallet.tapToAim && hypot(x - cueSx, y - cueSy) > 22f) {
                        aimAngleRad = touchedAngle
                        notifyOnlineAimThrottled()
                    }
                    lastTouchAngleToCue = touchedAngle
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (activeTouch) {
                    TouchTarget.POWER_TRACK -> {
                        val maxPullRange = (powerTrackRect.height() * 0.62f).coerceAtLeast(120f)
                        pullPower01 = ((y - powerTouchStartY) / maxPullRange).coerceIn(0f, 1f)
                    }
                    TouchTarget.SPIN_PAD -> {
                        updateSpinFromTouch(x, y)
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
                        val cueSx = tableToScreenX(ballsBuf[0])
                        val cueSy = tableToScreenY(ballsBuf[1])
                        if (hypot(x - cueSx, y - cueSy) > 16f) {
                            val curAng = atan2(y - cueSy, x - cueSx)
                            var delta = curAng - lastTouchAngleToCue
                            while (delta > Math.PI) delta -= (Math.PI * 2).toFloat()
                            while (delta < -Math.PI) delta += (Math.PI * 2).toFloat()
                            aimAngleRad += delta * wallet.aimSensitivity
                            lastTouchAngleToCue = curAng
                            notifyOnlineAimThrottled()
                        }
                    }
                    else -> {}
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                when (activeTouch) {
                    TouchTarget.HOME_BTN -> {
                        if (homeBtnRect.contains(x, y)) {
                            cleanup()
                            onExitToMenu(null)
                        }
                    }
                    TouchTarget.SETTINGS_BTN -> {
                        if (settingsBtnRect.contains(x, y)) {
                            onOpenSettings { refreshFromSettings() }
                        }
                    }
                    TouchTarget.POWER_TRACK -> {
                        if (pullPower01 >= 0.045f) {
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

    private fun updateSpinFromTouch(x: Float, y: Float) {
        val r = spinBtnCenter[2].coerceAtLeast(1f)
        var dx = (x - spinBtnCenter[0]) / r
        var dy = -(y - spinBtnCenter[1]) / r
        val len = hypot(dx, dy)
        if (len > 1f) {
            dx /= len
            dy /= len
        }
        spinX = dx
        spinY = dy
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

        // 1. Fundo amadeirado escuro de salão de sinuca
        canvas.drawColor(Color.parseColor("#261B16"))

        // 2. Mesa realista (madeira, cantoneiras metálicas, bocais chanfrados e caçapas)
        drawRealisticPoolTable(canvas)

        // 3. Animação suave das bolas caindo nas caçapas (desenhadas dentro do buraco antes das bolas ativas)
        drawPocketDropAnimations(canvas)

        // 4. Guia de mira e Taco sobre a mesa
        if (!ballsMoving && !waitingForOnlineOpponent && !matchFinished && ballsBuf[4] > 0.5f) {
            drawAimAndCueStick(canvas)
        }

        // 5. Bolas ativas (Vermelhas, Amarelas, Branca e 8 Preta)
        drawActiveBalls(canvas)

        // 6. Botões laterais de madeira (Home, Settings e Efeito)
        drawNavAndSpinButtons(canvas)

        // 7. Trilho de Madeira da Barra de Força com o Taco Deslizante
        drawCuePowerTrack(canvas)

        // 8. Barra Inferior: Calhas de Madeira com 7 Bolas + Relógio Central!
        drawBottomHudAndCentralClock(canvas)

        // 9. Aviso central animado quando a cor das bolas é definida!
        if (groupSplashTimerSec > 0f) {
            drawGroupDefinedOverlay(canvas)
        }

        postInvalidateOnAnimation()
    }

    private fun drawWoodBox(canvas: Canvas, rect: RectF, radius: Float, borderHex: String = "#A88E7B") {
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            Color.parseColor("#5C321B"), Color.parseColor("#381C0D"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 2.5f
        strokePaint.color = Color.parseColor(borderHex)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private fun drawNavAndSpinButtons(canvas: Canvas) {
        // Botão Home (ícone de casa desenhado em vetor)
        drawWoodBox(canvas, homeBtnRect, 12f)
        val hx = homeBtnRect.centerX()
        val hy = homeBtnRect.centerY() - 6f
        val hs = homeBtnRect.width() * 0.24f
        strokePaint.color = Color.parseColor("#EDE0D4")
        strokePaint.strokeWidth = 3.2f
        reusablePath.reset()
        reusablePath.moveTo(hx - hs, hy)
        reusablePath.lineTo(hx, hy - hs * 0.9f)
        reusablePath.lineTo(hx + hs, hy)
        canvas.drawPath(reusablePath, strokePaint)
        canvas.drawRect(hx - hs * 0.68f, hy, hx + hs * 0.68f, hy + hs * 0.85f, strokePaint)

        textPaint.color = Color.parseColor("#EDE0D4")
        textPaint.textSize = homeBtnRect.height() * 0.17f
        textPaint.isFakeBoldText = true
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("Menu", hx, homeBtnRect.bottom - 8f, textPaint)

        // Botão Settings (ícone de engrenagem desenhado em vetor)
        drawWoodBox(canvas, settingsBtnRect, 12f)
        val gx = settingsBtnRect.centerX()
        val gy = settingsBtnRect.centerY() - 6f
        val gr = settingsBtnRect.width() * 0.18f
        strokePaint.color = Color.parseColor("#EDE0D4")
        strokePaint.strokeWidth = 3.2f
        canvas.drawCircle(gx, gy, gr, strokePaint)
        canvas.drawCircle(gx, gy, gr * 0.42f, strokePaint)
        for (k in 0 until 8) {
            val a = (k * Math.PI / 4.0).toFloat()
            canvas.drawLine(
                gx + cos(a) * gr * 1.02f, gy + sin(a) * gr * 1.02f,
                gx + cos(a) * gr * 1.36f, gy + sin(a) * gr * 1.36f,
                strokePaint
            )
        }
        canvas.drawText("Config", gx, settingsBtnRect.bottom - 8f, textPaint)

        // Seletor 2D de Efeito na Bola Branca
        val sx = spinBtnCenter[0]
        val sy = spinBtnCenter[1]
        val sr = spinBtnCenter[2]

        fillPaint.shader = RadialGradient(
            sx - sr * 0.3f, sy - sr * 0.3f, sr * 1.3f,
            Color.WHITE, Color.parseColor("#CBD5E1"), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(sx, sy, sr, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#A88E7B")
        strokePaint.strokeWidth = 2.5f
        canvas.drawCircle(sx, sy, sr, strokePaint)

        strokePaint.color = Color.argb(70, 30, 41, 59)
        strokePaint.strokeWidth = 1.5f
        canvas.drawLine(sx - sr + 5f, sy, sx + sr - 5f, sy, strokePaint)
        canvas.drawLine(sx, sy - sr + 5f, sx, sy + sr - 5f, strokePaint)

        fillPaint.color = Color.parseColor("#DC2626")
        canvas.drawCircle(sx + spinX * sr * 0.72f, sy - spinY * sr * 0.72f, sr * 0.2f, fillPaint)

        textPaint.textSize = homeBtnRect.height() * 0.15f
        textPaint.color = Color.parseColor("#D6C3B3")
        canvas.drawText("Efeito", sx, sy + sr + 16f, textPaint)
    }

    private fun drawRealisticPoolTable(canvas: Canvas) {
        // Sombra projetada da mesa no chão
        val shadowRect = RectF(
            tableOuterRect.left - 6f, tableOuterRect.top + 8f,
            tableOuterRect.right + 6f, tableOuterRect.bottom + 12f
        )
        fillPaint.color = Color.argb(120, 0, 0, 0)
        canvas.drawRoundRect(shadowRect, 28f * tableScale, 28f * tableScale, fillPaint)

        // Moldura de madeira de mogno
        fillPaint.shader = LinearGradient(
            tableOuterRect.left, tableOuterRect.top, tableOuterRect.left, tableOuterRect.bottom,
            Color.parseColor("#6B361B"), Color.parseColor("#421E0D"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tableOuterRect, 24f * tableScale, 24f * tableScale, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#2A1207")
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(tableOuterRect, 24f * tableScale, 24f * tableScale, strokePaint)

        // Pano verde-azulado de torneio
        val clothOuterL = tableToScreenX(34f)
        val clothOuterT = tableToScreenY(34f)
        val clothOuterR = tableToScreenX(966f)
        val clothOuterB = tableToScreenY(466f)

        fillPaint.shader = RadialGradient(
            tableToScreenX(500f), tableToScreenY(250f), 540f * tableScale,
            Color.parseColor("#277C64"), Color.parseColor("#185745"), Shader.TileMode.CLAMP
        )
        canvas.drawRect(clothOuterL, clothOuterT, clothOuterR, clothOuterB, fillPaint)
        fillPaint.shader = null

        // Tabelas chanfradas (4 segmentos horizontais e 2 verticais deixando a abertura real das 6 caçapas!)
        fillPaint.color = Color.parseColor("#128362")
        strokePaint.color = Color.parseColor("#0B4836")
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

        // Tabela superior esquerda e superior direita
        drawCushionPoly(floatArrayOf(68f, 34f, 472f, 34f, 464f, 48f, 80f, 48f))
        drawCushionPoly(floatArrayOf(528f, 34f, 932f, 34f, 920f, 48f, 536f, 48f))
        // Tabela inferior esquerda e inferior direita
        drawCushionPoly(floatArrayOf(80f, 452f, 464f, 452f, 472f, 466f, 68f, 466f))
        drawCushionPoly(floatArrayOf(536f, 452f, 920f, 452f, 932f, 466f, 528f, 466f))
        // Tabela esquerda e direita
        drawCushionPoly(floatArrayOf(34f, 68f, 48f, 80f, 48f, 420f, 34f, 432f))
        drawCushionPoly(floatArrayOf(966f, 68f, 966f, 432f, 952f, 420f, 952f, 80f))

        // Linha branca de saída (Head String) e ponto da branca
        val headX = tableToScreenX(48f + (904f * 0.24f))
        strokePaint.color = Color.argb(65, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawLine(headX, tableToScreenY(48f), headX, tableToScreenY(452f), strokePaint)

        // Diamantes na madeira
        fillPaint.color = Color.parseColor("#C7A78B")
        for (i in 1..7) {
            if (i == 4) continue
            val dx = tableToScreenX(48f + (904f * i) / 8f)
            drawDiamond(canvas, dx, tableToScreenY(17f), 4.2f * tableScale)
            drawDiamond(canvas, dx, tableToScreenY(483f), 4.2f * tableScale)
        }
        for (i in 1..3) {
            val dy = tableToScreenY(48f + (404f * i) / 4f)
            drawDiamond(canvas, tableToScreenX(17f), dy, 4.2f * tableScale)
            drawDiamond(canvas, tableToScreenX(983f), dy, 4.2f * tableScale)
        }

        // Cantoneiras metálicas/couro e buracos profundos das 6 caçapas
        for (idx in pocketCoords.indices) {
            val p = pocketCoords[idx]
            val px = tableToScreenX(p[0])
            val py = tableToScreenY(p[1])
            val pr = p[2] * tableScale

            // Aro metálico externo da caçapa
            fillPaint.color = Color.parseColor("#9E8B7E")
            canvas.drawCircle(px, py, pr * 1.34f, fillPaint)
            fillPaint.color = Color.parseColor("#756256")
            canvas.drawCircle(px, py, pr * 1.16f, fillPaint)

            // Buraco escuro profundo com gradiente interno
            fillPaint.shader = RadialGradient(
                px + pr * 0.15f, py + pr * 0.15f, pr,
                Color.parseColor("#241812"), Color.parseColor("#090605"), Shader.TileMode.CLAMP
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

        // Sombra suave no pano
        fillPaint.color = Color.argb((85 * alphaFactor).toInt(), 0, 0, 0)
        canvas.drawCircle(sx + r * 0.16f, sy + r * 0.22f, r * 0.98f, fillPaint)

        // Apenas 2 cores de grupo (Vermelha 1..7, Amarela 9..15) + Preta 8 + Branca 0!
        val lightColor: Int
        val baseColor: Int
        val darkColor: Int
        when {
            ballNum == 0 -> {
                lightColor = Color.parseColor("#FFFFFF")
                baseColor = Color.parseColor("#EAE6DF")
                darkColor = Color.parseColor("#9C968C")
            }
            ballNum == 8 -> {
                lightColor = Color.parseColor("#4B5563")
                baseColor = Color.parseColor("#141619")
                darkColor = Color.parseColor("#030405")
            }
            ballNum in 1..7 -> {
                // VERMELHAS
                lightColor = Color.parseColor("#FF7878")
                baseColor = Color.parseColor("#D92323")
                darkColor = Color.parseColor("#6E0B0B")
            }
            else -> {
                // AMARELAS
                lightColor = Color.parseColor("#FFF08A")
                baseColor = Color.parseColor("#F5B700")
                darkColor = Color.parseColor("#8C5E00")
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
            // Círculo branco exclusivo para destacar a Bola 8
            fillPaint.color = Color.argb(alphaInt, 248, 250, 252)
            canvas.drawCircle(sx, sy, r * 0.48f, fillPaint)
            textPaint.color = Color.argb(alphaInt, 15, 23, 42)
            textPaint.textSize = r * 0.74f
            textPaint.isFakeBoldText = true
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("8", sx, sy + r * 0.26f, textPaint)
        } else if (ballNum == 0) {
            // Pontinho sutil central da bola branca
            fillPaint.color = Color.argb((130 * alphaFactor).toInt(), 180, 40, 40)
            canvas.drawCircle(sx, sy, r * 0.11f, fillPaint)
        }

        // Brilho especular de verniz
        fillPaint.color = Color.argb((95 * alphaFactor).toInt(), 255, 255, 255)
        canvas.drawCircle(sx - r * 0.34f, sy - r * 0.34f, r * 0.23f, fillPaint)
    }

    private fun drawPocketDropAnimations(canvas: Canvas) {
        val baseR = 13.8f * tableScale
        for (anim in pocketAnims) {
            val t = (anim.elapsed / 0.30f).coerceIn(0f, 1f)
            val curX = anim.startX + (anim.pocketX - anim.startX) * t
            val curY = anim.startY + (anim.pocketY - anim.startY) * t
            val scale = 1f - 0.72f * t
            val fade = 1f - 0.85f * t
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
        NativeBridge.nativeComputeAimGuide(aimAngleRad, aimGuideBuf)
        val cx = tableToScreenX(aimGuideBuf[0])
        val cy = tableToScreenY(aimGuideBuf[1])
        val gx = tableToScreenX(aimGuideBuf[2])
        val gy = tableToScreenY(aimGuideBuf[3])
        val hitFlag = aimGuideBuf[9] > 0.5f

        canvas.drawLine(cx, cy, gx, gy, dashPaint)

        // Bola fantasma tracejada igual à imagem de referência
        canvas.drawCircle(gx, gy, 13.8f * tableScale, dashPaint)

        if (hitFlag) {
            val ox = tableToScreenX(aimGuideBuf[5])
            val oy = tableToScreenY(aimGuideBuf[6])
            val hitIdx = aimGuideBuf[4].toInt().coerceIn(1, 15)
            val tx = tableToScreenX(ballsBuf[hitIdx * 5])
            val ty = tableToScreenY(ballsBuf[hitIdx * 5 + 1])

            canvas.drawLine(tx, ty, ox, oy, dashPaint)
            val dx = tableToScreenX(aimGuideBuf[7])
            val dy = tableToScreenY(aimGuideBuf[8])
            canvas.drawLine(gx, gy, dx, dy, dashPaint)
        }

        if (mode != GameMode.TIME_ATTACK && rules.ballInHand && canLocalHumanAct()) {
            strokePaint.color = Color.parseColor("#FBBF24")
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(cx, cy, 22f * tableScale, strokePaint)
        }

        // Taco realista sobre a mesa
        val dirX = cos(aimAngleRad)
        val dirY = sin(aimAngleRad)
        val pullDist = (18f + pullPower01 * 64f - cueStrikeAnim * 12f) * tableScale
        val stickLen = 270f * tableScale

        val tipX = cx - dirX * pullDist
        val tipY = cy - dirY * pullDist
        val buttX = tipX - dirX * stickLen
        val buttY = tipY - dirY * stickLen

        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = 7.5f * tableScale
        strokePaint.shader = LinearGradient(
            tipX, tipY, buttX, buttY,
            cueSpec.accentColor, cueSpec.primaryColor, Shader.TileMode.CLAMP
        )
        canvas.drawLine(tipX, tipY, buttX, buttY, strokePaint)
        strokePaint.shader = null

        // Virola branca + sola azul na ponta do taco
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 6.5f * tableScale
        canvas.drawLine(tipX, tipY, tipX - dirX * 7f * tableScale, tipY - dirY * 7f * tableScale, strokePaint)
        strokePaint.color = Color.parseColor("#38BDF8")
        canvas.drawPoint(tipX, tipY, strokePaint)
    }

    private fun drawCuePowerTrack(canvas: Canvas) {
        drawWoodBox(canvas, powerTrackRect, 12f, "#7C5841")

        val pad = 8f
        val innerL = powerTrackRect.left + pad
        val innerR = powerTrackRect.right - pad
        val innerT = powerTrackRect.top + 28f
        val innerB = powerTrackRect.bottom - 12f
        val segCount = 10
        val segGap = 4f
        val segH = (innerB - innerT - segGap * (segCount - 1)) / segCount

        val segColors = intArrayOf(
            Color.parseColor("#475569"),
            Color.parseColor("#3F6259"),
            Color.parseColor("#4D7C55"),
            Color.parseColor("#658A48"),
            Color.parseColor("#858E3E"),
            Color.parseColor("#A18235"),
            Color.parseColor("#B4692E"),
            Color.parseColor("#B84A29"),
            Color.parseColor("#A82E29"),
            Color.parseColor("#881B1B")
        )

        val activeSegs = (pullPower01 * segCount).toInt()
        for (i in 0 until segCount) {
            val top = innerT + i * (segH + segGap)
            val r = RectF(innerL, top, innerR, top + segH)
            fillPaint.color = segColors[i]
            fillPaint.alpha = if (i < activeSegs) 245 else 105
            canvas.drawRoundRect(r, 4f, 4f, fillPaint)
        }
        fillPaint.alpha = 255

        // Taco vertical deslizante dentro da caixa de força (igual à referência!)
        val slideOffset = pullPower01 * (innerB - innerT) * 0.52f
        val stickX = powerTrackRect.centerX()
        val tipY = innerT + 8f + slideOffset
        val buttY = tipY + (innerB - innerT) * 0.88f

        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = 9f
        strokePaint.shader = LinearGradient(
            stickX, tipY, stickX, buttY,
            Color.parseColor("#F3DEC0"), cueSpec.primaryColor, Shader.TileMode.CLAMP
        )
        canvas.drawLine(stickX, tipY, stickX, min(buttY, powerTrackRect.bottom - 4f), strokePaint)
        strokePaint.shader = null

        // Ponteira azul do taco vertical
        fillPaint.color = Color.parseColor("#38BDF8")
        canvas.drawCircle(stickX, tipY, 4.5f, fillPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 13f
        textPaint.isFakeBoldText = true
        textPaint.color = Color.parseColor("#EDE0D4")
        val pctText = if (pullPower01 > 0.03f) "${(pullPower01 * 100).toInt()}%" else "PUXAR"
        canvas.drawText(pctText, stickX, powerTrackRect.top + 19f, textPaint)
    }

    private fun drawBottomHudAndCentralClock(canvas: Canvas) {
        val cx = bottomBarRect.centerX()
        val cy = bottomBarRect.centerY()

        // 1. RELÓGIO CENTRAL (Circular com anel regressivo + segundos no centro)
        val clockR = min(bottomBarRect.height() * 0.42f, 34f)
        val clockCenterY = cy - 2f

        val secondsVal: Int
        val progressRatio: Float
        if (mode == GameMode.TIME_ATTACK) {
            secondsVal = timeAttackLeftSec.toInt()
            progressRatio = (timeAttackLeftSec / 60f).coerceIn(0f, 1f)
        } else {
            secondsVal = turnTimeLeftSec.toInt()
            progressRatio = (turnTimeLeftSec / turnDurationSec.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }

        // Base de madeira/bronze do relógio central
        fillPaint.color = Color.parseColor("#18100C")
        canvas.drawCircle(cx, clockCenterY, clockR + 5f, fillPaint)
        strokePaint.color = Color.parseColor("#7C5841")
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(cx, clockCenterY, clockR + 5f, strokePaint)

        // Anel colorido regressivo do relógio
        val ringColor = when {
            secondsVal <= 5 -> Color.parseColor("#EF4444")
            secondsVal <= 10 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#10B981")
        }
        val arcRect = RectF(cx - clockR, clockCenterY - clockR, cx + clockR, clockCenterY + clockR)
        strokePaint.color = Color.argb(55, 255, 255, 255)
        strokePaint.strokeWidth = 5.5f
        canvas.drawArc(arcRect, 0f, 360f, false, strokePaint)

        strokePaint.color = ringColor
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(arcRect, -90f, 360f * progressRatio, false, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = clockR * 0.72f
        textPaint.color = Color.WHITE
        canvas.drawText("${secondsVal}s", cx, clockCenterY + clockR * 0.26f, textPaint)

        // Subtítulo abaixo ou ao lado do relógio (Pote ou Pontuação)
        textPaint.textSize = 14f
        textPaint.color = Color.parseColor("#FBBF24")
        val subInfo = when (mode) {
            GameMode.TIME_ATTACK -> "PONTOS: $timeAttackScore"
            GameMode.ARENA_1V1_BOT, GameMode.ARENA_1V1_ONLINE -> "POTE: 100 MOEDAS"
            GameMode.PASS_AND_PLAY -> "2 JOGADORES"
        }
        canvas.drawText(subInfo, cx, tableOuterRect.top - 4f, textPaint)

        if (mode == GameMode.TIME_ATTACK) {
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.color = Color.parseColor("#EDE0D4")
            textPaint.textSize = 16f
            canvas.drawText(bannerText, bottomBarRect.left + 16f, cy + 6f, textPaint)
            return
        }

        // 2. Calhas de Madeira com 7 Encaixes para Jogador 1 (esquerda) e Jogador 2 (direita)
        val trayW = min(bottomBarRect.width() * 0.36f, 310f)
        drawPlayerTray(
            canvas = canvas,
            left = bottomBarRect.left + 12f,
            centerY = cy,
            width = trayW,
            playerIdx = 0,
            isActive = rules.currentPlayer == 0
        )
        drawPlayerTray(
            canvas = canvas,
            left = bottomBarRect.right - trayW - 12f,
            centerY = cy,
            width = trayW,
            playerIdx = 1,
            isActive = rules.currentPlayer == 1
        )
    }

    private fun drawPlayerTray(
        canvas: Canvas,
        left: Float,
        centerY: Float,
        width: Float,
        playerIdx: Int,
        isActive: Boolean
    ) {
        val group = rules.playerGroups[playerIdx]
        val rackH = 22f
        val rackTop = centerY - rackH - 4f
        val rackRect = RectF(left, rackTop, left + width, rackTop + rackH)

        // Base de madeira da calha com brilho se for a vez do jogador
        drawWoodBox(canvas, rackRect, 8f, if (isActive) "#10B981" else "#6E4A35")

        val slotW = width / 7f
        val ballR = min(slotW * 0.38f, 11f)

        // Descobrir bolas restantes deste grupo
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
            val sx = left + slotW * (slot + 0.5f)
            val sy = rackTop + rackH * 0.45f
            // Entalhe escuro do encaixe na madeira
            fillPaint.color = Color.parseColor("#21120B")
            canvas.drawCircle(sx, sy, ballR * 0.92f, fillPaint)

            if (slot < remainingBalls.size) {
                drawSingleBallVisual(canvas, remainingBalls[slot], sx, sy - 2f, ballR, 1f)
            }
        }

        // Ícone de avatar + Nome + Cor Definida abaixo da calha
        val infoY = rackRect.bottom + 20f
        fillPaint.color = if (isActive) Color.parseColor("#EDE0D4") else Color.parseColor("#6E5D53")
        canvas.drawCircle(left + 14f, infoY - 7f, 6f, fillPaint)
        canvas.drawArc(RectF(left + 5f, infoY, left + 23f, infoY + 14f), 180f, 180f, true, fillPaint)

        val groupName: String
        val badgeColor: Int
        when (group) {
            BallGroup.SOLIDS -> {
                groupName = "VERMELHAS"
                badgeColor = Color.parseColor("#EF4444")
            }
            BallGroup.STRIPES -> {
                groupName = "AMARELAS"
                badgeColor = Color.parseColor("#FACC15")
            }
            BallGroup.OPEN -> {
                groupName = "ABERTA"
                badgeColor = Color.parseColor("#A8A29E")
            }
        }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.isFakeBoldText = isActive
        textPaint.textSize = 15f
        textPaint.color = if (isActive) Color.WHITE else Color.parseColor("#A8988E")
        canvas.drawText(playerNames[playerIdx], left + 30f, infoY + 3f, textPaint)

        // Bolinha indicadora da cor do jogador ao lado do nome
        fillPaint.color = badgeColor
        canvas.drawCircle(left + width - 92f, infoY - 2f, 6.5f, fillPaint)
        textPaint.textSize = 13f
        textPaint.isFakeBoldText = true
        textPaint.color = badgeColor
        canvas.drawText(groupName, left + width - 80f, infoY + 3f, textPaint)
    }

    private fun drawGroupDefinedOverlay(canvas: Canvas) {
        val boxW = min(width * 0.62f, 560f)
        val boxH = 88f
        val rect = RectF(
            width * 0.5f - boxW * 0.5f,
            tableOuterRect.centerY() - boxH * 0.5f,
            width * 0.5f + boxW * 0.5f,
            tableOuterRect.centerY() + boxH * 0.5f
        )

        fillPaint.color = Color.argb(232, 34, 20, 13)
        canvas.drawRoundRect(rect, 18f, 18f, fillPaint)
        strokePaint.color = Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(rect, 18f, 18f, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
        textPaint.textSize = 23f
        textPaint.color = Color.parseColor("#FDE047")
        canvas.drawText(groupSplashTitle, rect.centerX(), rect.top + 34f, textPaint)

        textPaint.textSize = 17f
        textPaint.color = Color.WHITE
        canvas.drawText(groupSplashSubtitle, rect.centerX(), rect.top + 66f, textPaint)
    }
}
