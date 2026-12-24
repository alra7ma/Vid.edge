package com.example.capture

import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaMuxer

/**
 * Video/audio MediaCodec drain and PCM capture loops backing [ScreenRecorderForegroundService].
 */
internal class ScreenRecorderEncodingLoops(
  private val muxLock: Any,
  private val isRunning: () -> Boolean,
  private val isPaused: () -> Boolean,
  private val pauseOffsetUs: () -> Long,
  private val expectAudioTrack: () -> Boolean,
  private val getMuxer: () -> MediaMuxer?,
  private val isMuxerStarted: () -> Boolean,
  private val setMuxerStarted: (Boolean) -> Unit,
  private val getVideoTrackIndex: () -> Int,
  private val setVideoTrackIndex: (Int) -> Unit,
  private val getAudioTrackIndex: () -> Int,
  private val setAudioTrackIndex: (Int) -> Unit,
) {

  fun drainVideoEncoderLoop(enc: MediaCodec) {
    val info = MediaCodec.BufferInfo()
    var lastPtsUs = -1L

    while (isRunning()) {
      val outIdx = runCatching { enc.dequeueOutputBuffer(info, 12_000L) }.getOrDefault(-1)
      when {
        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          synchronized(muxLock) {
            if (getVideoTrackIndex() < 0) {
              setVideoTrackIndex(getMuxer()?.addTrack(enc.outputFormat) ?: -1)
              tryStartMuxerLocked()
            }
          }
        }
        outIdx >= 0 -> {
          val buf = enc.getOutputBuffer(outIdx)
          if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && !isPaused()) {
            if (waitForMuxerReady()) {
              val adjustedPts = (info.presentationTimeUs - pauseOffsetUs()).coerceAtLeast(lastPtsUs + 1L)
              lastPtsUs = adjustedPts
              info.presentationTimeUs = adjustedPts
              buf.position(info.offset)
              buf.limit(info.offset + info.size)
              synchronized(muxLock) {
                if (isMuxerStarted() && getVideoTrackIndex() >= 0) {
                  runCatching { getMuxer()?.writeSampleData(getVideoTrackIndex(), buf, info) }
                }
              }
            }
          }
          runCatching { enc.releaseOutputBuffer(outIdx, false) }
        }
      }
    }

    runCatching { enc.signalEndOfInputStream() }
    var eosWait = 0
    while (eosWait < 25) {
      val outIdx = runCatching { enc.dequeueOutputBuffer(info, 8_000L) }.getOrDefault(-1)
      if (outIdx >= 0) {
        val buf = enc.getOutputBuffer(outIdx)
        if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
          val adjustedPts = (info.presentationTimeUs - pauseOffsetUs()).coerceAtLeast(lastPtsUs + 1L)
          lastPtsUs = adjustedPts
          info.presentationTimeUs = adjustedPts
          synchronized(muxLock) {
            if (isMuxerStarted() && getVideoTrackIndex() >= 0) {
              runCatching { getMuxer()?.writeSampleData(getVideoTrackIndex(), buf, info) }
            }
          }
        }
        runCatching { enc.releaseOutputBuffer(outIdx, false) }
        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
      } else {
        eosWait++
      }
    }
  }

  fun captureAndEncodeAudioLoop(
    aEnc: MediaCodec,
    micRecord: AudioRecord?,
    internalRecord: AudioRecord?,
  ) {
    val chunkShorts = 2048
    val micBuf = ShortArray(chunkShorts)
    val sysBuf = ShortArray(chunkShorts)
    val mixBytes = ByteArray(chunkShorts * 2)
    val info = MediaCodec.BufferInfo()
    var totalSamplesWritten = 0L
    val sr = 44100L

    while (isRunning()) {
      val rawMicRead = micRecord?.read(micBuf, 0, chunkShorts) ?: 0
      val rawSysRead = internalRecord?.read(sysBuf, 0, chunkShorts) ?: 0
      val micRead = rawMicRead.coerceAtLeast(0)
      val sysRead = rawSysRead.coerceAtLeast(0)
      val n = if (micRead > 0 && sysRead > 0) minOf(micRead, sysRead) else maxOf(micRead, sysRead)
      if (n <= 0) {
        Thread.sleep(10)
        continue
      }
      if (isPaused()) continue

      ScreenRecorderMediaSetup.mixStereoPcm(micBuf, micRead, sysBuf, sysRead, mixBytes, n)

      val inIdx = runCatching { aEnc.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
      if (inIdx >= 0) {
        val inBuf = aEnc.getInputBuffer(inIdx)
        val byteLen = n * 2
        if (inBuf != null && inBuf.remaining() >= byteLen) {
          inBuf.clear()
          inBuf.put(mixBytes, 0, byteLen)
          val ptsUs = (totalSamplesWritten * 1_000_000L) / (sr * 2L)
          totalSamplesWritten += n
          aEnc.queueInputBuffer(inIdx, 0, byteLen, ptsUs, 0)
        }
      }
      drainAudioEncoder(aEnc, info)
    }

    val eosIdx = runCatching { aEnc.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
    if (eosIdx >= 0) {
      aEnc.queueInputBuffer(eosIdx, 0, 0, (totalSamplesWritten * 1_000_000L) / (sr * 2L), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    }
    drainAudioEncoder(aEnc, info)
  }

  private fun drainAudioEncoder(aEnc: MediaCodec, info: MediaCodec.BufferInfo) {
    while (true) {
      val outIdx = runCatching { aEnc.dequeueOutputBuffer(info, 0L) }.getOrDefault(-1)
      when {
        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          synchronized(muxLock) {
            if (getAudioTrackIndex() < 0) {
              setAudioTrackIndex(getMuxer()?.addTrack(aEnc.outputFormat) ?: -1)
              tryStartMuxerLocked()
            }
          }
        }
        outIdx >= 0 -> {
          val buf = aEnc.getOutputBuffer(outIdx)
          if (buf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
            if (waitForMuxerReady()) {
              buf.position(info.offset)
              buf.limit(info.offset + info.size)
              synchronized(muxLock) {
                if (isMuxerStarted() && getAudioTrackIndex() >= 0) {
                  runCatching { getMuxer()?.writeSampleData(getAudioTrackIndex(), buf, info) }
                }
              }
            }
          }
          runCatching { aEnc.releaseOutputBuffer(outIdx, false) }
        }
        else -> break
      }
    }
  }

  private fun tryStartMuxerLocked() {
    if (isMuxerStarted()) return
    val videoReady = getVideoTrackIndex() >= 0
    val audioReady = !expectAudioTrack() || getAudioTrackIndex() >= 0
    if (videoReady && audioReady) {
      getMuxer()?.start()
      setMuxerStarted(true)
    }
  }

  private fun waitForMuxerReady(): Boolean {
    if (isMuxerStarted()) return true
    val deadline = System.currentTimeMillis() + 800L
    while (!isMuxerStarted() && isRunning() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10)
    }
    return isMuxerStarted()
  }
}
