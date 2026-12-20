package com.sinucaarena.mobile

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.sinucaarena.mobile.model.CueCatalog
import com.sinucaarena.mobile.model.CueSpec
import com.sinucaarena.mobile.model.GameMode
import com.sinucaarena.mobile.storage.SecureWalletStore
import com.sinucaarena.mobile.ui.PoolTableView

class MainActivity : AppCompatActivity() {

    private lateinit var wallet: SecureWalletStore
    private var activeTableView: PoolTableView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wallet = SecureWalletStore(this)
        showMainMenu(null)
    }

    override fun onDestroy() {
        activeTableView?.cleanup()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun bevelDrawable(
        topHex: String,
        bottomHex: String,
        borderHex: String,
        radiusDp: Int = 14,
        strokeDp: Int = 2
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor(topHex), Color.parseColor(bottomHex))
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(strokeDp), Color.parseColor(borderHex))
        }
    }

    private fun makeGoldActionBtn(
        label: String,
        topHex: String = "#D97706",
        bottomHex: String = "#92400E",
        borderHex: String = "#FDE68A",
        textSizeSp: Float = 14f,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = textSizeSp
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFFBEB"))
            setShadowLayer(3f, 0f, 2f, Color.parseColor("#78350F"))
            gravity = Gravity.CENTER
            background = bevelDrawable(topHex, bottomHex, borderHex, 12, 2)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /**
     * Fundo artístico de salão de sinuca desenhado em Canvas (madeira escura, arco de pano verde e bolas 3D decorativas).
     */
    private inner class ClubBackdropLayout(ctx: Context) : FrameLayout(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()

            // Vinheta de salão amadeirado
            paint.shader = RadialGradient(
                w * 0.5f, h * 0.45f, maxOf(w, h) * 0.72f,
                Color.parseColor("#3B2418"), Color.parseColor("#190F0A"), Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null

            // Mesa decorativa suave ao fundo
            val tableDecor = RectF(w * 0.08f, h * 0.18f, w * 0.92f, h * 0.92f)
            paint.color = Color.argb(45, 22, 118, 90)
            canvas.drawRoundRect(tableDecor, dp(36).toFloat(), dp(36).toFloat(), paint)

            // Bolas decorativas sutis nos cantos inferiores
            drawDecorBall(canvas, w * 0.07f, h * 0.88f, dp(26).toFloat(), "#FF7878", "#B91C1C")
            drawDecorBall(canvas, w * 0.93f, h * 0.86f, dp(28).toFloat(), "#FFF08A", "#D97706")
            drawDecorBall(canvas, w * 0.88f, h * 0.93f, dp(22).toFloat(), "#4B5563", "#090D16")
        }

        private fun drawDecorBall(canvas: Canvas, cx: Float, cy: Float, r: Float, hiHex: String, baseHex: String) {
            paint.shader = RadialGradient(
                cx - r * 0.3f, cy - r * 0.3f, r * 1.3f,
                Color.parseColor(hiHex), Color.parseColor(baseHex), Shader.TileMode.CLAMP
            )
            paint.alpha = 90
            canvas.drawCircle(cx, cy, r, paint)
            paint.shader = null
            paint.alpha = 255
        }
    }

    /**
     * Mini-ilustração em Canvas para cada card do Menu Principal (sem depender de imagens externas).
     */
    private inner class CardEmblemView(ctx: Context, private val kind: Int) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val r = minOf(width, height) * 0.32f

            when (kind) {
                0 -> {
                    // JOGAR 1v1: Tacos cruzados + Bola 8 + Moeda Dourada
                    p.strokeWidth = dp(4).toFloat()
                    p.strokeCap = Paint.Cap.ROUND
                    p.color = Color.parseColor("#E7C697")
                    canvas.drawLine(cx - r * 1.3f, cy + r * 0.9f, cx + r * 1.3f, cy - r * 0.9f, p)
                    canvas.drawLine(cx - r * 1.3f, cy - r * 0.9f, cx + r * 1.3f, cy + r * 0.9f, p)

                    p.style = Paint.Style.FILL
                    p.color = Color.parseColor("#111827")
                    canvas.drawCircle(cx, cy, r * 0.85f, p)
                    p.color = Color.WHITE
                    canvas.drawCircle(cx, cy, r * 0.42f, p)
                    p.color = Color.parseColor("#111827")
                    p.textSize = r * 0.62f
                    p.typeface = Typeface.DEFAULT_BOLD
                    p.textAlign = Paint.Align.CENTER
                    canvas.drawText("8", cx, cy + r * 0.22f, p)
                }
                1 -> {
                    // TREINAR: Bola Vermelha + Bola Amarela + Cronômetro Dourado
                    p.style = Paint.Style.FILL
                    p.color = Color.parseColor("#DC2626")
                    canvas.drawCircle(cx - r * 0.65f, cy + r * 0.15f, r * 0.68f, p)
                    p.color = Color.parseColor("#F59E0B")
                    canvas.drawCircle(cx + r * 0.65f, cy + r * 0.15f, r * 0.68f, p)

                    p.style = Paint.Style.STROKE
                    p.strokeWidth = dp(3).toFloat()
                    p.color = Color.parseColor("#FDE68A")
                    canvas.drawCircle(cx, cy - r * 0.2f, r * 0.58f, p)
                    canvas.drawLine(cx, cy - r * 0.2f, cx, cy - r * 0.55f, p)
                    canvas.drawLine(cx, cy - r * 0.2f, cx + r * 0.3f, cy - r * 0.2f, p)
                }
                else -> {
                    // TACOS: 3 Tacos verticais estilizados com níveis
                    val colors = intArrayOf(
                        Color.parseColor("#D97706"),
                        Color.parseColor("#10B981"),
                        Color.parseColor("#EF4444")
                    )
                    p.strokeWidth = dp(5).toFloat()
                    p.strokeCap = Paint.Cap.ROUND
                    for (i in -1..1) {
                        val x = cx + i * r * 0.72f
                        p.color = colors[i + 1]
                        canvas.drawLine(x, cy - r * 0.95f, x, cy + r * 0.95f, p)
                        p.color = Color.WHITE
                        canvas.drawCircle(x, cy - r * 0.95f, dp(3).toFloat(), p)
                    }
                }
            }
        }
    }

    /**
     * Visualizador horizontal do taco para a Loja de Tacos.
     */
    private inner class CueStickPreviewView(ctx: Context, private val spec: CueSpec) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cy = height * 0.5f
            val left = dp(8).toFloat()
            val right = width - dp(8).toFloat()

            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = dp(8).toFloat()
            p.shader = LinearGradient(
                left, cy, right, cy,
                intArrayOf(Color.parseColor("#F5E1C0"), spec.accentColor, spec.primaryColor),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(left, cy, right, cy, p)
            p.shader = null

            // Sola azul + virola branca
            p.color = Color.WHITE
            canvas.drawCircle(left + dp(4), cy, dp(4).toFloat(), p)
            p.color = Color.parseColor("#38BDF8")
            canvas.drawCircle(left + dp(1), cy, dp(3).toFloat(), p)
        }
    }

    private fun makeHeroMenuCard(
        emblemKind: Int,
        badgeText: String,
        title: String,
        subtitle: String,
        topHex: String,
        bottomHex: String,
        borderHex: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = bevelDrawable(topHex, bottomHex, borderHex, 20, 2)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            // Selo superior
            addView(TextView(context).apply {
                text = badgeText
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
                background = bevelDrawable("#3A2010", "#241309", borderHex, 99, 1)
                setPadding(dp(12), dp(3), dp(12), dp(3))
            })

            // Ícone ilustrado em Canvas
            addView(
                CardEmblemView(context, emblemKind),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
            )

            addView(TextView(context).apply {
                text = title
                textSize = 21f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
                gravity = Gravity.CENTER
            })

            addView(TextView(context).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(Color.parseColor("#E2E8F0"))
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(8))
            })

            // Botão interno dourado
            addView(TextView(context).apply {
                text = "ENTRAR"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#291507"))
                gravity = Gravity.CENTER
                background = bevelDrawable("#FDE047", "#D97706", "#FEF08A", 10, 1)
                setPadding(dp(22), dp(6), dp(22), dp(6))
            })
        }
    }

    private fun showMainMenu(lastMatchMessage: String?) {
        activeTableView?.cleanup()
        activeTableView = null

        val backdrop = ClubBackdropLayout(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(16))
        }

        // CABEÇALHO ESTILO CLUBE DE SINUCA
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bevelDrawable("#4B2816", "#2D160B", "#8C6239", 16, 2)
            setPadding(dp(16), dp(10), dp(14), dp(10))
        }

        val eqSpec = wallet.getEquippedSpec()
        val eqProg = wallet.getEquippedProgress()

        val brandCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = "SINUCA ARENA"
                textSize = 23f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
            })
            addView(TextView(context).apply {
                text = "${eqSpec.name}  •  Força ${eqProg.forceLevel}  |  Efeito ${eqProg.spinLevel}  |  Tempo ${eqProg.turnDurationSeconds()}s"
                textSize = 12f
                setTextColor(Color.parseColor("#D6C3B3"))
            })
        }
        topBar.addView(brandCol)

        // Cofre de Moedas Dourado
        val coinsPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bevelDrawable("#26140A", "#160B05", "#F59E0B", 12, 2)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(10) }

            addView(TextView(context).apply {
                text = "● ${wallet.coins} MOEDAS"
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })

            if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
                addView(
                    makeGoldActionBtn("+50 Grátis", "#10B981", "#047857", "#6EE7B7", 11.5f) {
                        if (wallet.claimRescueBonus()) {
                            Toast.makeText(context, "+50 moedas adicionadas!", Toast.LENGTH_SHORT).show()
                            showMainMenu(null)
                        }
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(8) }
                    }
                )
            }
        }
        topBar.addView(coinsPill)

        // Botão de Configurações no topo
        val settingsBtn = makeGoldActionBtn("⚙ Config", "#5C321B", "#3B1E0E", "#C89D66", 13.5f) {
            showSettingsModal(onChanged = {})
        }
        topBar.addView(settingsBtn)
        root.addView(topBar)

        // Mensagem da partida anterior, se houver
        if (!lastMatchMessage.isNullOrBlank()) {
            root.addView(TextView(this).apply {
                text = lastMatchMessage
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FEF08A"))
                gravity = Gravity.CENTER
                background = bevelDrawable("#1F3A2E", "#12241C", "#10B981", 12, 2)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })
        }

        // 3 CARDS PRINCIPAIS DE JOGO
        val cardsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = dp(12) }
        }

        val playCard = makeHeroMenuCard(
            emblemKind = 0,
            badgeText = "ARENA COMPETITIVA",
            title = "JOGAR 1v1",
            subtitle = "Aposta: 50 Moedas\nVencedor leva 100 Moedas",
            topHex = "#15654D",
            bottomHex = "#0B3B2C",
            borderHex = "#34D399"
        ) {
            showPlay1v1Modal()
        }
        cardsRow.addView(playCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.08f).apply {
            marginEnd = dp(12)
        })

        val trainCard = makeHeroMenuCard(
            emblemKind = 1,
            badgeText = "2 MESAS LIVRES",
            title = "TREINAR",
            subtitle = "Contra o Tempo &\n2 Pessoas no Mesmo Celular",
            topHex = "#1E4E68",
            bottomHex = "#102C3D",
            borderHex = "#60A5FA"
        ) {
            showTrainModal()
        }
        cardsRow.addView(trainCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.08f).apply {
            marginEnd = dp(12)
        })

        val cuesCard = makeHeroMenuCard(
            emblemKind = 2,
            badgeText = "OFICINA DO JOGADOR",
            title = "TACOS",
            subtitle = "Desbloqueie e Evolua\nForça • Efeito • Tempo",
            topHex = "#6B361B",
            bottomHex = "#3E1D0C",
            borderHex = "#F59E0B"
        ) {
            showCueShopScreen()
        }
        cardsRow.addView(cuesCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.92f))

        root.addView(cardsRow)
        backdrop.addView(root)
        setContentView(backdrop)
    }

    private fun createWoodDialogShell(titleText: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bevelDrawable("#472615", "#29140A", "#C89D66", 20, 3)
            setPadding(dp(22), dp(18), dp(22), dp(18))
            minimumWidth = (resources.displayMetrics.widthPixels * 0.66f).toInt()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }

            addView(TextView(context).apply {
                text = titleText
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            addView(makeGoldActionBtn("✕", "#7F1D1D", "#450A0A", "#FCA5A5", 13f) {
                dialog.dismiss()
            })
        }
        panel.addView(header)

        dialog.setContentView(panel)
        return Pair(dialog, panel)
    }

    /**
     * Menu de Configurações (acessível no Menu Inicial e durante a partida pelo botão Config!).
     */
    private fun showSettingsModal(onChanged: () -> Unit) {
        val (dialog, panel) = createWoodDialogShell("CONFIGURAÇÕES DE JOGO & MIRA")

        var tapToAim = wallet.tapToAim
        var sens = wallet.aimSensitivity
        var powerRight = wallet.powerBarOnRight
        var sound = wallet.soundEnabled
        var vibrate = wallet.vibrationEnabled

        fun makeToggleRow(
            title: String,
            desc: String,
            initialState: Boolean,
            onText: String = "ATIVADO",
            offText: String = "DESATIVADO",
            onToggle: (Boolean) -> Unit
        ): LinearLayout {
            var state = initialState
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = bevelDrawable("#331A0E", "#221109", "#6E4A35", 12, 1)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = title
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                    })
                    addView(TextView(context).apply {
                        text = desc
                        textSize = 12f
                        setTextColor(Color.parseColor("#C7B2A3"))
                    })
                }
                addView(textCol)

                val btn = TextView(context).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                }

                fun refreshBtn() {
                    btn.text = if (state) onText else offText
                    btn.setTextColor(Color.WHITE)
                    btn.background = if (state) {
                        bevelDrawable("#10B981", "#047857", "#6EE7B7", 10, 2)
                    } else {
                        bevelDrawable("#57534E", "#292524", "#A8A29E", 10, 2)
                    }
                }
                refreshBtn()

                btn.setOnClickListener {
                    state = !state
                    refreshBtn()
                    onToggle(state)
                    wallet.updateSettings(tapToAim, sens, powerRight, sound, vibrate)
                    onChanged()
                }
                addView(btn)
            }
        }

        // 1. Clicar para Mirar
        panel.addView(
            makeToggleRow(
                title = "Clicar na Mesa para Mirar",
                desc = "Aponta a linha de mira direto onde você tocar no pano",
                initialState = tapToAim
            ) {
                tapToAim = it
            }
        )

        // 2. Controle deslizante de Sensibilidade da Mira
        val sensBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bevelDrawable("#331A0E", "#221109", "#6E4A35", 12, 1)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val sensLabel = TextView(this).apply {
            text = "Sensibilidade ao Arrastar a Mira: ${(sens * 100).toInt()}%"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FDE68A"))
        }
        sensBox.addView(sensLabel)

        val seek = SeekBar(this).apply {
            max = 175 // 25% até 200%
            progress = ((sens - 0.25f) * 100f).toInt().coerceIn(0, 175)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    sens = (25 + progress) / 100f
                    sensLabel.text = "Sensibilidade ao Arrastar a Mira: ${(sens * 100).toInt()}%"
                    wallet.updateSettings(tapToAim, sens, powerRight, sound, vibrate)
                    onChanged()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        sensBox.addView(seek)
        panel.addView(sensBox)

        // 3. Lado da Barra de Força
        panel.addView(
            makeToggleRow(
                title = "Posição da Barra de Força do Taco",
                desc = "Escolha o lado da tela para puxar o taco",
                initialState = powerRight,
                onText = "DIREITA",
                offText = "ESQUERDA"
            ) {
                powerRight = it
            }
        )

        // 4. Som e Vibração lado a lado
        val bottomToggles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        bottomToggles.addView(
            makeToggleRow("Sons", "Impacto das bolas", sound, "SOM ON", "MUDO") { sound = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        )
        bottomToggles.addView(
            makeToggleRow("Vibração", "Feedback na tacada", vibrate, "VIBRAR", "OFF") { vibrate = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        panel.addView(bottomToggles)

        dialog.show()
    }

    private fun showTrainModal() {
        val (dialog, panel) = createWoodDialogShell("ESCOLHA A MESA DE TREINO")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val mesa1 = makeModeChoiceBox(
            badge = "MESA 1 • DESAFIO SOLO",
            title = "Contra o Tempo",
            desc = "Mate as bolas antes do relógio central zerar!\n+5s por bola • +15s ao limpar a mesa",
            topHex = "#15654D",
            bottomHex = "#0B3B2C",
            borderHex = "#34D399"
        ) {
            dialog.dismiss()
            launchGameTable(GameMode.TIME_ATTACK)
        }
        row.addView(mesa1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10)
        })

        val mesa2 = makeModeChoiceBox(
            badge = "MESA 2 • LOCAL 2P",
            title = "Passa e Joga",
            desc = "2 jogadores no mesmo celular!\nVermelhas vs Amarelas + Bola 8 Preta",
            topHex = "#1E4E68",
            bottomHex = "#102C3D",
            borderHex = "#60A5FA"
        ) {
            dialog.dismiss()
            launchGameTable(GameMode.PASS_AND_PLAY)
        }
        row.addView(mesa2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        panel.addView(row)
        dialog.show()
    }

    private fun showPlay1v1Modal() {
        if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
            Toast.makeText(
                this,
                "Saldo insuficiente (50 moedas)! Clique em +50 Grátis no topo.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val (dialog, panel) = createWoodDialogShell("ARENA 1v1 — APOSTA: 50 MOEDAS (POTE: 100)")

        val urlInput = EditText(this).apply {
            setText(wallet.serverUrl)
            setTextColor(Color.parseColor("#FEF08A"))
            setHintTextColor(Color.parseColor("#A8988E"))
            background = bevelDrawable("#221109", "#170B05", "#7C5841", 10, 1)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            textSize = 13f
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val onlineBox = makeModeChoiceBox(
            badge = "MULTIPLAYER WI-FI / SERVIDOR",
            title = "1v1 Online Real",
            desc = "Conecta no Servidor Anti-Cheat.\nCada jogador entra com 50 moedas!",
            topHex = "#15654D",
            bottomHex = "#0B3B2C",
            borderHex = "#34D399"
        ) {
            wallet.updateServerUrl(urlInput.text.toString())
            dialog.dismiss()
            launchGameTable(GameMode.ARENA_1V1_ONLINE, wallet.serverUrl)
        }
        row.addView(onlineBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10)
        })

        val botBox = makeModeChoiceBox(
            badge = "PARTIDA IMEDIATA",
            title = "1v1 vs Bot Mestre",
            desc = "Jogue agora valendo 50 moedas!\nVença para ganhar 100 moedas.",
            topHex = "#6B361B",
            bottomHex = "#3E1D0C",
            borderHex = "#F59E0B"
        ) {
            if (wallet.spendCoins(CueCatalog.ARENA_BET_COINS)) {
                dialog.dismiss()
                launchGameTable(GameMode.ARENA_1V1_BOT)
            }
        }
        row.addView(botBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        panel.addView(row)
        panel.addView(TextView(this).apply {
            text = "Servidor WebSocket 1v1 Online:"
            textSize = 12f
            setTextColor(Color.parseColor("#D6C3B3"))
            setPadding(0, 0, 0, dp(4))
        })
        panel.addView(urlInput)
        dialog.show()
    }

    private fun makeModeChoiceBox(
        badge: String,
        title: String,
        desc: String,
        topHex: String,
        bottomHex: String,
        borderHex: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = bevelDrawable(topHex, bottomHex, borderHex, 16, 2)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            addView(TextView(context).apply {
                text = badge
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
            })
            addView(TextView(context).apply {
                text = title
                textSize = 19f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(0, dp(4), 0, dp(4))
            })
            addView(TextView(context).apply {
                text = desc
                textSize = 12.5f
                setTextColor(Color.parseColor("#E2E8F0"))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(10))
            })
            addView(makeGoldActionBtn("JOGAR AGORA", "#F59E0B", "#B45309", "#FEF08A", 12.5f) {
                onClick()
            })
        }
    }

    private fun showCueShopScreen() {
        val backdrop = ClubBackdropLayout(this)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bevelDrawable("#4B2816", "#2D160B", "#8C6239", 16, 2)
            setPadding(dp(16), dp(10), dp(14), dp(10))

            addView(TextView(context).apply {
                text = "OFICINA & LOJA DE TACOS"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = "● ${wallet.coins} MOEDAS   "
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })
            addView(makeGoldActionBtn("← Menu", "#5C321B", "#3B1E0E", "#C89D66", 13.5f) {
                showMainMenu(null)
            })
        }
        outer.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(10)
            }
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        for (spec in CueCatalog.ALL_CUES) {
            val prog = wallet.getCueProgress(spec.id)
            val isEquipped = wallet.equippedCueId == spec.id

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = bevelDrawable(
                    if (isEquipped) "#174235" else "#3A2012",
                    if (isEquipped) "#0D2920" else "#23120A",
                    if (isEquipped) "#34D399" else "#8C6239",
                    16,
                    2
                )
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            topRow.addView(TextView(this).apply {
                text = "${spec.name}   •   Tempo de Jogada: ${prog.turnDurationSeconds()}s"
                textSize = 16.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            when {
                isEquipped -> {
                    topRow.addView(makeGoldActionBtn("✓ EQUIPADO", "#10B981", "#047857", "#6EE7B7", 12.5f) {})
                }
                prog.unlocked -> {
                    topRow.addView(makeGoldActionBtn("EQUIPAR", "#2563EB", "#1D4ED8", "#93C5FD", 12.5f) {
                        Toast.makeText(this, wallet.buyOrEquipCue(spec.id), Toast.LENGTH_SHORT).show()
                        showCueShopScreen()
                    })
                }
                else -> {
                    topRow.addView(makeGoldActionBtn("COMPRAR (${spec.price} ●)", "#D97706", "#92400E", "#FDE68A", 12.5f) {
                        Toast.makeText(this, wallet.buyOrEquipCue(spec.id), Toast.LENGTH_SHORT).show()
                        showCueShopScreen()
                    })
                }
            }
            card.addView(topRow)

            // Desenho realista do taco inteiro
            card.addView(
                CueStickPreviewView(this, spec),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
            )

            // Barras de Força, Efeito e Tempo
            val statsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            fun makeAttrWidget(title: String, key: String, lvl: Int): LinearLayout {
                return LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = bevelDrawable("#24130A", "#180C06", "#5C3D28", 10, 1)
                    setPadding(dp(10), dp(6), dp(10), dp(6))

                    val barText = "▮".repeat(lvl) + "▯".repeat(CueCatalog.MAX_STAT_LEVEL - lvl)
                    addView(TextView(context).apply {
                        text = "$title ($lvl/10)\n$barText"
                        textSize = 11.5f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.parseColor("#FDE68A"))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })

                    if (prog.unlocked && lvl < CueCatalog.MAX_STAT_LEVEL) {
                        val cost = CueCatalog.upgradeCost(lvl)
                        addView(makeGoldActionBtn("+$cost●", "#10B981", "#047857", "#6EE7B7", 11f) {
                            val msg = wallet.upgradeCueStat(spec.id, key)
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            showCueShopScreen()
                        })
                    }
                }
            }

            statsRow.addView(
                makeAttrWidget("FORÇA", "force", prog.forceLevel),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            )
            statsRow.addView(
                makeAttrWidget("EFEITO", "spin", prog.spinLevel),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
            )
            statsRow.addView(
                makeAttrWidget("TEMPO", "tempo", prog.tempoLevel),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            card.addView(statsRow)
            list.addView(card)
        }

        scroll.addView(list)
        outer.addView(scroll)
        backdrop.addView(outer)
        setContentView(backdrop)
    }

    private fun launchGameTable(mode: GameMode, onlineUrl: String? = null) {
        val view = PoolTableView(
            context = this,
            wallet = wallet,
            onOpenSettings = { onSettingsUpdated ->
                showSettingsModal(onChanged = onSettingsUpdated)
            },
            onExitToMenu = { summaryMsg ->
                showMainMenu(summaryMsg)
            }
        )
        activeTableView = view
        setContentView(view)
        view.startMode(mode, onlineUrl)
    }
}
