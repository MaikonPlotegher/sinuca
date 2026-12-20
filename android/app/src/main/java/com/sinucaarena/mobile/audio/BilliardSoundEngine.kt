package com.sinucaarena.mobile.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Motor de áudio acústico de sinuca em baixa latência (SoundPool 44.1kHz PCM 16-bit):
 * - Tacada na sola do taco
 * - Estalo de resina bola com bola
 * - Batida de borracha quando a bola é rebatida na tabela
 * - Queda da bola entrando na caçapa
 * - Som contínuo suave da bola rolando no pano (modulado pela velocidade real!)
 */
class BilliardSoundEngine(context: Context) {

    private val sampleRate = 44100
    private val soundPool: SoundPool
    private var sndCueHit: Int = 0
    private var sndBallClack: Int = 0
    private var sndRailThud: Int = 0
    private var sndPocketDrop: Int = 0
    private var sndCoinClink: Int = 0
    private var sndCountdownTick: Int = 0
    private var sndRollingLoop: Int = 0

    private var rollingStreamId: Int = 0
    private var poolLoadedCount: Int = 0
    private var rollingReady: Boolean = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(10)
            .setAudioAttributes(attrs)
            .build()

        val cacheDir = File(context.cacheDir, "sfx_v2").apply { mkdirs() }

