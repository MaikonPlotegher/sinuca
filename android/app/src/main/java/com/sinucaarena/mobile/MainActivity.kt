package com.sinucaarena.mobile

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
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
import com.sinucaarena.mobile.audio.BilliardSoundEngine
import com.sinucaarena.mobile.model.CueCatalog
import com.sinucaarena.mobile.model.CueSpec
import com.sinucaarena.mobile.model.GameMode
import com.sinucaarena.mobile.storage.SecureWalletStore
import com.sinucaarena.mobile.ui.PoolTableView

class MainActivity : AppCompatActivity() {

    private lateinit var wallet: SecureWalletStore
    private lateinit var soundEngine: BilliardSoundEngine
    private var activeTableView: PoolTableView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        wallet = SecureWalletStore(this)
        soundEngine = BilliardSoundEngine(this)
        showMainMenu(null)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    @Suppress("DEPRECATION")
    private fun enableImmersiveFullscreen() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        )
    }

    override fun onDestroy() {
        activeTableView?.cleanup()
        soundEngine.release()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun glassDrawable(
        topHex: String,
        bottomHex: String,
        borderHex: String,
        radiusDp: Int = 16,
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

    private fun makeSleekBtn(
        label: String,
        topHex: String = "#10B981",
        bottomHex: String = "#059669",
        borderHex: String = "#6EE7B7",
        textSizeSp: Float = 14f,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            textSize = textSizeSp
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = glassDrawable(topHex, bottomHex, borderHex, 12, 1)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /**
     * Fundo moderno Midnight Esports Arena com halos suaves de luz esmeralda e azul-safira.
     */
    private inner class ArenaBackdropLayout(ctx: Context) : FrameLayout(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()

            paint.shader = LinearGradient(
                0f, 0f, w, h,
                Color.parseColor("#070B14"), Color.parseColor("#0F172A"), Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null

            // Halo esmeralda sutil à esquerda
            paint.shader = RadialGradient(
                w * 0.20f, h * 0.55f, w * 0.38f,
                Color.argb(45, 16, 185, 129), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.20f, h * 0.55f, w * 0.38f, paint)

            // Halo safira sutil à direita
            paint.shader = RadialGradient(
                w * 0.80f, h * 0.45f, w * 0.38f,
                Color.argb(42, 56, 189, 248), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.80f, h * 0.45f, w * 0.38f, paint)
            paint.shader = null
        }
    }

    private inner class CardEmblemView(ctx: Context, private val kind: Int) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val r = minOf(width, height) * 0.34f

            when (kind) {
                0 -> {
                    // JOGAR 1v1: Bola 8 brilhante + Aro Esmeralda + Tacos cruzados
                    p.strokeWidth = dp(4).toFloat()
                    p.strokeCap = Paint.Cap.ROUND
                    p.color = Color.parseColor("#94A3B8")
                    canvas.drawLine(cx - r * 1.35f, cy + r * 0.88f, cx + r * 1.35f, cy - r * 0.88f, p)
                    canvas.drawLine(cx - r * 1.35f, cy - r * 0.88f, cx + r * 1.35f, cy + r * 0.88f, p)

                    p.style = Paint.Style.FILL
                    p.shader = RadialGradient(
                        cx - r * 0.25f, cy - r * 0.25f, r * 1.2f,
                        Color.parseColor("#334155"), Color.parseColor("#020617"), Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx, cy, r * 0.90f, p)
                    p.shader = null

                    p.color = Color.WHITE
                    canvas.drawCircle(cx, cy, r * 0.42f, p)
                    p.color = Color.parseColor("#0F172A")
                    p.textSize = r * 0.60f
                    p.typeface = Typeface.DEFAULT_BOLD
                    p.textAlign = Paint.Align.CENTER
                    canvas.drawText("8", cx, cy + r * 0.22f, p)
                }
                1 -> {
                    // TREINAR: Bolas Vermelha e Amarela 3D + Anel de Cronômetro
                    p.style = Paint.Style.FILL
                    p.shader = RadialGradient(
                        cx - r * 0.85f, cy - r * 0.05f, r * 0.9f,
                        Color.parseColor("#FF8080"), Color.parseColor("#BE123C"), Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx - r * 0.62f, cy + r * 0.16f, r * 0.68f, p)

                    p.shader = RadialGradient(
                        cx + r * 0.42f, cy - r * 0.05f, r * 0.9f,
                        Color.parseColor("#FEF08A"), Color.parseColor("#B45309"), Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx + r * 0.62f, cy + r * 0.16f, r * 0.68f, p)
                    p.shader = null

                    p.style = Paint.Style.STROKE
                    p.strokeWidth = dp(3).toFloat()
                    p.color = Color.parseColor("#38BDF8")
                    canvas.drawCircle(cx, cy - r * 0.25f, r * 0.54f, p)
                    canvas.drawLine(cx, cy - r * 0.25f, cx, cy - r * 0.56f, p)
                    canvas.drawLine(cx, cy - r * 0.25f, cx + r * 0.28f, cy - r * 0.25f, p)
                }
                else -> {
                    // TACOS: 3 Tacos verticais com ponteiras azuis
                    val colors = intArrayOf(
                        Color.parseColor("#F59E0B"),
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
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(left, cy, right, cy, p)
            p.shader = null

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
        accentTextHex: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = glassDrawable(topHex, bottomHex, borderHex, 22, 2)
            setPadding(dp(18), dp(18), dp(18), dp(18))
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
                textSize = 23f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })

            addView(TextView(context).apply {
                text = subtitle
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor(accentTextHex))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun showMainMenu(lastMatchMessage: String?) {
        activeTableView?.cleanup()
        activeTableView = null

        val backdrop = ArenaBackdropLayout(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(26), dp(16), dp(26), dp(18))
        }

        // Barra superior moderna em Slate Glass
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable("#172236", "#0F172A", "#2A3A54", 16, 1)
            setPadding(dp(18), dp(10), dp(14), dp(10))
        }

        val equipped = wallet.getEquippedSpec()
        topBar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = "SINUCA ARENA"
                textSize = 21f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            })
            addView(TextView(context).apply {
                text = equipped.name
                textSize = 11.5f
                setTextColor(Color.parseColor("#34D399"))
            })
        })

        // Saldo de moedas
        val coinsPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable("#0F172A", "#090D16", "#F59E0B", 12, 1)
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
                    makeSleekBtn("+50", "#10B981", "#059669", "#6EE7B7", 12f) {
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

        val settingsBtn = makeSleekBtn("⚙", "#25344D", "#162033", "#475569", 18f) {
            showSettingsModal(inGame = false, onChanged = {})
        }
        topBar.addView(settingsBtn)
        root.addView(topBar)

        // 3 Cards principais modernos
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
            topHex = "#12382E",
            bottomHex = "#0B1F1B",
            borderHex = "#10B981",
            accentTextHex = "#34D399"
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
            topHex = "#142E46",
            bottomHex = "#0C1B2A",
            borderHex = "#38BDF8",
            accentTextHex = "#7DD3FC"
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
            topHex = "#2A2117",
            bottomHex = "#17120D",
            borderHex = "#F59E0B",
            accentTextHex = "#FCD34D"
        ) {
            showCueShopScreen()
        }
        cardsRow.addView(cuesCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.92f))

        root.addView(cardsRow)
        backdrop.addView(root)
        setContentView(backdrop)
    }

    private fun createModernDialogShell(titleText: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable("#162136", "#0D1422", "#334155", 22, 2)
            setPadding(dp(22), dp(18), dp(22), dp(18))
            minimumWidth = (resources.displayMetrics.widthPixels * 0.68f).toInt()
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
                textSize = 19f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            addView(makeSleekBtn("✕", "#334155", "#1E293B", "#64748B", 13f) {
                dialog.dismiss()
            })
        }
        panel.addView(header)

        dialog.setContentView(panel)
        return Pair(dialog, panel)
    }

    private fun showSettingsModal(inGame: Boolean, onChanged: () -> Unit) {
        val (dialog, panel) = createModernDialogShell("CONFIGURAÇÕES")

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
                background = glassDrawable("#1E293B", "#111827", "#334155", 12, 1)
                setPadding(dp(14), dp(9), dp(14), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }

                addView(TextView(context).apply {
                    text = title
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.parseColor("#F1F5F9"))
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
                        glassDrawable("#10B981", "#059669", "#6EE7B7", 10, 1)
                    } else {
                        glassDrawable("#334155", "#1E293B", "#64748B", 10, 1)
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
            background = glassDrawable("#1E293B", "#111827", "#334155", 12, 1)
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
            setTextColor(Color.parseColor("#38BDF8"))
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
                makeSleekBtn("SAIR PARA O MENU", "#E11D48", "#9F1239", "#FDA4AF", 14f) {
                    dialog.dismiss()
                    activeTableView?.cleanup()
                    showMainMenu(null)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                }
            )
        }

        dialog.show()
    }

    private fun showTrainModal() {
        val (dialog, panel) = createModernDialogShell("TREINAR")

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val mesa1 = makeModeChoiceBox(
            title = "Contra o Tempo",
            desc = "Mate antes de zerar",
            topHex = "#12382E",
            bottomHex = "#0B1F1B",
            borderHex = "#10B981"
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
            topHex = "#142E46",
            bottomHex = "#0C1B2A",
            borderHex = "#38BDF8"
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

        val (dialog, panel) = createModernDialogShell("JOGAR 1v1 • 50 MOEDAS")

        val urlInput = EditText(this).apply {
            setText(wallet.serverUrl)
            setTextColor(Color.parseColor("#7DD3FC"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = glassDrawable("#0F172A", "#090D16", "#334155", 10, 1)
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
            topHex = "#12382E",
            bottomHex = "#0B1F1B",
            borderHex = "#10B981"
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
            topHex = "#2A2117",
            bottomHex = "#17120D",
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
            background = glassDrawable(topHex, bottomHex, borderHex, 16, 2)
            setPadding(dp(16), dp(20), dp(16), dp(20))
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
                setTextColor(Color.parseColor("#CBD5E1"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun showCueShopScreen() {
        val backdrop = ArenaBackdropLayout(this)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(14))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable("#172236", "#0F172A", "#2A3A54", 16, 1)
            setPadding(dp(18), dp(10), dp(14), dp(10))

            addView(TextView(context).apply {
                text = "TACOS"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = "● ${wallet.coins}   "
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })
            addView(makeSleekBtn("←", "#25344D", "#162033", "#475569", 15f) {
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
                background = glassDrawable(
                    if (isEquipped) "#13332C" else "#172236",
                    if (isEquipped) "#0B1E1A" else "#0F172A",
                    if (isEquipped) "#10B981" else "#2A3A54",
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
                    topRow.addView(makeSleekBtn("✓ EQUIPADO", "#10B981", "#059669", "#6EE7B7", 12.5f) {})
                }
                prog.unlocked -> {
                    topRow.addView(makeSleekBtn("EQUIPAR", "#2563EB", "#1D4ED8", "#93C5FD", 12.5f) {
                        Toast.makeText(this, wallet.buyOrEquipCue(spec.id), Toast.LENGTH_SHORT).show()
                        showCueShopScreen()
                    })
                }
                else -> {
                    topRow.addView(makeSleekBtn("COMPRAR (${spec.price} ●)", "#D97706", "#B45309", "#FDE68A", 12.5f) {
                        Toast.makeText(this, wallet.buyOrEquipCue(spec.id), Toast.LENGTH_SHORT).show()
                        showCueShopScreen()
                    })
                }
            }
            card.addView(topRow)

            card.addView(
                CueStickPreviewView(this, spec),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
            )

            val statsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            fun makeAttrWidget(title: String, key: String, lvl: Int): LinearLayout {
                return LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = glassDrawable("#0F172A", "#090D16", "#2A3A54", 10, 1)
                    setPadding(dp(10), dp(6), dp(10), dp(6))

                    val barText = "▮".repeat(lvl) + "▯".repeat(CueCatalog.MAX_STAT_LEVEL - lvl)
                    addView(TextView(context).apply {
                        text = "$title ($lvl/10)\n$barText"
                        textSize = 11.5f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.parseColor("#7DD3FC"))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })

                    if (prog.unlocked && lvl < CueCatalog.MAX_STAT_LEVEL) {
                        val cost = CueCatalog.upgradeCost(lvl)
                        addView(makeSleekBtn("+$cost●", "#10B981", "#059669", "#6EE7B7", 11f) {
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
            soundEngine = soundEngine,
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
