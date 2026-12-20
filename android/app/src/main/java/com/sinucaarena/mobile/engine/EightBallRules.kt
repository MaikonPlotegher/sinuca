package com.sinucaarena.mobile.engine

import com.sinucaarena.mobile.model.BallGroup

data class TurnResolution(
    val nextPlayer: Int,
    val foulCommitted: Boolean,
    val giveBallInHand: Boolean,
    val matchEnded: Boolean,
    val winnerIndex: Int,
    val statusBanner: String,
    val newlyDefinedShooterGroup: BallGroup? = null,
    val newlyDefinedShooterIndex: Int = -1
)

/**
 * Juiz oficial de Bola 8 usando 2 cores de grupo (Vermelhas 1..7 vs Amarelas 9..15) + Bola 8 Preta.
 */
class EightBallRules {
    var currentPlayer: Int = 0
        private set

    var playerGroups: Array<BallGroup> = arrayOf(BallGroup.OPEN, BallGroup.OPEN)
        private set

    var ballInHand: Boolean = true
        private set

    var isOpeningBreak: Boolean = true
        private set

    var matchOver: Boolean = false
        private set

    var winner: Int = -1
        private set

    fun resetMatch() {
        currentPlayer = 0
        playerGroups = arrayOf(BallGroup.OPEN, BallGroup.OPEN)
        ballInHand = true
        isOpeningBreak = true
        matchOver = false
        winner = -1
    }

    fun syncStateFromServer(
        turn: Int,
        p0Group: BallGroup,
        p1Group: BallGroup,
        inHand: Boolean,
        opening: Boolean
    ) {
        currentPlayer = turn
        playerGroups[0] = p0Group
        playerGroups[1] = p1Group
        ballInHand = inHand
        isOpeningBreak = opening
    }

    fun onTurnTimeout(playerNames: Array<String>): TurnResolution {
        val next = 1 - currentPlayer
        currentPlayer = next
        ballInHand = true
        isOpeningBreak = false
        return TurnResolution(
            nextPlayer = next,
            foulCommitted = true,
            giveBallInHand = true,
            matchEnded = false,
            winnerIndex = -1,
            statusBanner = "Tempo esgotado! Bola na mão para ${playerNames[next]}."
        )
    }

    fun countRemainingInGroup(ballsBuffer: FloatArray, group: BallGroup): Int {
        if (group == BallGroup.OPEN) return 7
        val range = if (group == BallGroup.SOLIDS) 1..7 else 9..15
        var count = 0
        for (num in range) {
            if (ballsBuffer[num * 5 + 4] > 0.5f) count++
        }
        return count
    }

