package com.sinucaarena.mobile

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.sinucaarena.mobile.model.CueCatalog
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

    private fun roundedBg(fillHex: String, strokeHex: String? = null, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            if (strokeHex != null) {
                setStroke(dp(2), Color.parseColor(strokeHex))
            }
        }
    }

    private fun makeActionButton(
        title: String,
        subtitle: String,
        bgHex: String,
        borderHex: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(bgHex, borderHex, 16)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            addView(TextView(context).apply {
                text = title
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = 13f
                setTextColor(Color.parseColor("#CBD5E1"))
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun showMainMenu(lastMatchMessage: String?) {
        activeTableView?.cleanup()
        activeTableView = null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#081019"))
            setPadding(dp(24), dp(18), dp(24), dp(18))
        }

        // Barra Superior: Título + Moedas + Taco Equipado
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = "SINUCA ARENA"
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#10B981"))
            })
            val eqSpec = wallet.getEquippedSpec()
            val eqProg = wallet.getEquippedProgress()
            addView(TextView(context).apply {
                text = "Taco: ${eqSpec.name} • Força ${eqProg.forceLevel} | Efeito ${eqProg.spinLevel} | Tempo ${eqProg.tempoLevel}"
                textSize = 13f
                setTextColor(Color.parseColor("#94A3B8"))
            })
        }
        topRow.addView(titleCol)

        // Saldo de moedas + resgate grátis se < 50
        val coinsBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg("#131F2E", "#F59E0B", 12)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(TextView(context).apply {
                text = "${wallet.coins} Moedas"
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })
            if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
                addView(Button(context).apply {
                    text = "+50 Grátis"
                    textSize = 11f
                    setOnClickListener {
                        if (wallet.claimRescueBonus()) {
                            Toast.makeText(context, "+50 moedas de resgate recebidas!", Toast.LENGTH_SHORT).show()
                            showMainMenu(null)
                        }
                    }
                })
            }
        }
        topRow.addView(coinsBox)
        root.addView(topRow)

        // Banner pós-partida se houver
        if (!lastMatchMessage.isNullOrBlank()) {
            root.addView(TextView(this).apply {
                text = lastMatchMessage
                textSize = 14f
                setTextColor(Color.parseColor("#FDE68A"))
                background = roundedBg("#1E293B", "#334155", 10)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })
        }

        // Botões principais: JOGAR | TREINAR | TACOS
        val cardsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { topMargin = dp(14) }
        }

        val btnPlay = makeActionButton(
            title = "JOGAR 1v1",
            subtitle = "Mesa Arena • Aposta 50 Moedas\nPrêmio: 100 Moedas",
            bgHex = "#064E3B",
            borderHex = "#10B981"
        ) {
            showPlay1v1Selector()
        }
        cardsRow.addView(btnPlay, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = dp(10)
        })

        val btnTrain = makeActionButton(
            title = "TREINAR",
            subtitle = "2 Mesas:\nContra o Tempo & 2 Jogadores",
            bgHex = "#1E3A8A",
            borderHex = "#3B82F6"
        ) {
            showTrainSelector()
        }
        cardsRow.addView(btnTrain, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = dp(10)
        })

        val btnCues = makeActionButton(
            title = "TACOS",
            subtitle = "Loja e Evolução:\nForça, Efeito e Tempo",
            bgHex = "#4C1D95",
            borderHex = "#A855F7"
        ) {
            showCueShopScreen()
        }
        cardsRow.addView(btnCues, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f))

        root.addView(cardsRow)
        setContentView(root)
    }

    private fun showTrainSelector() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val btnMesa1 = makeActionButton(
            title = "Mesa 1: Contra o Tempo",
            subtitle = "Mate o máximo de bolas antes do relógio zerar (+5s por bola encaçapada!)",
            bgHex = "#14532D",
            borderHex = "#22C55E"
        ) {
            launchGameTable(GameMode.TIME_ATTACK)
        }
        layout.addView(btnMesa1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        val btnMesa2 = makeActionButton(
            title = "Mesa 2: Passa e Joga (2 Pessoas)",
            subtitle = "Partida completa para 2 jogadores dividindo o mesmo celular (Grátis)",
            bgHex = "#1E3A8A",
            borderHex = "#60A5FA"
        ) {
            launchGameTable(GameMode.PASS_AND_PLAY)
        }
        layout.addView(btnMesa2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        AlertDialog.Builder(this)
            .setTitle("Escolha a Mesa de Treino")
            .setView(layout)
            .setNegativeButton("Voltar", null)
            .show()
    }

    private fun showPlay1v1Selector() {
        if (wallet.coins < CueCatalog.ARENA_BET_COINS) {
            Toast.makeText(
                this,
                "Você precisa de ${CueCatalog.ARENA_BET_COINS} moedas! Use o botão +50 Grátis no topo.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(10))
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val urlInput = EditText(this).apply {
            setText(wallet.serverUrl)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "ws://192.168.0.10:3456/ws"
            textSize = 13f
        }

        var dialogRef: AlertDialog? = null

        val btnOnline = makeActionButton(
            title = "1v1 Online (Servidor Anti-Cheat)",
            subtitle = "Cada jogador aposta 50 moedas • Vencedor leva 100 moedas",
            bgHex = "#064E3B",
            borderHex = "#10B981"
        ) {
            wallet.updateServerUrl(urlInput.text.toString())
            dialogRef?.dismiss()
            launchGameTable(GameMode.ARENA_1V1_ONLINE, wallet.serverUrl)
        }
        layout.addView(btnOnline, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        val btnBot = makeActionButton(
            title = "1v1 Rápido vs Bot Mestre",
            subtitle = "Aposta 50 moedas agora • Vencedor leva 100 moedas",
            bgHex = "#3B0764",
            borderHex = "#C084FC"
        ) {
            if (wallet.spendCoins(CueCatalog.ARENA_BET_COINS)) {
                dialogRef?.dismiss()
                launchGameTable(GameMode.ARENA_1V1_BOT)
            }
        }
        layout.addView(btnBot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        layout.addView(TextView(this).apply {
            text = "Endereço WebSocket do Servidor 1v1 (Wi-Fi / Nuvem):"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
        })
        layout.addView(urlInput)

        dialogRef = AlertDialog.Builder(this)
            .setTitle("Mesa Arena 1v1 — Aposta: 50 Moedas")
            .setView(layout)
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showCueShopScreen() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#081019"))
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "LOJA & EVOLUÇÃO DE TACOS"
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(context).apply {
                text = "${wallet.coins} Moedas  "
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FBBF24"))
            })
            addView(Button(context).apply {
                text = "Voltar ao Menu"
                setOnClickListener { showMainMenu(null) }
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
                background = roundedBg(
                    if (isEquipped) "#132A26" else "#131F2E",
                    if (isEquipped) "#10B981" else "#273549",
                    14
                )
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            // Linha superior do taco: Nome + Visual Colorido + Botão Comprar/Equipar
            val topLine = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val stickPreview = View(this).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(spec.accentColor, spec.primaryColor)
                ).apply { cornerRadius = dp(6).toFloat() }
                layoutParams = LinearLayout.LayoutParams(dp(70), dp(12)).apply { marginEnd = dp(12) }
            }
            topLine.addView(stickPreview)

            topLine.addView(TextView(this).apply {
                text = "${spec.name}  (Turno: ${prog.turnDurationSeconds()}s)"
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            val actionLabel = when {
                isEquipped -> "EQUIPADO"
                prog.unlocked -> "Equipar"
                else -> "Comprar (${spec.price})"
            }
            topLine.addView(Button(this).apply {
                text = actionLabel
                isEnabled = !isEquipped
                setOnClickListener {
                    val msg = wallet.buyOrEquipCue(spec.id)
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    showCueShopScreen()
                }
            })
            card.addView(topLine)

            // Linha de Atributos e Evolução: Força, Efeito, Tempo
            val statsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }

            fun makeStatBox(label: String, statKey: String, level: Int): LinearLayout {
                return LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        val bars = "■".repeat(level) + "□".repeat(CueCatalog.MAX_STAT_LEVEL - level)
                        text = "$label $level/10\n$bars"
                        textSize = 12f
                        setTextColor(Color.parseColor("#CBD5E1"))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    if (prog.unlocked && level < CueCatalog.MAX_STAT_LEVEL) {
                        val cost = CueCatalog.upgradeCost(level)
                        addView(Button(context).apply {
                            text = "+1 ($cost)"
                            textSize = 11f
                            setOnClickListener {
                                val res = wallet.upgradeCueStat(spec.id, statKey)
                                Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                                showCueShopScreen()
                            }
                        })
                    }
                }
            }

            statsRow.addView(makeStatBox("Força", "force", prog.forceLevel))
            statsRow.addView(makeStatBox("Efeito", "spin", prog.spinLevel))
            statsRow.addView(makeStatBox("Tempo", "tempo", prog.tempoLevel))
            card.addView(statsRow)

            list.addView(card)
        }

        scroll.addView(list)
        outer.addView(scroll)
        setContentView(outer)
    }

    private fun launchGameTable(mode: GameMode, onlineUrl: String? = null) {
        val view = PoolTableView(this, wallet) { summaryMsg ->
            showMainMenu(summaryMsg)
        }
        activeTableView = view
        setContentView(view)
        view.startMode(mode, onlineUrl)
    }
}
