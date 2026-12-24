package com.example.capture

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build

internal data class ScreenAudioSetup(
  val micRecord: AudioRecord?,
  val internalRecord: AudioRecord?,
  val audioEncoder: MediaCodec?,
)

internal object ScreenRecorderMediaSetup {

  @SuppressLint("MissingPermission")
  fun setupAudioCaptureAndEncoder(
    proj: MediaProjection,
    canMic: Boolean,
    canInternal: Boolean,
  ): ScreenAudioSetup {
    val sr = 44100
    val chMask = AudioFormat.CHANNEL_IN_STEREO
    val minBuf = AudioRecord.getMinBufferSize(sr, chMask, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096) * 2

    val micRecord =
      if (canMic) {
        runCatching {
          AudioRecord(MediaRecorder.AudioSource.MIC, sr, chMask, AudioFormat.ENCODING_PCM_16BIT, minBuf)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
      } else null

    val internalRecord =
      if (canInternal && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
          val playbackCfg =
            AudioPlaybackCaptureConfiguration.Builder(proj)
              .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
              .addMatchingUsage(AudioAttributes.USAGE_GAME)
              .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
              .build()
          AudioRecord.Builder()
            .setAudioFormat(
              AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sr)
                .setChannelMask(chMask)
                .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setAudioPlaybackCaptureConfig(playbackCfg)
            .build()
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
      } else null

    if (micRecord == null && internalRecord == null) {
      return ScreenAudioSetup(null, null, null)
    }

    val aFmt =
      MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
      }
    val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    aEnc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    aEnc.start()
    micRecord?.startRecording()
    internalRecord?.startRecording()
    return ScreenAudioSetup(micRecord, internalRecord, aEnc)
  }

  fun mixStereoPcm(
    micBuf: ShortArray,
    micRead: Int,
    sysBuf: ShortArray,
    sysRead: Int,
    outBytes: ByteArray,
    count: Int,
  ) {
    for (i in 0 until count) {
      val m = if (i < micRead) micBuf[i].toInt() else 0
      val s = if (i < sysRead) sysBuf[i].toInt() else 0
      val mixed = (m + s).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
      outBytes[i * 2] = (mixed and 0xFF).toByte()
      outBytes[i * 2 + 1] = ((mixed ushr 8) and 0xFF).toByte()
    }
  }
}
