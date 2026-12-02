package id.atla5s.fbneo

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

object AudioOut {
    /** [frames] is how many video frames of sound the buffer holds; more absorbs hiccups. */
    fun create(rate: Int, frames: Int = 4): AudioTrack? = try {
        val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val fourFrames = rate / 60 * frames * 4  // stereo, 16 bit
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(minimum, fourFrames))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .takeIf { it.state == AudioTrack.STATE_INITIALIZED }
    } catch (e: RuntimeException) {
        null
    }
}
