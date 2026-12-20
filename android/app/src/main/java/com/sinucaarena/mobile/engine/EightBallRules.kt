package com.sinucaarena.mobile.engine

import com.sinucaarena.mobile.model.BallGroup

data class TurnResolution(
    val nextPlayer: Int,
    val foulCommitted: Boolean,
    val giveBallInHand: Boolean,
    val matchEnded: Boolean,
    val winnerIndex: Int,
    val statusBanner: String
)

/**
 * Juiz oficial de regras de Bola 8 para os modos Passa e Joga (2P no mesmo celular) e 1v1 vs Bot.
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

    fun onBallPlaced() {
        // Mantém ballInHand ativo até a tacada sair, mas já posicionada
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

        val pottedSolids = mutableListOf<Int>()
        val pottedStripes = mutableListOf<Int>()
        for (num in 1..7) {
            if ((pottedMask and (1 shl num)) != 0) pottedSolids.add(num)
        }
        for (num in 9..15) {
            if ((pottedMask and (1 shl num)) != 0) pottedStripes.add(num)
        }

        val shooterGroup = playerGroups[shooter]
        // Quantas bolas do grupo faltavam ANTES das que acabaram de cair?
        val remainingNow = countRemainingInGroup(ballsBuffer, shooterGroup)
        val pottedOwnCount = when (shooterGroup) {
            BallGroup.SOLIDS -> pottedSolids.size
            BallGroup.STRIPES -> pottedStripes.size
            BallGroup.OPEN -> 0
        }
        val wasShootingForEight = shooterGroup != BallGroup.OPEN && (remainingNow == 0 && pottedOwnCount == 0)

        // 1. Verificar se a Bola 8 caiu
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
                    statusBanner = "${playerNames[shooter]} encaçapou a Bola 8 e venceu!"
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

        // 2. Verificar faltas
        var foulReason: String? = null
        if (cuePotted) {
            foulReason = "Branca na caçapa!"
        } else if (firstHitBall <= 0) {
            foulReason = "Nenhuma bola atingida!"
        } else if (shooterGroup == BallGroup.OPEN && firstHitBall == 8 && !wasBreak) {
            foulReason = "Tocou na Bola 8 primeiro!"
        } else if (shooterGroup == BallGroup.SOLIDS) {
            if (wasShootingForEight && firstHitBall != 8) {
                foulReason = "Precisava atingir a Bola 8!"
            } else if (!wasShootingForEight && firstHitBall !in 1..7) {
                foulReason = "Tocou na bola adversária primeiro!"
            }
        } else if (shooterGroup == BallGroup.STRIPES) {
            if (wasShootingForEight && firstHitBall != 8) {
                foulReason = "Precisava atingir a Bola 8!"
            } else if (!wasShootingForEight && firstHitBall !in 9..15) {
                foulReason = "Tocou na bola adversária primeiro!"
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
                statusBanner = "Falta ($foulReason) • Bola na mão para ${playerNames[opponent]}."
            )
        }

        // 3. Definir grupos caso a mesa estivesse aberta (após o estouro inicial)
        var newlyAssignedMsg = ""
        if (playerGroups[shooter] == BallGroup.OPEN && !wasBreak) {
            if (pottedSolids.isNotEmpty() && pottedStripes.isEmpty()) {
                playerGroups[shooter] = BallGroup.SOLIDS
                playerGroups[opponent] = BallGroup.STRIPES
                newlyAssignedMsg = " (${playerNames[shooter]} ficou com as Lisas 1-7!)"
            } else if (pottedStripes.isNotEmpty() && pottedSolids.isEmpty()) {
                playerGroups[shooter] = BallGroup.STRIPES
                playerGroups[opponent] = BallGroup.SOLIDS
                newlyAssignedMsg = " (${playerNames[shooter]} ficou com as Listradas 9-15!)"
            } else if (pottedSolids.isNotEmpty() && pottedStripes.isNotEmpty()) {
                playerGroups[shooter] = BallGroup.SOLIDS
                playerGroups[opponent] = BallGroup.STRIPES
                newlyAssignedMsg = " (${playerNames[shooter]} ficou com as Lisas 1-7!)"
            }
        }

        // 4. Decidir se continua jogando
        val activeGroup = playerGroups[shooter]
        val keptTurn = when {
            wasBreak -> pottedSolids.isNotEmpty() || pottedStripes.isNotEmpty()
            activeGroup == BallGroup.SOLIDS -> pottedSolids.isNotEmpty()
            activeGroup == BallGroup.STRIPES -> pottedStripes.isNotEmpty()
            else -> pottedSolids.isNotEmpty() || pottedStripes.isNotEmpty()
        }

        return if (keptTurn) {
            TurnResolution(
                nextPlayer = shooter,
                foulCommitted = false,
                giveBallInHand = false,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "Boa tacada! ${playerNames[shooter]} continua jogando$newlyAssignedMsg"
            )
        } else {
            currentPlayer = opponent
            TurnResolution(
                nextPlayer = opponent,
                foulCommitted = false,
                giveBallInHand = false,
                matchEnded = false,
                winnerIndex = -1,
                statusBanner = "Vez de ${playerNames[opponent]}."
            )
        }
    }
}
