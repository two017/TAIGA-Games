package app.taiga.games

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight procedural foley synthesizer for Pool 3D.
 * Zero binary asset files required; plays short phenolic ball clicks,
 * wooden cue taps, rubber cushion thuds, and pocket drops off the UI thread.
 */
object PoolAudio {
    private const val SAMPLE_RATE = 22050

    @Volatile
    var muted: Boolean = false

    private val strikePcm: ShortArray by lazy {
        val len = (SAMPLE_RATE * 0.045).toInt()
        ShortArray(len) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 110.0)
            val body = sin(2.0 * PI * 920.0 * t) * 0.55 + sin(2.0 * PI * 2100.0 * t) * 0.30
            val tick = (Random.nextDouble(-1.0, 1.0)) * exp(-t * 320.0) * 0.45
            ((body + tick) * env * 22000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private val ballClickPcm: ShortArray by lazy {
        val len = (SAMPLE_RATE * 0.055).toInt()
        ShortArray(len) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 140.0)
            val ring = sin(2.0 * PI * 2850.0 * t) * 0.65 +
                sin(2.0 * PI * 4320.0 * t) * 0.35 +
                sin(2.0 * PI * 1420.0 * t) * 0.25
            val snap = Random.nextDouble(-1.0, 1.0) * exp(-t * 520.0) * 0.35
            ((ring + snap) * env * 24000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private val railThudPcm: ShortArray by lazy {
        val len = (SAMPLE_RATE * 0.075).toInt()
        ShortArray(len) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 62.0)
            val body = sin(2.0 * PI * 145.0 * t) * 0.8 + sin(2.0 * PI * 290.0 * t) * 0.25
            (body * env * 21000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private val pocketDropPcm: ShortArray by lazy {
        val len = (SAMPLE_RATE * 0.16).toInt()
        ShortArray(len) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 24.0)
            val thump = sin(2.0 * PI * (110.0 - 45.0 * t) * t) * 0.75
            val rattle = sin(2.0 * PI * 360.0 * t) * exp(-t * 45.0) * 0.25
            ((thump + rattle) * env * 22000.0).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    fun playStrike(power: Float) = playPcm(strikePcm, power.coerceIn(0.25f, 1.0f))
    fun playBallHit(gain: Float = 0.8f) = playPcm(ballClickPcm, gain.coerceIn(0.15f, 1.0f))
    fun playRailHit(gain: Float = 0.65f) = playPcm(railThudPcm, gain.coerceIn(0.15f, 0.9f))
    fun playPocket() = playPcm(pocketDropPcm, 0.95f)

    private fun playPcm(samples: ShortArray, volume: Float) {
        if (muted) return
        thread(isDaemon = true) {
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build()
                track.write(samples, 0, samples.size)
                track.setVolume(volume)
                track.play()
                Thread.sleep((samples.size * 1000L / SAMPLE_RATE) + 40L)
                track.stop()
                track.release()
            }
        }
    }
}
