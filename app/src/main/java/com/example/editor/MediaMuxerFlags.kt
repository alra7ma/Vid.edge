package com.example.editor

import android.media.MediaCodec
import android.media.MediaExtractor
import android.os.Build

/**
 * Safely maps [MediaExtractor] sample flags to [MediaCodec.BufferInfo] flags without
 * leaking extractor-specific bits such as SAMPLE_FLAG_ENCRYPTED into MediaMuxer.
 */
internal fun mapExtractorFlagsToCodecFlags(sampleFlags: Int): Int {
  var flags = 0
  if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
    flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
  }
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
    (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
  ) {
    flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
  }
  return flags
}
