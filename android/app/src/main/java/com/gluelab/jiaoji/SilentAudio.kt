package com.gluelab.jiaoji

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * 静音循环播放（USAGE_MEDIA 的一段 1 秒全零 PCM，MODE_STATIC 循环）。
 *
 * 作用和 dsh-Go 的 SilentBackgroundAudio 一样：系统把这当成「正在播放音频」，
 * ColorOS 等国产 ROM 的「应用速冻 / 后台冻结」就不会冻结这个进程，
 * 提醒服务和到点响铃在后台才能照常工作。
 */
object SilentAudio {
    private var track: AudioTrack? = null

    @Synchronized
    fun start(): Boolean {
        if (track != null) return true
        val rate = 16_000
        var candidate: AudioTrack? = null
        return try {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(rate * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            candidate = t
            t.write(ShortArray(rate), 0, rate)
            t.setLoopPoints(0, rate, -1)
            t.play()
            track = t
            true
        } catch (e: Exception) {
            runCatching { candidate?.release() }
            false
        }
    }

    @Synchronized
    fun stop() {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
    }
}
