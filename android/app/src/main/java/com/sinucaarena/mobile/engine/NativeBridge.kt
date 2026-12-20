package com.sinucaarena.mobile.engine

object NativeBridge {
    init {
        System.loadLibrary("sinuca_core")
    }

    external fun nativeResetRack(keepCueBall: Boolean)
    external fun nativeRespawnCueBall(): Boolean
    external fun nativePlaceCueBall(x: Float, y: Float, behindHeadString: Boolean): Boolean
    external fun nativeShoot(
        angleRad: Float,
        power01: Float,
        spinX: Float,
        spinY: Float,
        forceLevel: Int,
        spinLevel: Int
    )
    external fun nativeStepPhysics(elapsedSeconds: Float): Int
    external fun nativeGetBallsState(outBuffer: FloatArray)
    external fun nativeSetBallsState(inBuffer: FloatArray)
    external fun nativeGetFirstHitBall(): Int
    external fun nativeGetPottedMask(): Int
    external fun nativeComputeAimGuide(
        angleRad: Float,
        spinY: Float,
        spinLevel: Int,
        outGuide: FloatArray
    )
    external fun nativeSignWallet(payload: String): String
    external fun nativeVerifyWallet(payload: String, signature: String): Boolean
}
