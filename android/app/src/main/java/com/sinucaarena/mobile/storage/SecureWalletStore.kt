package com.sinucaarena.mobile.storage

import android.content.Context
import com.sinucaarena.mobile.engine.NativeBridge
import com.sinucaarena.mobile.model.CueCatalog
import com.sinucaarena.mobile.model.CueProgress
import com.sinucaarena.mobile.model.CueSpec
import org.json.JSONObject
import java.util.UUID

/**
 * Armazena moedas, tacos comprados e níveis (Força, Efeito, Tempo) protegidos por assinatura
 * HMAC-SHA256 calculada dentro do binário C++ nativo (libsinuca_core.so).
 */
class SecureWalletStore(context: Context) {
    private val prefs = context.getSharedPreferences("sinuca_arena_vault", Context.MODE_PRIVATE)

    var playerId: String = ""
        private set

    var playerName: String = "Jogador"
        private set

    var coins: Int = 200
        private set

    var bestTimeAttackScore: Int = 0
        private set

    var equippedCueId: String = "classic"
        private set

    var serverUrl: String = "ws://10.0.2.2:3456/ws"
        private set

    private val cueStates = mutableMapOf<String, CueProgress>()

    init {
        loadAndVerify()
    }

    private fun resetDefaults() {
        if (playerId.isBlank()) {
            playerId = UUID.randomUUID().toString().take(12)
        }
        coins = 200
        bestTimeAttackScore = 0
        equippedCueId = "classic"
        cueStates.clear()
        for (spec in CueCatalog.ALL_CUES) {
            cueStates[spec.id] = CueProgress(
                unlocked = spec.id == "classic",
                forceLevel = spec.baseForce,
                spinLevel = spec.baseSpin,
                tempoLevel = spec.baseTempo
            )
        }
        saveSigned()
    }

    private fun loadAndVerify() {
        val rawPayload = prefs.getString("payload", null)
        val rawSig = prefs.getString("sig", null)
        serverUrl = prefs.getString("server_url", "ws://10.0.2.2:3456/ws") ?: "ws://10.0.2.2:3456/ws"

        if (rawPayload == null || rawSig == null || !NativeBridge.nativeVerifyWallet(rawPayload, rawSig)) {
            resetDefaults()
            return
        }

        try {
            val root = JSONObject(rawPayload)
            playerId = root.optString("playerId", UUID.randomUUID().toString().take(12))
            playerName = root.optString("playerName", "Jogador")
            coins = root.optInt("coins", 200).coerceAtLeast(0)
            bestTimeAttackScore = root.optInt("bestScore", 0).coerceAtLeast(0)
            equippedCueId = root.optString("equippedCueId", "classic")

            val cuesObj = root.optJSONObject("cues") ?: JSONObject()
            cueStates.clear()
            for (spec in CueCatalog.ALL_CUES) {
                val cJson = cuesObj.optJSONObject(spec.id)
                if (cJson != null) {
                    cueStates[spec.id] = CueProgress(
                        unlocked = spec.id == "classic" || cJson.optBoolean("u", false),
                        forceLevel = cJson.optInt("f", spec.baseForce).coerceIn(1, CueCatalog.MAX_STAT_LEVEL),
                        spinLevel = cJson.optInt("s", spec.baseSpin).coerceIn(1, CueCatalog.MAX_STAT_LEVEL),
                        tempoLevel = cJson.optInt("t", spec.baseTempo).coerceIn(1, CueCatalog.MAX_STAT_LEVEL)
                    )
                } else {
                    cueStates[spec.id] = CueProgress(
                        unlocked = spec.id == "classic",
                        forceLevel = spec.baseForce,
                        spinLevel = spec.baseSpin,
                        tempoLevel = spec.baseTempo
                    )
                }
            }
            if (cueStates[equippedCueId]?.unlocked != true) {
                equippedCueId = "classic"
            }
        } catch (_: Exception) {
            resetDefaults()
        }
    }

