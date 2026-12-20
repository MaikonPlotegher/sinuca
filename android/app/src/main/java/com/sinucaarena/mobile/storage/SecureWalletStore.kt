package com.sinucaarena.mobile.storage

import android.content.Context
import com.sinucaarena.mobile.engine.NativeBridge
import com.sinucaarena.mobile.model.CueCatalog
import com.sinucaarena.mobile.model.CueProgress
import com.sinucaarena.mobile.model.CueSpec
import org.json.JSONObject
import java.io.File
import java.util.UUID

class SecureWalletStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("sinuca_arena_vault", Context.MODE_PRIVATE)
    private val backupFile = File(appContext.filesDir, "sinuca_wallet_backup.json")

    var playerId: String = ""
        private set

    var playerName: String = "Jogador 1"
        private set

    var coins: Int = 200
        private set

    var bestTimeAttackScore: Int = 0
        private set

    var equippedCueId: String = "classic"
        private set

    var serverUrl: String = "ws://10.0.2.2:3456/ws"
        private set

    // Preferências de Controle e Jogo (Configurações)
    var tapToAim: Boolean = true
        private set

    var aimSensitivity: Float = 1.0f // 0.25f .. 2.0f
        private set

    var powerBarOnRight: Boolean = false
        private set

    var soundEnabled: Boolean = true
        private set

    var vibrationEnabled: Boolean = true
        private set

    private val cueStates = mutableMapOf<String, CueProgress>()

    init {
        loadAndVerify()
    }

    private fun loadSettings() {
        serverUrl = prefs.getString("server_url", "ws://10.0.2.2:3456/ws") ?: "ws://10.0.2.2:3456/ws"
        tapToAim = prefs.getBoolean("cfg_tap_to_aim", true)
        aimSensitivity = prefs.getFloat("cfg_aim_sens_v2", 1.0f).coerceIn(0.25f, 2.0f)
        powerBarOnRight = prefs.getBoolean("cfg_power_right", false)
        soundEnabled = prefs.getBoolean("cfg_sound", true)
        vibrationEnabled = prefs.getBoolean("cfg_vibrate", true)
    }

    fun updateSettings(
        newTapToAim: Boolean = tapToAim,
        newSensitivity: Float = aimSensitivity,
        newPowerOnRight: Boolean = powerBarOnRight,
        newSound: Boolean = soundEnabled,
        newVibration: Boolean = vibrationEnabled
    ) {
        tapToAim = newTapToAim
        aimSensitivity = newSensitivity.coerceIn(0.25f, 2.0f)
        powerBarOnRight = newPowerOnRight
        soundEnabled = newSound
        vibrationEnabled = newVibration
        prefs.edit()
            .putBoolean("cfg_tap_to_aim", tapToAim)
            .putFloat("cfg_aim_sens_v2", aimSensitivity)
            .putBoolean("cfg_power_right", powerBarOnRight)
            .putBoolean("cfg_sound", soundEnabled)
            .putBoolean("cfg_vibrate", vibrationEnabled)
            .commit()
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
        loadSettings()
        var rawPayload = prefs.getString("payload", null)
        var rawSig = prefs.getString("sig", null)

        // Fallback automático para o arquivo de backup interno caso SharedPreferences falhe
        if ((rawPayload == null || rawSig == null || !NativeBridge.nativeVerifyWallet(rawPayload, rawSig)) && backupFile.exists()) {
            try {
                val bkJson = JSONObject(backupFile.readText(Charsets.UTF_8))
                val bkPayload = bkJson.optString("payload", "")
                val bkSig = bkJson.optString("sig", "")
                if (bkPayload.isNotEmpty() && NativeBridge.nativeVerifyWallet(bkPayload, bkSig)) {
                    rawPayload = bkPayload
                    rawSig = bkSig
                }
            } catch (_: Exception) {
            }
        }

        if (rawPayload == null || rawSig == null || !NativeBridge.nativeVerifyWallet(rawPayload, rawSig)) {
            resetDefaults()
            return
        }

        try {
            val root = JSONObject(rawPayload)
            playerId = root.optString("playerId", UUID.randomUUID().toString().take(12))
            playerName = root.optString("playerName", "Jogador 1")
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
            .commit()

        try {
            val bk = JSONObject().put("payload", payload).put("sig", sig)
            backupFile.writeText(bk.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun updateServerUrl(url: String) {
        serverUrl = url.trim()
        prefs.edit().putString("server_url", serverUrl).commit()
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
            return "Faltam ${spec.price - coins} moedas."
        }
        coins -= spec.price
        cueStates[spec.id] = current.copy(unlocked = true)
        equippedCueId = spec.id
        saveSigned()
        return "${spec.name} desbloqueado e equipado!"
    }

    fun upgradeCueStat(cueId: String, stat: String): String {
        val spec = CueCatalog.findById(cueId)
        val cur = getCueProgress(spec.id)
        if (!cur.unlocked) return "Desbloqueie este taco primeiro."

        val level = when (stat) {
            "force" -> cur.forceLevel
            "spin" -> cur.spinLevel
            "tempo" -> cur.tempoLevel
            else -> return "Atributo inválido."
        }
        if (level >= CueCatalog.MAX_STAT_LEVEL) {
            return "Nível máximo (10) alcançado!"
        }
        val cost = CueCatalog.upgradeCost(level)
        if (coins < cost) {
            return "Precisa de $cost moedas."
        }

        coins -= cost
        cueStates[spec.id] = when (stat) {
            "force" -> cur.copy(forceLevel = level + 1)
            "spin" -> cur.copy(spinLevel = level + 1)
            else -> cur.copy(tempoLevel = level + 1)
        }
        saveSigned()
        return "Nível ${level + 1} desbloqueado!"
    }
}
