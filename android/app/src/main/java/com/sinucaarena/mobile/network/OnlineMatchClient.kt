package com.sinucaarena.mobile.network

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Cliente WebSocket que conecta o app Android ao Servidor Autoritativo 1v1 Anti-Cheat.
 */
class OnlineMatchClient(
    private val onEventOnMainThread: (type: String, payload: JSONObject) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .connectTimeout(6, TimeUnit.SECONDS)
        .build()

    private var socket: WebSocket? = null
    var isConnected: Boolean = false
        private set

    private fun dispatch(type: String, obj: JSONObject) {
        mainHandler.post { onEventOnMainThread(type, obj) }
    }

    fun connectAndJoinQueue(
        wsUrl: String,
        playerId: String,
        playerName: String,
        coins: Int,
        cueId: String,
        forceLevel: Int,
        spinLevel: Int,
        tempoLevel: Int
    ) {
        disconnect()
        val req = try {
            Request.Builder().url(wsUrl).build()
        } catch (e: Exception) {
            val err = JSONObject().put("message", "URL inválida: ${e.message}")
            dispatch("error", err)
            return
        }

        socket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                isConnected = true
                val joinMsg = JSONObject().apply {
                    put("type", "join_1v1")
                    put("playerId", playerId)
                    put("playerName", playerName)
                    put("coins", coins)
                    put("cueId", cueId)
                    put("forceLevel", forceLevel)
                    put("spinLevel", spinLevel)
                    put("tempoLevel", tempoLevel)
                }
                webSocket.send(joinMsg.toString())
                dispatch("connected", JSONObject())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val json = JSONObject(text)
                    val msgType = json.optString("type", "")
                    dispatch(msgType, json)
                } catch (_: Exception) {
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isConnected = false
                val err = JSONObject().put("message", t.message ?: "Falha de conexão com servidor 1v1")
                dispatch("error", err)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isConnected = false
                dispatch("closed", JSONObject().put("reason", reason))
            }
        })
    }

    fun sendAimUpdate(angleRad: Float) {
        val ws = socket ?: return
        if (!isConnected) return
        val msg = JSONObject()
            .put("type", "aim")
            .put("angle", angleRad.toDouble())
        ws.send(msg.toString())
    }

    fun sendCuePlacement(x: Float, y: Float) {
        val ws = socket ?: return
        if (!isConnected) return
        val msg = JSONObject()
            .put("type", "place_cue")
            .put("x", x.toDouble())
            .put("y", y.toDouble())
        ws.send(msg.toString())
    }

    fun sendShot(angleRad: Float, power01: Float, spinX: Float, spinY: Float) {
        val ws = socket ?: return
        if (!isConnected) return
        val msg = JSONObject()
            .put("type", "shoot")
            .put("angle", angleRad.toDouble())
            .put("power", power01.toDouble())
            .put("spinX", spinX.toDouble())
            .put("spinY", spinY.toDouble())
        ws.send(msg.toString())
    }

    fun disconnect() {
        isConnected = false
        try {
            socket?.close(1000, "Saindo")
        } catch (_: Exception) {
        }
        socket = null
    }

    companion object {
        fun jsonArrayToBallsBuffer(arr: JSONArray, outBuf: FloatArray) {
            val count = minOf(arr.length(), outBuf.size)
            for (i in 0 until count) {
                outBuf[i] = arr.optDouble(i, 0.0).toFloat()
            }
        }
    }
}