    fun evaluateShot(
        firstHitBall: Int,
        pottedMask: Int,
        ballsBuffer: FloatArray,
        playerNames: Array<String>
    ): TurnResolution {
        val shooter = currentPlayer
        val opponent = 1 - shooter
        val wasBreak = isOpeningBreak
        isOpeningBreak = false
        ballInHand = false

        val cuePotted = (pottedMask and 1) != 0
        val eightPotted = (pottedMask and (1 shl 8)) != 0

        val pottedReds = mutableListOf<Int>()
        val pottedYellows = mutableListOf<Int>()
        for (num in 1..7) {
            if ((pottedMask and (1 shl num)) != 0) pottedReds.add(num)
        }
        for (num in 9..15) {
            if ((pottedMask and (1 shl num)) != 0) pottedYellows.add(num)
        }

        val shooterGroup = playerGroups[shooter]
        val remainingNow = countRemainingInGroup(ballsBuffer, shooterGroup)
        val pottedOwnCount = when (shooterGroup) {
            BallGroup.SOLIDS -> pottedReds.size
            BallGroup.STRIPES -> pottedYellows.size
            BallGroup.OPEN -> 0
        }
        val wasShootingForEight = shooterGroup != BallGroup.OPEN && (remainingNow == 0 && pottedOwnCount == 0)

        // 1. Bola 8 Preta encaçapada
        if (eightPotted) {
            matchOver = true
            return if (wasShootingForEight && !cuePotted && firstHitBall == 8) {
                winner = shooter
                TurnResolution(
                    nextPlayer = shooter,
                    foulCommitted = false,
                    giveBallInHand = false,
                    matchEnded = true,
                    winnerIndex = shooter,
                    statusBanner = "${playerNames[shooter]} encaçapou a Bola 8 Preta e venceu!"
                )
            } else {
                winner = opponent
                val reason = if (cuePotted) "derrubou a branca junto com a 8" else "derrubou a Bola 8 antes da hora"
                TurnResolution(
                    nextPlayer = opponent,
                    foulCommitted = true,
                    giveBallInHand = false,
                    matchEnded = true,
                    winnerIndex = opponent,
                    statusBanner = "${playerNames[shooter]} $reason! Vitória de ${playerNames[opponent]}!"
                )
            }
        }

        // 2. Faltas
        var foulReason: String? = null
        if (cuePotted) {
            foulReason = "Branca caiu"
        } else if (firstHitBall <= 0) {
            foulReason = "Nenhuma bola atingida"
        } else if (shooterGroup == BallGroup.OPEN && firstHitBall == 8 && !wasBreak) {
            foulReason = "Tocou na Bola 8 primeiro"
        } else if (shooterGroup == BallGroup.SOLIDS) {
            if (wasShootingForEight && firstHitBall != 8) {
                foulReason = "Precisava acertar a Bola 8"
            } else if (!wasShootingForEight && firstHitBall !in 1..7) {
                foulReason = "Acertou bola Amarela primeiro"
            }
        } else if (shooterGroup == BallGroup.STRIPES) {
            if (wasShootingForEight && firstHitBall != 8) {
                foulReason = "Precisava acertar a Bola 8"
            } else if (!wasShootingForEight && firstHitBall !in 9..15) {
                foulReason = "Acertou bola Vermelha primeiro"
            }
        }

        if (foulReason != null) {
            currentPlayer = opponent
            ballInHand = true
            return TurnResolution(
                nextPlayer = opponent,
                foulCommitted = true,
                giveBallInHand = true,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "Falta ($foulReason)! Bola na mão para ${playerNames[opponent]}."
            )
        }

        // 3. Definir a cor do jogador ao matar a primeira bola após a abertura (!wasBreak)
        var definedGroup: BallGroup? = null
        if (playerGroups[shooter] == BallGroup.OPEN && !wasBreak) {
            if (pottedReds.isNotEmpty() && pottedYellows.isEmpty()) {
                playerGroups[shooter] = BallGroup.SOLIDS
                playerGroups[opponent] = BallGroup.STRIPES
                definedGroup = BallGroup.SOLIDS
            } else if (pottedYellows.isNotEmpty() && pottedReds.isEmpty()) {
                playerGroups[shooter] = BallGroup.STRIPES
                playerGroups[opponent] = BallGroup.SOLIDS
                definedGroup = BallGroup.STRIPES
            } else if (pottedReds.isNotEmpty() && pottedYellows.isNotEmpty()) {
                // Se ambas caíram na mesma tacada aberta, define pela primeira bola atingida
                if (firstHitBall in 9..15) {
                    playerGroups[shooter] = BallGroup.STRIPES
                    playerGroups[opponent] = BallGroup.SOLIDS
                    definedGroup = BallGroup.STRIPES
                } else {
                    playerGroups[shooter] = BallGroup.SOLIDS
                    playerGroups[opponent] = BallGroup.STRIPES
                    definedGroup = BallGroup.SOLIDS
                }
            }
        }

        val activeGroup = playerGroups[shooter]
        val keptTurn = when {
            wasBreak -> pottedReds.isNotEmpty() || pottedYellows.isNotEmpty()
            activeGroup == BallGroup.SOLIDS -> pottedReds.isNotEmpty()
            activeGroup == BallGroup.STRIPES -> pottedYellows.isNotEmpty()
            else -> pottedReds.isNotEmpty() || pottedYellows.isNotEmpty()
        }

        if (definedGroup != null) {
            val colorName = if (definedGroup == BallGroup.SOLIDS) "VERMELHAS" else "AMARELAS"
            return TurnResolution(
                nextPlayer = shooter,
                foulCommitted = false,
                giveBallInHand = false,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "${playerNames[shooter]} ficou com as $colorName!",
                newlyDefinedShooterGroup = definedGroup,
                newlyDefinedShooterIndex = shooter
            )
        }

        return if (keptTurn) {
            val openNote = if (wasBreak) " (Mesa continua aberta)" else ""
            TurnResolution(
                nextPlayer = shooter,
                foulCommitted = false,
                giveBallInHand = false,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "${playerNames[shooter]} continua jogando!$openNote"
            )
        } else {
            currentPlayer = opponent
            TurnResolution(
                nextPlayer = opponent,
                foulCommitted = false,
                giveBallInHand = false,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "Vez de ${playerNames[opponent]}"
            )
        }
    }
}
