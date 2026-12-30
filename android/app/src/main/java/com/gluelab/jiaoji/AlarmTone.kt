package com.gluelab.jiaoji

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.concurrent.thread

/**
 * 到点提醒的铃声：代码里现场合成，第一个采样点就是响的。
 *
 * 之前用系统默认闹铃（RingtoneManager.getDefaultUri(TYPE_ALARM)），很多 ROM 的默认闹铃开头
 * 有几秒弱音/静音，听起来就像「响了但没声音、过几秒才出来」。这里自己合成「嘀嘀 嘀嘀」的
 * 高音双响循环，USAGE_ALARM 走闹钟音量，起音无延迟。
 */
object AlarmTone {
    private const val RATE = 44100
    private const val AMP = 0.55

    @Volatile
    private var playing = false
    private var worker: Thread? = null
    private var track: AudioTrack? = null

    /** 连续响 [seconds] 秒（到点自动停）；期间调用 stop() 或再次 start() 会立即停。 */
    @Synchronized
    fun start(seconds: Double = 8.0) {
        stop()
        val pcm = build(seconds)
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(8192)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return
        track = t
        playing = true
        worker = thread(name = "jiaoji-alarm-tone") {
            runCatching {
                t.play()
                var off = 0
                while (playing && off < pcm.size) {
                    val n = min(2048, pcm.size - off)
                    val w = t.write(pcm, off, n)
                    if (w <= 0) break
                    off += w
                }
            }
            runCatching { t.stop() }
            runCatching { t.release() }
            if (track === t) track = null
        }
    }

    @Synchronized
    fun stop() {
        playing = false
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        worker = null
    }

    /** 一个循环 0.5 秒：1175Hz 0.16s → 停 0.06 → 1568Hz 0.16s → 停 0.12。响度满，前后 4ms 淡入淡出防爆音。 */
    private fun build(seconds: Double): ShortArray {
        val cycle = 0.5
        val cycles = (seconds / cycle).toInt().coerceAtLeast(1)
        val out = ShortArray((cycle * RATE * cycles).toInt())
        var p = 0
        repeat(cycles) {
            p = beep(out, p, 1175.0, 0.16)
            p += (0.06 * RATE).toInt()
            p = beep(out, p, 1568.0, 0.16)
            p += (0.12 * RATE).toInt()
        }
        return out
    }

    private fun beep(out: ShortArray, start: Int, freq: Double, dur: Double): Int {
        val n = (dur * RATE).toInt()
        val fade = (0.004 * RATE).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx >= out.size) return out.size
            val env = when {
                i < fade -> i.toDouble() / fade
                i > n - fade -> (n - i).toDouble() / fade
                else -> 1.0
            }
            out[idx] = (sin(2 * PI * freq * i / RATE) * AMP * env * Short.MAX_VALUE).toInt().toShort()
        }
        return start + n
    }
}