    private fun saveSigned() {
        val cuesObj = JSONObject()
        for ((id, st) in cueStates) {
            val item = JSONObject()
            item.put("u", st.unlocked)
            item.put("f", st.forceLevel)
            item.put("s", st.spinLevel)
            item.put("t", st.tempoLevel)
            cuesObj.put(id, item)
        }

        val root = JSONObject()
        root.put("playerId", playerId)
        root.put("playerName", playerName)
        root.put("coins", coins)
        root.put("bestScore", bestTimeAttackScore)
        root.put("equippedCueId", equippedCueId)
        root.put("cues", cuesObj)

        val payload = root.toString()
        val sig = NativeBridge.nativeSignWallet(payload)
        prefs.edit()
            .putString("payload", payload)
            .putString("sig", sig)
            .putString("server_url", serverUrl)
            .apply()
    }

    fun updateServerUrl(url: String) {
        serverUrl = url.trim()
        prefs.edit().putString("server_url", serverUrl).apply()
    }

    fun getCueProgress(cueId: String): CueProgress {
        val spec = CueCatalog.findById(cueId)
        return cueStates[spec.id] ?: CueProgress(false, spec.baseForce, spec.baseSpin, spec.baseTempo)
    }

    fun getEquippedSpec(): CueSpec = CueCatalog.findById(equippedCueId)
    fun getEquippedProgress(): CueProgress = getCueProgress(equippedCueId)

    fun spendCoins(amount: Int): Boolean {
        if (amount <= 0 || coins < amount) return false
        coins -= amount
        saveSigned()
        return true
    }

    fun addCoins(amount: Int) {
        if (amount <= 0) return
        coins += amount
        saveSigned()
    }

    fun syncAuthoritativeCoins(serverBalance: Int) {
        coins = serverBalance.coerceAtLeast(0)
        saveSigned()
    }

    fun claimRescueBonus(): Boolean {
        if (coins >= CueCatalog.ARENA_BET_COINS) return false
        coins += CueCatalog.ARENA_BET_COINS
        saveSigned()
        return true
    }

    fun recordTimeAttackScore(score: Int): Boolean {
        if (score > bestTimeAttackScore) {
            bestTimeAttackScore = score
            saveSigned()
            return true
        }
        return false
    }

    fun buyOrEquipCue(cueId: String): String {
        val spec = CueCatalog.findById(cueId)
        val current = getCueProgress(spec.id)
        if (current.unlocked) {
            equippedCueId = spec.id
            saveSigned()
            return "${spec.name} equipado!"
        }
        if (coins < spec.price) {
            return "Moedas insuficientes (${spec.price} necessárias)."
        }
        coins -= spec.price
        cueStates[spec.id] = current.copy(unlocked = true)
        equippedCueId = spec.id
        saveSigned()
        return "${spec.name} comprado e equipado!"
    }

    fun upgradeCueStat(cueId: String, stat: String): String {
        val spec = CueCatalog.findById(cueId)
        val cur = getCueProgress(spec.id)
        if (!cur.unlocked) return "Compre o taco primeiro."

        val level = when (stat) {
            "force" -> cur.forceLevel
            "spin" -> cur.spinLevel
            "tempo" -> cur.tempoLevel
            else -> return "Atributo inválido."
        }
        if (level >= CueCatalog.MAX_STAT_LEVEL) {
            return "Este atributo já está no nível máximo (10)!"
        }
        val cost = CueCatalog.upgradeCost(level)
        if (coins < cost) {
            return "Você precisa de $cost moedas para evoluir."
        }

        coins -= cost
        cueStates[spec.id] = when (stat) {
            "force" -> cur.copy(forceLevel = level + 1)
            "spin" -> cur.copy(spinLevel = level + 1)
            else -> cur.copy(tempoLevel = level + 1)
        }
        saveSigned()
        return "Atributo evoluído para o nível ${level + 1}!"
    }
}
