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

data class MavenRangeAssetSpec(
  val fileName: String,
  val aarUrl: String,
  val entryPath: String,
  val sha256: String,
  val approxCompressedBytes: Long,
  val abi: String,
  val targetKind: String,
)

object RuntimePackConfig {
  const val PREFS_NAME = "videhatak_runtime_packs"
  const val KEY_MANIFEST_URL = "manifest_url"
  const val DEFAULT_MANIFEST_URL = ""
  const val MAVEN_PACK_VERSION = "maven-0.18.1"
  private const val MAVEN_LIB_AAR =
    "https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/library/0.18.1/library-0.18.1.aar"
  private const val MAVEN_FFMPEG_AAR =
    "https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/ffmpeg/0.18.1/ffmpeg-0.18.1.aar"

  const val KIND_PYTHON_ZIP = "python_zip"
  const val KIND_YTDLP_BIN = "ytdlp_bin"
  const val KIND_FFMPEG_ZIP = "ffmpeg_zip"

  private val MAVEN_ASSETS: List<MavenRangeAssetSpec> =
    listOf(
      MavenRangeAssetSpec(
        fileName = "python-arm64-v8a.zip",
        aarUrl = MAVEN_LIB_AAR,
        entryPath = "jni/arm64-v8a/libpython.zip.so",
        sha256 = "7edecb6c9bd3a94456168d44911d8aea9f917bedef90c320a29500d92ac3eb62",
        approxCompressedBytes = 14052725L,
        abi = "arm64-v8a",
        targetKind = KIND_PYTHON_ZIP,
      ),
      MavenRangeAssetSpec(
        fileName = "python-armeabi-v7a.zip",
        aarUrl = MAVEN_LIB_AAR,
        entryPath = "jni/armeabi-v7a/libpython.zip.so",
        sha256 = "4d860f1434442c69f128279705806916def2b323d1b43b7fa6ada7dfab0a0571",
        approxCompressedBytes = 12571232L,
        abi = "armeabi-v7a",
        targetKind = KIND_PYTHON_ZIP,
      ),
      MavenRangeAssetSpec(
        fileName = "yt-dlp",
        aarUrl = MAVEN_LIB_AAR,
        entryPath = "res/raw/ytdlp",
        sha256 = "89a0d9058ea9018e380b7771898ff46e393a1986dcd13fef331693c87ce1fca4",
        approxCompressedBytes = 3025002L,
        abi = "all",
        targetKind = KIND_YTDLP_BIN,
      ),
      MavenRangeAssetSpec(
        fileName = "ffmpeg-arm64-v8a.zip",
        aarUrl = MAVEN_FFMPEG_AAR,
        entryPath = "jni/arm64-v8a/libffmpeg.zip.so",
        sha256 = "4664a895283f9f31786be39b0c484c1f96631f02c7c7f9c70a4a4a2da324a092",
        approxCompressedBytes = 35438741L,
        abi = "arm64-v8a",
        targetKind = KIND_FFMPEG_ZIP,
      ),
      MavenRangeAssetSpec(
        fileName = "ffmpeg-armeabi-v7a.zip",
        aarUrl = MAVEN_FFMPEG_AAR,
        entryPath = "jni/armeabi-v7a/libffmpeg.zip.so",
        sha256 = "5b4a436358e28fc0f0788f5f917dcce9d35c0107b7454ca78dda3191e6dc120c",
        approxCompressedBytes = 30317526L,
        abi = "armeabi-v7a",
        targetKind = KIND_FFMPEG_ZIP,
      ),
    )

  fun mavenAssetsFor(id: RuntimePackId, abi: String): List<MavenRangeAssetSpec> {
    val neededKinds =
      when (id) {
        RuntimePackId.YTDLP_PYTHON -> setOf(KIND_PYTHON_ZIP, KIND_YTDLP_BIN)
        RuntimePackId.FFMPEG -> setOf(KIND_FFMPEG_ZIP)
      }
    return neededKinds.mapNotNull { kind ->
      MAVEN_ASSETS.firstOrNull { it.targetKind == kind && (it.abi == abi || it.abi == "all") }
    }
  }
}
