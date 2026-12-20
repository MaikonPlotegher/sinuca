package com.sinucaarena.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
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
    private val onExitToMenu: (summaryMessage: String?) -> Unit
) : View(context) {

    private var mode: GameMode = GameMode.TIME_ATTACK
    private var cueSpec: CueSpec = wallet.getEquippedSpec()
    private var cueProgress: CueProgress = wallet.getEquippedProgress()

    private val ballsBuf = FloatArray(16 * 5)
    private val aimGuideBuf = FloatArray(10)
    private val rules = EightBallRules()

    // Estado de controle da tacada
    private var aimAngleRad: Float = 0f
    private var pullPower01: Float = 0f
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

    // Jogadores e mensagens
    private var playerNames = arrayOf("Jogador 1", "Jogador 2")
    private var localPlayerSlot: Int = 0 // usado no modo Online (0 ou 1)
    private var bannerText: String = ""
    private var matchFinished: Boolean = false
    private var botThinkTimerSec: Float = -1f

    // Multiplayer Online
    private var onlineClient: OnlineMatchClient? = null
    private var waitingForOnlineOpponent: Boolean = false
    private var waitingForServerShotResult: Boolean = false

    // Regiões táteis da tela (calculadas no onDraw/onSizeChanged)
    private val powerBarRect = RectF()
    private val spinPadCenter = floatArrayOf(0f, 0f, 0f) // x, y, radius
    private val fineAimRect = RectF()
    private val exitBtnRect = RectF()
    private val tableRect = RectF()
    private var tableScale: Float = 1f

    // Controle multi-toque / gestos
    private enum class TouchTarget { NONE, POWER_SLIDER, SPIN_PAD, FINE_AIM, DRAG_CUE_BALL, TABLE_AIM, EXIT_BTN }
    private var activeTouch: TouchTarget = TouchTarget.NONE
    private var lastTouchAngleToCue: Float = 0f
    private var lastFineY: Float = 0f
    private var powerStartY: Float = 0f
    private var lastAimSentMs: Long = 0L

    // Feedback tátil e sonoro leve
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private val toneGen = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 45)
    } catch (_: Exception) {
        null
    }

    // Paints pré-alocados
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val feltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#05080C") }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guideDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(210, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val solidGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val ballColors = intArrayOf(
        Color.parseColor("#F8F6F0"), // 0 Branca
        Color.parseColor("#FACC15"), // 1 Amarela
        Color.parseColor("#2563EB"), // 2 Azul
        Color.parseColor("#DC2626"), // 3 Vermelha
        Color.parseColor("#7C3AED"), // 4 Roxa
        Color.parseColor("#EA580C"), // 5 Laranja
        Color.parseColor("#16A34A"), // 6 Verde
        Color.parseColor("#881337"), // 7 Vinho
        Color.parseColor("#111827"), // 8 Preta
        Color.parseColor("#FACC15"), // 9
        Color.parseColor("#2563EB"), // 10
        Color.parseColor("#DC2626"), // 11
        Color.parseColor("#7C3AED"), // 12
        Color.parseColor("#EA580C"), // 13
        Color.parseColor("#16A34A"), // 14
        Color.parseColor("#881337")  // 15
    )

    fun startMode(selectedMode: GameMode, onlineWsUrl: String? = null) {
        mode = selectedMode
        cueSpec = wallet.getEquippedSpec()
        cueProgress = wallet.getEquippedProgress()
        aimAngleRad = 0f
        pullPower01 = 0f
        spinX = 0f
        spinY = 0f
        ballsMoving = false
        matchFinished = false
        botThinkTimerSec = -1f
        waitingForOnlineOpponent = false
        waitingForServerShotResult = false
        onlineClient?.disconnect()
        onlineClient = null

        NativeBridge.nativeResetRack(false)
        NativeBridge.nativeGetBallsState(ballsBuf)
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
                bannerText = "Contra o Tempo! Encaçape bolas (+5s cada) antes do tempo acabar!"
            }
            GameMode.PASS_AND_PLAY -> {
                playerNames = arrayOf("Jogador 1", "Jogador 2")
                bannerText = "Passa e Joga! Vez de Jogador 1 (Bola na mão atrás da linha)."
            }
            GameMode.ARENA_1V1_BOT -> {
                playerNames = arrayOf(wallet.playerName, "Bot Mestre")
                bannerText = "Arena 1v1 (Pote: ${CueCatalog.ARENA_POT_COINS} moedas)! Sua vez de estourar."
            }
            GameMode.ARENA_1V1_ONLINE -> {
                playerNames = arrayOf(wallet.playerName, "Buscando...")
                waitingForOnlineOpponent = true
                bannerText = "Conectando ao Servidor Autoritativo 1v1 (Aposta: 50 moedas)..."
                connectOnlineMatch(onlineWsUrl ?: wallet.serverUrl)
            }
        }

        lastFrameNanos = System.nanoTime()
        postInvalidateOnAnimation()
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
                bannerText = json.optString("message", "Aguardando outro jogador na fila 1v1 (50 moedas)...")
            }
            "wallet_sync" -> {
                wallet.syncAuthoritativeCoins(json.optInt("coins", wallet.coins))
            }
            "match_start" -> {
                waitingForOnlineOpponent = false
                waitingForServerShotResult = false
                localPlayerSlot = json.optInt("yourSlot", 0)
                val p0Name = json.optString("p0Name", "Jogador 1")
                val p1Name = json.optString("p1Name", "Jogador 2")
                playerNames = arrayOf(p0Name, p1Name)
                wallet.syncAuthoritativeCoins(json.optInt("yourCoins", wallet.coins))
                turnDurationSec = json.optDouble("turnSeconds", 30.0).toFloat()
                turnTimeLeftSec = turnDurationSec

                json.optJSONArray("balls")?.let { arr ->
                    OnlineMatchClient.jsonArrayToBallsBuffer(arr, ballsBuf)
                    NativeBridge.nativeSetBallsState(ballsBuf)
                }
                rules.syncStateFromServer(
                    turn = json.optInt("currentTurn", 0),
                    p0Group = BallGroup.OPEN,
                    p1Group = BallGroup.OPEN,
                    inHand = true,
                    opening = true
                )
                bannerText = "Partida 1v1 iniciada (Pote: 100 moedas)! Vez de ${playerNames[rules.currentPlayer]}."
            }
            "opponent_aim" -> {
                if (rules.currentPlayer != localPlayerSlot && !ballsMoving) {
                    aimAngleRad = json.optDouble("angle", 0.0).toFloat()
                }
            }
            "cue_placed" -> {
                val x = json.optDouble("x", 230.0).toFloat()
                val y = json.optDouble("y", 250.0).toFloat()
                NativeBridge.nativePlaceCueBall(x, y, rules.isOpeningBreak)
                NativeBridge.nativeGetBallsState(ballsBuf)
            }
            "shot_broadcast" -> {
                // Reproduz visualmente a tacada validada pelo servidor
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
                // Estado oficial autoritativo pós-tacada calculado pelo servidor
                ballsMoving = false
                waitingForServerShotResult = false
                json.optJSONArray("balls")?.let { arr ->
                    OnlineMatchClient.jsonArrayToBallsBuffer(arr, ballsBuf)
                    NativeBridge.nativeSetBallsState(ballsBuf)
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
                    "VITÓRIA! Você ganhou +100 moedas!\n$msg"
                } else {
                    "DERROTA! $msg"
                }
                postDelayed({ onExitToMenu(resultHeader) }, 1800)
                bannerText = resultHeader.replace("\n", " • ")
            }
            "error" -> {
                val errMsg = json.optString("message", "Erro de conexão.")
                onlineClient?.disconnect()
                onExitToMenu("Servidor 1v1: $errMsg")
            }
        }
        invalidate()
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
        if (impact < 35) return
        try {
            val tone = if (impact >= 195) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP
            toneGen?.startTone(tone, 28)
        } catch (_: Exception) {
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayoutRects(w.toFloat(), h.toFloat())
    }

    private fun computeLayoutRects(w: Float, h: Float) {
        val topHudH = max(72f, h * 0.14f)
        val sidePanelW = max(92f, w * 0.105f)

        exitBtnRect.set(w - sidePanelW + 10f, 10f, w - 12f, topHudH - 10f)
        powerBarRect.set(16f, topHudH + 22f, sidePanelW - 14f, h - 24f)

        val rightXCenter = w - sidePanelW * 0.5f
        val spinRadius = min(sidePanelW * 0.38f, (h - topHudH) * 0.18f)
        spinPadCenter[0] = rightXCenter
        spinPadCenter[1] = topHudH + spinRadius + 30f
        spinPadCenter[2] = spinRadius

        fineAimRect.set(
            w - sidePanelW + 16f,
            spinPadCenter[1] + spinRadius + 34f,
            w - 16f,
            h - 24f
        )

        val availW = w - sidePanelW * 2f - 16f
        val availH = h - topHudH - 20f
        tableScale = min(availW / 1000f, availH / 500f)
        val drawW = 1000f * tableScale
        val drawH = 500f * tableScale
        val left = sidePanelW + 8f + (availW - drawW) * 0.5f
        val top = topHudH + 8f + (availH - drawH) * 0.5f
        tableRect.set(left, top, left + drawW, top + drawH)
    }

    private fun tableToScreenX(tx: Float): Float = tableRect.left + tx * tableScale
    private fun tableToScreenY(ty: Float): Float = tableRect.top + ty * tableScale
    private fun screenToTableX(sx: Float): Float = (sx - tableRect.left) / tableScale
    private fun screenToTableY(sy: Float): Float = (sy - tableRect.top) / tableScale

    private fun canLocalHumanAct(): Boolean {
        if (matchFinished || ballsMoving || waitingForOnlineOpponent || waitingForServerShotResult) return false
        return when (mode) {
            GameMode.TIME_ATTACK, GameMode.PASS_AND_PLAY -> true
            GameMode.ARENA_1V1_BOT -> rules.currentPlayer == 0
            GameMode.ARENA_1V1_ONLINE -> rules.currentPlayer == localPlayerSlot
        }
    }

    private fun updateSimulation(dt: Float) {
        if (matchFinished || waitingForOnlineOpponent) return

        // 1. Atualizar física C++ se houver bolas em movimento
        if (ballsMoving) {
            val stepMask = NativeBridge.nativeStepPhysics(dt)
            val stillMoving = (stepMask and 1) != 0
            val peakImpact = (stepMask ushr 8) and 0xff
            if (peakImpact > 40) {
                playClackSound(peakImpact)
            }
            NativeBridge.nativeGetBallsState(ballsBuf)

            if (!stillMoving) {
                ballsMoving = false
                if (mode != GameMode.ARENA_1V1_ONLINE) {
                    onLocalShotStopped()
                }
            }
            return
        }

        // 2. Modo Contra o Tempo (cronômetro contínuo)
        if (mode == GameMode.TIME_ATTACK) {
            timeAttackLeftSec -= dt
            if (timeAttackLeftSec <= 0f) {
                timeAttackLeftSec = 0f
                matchFinished = true
                val isRecord = wallet.recordTimeAttackScore(timeAttackScore)
                val rewardCoins = (timeAttackBallsCleared * 3).coerceAtMost(45)
                if (rewardCoins > 0) wallet.addCoins(rewardCoins)
                val recTag = if (isRecord) " (NOVO RECORDE!)" else ""
                val msg = "Fim do Tempo! Pontos: $timeAttackScore$recTag • Bolas: $timeAttackBallsCleared (+$rewardCoins moedas)"
                bannerText = msg
                postDelayed({ onExitToMenu(msg) }, 1600)
            }
            return
        }

        // 3. Cronômetro por turno (Passa e Joga, 1v1 Bot e 1v1 Online visual)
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
                }
                resetTurnClockForCurrentPlayer()
                scheduleBotIfNeeded()
            }
        }

        // 4. Pensamento do Bot IA no 1v1 vs Bot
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
            botThinkTimerSec = 1.25f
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
                timeAttackCombo = 0
                timeAttackLeftSec = (timeAttackLeftSec - 5f).coerceAtLeast(1f)
                bannerText = "Falta! Branca caiu (-5s)."
            } else if (pottedCount > 0) {
                timeAttackCombo++
                val bonusSec = pottedCount * 5
                val gainedScore = pottedCount * 100 * timeAttackCombo
                timeAttackBallsCleared += pottedCount
                timeAttackScore += gainedScore
                timeAttackLeftSec += bonusSec
                bannerText = "+$pottedCount bola(s)! +${bonusSec}s • Combo x$timeAttackCombo (+$gainedScore pts)"
            } else {
                timeAttackCombo = 0
                bannerText = "Continue mirando rápido!"
            }

            // Se limpou todas as 15 bolas coloridas, rearmar mesa com bônus +15s!
            NativeBridge.nativeGetBallsState(ballsBuf)
            var remainingColored = 0
            for (i in 1..15) {
                if (ballsBuf[i * 5 + 4] > 0.5f) remainingColored++
            }
            if (remainingColored == 0) {
                NativeBridge.nativeResetRack(true)
                NativeBridge.nativeGetBallsState(ballsBuf)
                timeAttackLeftSec += 15f
                timeAttackScore += 500
                bannerText = "MESA LIMPA! +15s de Bônus + 500 pts! Nova mesa armada!"
            }
            return
        }

        // Modos Passa e Joga (2P) e Arena 1v1 vs Bot
        if ((pottedMask and 1) != 0) {
            NativeBridge.nativeRespawnCueBall()
            NativeBridge.nativeGetBallsState(ballsBuf)
        }

        val res = rules.evaluateShot(firstHit, pottedMask, ballsBuf, playerNames)
        bannerText = res.statusBanner
        spinX = 0f
        spinY = 0f

        if (res.matchEnded) {
            matchFinished = true
            val finalMsg = if (mode == GameMode.ARENA_1V1_BOT) {
                if (res.winnerIndex == 0) {
                    wallet.addCoins(CueCatalog.ARENA_POT_COINS)
                    "VITÓRIA NA ARENA 1v1! Você ganhou ${CueCatalog.ARENA_POT_COINS} moedas!\n${res.statusBanner}"
                } else {
                    "Fim de partida na Arena 1v1!\n${res.statusBanner}"
                }
            } else {
                "Fim do Treino 2 Jogadores!\n${res.statusBanner}"
            }
            postDelayed({ onExitToMenu(finalMsg) }, 1900)
            return
        }

        resetTurnClockForCurrentPlayer()
        scheduleBotIfNeeded()
    }

    private fun fireLocalPlayerShot(power: Float) {
        if (!canLocalHumanAct()) return
        val clampedP = power.coerceIn(0.05f, 1.0f)

        if (mode == GameMode.ARENA_1V1_ONLINE) {
            waitingForServerShotResult = true
            onlineClient?.sendShot(aimAngleRad, clampedP, spinX, spinY)
            pullPower01 = 0f
            return
        }

        NativeBridge.nativeShoot(
            angleRad = aimAngleRad,
            power01 = clampedP,
            spinX = spinX,
            spinY = spinY,
            forceLevel = cueProgress.forceLevel,
            spinLevel = cueProgress.spinLevel
        )
        pullPower01 = 0f
        ballsMoving = true
        hapticTick(22)
        playClackSound(120)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (exitBtnRect.contains(x, y)) {
                    activeTouch = TouchTarget.EXIT_BTN
                    return true
                }
                if (!canLocalHumanAct()) return true

                if (powerBarRect.contains(x, y)) {
                    activeTouch = TouchTarget.POWER_SLIDER
                    powerStartY = y
                    pullPower01 = ((y - powerBarRect.top) / powerBarRect.height()).coerceIn(0f, 1f)
                    return true
                }

                val distSpin = hypot(x - spinPadCenter[0], y - spinPadCenter[1])
                if (distSpin <= spinPadCenter[2] * 1.25f) {
                    activeTouch = TouchTarget.SPIN_PAD
                    updateSpinFromTouch(x, y)
                    return true
                }

                if (fineAimRect.contains(x, y)) {
                    activeTouch = TouchTarget.FINE_AIM
                    lastFineY = y
                    return true
                }

                // Verificar se tocou sobre a bola branca durante Bola na Mão
                if (mode != GameMode.TIME_ATTACK && rules.ballInHand && ballsBuf[4] > 0.5f) {
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    if (hypot(x - cueSx, y - cueSy) <= 44f * tableScale) {
                        activeTouch = TouchTarget.DRAG_CUE_BALL
                        return true
                    }
                }

                // Caso contrário, mirar girando ao redor da bola branca
                if (ballsBuf[4] > 0.5f) {
                    activeTouch = TouchTarget.TABLE_AIM
                    val cueSx = tableToScreenX(ballsBuf[0])
                    val cueSy = tableToScreenY(ballsBuf[1])
                    lastTouchAngleToCue = atan2(y - cueSy, x - cueSx)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (activeTouch) {
                    TouchTarget.POWER_SLIDER -> {
                        pullPower01 = ((y - powerBarRect.top) / powerBarRect.height()).coerceIn(0f, 1f)
                    }
                    TouchTarget.SPIN_PAD -> {
                        updateSpinFromTouch(x, y)
                    }
                    TouchTarget.FINE_AIM -> {
                        val dy = y - lastFineY
                        lastFineY = y
                        aimAngleRad += dy * 0.0018f
                        notifyOnlineAimThrottled()
                    }
                    TouchTarget.DRAG_CUE_BALL -> {
                        val tx = screenToTableX(x)
                        val ty = screenToTableY(y)
                        if (NativeBridge.nativePlaceCueBall(tx, ty, rules.isOpeningBreak)) {
                            NativeBridge.nativeGetBallsState(ballsBuf)
                            if (mode == GameMode.ARENA_1V1_ONLINE) {
                                onlineClient?.sendCuePlacement(ballsBuf[0], ballsBuf[1])
                            }
                        }
                    }
                    TouchTarget.TABLE_AIM -> {
                        val cueSx = tableToScreenX(ballsBuf[0])
                        val cueSy = tableToScreenY(ballsBuf[1])
                        if (hypot(x - cueSx, y - cueSy) > 14f) {
                            val curAng = atan2(y - cueSy, x - cueSx)
                            var delta = curAng - lastTouchAngleToCue
                            while (delta > Math.PI) delta -= (Math.PI * 2).toFloat()
                            while (delta < -Math.PI) delta += (Math.PI * 2).toFloat()
                            aimAngleRad += delta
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
                    TouchTarget.EXIT_BTN -> {
                        if (exitBtnRect.contains(x, y)) {
                            cleanup()
                            onExitToMenu(null)
                        }
                    }
                    TouchTarget.POWER_SLIDER -> {
                        if (pullPower01 >= 0.06f) {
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
        val r = spinPadCenter[2].coerceAtLeast(1f)
        var dx = (x - spinPadCenter[0]) / r
        var dy = -(y - spinPadCenter[1]) / r // cima = +follow, baixo = -draw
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

        // 1. Fundo geral escuro elegante
        canvas.drawColor(Color.parseColor("#081019"))

        // 2. HUD Superior
        drawTopHud(canvas)

        // 3. Mesa de Sinuca
        drawPoolTable(canvas)

        // 4. Guia de mira e taco quando parado
        if (!ballsMoving && !waitingForOnlineOpponent && !matchFinished && ballsBuf[4] > 0.5f) {
            drawAimAndCueStick(canvas)
        }

        // 5. Bolas
        drawBalls(canvas)

        // 6. Controles laterais Mobile (Barra de Força à esquerda + Efeito/Mira Fina à direita)
        drawLeftPowerSlider(canvas)
        drawRightControls(canvas)

        postInvalidateOnAnimation()
    }

    private fun groupLabel(g: BallGroup): String = when (g) {
        BallGroup.OPEN -> "Mesa Aberta"
        BallGroup.SOLIDS -> "Lisas (1-7)"
        BallGroup.STRIPES -> "Listradas (9-15)"
    }

    private fun drawTopHud(canvas: Canvas) {
        val topH = tableRect.top - 10f
        hudPaint.color = Color.parseColor("#111C2A")
        canvas.drawRect(0f, 0f, width.toFloat(), topH, hudPaint)

        // Botão Sair
        hudPaint.color = Color.parseColor("#7F1D1D")
        canvas.drawRoundRect(exitBtnRect, 14f, 14f, hudPaint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 22f
        textPaint.isFakeBoldText = true
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("SAIR", exitBtnRect.centerX(), exitBtnRect.centerY() + 8f, textPaint)

        if (mode == GameMode.TIME_ATTACK) {
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = 26f
            textPaint.color = Color.parseColor("#34D399")
            canvas.drawText("TEMPO: ${timeAttackLeftSec.toInt()}s", 24f, topH * 0.48f, textPaint)

            textPaint.color = Color.parseColor("#FBBF24")
            canvas.drawText("PONTOS: $timeAttackScore  (Recorde: ${wallet.bestTimeAttackScore})", 230f, topH * 0.48f, textPaint)

            textPaint.textSize = 19f
            textPaint.color = Color.parseColor("#CBD5E1")
            canvas.drawText(bannerText, 24f, topH * 0.84f, textPaint)
            return
        }

        // Cartões Jogador 1 e Jogador 2
        val cardW = width * 0.27f
        val p0Active = rules.currentPlayer == 0
        val p1Active = rules.currentPlayer == 1

        drawPlayerHudCard(canvas, 16f, 8f, cardW, topH - 16f, playerNames[0], groupLabel(rules.playerGroups[0]), p0Active)
        drawPlayerHudCard(
            canvas,
            exitBtnRect.left - cardW - 14f,
            8f,
            cardW,
            topH - 16f,
            playerNames[1],
            groupLabel(rules.playerGroups[1]),
            p1Active
        )

        // Centro: Pote / Status
        val centerX = (16f + cardW + exitBtnRect.left - cardW - 14f) * 0.5f
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 22f
        textPaint.color = Color.parseColor("#FBBF24")
        val centerTitle = when (mode) {
            GameMode.PASS_AND_PLAY -> "TREINO 2 JOGADORES"
            GameMode.ARENA_1V1_BOT, GameMode.ARENA_1V1_ONLINE -> "POTE: 100 MOEDAS"
            else -> ""
        }
        canvas.drawText(centerTitle, centerX, topH * 0.42f, textPaint)

        textPaint.textSize = 17f
        textPaint.isFakeBoldText = false
        textPaint.color = Color.parseColor("#E2E8F0")
        val clippedBanner = if (bannerText.length > 52) bannerText.take(50) + "..." else bannerText
        canvas.drawText(clippedBanner, centerX, topH * 0.78f, textPaint)
    }

    private fun drawPlayerHudCard(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        name: String,
        sub: String,
        isTurn: Boolean
    ) {
        val rect = RectF(x, y, x + w, y + h)
        hudPaint.style = Paint.Style.FILL
        hudPaint.color = if (isTurn) Color.parseColor("#16302B") else Color.parseColor("#182232")
        canvas.drawRoundRect(rect, 12f, 12f, hudPaint)

        if (isTurn) {
            hudPaint.style = Paint.Style.STROKE
            hudPaint.strokeWidth = 3f
            hudPaint.color = Color.parseColor("#10B981")
            canvas.drawRoundRect(rect, 12f, 12f, hudPaint)
            hudPaint.style = Paint.Style.FILL

            // Barra de tempo restante do turno
            val ratio = (turnTimeLeftSec / turnDurationSec.coerceAtLeast(1f)).coerceIn(0f, 1f)
            hudPaint.color = if (ratio > 0.3f) Color.parseColor("#10B981") else Color.parseColor("#EF4444")
            canvas.drawRoundRect(RectF(x + 8f, y + h - 9f, x + 8f + (w - 16f) * ratio, y + h - 3f), 4f, 4f, hudPaint)
        }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.isFakeBoldText = true
        textPaint.textSize = 20f
        textPaint.color = Color.WHITE
        canvas.drawText(name, x + 12f, y + h * 0.43f, textPaint)

        textPaint.isFakeBoldText = false
        textPaint.textSize = 15f
        textPaint.color = Color.parseColor("#94A3B8")
        val timerTxt = if (isTurn) " • ${turnTimeLeftSec.toInt()}s" else ""
        canvas.drawText("$sub$timerTxt", x + 12f, y + h * 0.74f, textPaint)
    }

    private fun drawPoolTable(canvas: Canvas) {
        // Moldura externa de madeira nobre
        railPaint.shader = LinearGradient(
            tableRect.left, tableRect.top, tableRect.left, tableRect.bottom,
            Color.parseColor("#5C3419"), Color.parseColor("#381D0C"), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tableRect, 28f * tableScale, 28f * tableScale, railPaint)
        railPaint.shader = null

        // Pano esmeralda interno (44..956 x 44..456)
        val feltLeft = tableToScreenX(44f)
        val feltTop = tableToScreenY(44f)
        val feltRight = tableToScreenX(956f)
        val feltBottom = tableToScreenY(456f)

        // Bordas internas das tabelas
        hudPaint.color = Color.parseColor("#0B5339")
        canvas.drawRect(feltLeft - 8f * tableScale, feltTop - 8f * tableScale, feltRight + 8f * tableScale, feltBottom + 8f * tableScale, hudPaint)

        feltPaint.shader = LinearGradient(
            feltLeft, feltTop, feltRight, feltBottom,
            Color.parseColor("#137954"), Color.parseColor("#0D5E40"), Shader.TileMode.CLAMP
        )
        canvas.drawRect(feltLeft, feltTop, feltRight, feltBottom, feltPaint)
        feltPaint.shader = null

        // Linha de saída (head string)
        val headX = tableToScreenX(44f + (956f - 44f) * 0.26f)
        hudPaint.color = Color.argb(45, 255, 255, 255)
        hudPaint.strokeWidth = 2f
        canvas.drawLine(headX, feltTop, headX, feltBottom, hudPaint)

        // Diamantes de referência na madeira
        hudPaint.color = Color.parseColor("#E2C792")
        for (i in 1..7) {
            if (i == 4) continue
            val dx = tableToScreenX(44f + (912f * i) / 8f)
            canvas.drawCircle(dx, tableToScreenY(20f), 3.2f * tableScale, hudPaint)
            canvas.drawCircle(dx, tableToScreenY(480f), 3.2f * tableScale, hudPaint)
        }
        for (i in 1..3) {
            val dy = tableToScreenY(44f + (412f * i) / 4f)
            canvas.drawCircle(tableToScreenX(20f), dy, 3.2f * tableScale, hudPaint)
            canvas.drawCircle(tableToScreenX(980f), dy, 3.2f * tableScale, hudPaint)
        }

        // 6 Caçapas
        val pockets = arrayOf(
            floatArrayOf(40f, 40f, 27f),
            floatArrayOf(500f, 38f, 23.5f),
            floatArrayOf(960f, 40f, 27f),
            floatArrayOf(40f, 460f, 27f),
            floatArrayOf(500f, 462f, 23.5f),
            floatArrayOf(960f, 460f, 27f)
        )
        for (p in pockets) {
            canvas.drawCircle(tableToScreenX(p[0]), tableToScreenY(p[1]), p[2] * tableScale, pocketPaint)
        }
    }

    private fun drawAimAndCueStick(canvas: Canvas) {
        NativeBridge.nativeComputeAimGuide(aimAngleRad, aimGuideBuf)
        val cx = tableToScreenX(aimGuideBuf[0])
        val cy = tableToScreenY(aimGuideBuf[1])
        val gx = tableToScreenX(aimGuideBuf[2])
        val gy = tableToScreenY(aimGuideBuf[3])
        val hitFlag = aimGuideBuf[9] > 0.5f

        // Linha tracejada da branca até o ponto de contato
        canvas.drawLine(cx, cy, gx, gy, guideDashPaint)

        // Bola fantasma no impacto
        solidGuidePaint.color = Color.argb(190, 255, 255, 255)
        solidGuidePaint.strokeWidth = 2.5f
        canvas.drawCircle(gx, gy, 14f * tableScale, solidGuidePaint)

        if (hitFlag) {
            val ox = tableToScreenX(aimGuideBuf[5])
            val oy = tableToScreenY(aimGuideBuf[6])
            val hitIdx = aimGuideBuf[4].toInt().coerceIn(1, 15)
            val tx = tableToScreenX(ballsBuf[hitIdx * 5])
            val ty = tableToScreenY(ballsBuf[hitIdx * 5 + 1])

            // Guia curta da bola-alvo e deflexão curta da branca
            solidGuidePaint.color = Color.parseColor("#34D399")
            solidGuidePaint.strokeWidth = 4f
            canvas.drawLine(tx, ty, ox, oy, solidGuidePaint)

            val dx = tableToScreenX(aimGuideBuf[7])
            val dy = tableToScreenY(aimGuideBuf[8])
            solidGuidePaint.color = Color.argb(170, 56, 189, 248)
            solidGuidePaint.strokeWidth = 3f
            canvas.drawLine(gx, gy, dx, dy, solidGuidePaint)
        }

        // Indicador de Bola na Mão
        if (mode != GameMode.TIME_ATTACK && rules.ballInHand && canLocalHumanAct()) {
            solidGuidePaint.color = Color.parseColor("#FBBF24")
            solidGuidePaint.strokeWidth = 3f
            canvas.drawCircle(cx, cy, 24f * tableScale, solidGuidePaint)
        }

        // Desenhar o Taco (com recuo proporcional à barra de força e cores do taco equipado!)
        val dirX = cos(aimAngleRad)
        val dirY = sin(aimAngleRad)
        val pullDist = (19f + pullPower01 * 56f) * tableScale
        val stickLen = 250f * tableScale

        val tipX = cx - dirX * pullDist
        val tipY = cy - dirY * pullDist
        val buttX = tipX - dirX * stickLen
        val buttY = tipY - dirY * stickLen

        solidGuidePaint.strokeWidth = 8.5f * tableScale
        solidGuidePaint.strokeCap = Paint.Cap.ROUND
        solidGuidePaint.shader = LinearGradient(
            tipX, tipY, buttX, buttY,
            cueSpec.accentColor, cueSpec.primaryColor, Shader.TileMode.CLAMP
        )
        canvas.drawLine(tipX, tipY, buttX, buttY, solidGuidePaint)
        solidGuidePaint.shader = null
    }

    private fun drawBalls(canvas: Canvas) {
        val r = 14f * tableScale
        for (i in 0..15) {
            if (ballsBuf[i * 5 + 4] < 0.5f) continue
            val bx = tableToScreenX(ballsBuf[i * 5])
            val by = tableToScreenY(ballsBuf[i * 5 + 1])

            // Sombra suave
            ballPaint.color = Color.argb(75, 0, 0, 0)
            canvas.drawCircle(bx + 2.5f, by + 3.5f, r, ballPaint)

            if (i in 9..15) {
                // Bola listrada: base marfim + faixa colorida central
                ballPaint.color = Color.parseColor("#F8FAFC")
                canvas.drawCircle(bx, by, r, ballPaint)
                ballPaint.color = ballColors[i]
                canvas.save()
                canvas.clipRect(bx - r, by - r * 0.55f, bx + r, by + r * 0.55f)
                canvas.drawCircle(bx, by, r, ballPaint)
                canvas.restore()
            } else {
                // Bola lisa (ou branca / 8)
                ballPaint.color = ballColors[i]
                canvas.drawCircle(bx, by, r, ballPaint)
            }

            // Círculo branco do número + brilho
            if (i > 0) {
                ballPaint.color = Color.parseColor("#F8FAFC")
                canvas.drawCircle(bx, by, r * 0.46f, ballPaint)
                textPaint.color = Color.parseColor("#0F172A")
                textPaint.textSize = r * 0.68f
                textPaint.isFakeBoldText = true
                textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(i.toString(), bx, by + r * 0.24f, textPaint)
            }

            // Reflexo superior
            ballPaint.color = Color.argb(75, 255, 255, 255)
            canvas.drawCircle(bx - r * 0.3f, by - r * 0.32f, r * 0.26f, ballPaint)
        }
    }

    private fun drawLeftPowerSlider(canvas: Canvas) {
        hudPaint.color = Color.parseColor("#131F2E")
        canvas.drawRoundRect(powerBarRect, 18f, 18f, hudPaint)

        // Preenchimento colorido da força puxada
        if (pullPower01 > 0.01f) {
            val fillTop = powerBarRect.top + powerBarRect.height() * (1f - pullPower01)
            hudPaint.shader = LinearGradient(
                powerBarRect.left, powerBarRect.bottom, powerBarRect.left, powerBarRect.top,
                Color.parseColor("#10B981"), Color.parseColor("#EF4444"), Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                RectF(powerBarRect.left + 6f, fillTop, powerBarRect.right - 6f, powerBarRect.bottom - 6f),
                12f, 12f, hudPaint
            )
            hudPaint.shader = null
        }

        // Desenho do taco miniatura dentro do slider
        val handleY = powerBarRect.top + 26f + pullPower01 * (powerBarRect.height() - 52f)
        hudPaint.color = cueSpec.primaryColor
        canvas.drawRoundRect(
            RectF(powerBarRect.centerX() - 7f, handleY, powerBarRect.centerX() + 7f, powerBarRect.bottom - 10f),
            6f, 6f, hudPaint
        )
        hudPaint.color = cueSpec.accentColor
        canvas.drawCircle(powerBarRect.centerX(), handleY, 13f, hudPaint)

        textPaint.color = Color.parseColor("#94A3B8")
        textPaint.textSize = 15f
        textPaint.isFakeBoldText = true
        textPaint.textAlign = Paint.Align.CENTER
        val label = if (pullPower01 > 0.05f) "${(pullPower01 * 100).toInt()}%" else "FORÇA"
        canvas.drawText(label, powerBarRect.centerX(), powerBarRect.top - 6f, textPaint)
    }

    private fun drawRightControls(canvas: Canvas) {
        // 1. Seletor 2D de Efeito na Bola Branca
        val sx = spinPadCenter[0]
        val sy = spinPadCenter[1]
        val sr = spinPadCenter[2]

        hudPaint.color = Color.parseColor("#F1F5F9")
        canvas.drawCircle(sx, sy, sr, hudPaint)

        hudPaint.color = Color.argb(65, 15, 23, 42)
        hudPaint.strokeWidth = 2f
        canvas.drawLine(sx - sr + 4f, sy, sx + sr - 4f, sy, hudPaint)
        canvas.drawLine(sx, sy - sr + 4f, sx, sy + sr - 4f, hudPaint)

        // Ponto vermelho de impacto do efeito
        hudPaint.color = Color.parseColor("#DC2626")
        canvas.drawCircle(sx + spinX * sr * 0.78f, sy - spinY * sr * 0.78f, sr * 0.22f, hudPaint)

        textPaint.color = Color.parseColor("#94A3B8")
        textPaint.textSize = 14f
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("EFEITO", sx, sy - sr - 6f, textPaint)

        // 2. Roda de Ajuste Fino de Mira
        hudPaint.color = Color.parseColor("#131F2E")
        canvas.drawRoundRect(fineAimRect, 16f, 16f, hudPaint)

        hudPaint.color = Color.parseColor("#334155")
        val step = 18f
        var gy = fineAimRect.top + 18f
        while (gy < fineAimRect.bottom - 14f) {
            canvas.drawLine(fineAimRect.left + 12f, gy, fineAimRect.right - 12f, gy, hudPaint)
            gy += step
        }

        textPaint.color = Color.parseColor("#94A3B8")
        textPaint.textSize = 13f
        canvas.drawText("MIRA", fineAimRect.centerX(), fineAimRect.top - 6f, textPaint)
    }
}
