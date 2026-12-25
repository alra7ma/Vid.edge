package com.example.runtime

import kotlinx.serialization.Serializable

enum class RuntimePackId(
  val storageKey: String,
  val titleAr: String,
  val descriptionAr: String,
  val approxSizeLabel: String,
) {
  YTDLP_PYTHON(
    storageKey = "ytdlp_python",
    titleAr = "محرك Python و yt-dlp",
    descriptionAr = "مطلوب فقط لاستخراج وتحميل الروابط من المنصات (مثل YouTube وغيره)",
    approxSizeLabel = "~16.5 MB",
  ),
  FFMPEG(
    storageKey = "ffmpeg",
    titleAr = "محرك FFmpeg المتقدم",
    descriptionAr = "مطلوب فقط للترميز المتقدم ودمج الصوت/الفيديو وبعض الفلاتر خارج Media3",
    approxSizeLabel = "~33.8 MB",
  ),
}

@Serializable
data class RuntimePackAsset(
  val fileName: String,
  val url: String,
  val sha256: String,
  val sizeBytes: Long,
  val abi: String,
  val targetKind: String,
)

@Serializable
data class RuntimePackManifest(
  val version: String = "1",
  val assets: List<RuntimePackAsset> = emptyList(),
)

data class RuntimePackUiState(
  val id: RuntimePackId,
  val isInstalled: Boolean = false,
  val installedBytes: Long = 0L,
  val installedVersion: String = "",
  val isDownloading: Boolean = false,
  val progressFraction: Float = 0f,
  val downloadedBytes: Long = 0L,
  val totalBytes: Long = 0L,
  val statusMessageAr: String = "",
  val errorMessageAr: String = "",
)

object RuntimePackConfig {
  const val PREFS_NAME = "videhatak_runtime_packs"
  const val KEY_MANIFEST_URL = "manifest_url"
  const val DEFAULT_MANIFEST_URL =
    "https://github.com/alra7ma/Vid.edge/releases/download/runtime-packs-v1/manifest.json"
  const val KIND_PYTHON_ZIP = "python_zip"
  const val KIND_YTDLP_BIN = "ytdlp_bin"
  const val KIND_FFMPEG_ZIP = "ffmpeg_zip"
}
