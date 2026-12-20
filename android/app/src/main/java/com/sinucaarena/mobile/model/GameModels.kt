package com.sinucaarena.mobile.model

enum class GameMode {
    TIME_ATTACK,      // Treinar Mesa 1: Matar bolas antes do tempo acabar
    PASS_AND_PLAY,    // Treinar Mesa 2: Jogar e passar (2 pessoas no mesmo celular)
    ARENA_1V1_BOT,    // Jogar 1v1: Aposta 50 moedas (prêmio 100) vs Bot
    ARENA_1V1_ONLINE  // Jogar 1v1: Aposta 50 moedas (prêmio 100) Online WebSocket Autoritativo
}

enum class BallGroup {
    OPEN,
    SOLIDS,  // Lisas 1..7
    STRIPES  // Listradas 9..15
}

data class CueSpec(
    val id: String,
    val name: String,
    val price: Int,
    val baseForce: Int,
    val baseSpin: Int,
    val baseTempo: Int,
    val primaryColor: Int,
    val accentColor: Int
)

data class CueProgress(
    val unlocked: Boolean,
    val forceLevel: Int,
    val spinLevel: Int,
    val tempoLevel: Int
) {
    fun turnDurationSeconds(): Int = 18 + tempoLevel * 3
    fun timeAttackStartSeconds(): Int = 45 + tempoLevel * 4
}

object CueCatalog {
    const val MAX_STAT_LEVEL = 10
    const val ARENA_BET_COINS = 50
    const val ARENA_POT_COINS = 100

    val ALL_CUES: List<CueSpec> = listOf(
        CueSpec(
            id = "classic",
            name = "Taco Aprendiz",
            price = 0,
            baseForce = 3,
            baseSpin = 2,
            baseTempo = 3,
            primaryColor = 0xFFC69355.toInt(),
            accentColor = 0xFF38BDF8.toInt()
        ),
        CueSpec(
            id = "emerald",
            name = "Taco Esmeralda",
            price = 120,
            baseForce = 4,
            baseSpin = 4,
            baseTempo = 4,
            primaryColor = 0xFF10B981.toInt(),
            accentColor = 0xFFA7F3D0.toInt()
        ),
        CueSpec(
            id = "thunder",
            name = "Taco Trovão",
            price = 260,
            baseForce = 6,
            baseSpin = 5,
            baseTempo = 5,
            primaryColor = 0xFF2563EB.toInt(),
            accentColor = 0xFFFACC15.toInt()
        ),
        CueSpec(
            id = "imperial",
            name = "Taco Imperial",
            price = 450,
            baseForce = 7,
            baseSpin = 7,
            baseTempo = 7,
            primaryColor = 0xFF7C3AED.toInt(),
            accentColor = 0xFFF59E0B.toInt()
        ),
        CueSpec(
            id = "phoenix",
            name = "Taco Fênix",
            price = 750,
            baseForce = 9,
            baseSpin = 8,
            baseTempo = 8,
            primaryColor = 0xFFDC2626.toInt(),
            accentColor = 0xFFFDE047.toInt()
        )
    )

    fun findById(id: String): CueSpec = ALL_CUES.firstOrNull { it.id == id } ?: ALL_CUES.first()

    fun upgradeCost(currentLevel: Int): Int = 40 + currentLevel * 25
}
