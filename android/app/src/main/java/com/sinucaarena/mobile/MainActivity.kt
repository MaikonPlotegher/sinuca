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
            setPadding(dp(16), dp(16), dp(16), dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            addView(
                CardEmblemView(context, emblemKind),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    bottomMargin = dp(8)
                }
            )

            addView(TextView(context).apply {
                text = title
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
                gravity = Gravity.CENTER
            })

            addView(TextView(context).apply {
                text = subtitle
                textSize = 13f
                setTextColor(Color.parseColor("#D6E2EC"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun showMainMenu(lastMatchMessage: String?) {
        activeTableView?.cleanup()
        activeTableView = null

        val backdrop = ClubBackdropLayout(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(18))
        }

        // Cabeçalho limpo: Título + Moedas + Engrenagem
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bevelDrawable("#4B2816", "#2D160B", "#8C6239", 16, 2)
            setPadding(dp(18), dp(10), dp(14), dp(10))
        }

        topBar.addView(TextView(this).apply {
            text = "SINUCA ARENA"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FDE68A"))
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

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
                text = "● ${wallet.coins}"
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })

            if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
                addView(
                    makeGoldActionBtn("+50", "#10B981", "#047857", "#6EE7B7", 12f) {
                        if (wallet.claimRescueBonus()) {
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

        val settingsBtn = makeGoldActionBtn("⚙", "#5C321B", "#3B1E0E", "#C89D66", 17f) {
            showSettingsModal(inGame = false, onChanged = {})
        }
        topBar.addView(settingsBtn)
        root.addView(topBar)

        // 3 Cards limpos no centro
        val cardsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = dp(16) }
        }

        val playCard = makeHeroMenuCard(
            emblemKind = 0,
            title = "JOGAR",
            subtitle = "1v1 • 50 Moedas",
            topHex = "#15654D",
            bottomHex = "#0B3B2C",
            borderHex = "#34D399"
        ) {
            showPlay1v1Modal()
        }
        cardsRow.addView(playCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = dp(14)
        })

        val trainCard = makeHeroMenuCard(
            emblemKind = 1,
            title = "TREINAR",
            subtitle = "2 Mesas",
            topHex = "#1E4E68",
            bottomHex = "#102C3D",
            borderHex = "#60A5FA"
        ) {
            showTrainModal()
        }
        cardsRow.addView(trainCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = dp(14)
        })

        val cuesCard = makeHeroMenuCard(
            emblemKind = 2,
            title = "TACOS",
            subtitle = "Força • Efeito • Tempo",
            topHex = "#6B361B",
            bottomHex = "#3E1D0C",
            borderHex = "#F59E0B"
        ) {
            showCueShopScreen()
        }
        cardsRow.addView(cuesCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.9f))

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

    private fun showSettingsModal(inGame: Boolean, onChanged: () -> Unit) {
        val (dialog, panel) = createWoodDialogShell("CONFIGURAÇÕES")

        var tapToAim = wallet.tapToAim
        var sens = wallet.aimSensitivity
        var powerRight = wallet.powerBarOnRight
        var sound = wallet.soundEnabled
        var vibrate = wallet.vibrationEnabled

        fun makeToggleRow(
            title: String,
            initialState: Boolean,
            onText: String = "ON",
            offText: String = "OFF",
            onToggle: (Boolean) -> Unit
        ): LinearLayout {
            var state = initialState
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = bevelDrawable("#331A0E", "#221109", "#6E4A35", 12, 1)
                setPadding(dp(14), dp(9), dp(14), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }

                addView(TextView(context).apply {
                    text = title
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })

                val btn = TextView(context).apply {
                    typeface = Typeface.DEFAULT_BOLD
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(7), dp(16), dp(7))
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

        panel.addView(makeToggleRow("Toque para Mirar", tapToAim) { tapToAim = it })

        val sensBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bevelDrawable("#331A0E", "#221109", "#6E4A35", 12, 1)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val sensLabel = TextView(this).apply {
            text = "Sensibilidade: ${(sens * 100).toInt()}%"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FDE68A"))
        }
        sensBox.addView(sensLabel)

        val seek = SeekBar(this).apply {
            max = 175
            progress = ((sens - 0.25f) * 100f).toInt().coerceIn(0, 175)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    sens = (25 + progress) / 100f
                    sensLabel.text = "Sensibilidade: ${(sens * 100).toInt()}%"
                    wallet.updateSettings(tapToAim, sens, powerRight, sound, vibrate)
                    onChanged()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        sensBox.addView(seek)
        panel.addView(sensBox)

        panel.addView(makeToggleRow("Barra de Força", powerRight, "DIREITA", "ESQUERDA") { powerRight = it })

        val bottomToggles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        bottomToggles.addView(
            makeToggleRow("Som", sound) { sound = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        bottomToggles.addView(
            makeToggleRow("Vibração", vibrate) { vibrate = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        panel.addView(bottomToggles)

        if (inGame) {
            panel.addView(
                makeGoldActionBtn("SAIR PARA O MENU", "#991B1B", "#5C0E0E", "#FCA5A5", 14f) {
                    dialog.dismiss()
                    activeTableView?.cleanup()
                    showMainMenu(null)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                }
            )
        }

        dialog.show()
    }

    private fun showTrainModal() {
        val (dialog, panel) = createWoodDialogShell("TREINAR")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val mesa1 = makeModeChoiceBox(
            title = "Contra o Tempo",
            desc = "Mate antes de zerar",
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
            title = "Passa e Joga",
            desc = "2 Pessoas no Celular",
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
            Toast.makeText(this, "Precisa de 50 moedas! Use +50 no topo.", Toast.LENGTH_SHORT).show()
            return
        }

        val (dialog, panel) = createWoodDialogShell("JOGAR 1v1 • 50 MOEDAS")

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
            ).apply { bottomMargin = dp(10) }
        }

        val onlineBox = makeModeChoiceBox(
            title = "Online 1v1",
            desc = "Prêmio: 100 Moedas",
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
            title = "Contra Bot",
            desc = "Prêmio: 100 Moedas",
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
        panel.addView(urlInput)
        dialog.show()
    }

    private fun makeModeChoiceBox(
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
            setPadding(dp(16), dp(18), dp(16), dp(18))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            addView(TextView(context).apply {
                text = title
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            addView(TextView(context).apply {
                text = desc
                textSize = 13f
                setTextColor(Color.parseColor("#D6E2EC"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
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
                text = "TACOS"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FDE68A"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = "● ${wallet.coins}   "
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })
            addView(makeGoldActionBtn("←", "#5C321B", "#3B1E0E", "#C89D66", 15f) {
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
                text = spec.name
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
                showSettingsModal(inGame = true, onChanged = onSettingsUpdated)
            },
            onExitToMenu = { _ ->
                showMainMenu(null)
            }
        )
        activeTableView = view
        setContentView(view)
        view.startMode(mode, onlineUrl)
    }
}
