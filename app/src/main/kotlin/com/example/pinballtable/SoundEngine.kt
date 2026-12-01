package com.example.pinballtable

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Lightweight procedural retro pinball sound synthesizer (zero external audio files).
 * Plays short pre-synthesized PCM tones asynchronously with bounded polyphony (no lag buildup).
 */
class SoundEngine {

    @Volatile
    var enabled: Boolean = true

    private val sampleRate = 22050
    private val maxVoices = 4
    private val activeVoices = AtomicInteger(0)
    private val executor = Executors.newFixedThreadPool(maxVoices)

    private val bumperPcm by lazy { synthTone(660.0, 990.0, 75, 0.55) }
    private val slingshotPcm by lazy { synthTone(420.0, 780.0, 65, 0.50) }
    private val flipperPcm by lazy { synthClick(160.0, 38, 0.45) }
    private val targetPcm by lazy { synthTone(880.0, 1180.0, 90, 0.50) }
    private val rolloverPcm by lazy { synthTone(740.0, 940.0, 55, 0.35) }
    private val plungerPcm by lazy { synthTone(220.0, 520.0, 130, 0.50) }
    private val portalPcm by lazy { synthSweep(320.0, 1280.0, 180, 0.55) }
    private val saucerPcm by lazy { synthChord(listOf(523.25, 659.25, 783.99), 180, 0.50) }
    private val spinnerPcm by lazy { synthClick(1100.0, 22, 0.25) }
    private val multiballPcm by lazy { synthChord(listOf(523.25, 659.25, 783.99, 1046.5), 360, 0.60) }
    private val drainPcm by lazy { synthTone(360.0, 130.0, 260, 0.50) }
    private val nudgePcm by lazy { synthClick(95.0, 65, 0.42) }
    private val tiltWarnPcm by lazy { synthTone(540.0, 310.0, 145, 0.58) }
    private val tiltAlarmPcm by lazy { synthChord(listOf(185.0, 220.0, 277.18), 420, 0.68) }

    fun playEvent(event: GameEvent) {
        if (!enabled) return
        val pcm = when (event) {
            is GameEvent.BumperHit -> bumperPcm
            is GameEvent.SlingshotHit -> slingshotPcm
            is GameEvent.FlipperUp -> flipperPcm
            is GameEvent.FlipperDown -> return
            is GameEvent.TargetHit -> targetPcm
            is GameEvent.BankCompleted -> multiballPcm
            is GameEvent.RolloverLit -> rolloverPcm
            is GameEvent.AllRolloversLit -> saucerPcm
            is GameEvent.RampShot -> portalPcm
            is GameEvent.BashToyHit -> targetPcm
            is GameEvent.BashToyDestroyed -> multiballPcm
            is GameEvent.BallSaved -> saucerPcm
            is GameEvent.PortalWarp -> portalPcm
            is GameEvent.SaucerHit -> saucerPcm
            is GameEvent.SinkholeEntered -> portalPcm
            is GameEvent.VukLaunched -> plungerPcm
            is GameEvent.CaptiveTargetHit -> multiballPcm
            is GameEvent.StandupHit -> targetPcm
            is GameEvent.MovingTargetHit -> bumperPcm
            is GameEvent.SpinnerTick -> spinnerPcm
            is GameEvent.KickbackSaved -> slingshotPcm
            is GameEvent.PlungerRelease -> plungerPcm
            is GameEvent.TableNudge -> nudgePcm
            is GameEvent.TiltWarning -> tiltWarnPcm
            is GameEvent.TiltTriggered -> tiltAlarmPcm
            is GameEvent.BallDrained -> drainPcm
            is GameEvent.MultiballStarted -> multiballPcm
            is GameEvent.ExtraBallAwarded -> multiballPcm
            is GameEvent.GameOver -> drainPcm
        }
        playPcm(pcm)
    }

    private fun playPcm(data: ShortArray) {
        if (activeVoices.get() >= maxVoices) return
        activeVoices.incrementAndGet()
        try {
            executor.execute {
                var track: AudioTrack? = null
                try {
                    val byteCount = data.size * 2
                    track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        AudioTrack.Builder()
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_GAME)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build()
                            )
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(sampleRate)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build()
                            )
                            .setBufferSizeInBytes(byteCount)
                            .setTransferMode(AudioTrack.MODE_STATIC)
                            .build()
                    } else {
                        @Suppress("DEPRECATION")
                        AudioTrack(
                            AudioManager.STREAM_MUSIC,
                            sampleRate,
                            AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            byteCount,
                            AudioTrack.MODE_STATIC
                        )
                    }
                    track.write(data, 0, data.size)
                    track.play()
                    val durationMs = (data.size * 1000L / sampleRate) + 30L
                    Thread.sleep(durationMs)
                    track.stop()
                } catch (_: Throwable) {
                    // Ignore audio hardware errors on headless/emulated devices
                } finally {
                    try {
                        track?.release()
                    } catch (_: Throwable) {
                    }
                    activeVoices.decrementAndGet()
                }
            }
        } catch (_: Throwable) {
            activeVoices.decrementAndGet()
        }
    }

    private fun synthTone(fStart: Double, fEnd: Double, ms: Int, amp: Double): ShortArray {
        val count = sampleRate * ms / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = fStart + (fEnd - fStart) * t
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-4.0 * t)
            out[i] = (sin(phase) * env * amp * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthSweep(fStart: Double, fEnd: Double, ms: Int, amp: Double): ShortArray {
        val count = sampleRate * ms / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = fStart + (fEnd - fStart) * t * t
            phase += 2.0 * PI * freq / sampleRate
            val env = sin(PI * t)
            out[i] = (sin(phase) * env * amp * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun synthClick(freq: Double, ms: Int, amp: Double): ShortArray {
        val count = sampleRate * ms / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val env = exp(-10.0 * t)
            val s = sin(2.0 * PI * freq * i / sampleRate) + 0.4 * sin(2.0 * PI * freq * 2.7 * i / sampleRate)
            out[i] = (s * env * amp * Short.MAX_VALUE * 0.7).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthChord(freqs: List<Double>, ms: Int, amp: Double): ShortArray {
        val count = sampleRate * ms / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val env = exp(-3.2 * t)
            var sum = 0.0
            for (f in freqs) {
                sum += sin(2.0 * PI * f * i / sampleRate)
            }
            out[i] = ((sum / freqs.size) * env * amp * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    fun release() {
        executor.shutdownNow()
    }
}