        sndCueHit = loadGeneratedWav(cacheDir, "cue_hit.wav", generateCueStrikePcm())
        sndBallClack = loadGeneratedWav(cacheDir, "ball_clack.wav", generateBallClackPcm())
        sndRailThud = loadGeneratedWav(cacheDir, "rail_thud.wav", generateRailBouncePcm())
        sndPocketDrop = loadGeneratedWav(cacheDir, "pocket_drop.wav", generatePocketDropPcm())
        sndCoinClink = loadGeneratedWav(cacheDir, "coin_clink.wav", generateCoinClinkPcm())
        sndCountdownTick = loadGeneratedWav(cacheDir, "tick.wav", generateCountdownTickPcm())
        sndRollingLoop = loadGeneratedWav(cacheDir, "roll_loop.wav", generateRollingClothLoopPcm())

        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                poolLoadedCount++
                if (sampleId == sndRollingLoop) {
                    rollingReady = true
                }
            }
        }
    }

    private fun loadGeneratedWav(dir: File, name: String, samples: ShortArray): Int {
        val file = File(dir, name)
        if (!file.exists() || file.length() < 100L) {
            writeWavFile(file, samples)
        }
        return soundPool.load(file.absolutePath, 1)
    }

    private fun writeWavFile(dest: File, samples: ShortArray) {
        val dataBytes = samples.size * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // PCM chunk
        buf.putShort(1) // PCM format
        buf.putShort(1) // Mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (s in samples) {
            buf.putShort(s)
        }
        FileOutputStream(dest).use { it.write(buf.array()) }
    }

    // 1. Tacada do taco de madeira/couro na bola branca
    private fun generateCueStrikePcm(): ShortArray {
        val len = (sampleRate * 0.085).toInt()
        val out = ShortArray(len)
        val rng = Random(101)
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val freq = 115.0 + 210.0 * exp(-t * 85.0)
            val woody = sin(2.0 * PI * freq * t) * exp(-t * 48.0)
            val leatherTip = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 170.0) * 0.55
            val click = sin(2.0 * PI * 1650.0 * t) * exp(-t * 140.0) * 0.35
            val v = ((woody + leatherTip + click) * 0.72).coerceIn(-1.0, 1.0)
            out[i] = (v * 32000).toInt().toShort()
        }
        return out
    }

    // 2. Estalo real de colisão entre bolas de resina fenólica
    private fun generateBallClackPcm(): ShortArray {
        val len = (sampleRate * 0.065).toInt()
        val out = ShortArray(len)
        val rng = Random(202)
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val m1 = sin(2.0 * PI * 2280.0 * t) * exp(-t * 85.0) * 0.55
            val m2 = sin(2.0 * PI * 3920.0 * t) * exp(-t * 125.0) * 0.38
            val m3 = sin(2.0 * PI * 5680.0 * t) * exp(-t * 180.0) * 0.22
            val transient = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 340.0) * 0.45
            val v = ((m1 + m2 + m3 + transient) * 0.85).coerceIn(-1.0, 1.0)
            out[i] = (v * 32700).toInt().toShort()
        }
        return out
    }

    // 3. Bola rebatida na borracha/madeira da tabela
    private fun generateRailBouncePcm(): ShortArray {
        val len = (sampleRate * 0.11).toInt()
        val out = ShortArray(len)
        val rng = Random(303)
        var lp = 0.0
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val freq = 82.0 + 75.0 * exp(-t * 42.0)
            val thump = sin(2.0 * PI * freq * t) * exp(-t * 34.0) * 0.80
            val noise = rng.nextDouble() * 2.0 - 1.0
            lp = lp * 0.86 + noise * 0.14
            val feltRub = lp * exp(-t * 55.0) * 0.45
            val v = (thump + feltRub).coerceIn(-1.0, 1.0)
            out[i] = (v * 31000).toInt().toShort()
        }
        return out
    }

    // 4. Bola caindo dentro da caçapa (batida interna + queda oca no cesto)
    private fun generatePocketDropPcm(): ShortArray {
        val len = (sampleRate * 0.26).toInt()
        val out = ShortArray(len)
        val rng = Random(404)
        var lp = 0.0
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            // Primeiro toque no aro interno em t=0 e queda no fundo do cesto em t=0.075s
            val rim = sin(2.0 * PI * 420.0 * t) * exp(-t * 75.0) * 0.42
            val dt2 = (t - 0.075).coerceAtLeast(0.0)
            val dropEnv = if (t >= 0.075) exp(-dt2 * 24.0) else 0.0
            val dropThud = sin(2.0 * PI * (108.0 - 30.0 * dt2) * dt2) * dropEnv * 0.78
            val rattle = (rng.nextDouble() * 2.0 - 1.0)
            lp = lp * 0.82 + rattle * 0.18
            val netBrush = lp * dropEnv * 0.40
            val v = (rim + dropThud + netBrush).coerceIn(-1.0, 1.0)
            out[i] = (v * 31500).toInt().toShort()
        }
        return out
    }

    // 5. Loop suave contínuo de bola rolando sobre o feltro da mesa (0.6s sem costura)
    private fun generateRollingClothLoopPcm(): ShortArray {
        val len = (sampleRate * 0.60).toInt()
        val out = ShortArray(len)
        val rng = Random(505)
        var lp1 = 0.0
        var lp2 = 0.0
        for (i in 0 until len) {
            val white = rng.nextDouble() * 2.0 - 1.0
            // Filtro passa-faixa suave simulando atrito de rolamento no feltro
            lp1 = lp1 * 0.965 + white * 0.035
            lp2 = lp2 * 0.84 + (white - lp1) * 0.16
            val rumble = sin(2.0 * PI * 90.0 * (i.toDouble() / sampleRate)) * 0.06
            // Crossfade suave nas pontas para loop sem estalo
            val edgeFade = when {
                i < 800 -> i / 800.0
                i > len - 800 -> (len - i) / 800.0
                else -> 1.0
            }
            val v = ((lp1 * 0.65 + lp2 * 0.22 + rumble) * edgeFade * 0.55).coerceIn(-1.0, 1.0)
            out[i] = (v * 26000).toInt().toShort()
        }
        return out
    }

    private fun generateCoinClinkPcm(): ShortArray {
        val len = (sampleRate * 0.12).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val c1 = sin(2.0 * PI * 2640.0 * t) * exp(-t * 36.0) * 0.45
            val c2 = sin(2.0 * PI * 3960.0 * t) * exp(-t * 44.0) * 0.35
            out[i] = ((c1 + c2).coerceIn(-1.0, 1.0) * 28000).toInt().toShort()
        }
        return out
    }

    private fun generateCountdownTickPcm(): ShortArray {
        val len = (sampleRate * 0.07).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toDouble() / sampleRate
            val tone = sin(2.0 * PI * 980.0 * t) * exp(-t * 55.0) * 0.6
            out[i] = (tone * 28000).toInt().toShort()
        }
        return out
    }

    fun playCueStrike(enabled: Boolean, power01: Float) {
        if (!enabled || sndCueHit == 0) return
        val vol = (0.28f + power01 * 0.72f).coerceIn(0.2f, 1.0f)
        soundPool.play(sndCueHit, vol, vol, 2, 0, 0.95f + power01 * 0.12f)
    }

    fun playBallCollision(enabled: Boolean, intensity01: Float) {
        if (!enabled || sndBallClack == 0 || intensity01 < 0.04f) return
        val vol = (0.14f + intensity01 * 0.86f).coerceIn(0.12f, 1.0f)
        val pitch = 0.94f + Random.nextFloat() * 0.12f
        soundPool.play(sndBallClack, vol, vol, 2, 0, pitch)
    }

    fun playRailBounce(enabled: Boolean, intensity01: Float) {
        if (!enabled || sndRailThud == 0 || intensity01 < 0.05f) return
        val vol = (0.18f + intensity01 * 0.82f).coerceIn(0.15f, 1.0f)
        soundPool.play(sndRailThud, vol, vol, 1, 0, 0.92f + intensity01 * 0.15f)
    }

    fun playPocketDrop(enabled: Boolean) {
        if (!enabled || sndPocketDrop == 0) return
        soundPool.play(sndPocketDrop, 0.92f, 0.92f, 3, 0, 0.96f + Random.nextFloat() * 0.08f)
    }

    fun playCoinClink(enabled: Boolean) {
        if (!enabled || sndCoinClink == 0) return
        soundPool.play(sndCoinClink, 0.65f, 0.65f, 2, 0, 0.98f + Random.nextFloat() * 0.08f)
    }

    fun playCountdownTick(enabled: Boolean) {
        if (!enabled || sndCountdownTick == 0) return
        soundPool.play(sndCountdownTick, 0.70f, 0.70f, 2, 0, 1.0f)
    }

    /**
     * Ajusta continuamente o som das bolas se movendo no pano de acordo com a velocidade máxima na mesa.
     */
    fun updateRollingSound(enabled: Boolean, maxBallSpeed: Float) {
        if (!enabled || !rollingReady || maxBallSpeed < 12f) {
            stopRollingSound()
            return
        }
        val norm = (maxBallSpeed / 1100f).coerceIn(0.03f, 1.0f)
        val vol = (norm * 0.38f).coerceIn(0.02f, 0.38f)
        val rate = (0.82f + norm * 0.45f).coerceIn(0.8f, 1.3f)

        if (rollingStreamId == 0) {
            rollingStreamId = soundPool.play(sndRollingLoop, vol, vol, 0, -1, rate)
        } else {
            soundPool.setVolume(rollingStreamId, vol, vol)
            soundPool.setRate(rollingStreamId, rate)
        }
    }

    fun stopRollingSound() {
        if (rollingStreamId != 0) {
            soundPool.stop(rollingStreamId)
            rollingStreamId = 0
        }
    }

    fun release() {
        stopRollingSound()
        soundPool.release()
    }
}
