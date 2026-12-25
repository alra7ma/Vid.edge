package com.example.runtime

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

object RuntimePackManager {

  private const val YTDL_PREFS_NAME = "youtubedl-android"
  private const val KEY_PYTHON_LIB_VERSION = "pythonLibVersion"
  private const val KEY_FFMPEG_LIB_VERSION = "ffmpegLibVersion"
  private const val MARKER_FILE = ".pack_ready"

  private val json = Json { ignoreUnknownKeys = true }
  private val activeCalls = ConcurrentHashMap<RuntimePackId, Call>()
  private val httpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .build()
  }

  private val _packStates =
    MutableStateFlow(
      RuntimePackId.entries.associateWith { RuntimePackUiState(id = it) }
    )
  val packStates: StateFlow<Map<RuntimePackId, RuntimePackUiState>> = _packStates.asStateFlow()

  @Volatile private var onPackChangedListener: ((RuntimePackId) -> Unit)? = null

  fun setOnPackChangedListener(listener: ((RuntimePackId) -> Unit)?) {
    onPackChangedListener = listener
  }

  fun primaryAbi(): String {
    val supported = Build.SUPPORTED_ABIS ?: emptyArray()
    return supported.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" } ?: "arm64-v8a"
  }

  fun getManifestUrl(context: Context): String {
    val prefs = context.getSharedPreferences(RuntimePackConfig.PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getString(RuntimePackConfig.KEY_MANIFEST_URL, RuntimePackConfig.DEFAULT_MANIFEST_URL)
      ?.trim()
      ?.takeIf { it.startsWith("https://", ignoreCase = true) }
      ?: RuntimePackConfig.DEFAULT_MANIFEST_URL
  }

  fun setManifestUrl(context: Context, rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isNotEmpty() && !trimmed.startsWith("https://", ignoreCase = true)) return false
    context.getSharedPreferences(RuntimePackConfig.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(RuntimePackConfig.KEY_MANIFEST_URL, trimmed)
      .apply()
    return true
  }

  private fun baseDir(context: Context): File = File(context.noBackupFilesDir, "youtubedl-android")

  private fun pythonDir(context: Context): File = File(baseDir(context), "packages/python")

  private fun ffmpegDir(context: Context): File = File(baseDir(context), "packages/ffmpeg")

  private fun ytdlpDir(context: Context): File = File(baseDir(context), "yt-dlp")

  private fun ytdlpBin(context: Context): File = File(ytdlpDir(context), "yt-dlp")

  private fun markerFile(context: Context, id: RuntimePackId): File =
    File(File(baseDir(context), "pack_markers/${id.storageKey}"), MARKER_FILE)

  private fun expectedZipLengthKey(context: Context, soFileName: String): String =
    File(context.applicationInfo.nativeLibraryDir, soFileName).length().toString()

  fun isPackInstalled(context: Context, id: RuntimePackId): Boolean {
    val marker = markerFile(context, id)
    return when (id) {
      RuntimePackId.YTDLP_PYTHON -> {
        val pyOk = File(pythonDir(context), "usr").exists() || marker.exists()
        val binOk = ytdlpBin(context).let { it.exists() && it.length() > 1024L }
        val libPresent =
          File(context.applicationInfo.nativeLibraryDir, "libpython.zip.so").length() > 0L
        (marker.exists() && binOk && pyOk) || (libPresent && binOk && File(pythonDir(context), "usr").exists())
      }
      RuntimePackId.FFMPEG -> {
        val ffOk =
          File(ffmpegDir(context), "usr/lib").exists() ||
            File(ffmpegDir(context), "usr/bin/ffmpeg").exists()
        val libPresent =
          File(context.applicationInfo.nativeLibraryDir, "libffmpeg.zip.so").length() > 0L
        (marker.exists() && ffOk) || (libPresent && ffOk)
      }
    }
  }

  fun refreshStates(context: Context) {
    val updated =
      RuntimePackId.entries.associateWith { id ->
        val current = _packStates.value[id] ?: RuntimePackUiState(id = id)
        val installed = isPackInstalled(context, id)
        val markerInfo = readMarker(markerFile(context, id))
        val bytes =
          if (installed) {
            markerInfo.first.takeIf { it > 0L } ?: estimateInstalledBytes(context, id)
          } else {
            0L
          }
        current.copy(
          isInstalled = installed,
          installedBytes = bytes,
          installedVersion = if (installed) markerInfo.second else "",
        )
      }
    _packStates.value = updated
  }

  fun cancelDownload(id: RuntimePackId) {
    activeCalls.remove(id)?.cancel()
    _packStates.update { map ->
      val cur = map[id] ?: RuntimePackUiState(id = id)
      map + (id to cur.copy(isDownloading = false, progressFraction = 0f, statusMessageAr = "تم إلغاء التنزيل"))
    }
  }

  suspend fun downloadPack(context: Context, id: RuntimePackId): Result<Unit> =
    withContext(Dispatchers.IO) {
      val appCtx = context.applicationContext
      val current = _packStates.value[id]
      if (current?.isDownloading == true) {
        return@withContext Result.failure(IllegalStateException("التنزيل قيد التشغيل بالفعل"))
      }

      val manifestUrl = getManifestUrl(appCtx)
      val abi = primaryAbi()
      val cacheDir = File(appCtx.cacheDir, "runtime_packs/${id.storageKey}").apply { mkdirs() }

      updateState(id) {
        it.copy(
          isDownloading = true,
          progressFraction = 0f,
          downloadedBytes = 0L,
          totalBytes = 0L,
          statusMessageAr = "جارٍ جلب قائمة الحزم...",
          errorMessageAr = "",
        )
      }

      try {
        val stagedFiles = mutableListOf<Pair<RuntimePackAsset, File>>()
        val resolvedVersion: String
        if (manifestUrl.isBlank()) {
          resolvedVersion = RuntimePackConfig.MAVEN_PACK_VERSION
          val specs = RuntimePackConfig.mavenAssetsFor(id, abi)
          if (specs.isEmpty()) {
            throw IllegalStateException("لم يُعثر على حزمة مناسبة للمعمارية $abi")
          }
          val totalExpected = specs.sumOf { it.approxCompressedBytes }
          var completedBytes = 0L
          for (spec in specs) {
            currentCoroutineContext().ensureActive()
            val tempFile = File(cacheDir, "${spec.fileName}.part")
            updateState(id) {
              it.copy(totalBytes = totalExpected, statusMessageAr = "جارٍ تنزيل ${spec.fileName} من Maven Central...")
            }
            RemoteZipRangeFetcher.downloadEntry(
              client = httpClient,
              url = spec.aarUrl,
              entryPath = spec.entryPath,
              destFile = tempFile,
              registerCall = { call -> activeCalls[id] = call },
            ) { compRead, compTotal ->
              val overall = completedBytes + compRead
              val frac =
                if (totalExpected > 0L) (overall.toFloat() / totalExpected).coerceIn(0f, 0.92f)
                else if (compTotal > 0L) (compRead.toFloat() / compTotal).coerceIn(0f, 0.92f)
                else 0f
              updateState(id) {
                it.copy(downloadedBytes = overall, totalBytes = totalExpected, progressFraction = frac, statusMessageAr = "جارٍ تنزيل ${spec.fileName}...")
              }
            }
            verifyAndStage(id, tempFile, spec.sha256)
            completedBytes += spec.approxCompressedBytes
            stagedFiles.add(
              RuntimePackAsset(spec.fileName, spec.aarUrl, spec.sha256, spec.approxCompressedBytes, spec.abi, spec.targetKind) to tempFile
            )
          }
        } else {
          val manifest = fetchManifest(id, manifestUrl)
          resolvedVersion = manifest.version
          val neededKinds =
            if (id == RuntimePackId.YTDLP_PYTHON) setOf(RuntimePackConfig.KIND_PYTHON_ZIP, RuntimePackConfig.KIND_YTDLP_BIN)
            else setOf(RuntimePackConfig.KIND_FFMPEG_ZIP)
          val assets = neededKinds.map { kind ->
            manifest.assets.firstOrNull { it.targetKind == kind && (it.abi == abi || it.abi == "all") }
              ?: throw IllegalStateException("لم يُعثر على ملف $kind للمعمارية $abi في الإصدار المنشور")
          }
          val totalExpected = assets.sumOf { it.sizeBytes.coerceAtLeast(0L) }
          var completedBytes = 0L
          for (asset in assets) {
            currentCoroutineContext().ensureActive()
            if (!asset.url.startsWith("https://", ignoreCase = true)) {
              throw SecurityException("رابط الحزمة غير آمن (يجب أن يبدأ بـ https://)")
            }
            val tempFile = File(cacheDir, "${asset.fileName}.part")
            downloadFileWithProgress(id, asset, tempFile) { fileBytesRead ->
              val overall = completedBytes + fileBytesRead
              val frac = if (totalExpected > 0L) (overall.toFloat() / totalExpected).coerceIn(0f, 0.92f) else 0f
              updateState(id) {
                it.copy(downloadedBytes = overall, totalBytes = totalExpected, progressFraction = frac, statusMessageAr = "جارٍ تنزيل ${asset.fileName}...")
              }
            }
            verifyAndStage(id, tempFile, asset.sha256)
            completedBytes += tempFile.length()
            stagedFiles.add(asset to tempFile)
          }
        }

        updateState(id) {
          it.copy(progressFraction = 0.95f, statusMessageAr = "جارٍ فك الضغط والتثبيت المحلي...")
        }
        installStagedAssets(appCtx, id, stagedFiles, resolvedVersion)

        val installedBytes = estimateInstalledBytes(appCtx, id)
        writeMarker(markerFile(appCtx, id), installedBytes, resolvedVersion)
        onPackChangedListener?.invoke(id)

        updateState(id) {
          it.copy(
            isInstalled = true,
            installedBytes = installedBytes,
            installedVersion = resolvedVersion,
            isDownloading = false,
            progressFraction = 1f,
            statusMessageAr = "تم التثبيت بنجاح",
            errorMessageAr = "",
          )
        }
        Result.success(Unit)
      } catch (ce: CancellationException) {
        updateState(id) {
          it.copy(isDownloading = false, progressFraction = 0f, statusMessageAr = "تم الإلغاء")
        }
        throw ce
      } catch (err: Throwable) {
        updateState(id) {
          it.copy(
            isDownloading = false,
            progressFraction = 0f,
            statusMessageAr = "",
            errorMessageAr = err.message ?: "تعذّر تنزيل الحزمة",
          )
        }
        Result.failure(err)
      } finally {
        activeCalls.remove(id)
        runCatching { deleteWritable(cacheDir) }
      }
    }

  suspend fun deletePack(context: Context, id: RuntimePackId): Unit =
    withContext(Dispatchers.IO) {
      val appCtx = context.applicationContext
      cancelDownload(id)
      val ytdlPrefs = appCtx.getSharedPreferences(YTDL_PREFS_NAME, Context.MODE_PRIVATE)
      when (id) {
        RuntimePackId.YTDLP_PYTHON -> {
          deleteWritable(pythonDir(appCtx))
          deleteWritable(ytdlpDir(appCtx))
          ytdlPrefs.edit().remove(KEY_PYTHON_LIB_VERSION).apply()
        }
        RuntimePackId.FFMPEG -> {
          deleteWritable(ffmpegDir(appCtx))
          ytdlPrefs.edit().remove(KEY_FFMPEG_LIB_VERSION).apply()
        }
      }
      markerFile(appCtx, id).parentFile?.let { deleteWritable(it) }
      onPackChangedListener?.invoke(id)
      refreshStates(appCtx)
      updateState(id) { it.copy(statusMessageAr = "تم حذف الحزمة وتوفير المساحة", errorMessageAr = "") }
    }

  private fun fetchManifest(id: RuntimePackId, url: String): RuntimePackManifest {
    val req = Request.Builder().url(url).build()
    val call = httpClient.newCall(req)
    activeCalls[id] = call
    call.execute().use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("تعذّر الوصول إلى قائمة الحزم (رمز ${resp.code})")
      }
      val body = resp.body?.string().orEmpty()
      if (body.isBlank()) throw IllegalStateException("ملف قائمة الحزم فارغ")
      return json.decodeFromString(RuntimePackManifest.serializer(), body)
    }
  }

  private fun downloadFileWithProgress(
    id: RuntimePackId,
    asset: RuntimePackAsset,
    dest: File,
    onProgress: (Long) -> Unit,
  ) {
    dest.parentFile?.mkdirs()
    val req = Request.Builder().url(asset.url).build()
    val call = httpClient.newCall(req)
    activeCalls[id] = call
    call.execute().use { resp ->
      if (!resp.isSuccessful) {
        throw IllegalStateException("فشل تنزيل ${asset.fileName} (رمز ${resp.code})")
      }
      val body = resp.body ?: throw IllegalStateException("استجابة التنزيل فارغة")
      val buffer = ByteArray(32 * 1024)
      var total = 0L
      var lastEmit = 0L
      body.byteStream().use { input ->
        FileOutputStream(dest).use { output ->
          while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            total += read
            if (total - lastEmit >= 128 * 1024) {
              lastEmit = total
              onProgress(total)
            }
          }
          output.fd.sync()
        }
      }
      onProgress(total)
    }
  }

  private fun installStagedAssets(
    context: Context,
    id: RuntimePackId,
    staged: List<Pair<RuntimePackAsset, File>>,
    version: String,
  ) {
    val ytdlPrefs = context.getSharedPreferences(YTDL_PREFS_NAME, Context.MODE_PRIVATE)
    for ((asset, file) in staged) {
      when (asset.targetKind) {
        RuntimePackConfig.KIND_PYTHON_ZIP -> {
          val target = pythonDir(context)
          val staging = File(baseDir(context), "packages/.python_staging")
          deleteWritable(staging)
          safeUnzip(file, staging)
          markTreeReadOnly(staging)
          deleteWritable(target)
          target.parentFile?.mkdirs()
          if (!staging.renameTo(target)) {
            staging.copyRecursively(target, overwrite = true)
            deleteWritable(staging)
          }
          ytdlPrefs
            .edit()
            .putString(KEY_PYTHON_LIB_VERSION, expectedZipLengthKey(context, "libpython.zip.so"))
            .apply()
        }
        RuntimePackConfig.KIND_FFMPEG_ZIP -> {
          val target = ffmpegDir(context)
          val staging = File(baseDir(context), "packages/.ffmpeg_staging")
          deleteWritable(staging)
          safeUnzip(file, staging)
          markTreeReadOnly(staging)
          deleteWritable(target)
          target.parentFile?.mkdirs()
          if (!staging.renameTo(target)) {
            staging.copyRecursively(target, overwrite = true)
            deleteWritable(staging)
          }
          ytdlPrefs
            .edit()
            .putString(KEY_FFMPEG_LIB_VERSION, expectedZipLengthKey(context, "libffmpeg.zip.so"))
            .apply()
        }
        RuntimePackConfig.KIND_YTDLP_BIN -> {
          val targetDir = ytdlpDir(context).apply { mkdirs() }
          val targetFile = File(targetDir, "yt-dlp")
          if (targetFile.exists()) targetFile.setWritable(true, true)
          file.copyTo(targetFile, overwrite = true)
          targetFile.setReadable(true, false)
          targetFile.setWritable(false, false)
        }
      }
      file.delete()
    }
    if (id == RuntimePackId.YTDLP_PYTHON && version.isBlank()) {
      // marker keeps fallback version safely
    }
  }

  private fun verifyAndStage(id: RuntimePackId, tempFile: File, expectedSha256: String) {
    updateState(id) { it.copy(statusMessageAr = "جارٍ التحقق من البصمة SHA-256...") }
    val actualSha = computeSha256(tempFile)
    if (!actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
      tempFile.delete()
      throw SecurityException("فشل التحقق من سلامة الملف (عدم تطابق SHA-256)")
    }
  }

  internal fun safeUnzip(zipFile: File, destDir: File) =
    RuntimePackFileUtils.safeUnzip(zipFile, destDir)

  internal fun computeSha256(file: File): String = RuntimePackFileUtils.computeSha256(file)

  private fun markTreeReadOnly(root: File) = RuntimePackFileUtils.markTreeReadOnly(root)

  private fun deleteWritable(root: File) = RuntimePackFileUtils.deleteWritable(root)

  private fun estimateInstalledBytes(context: Context, id: RuntimePackId): Long =
    when (id) {
      RuntimePackId.YTDLP_PYTHON -> folderBytes(pythonDir(context)) + ytdlpBin(context).length()
      RuntimePackId.FFMPEG -> folderBytes(ffmpegDir(context))
    }

  private fun folderBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }

  private fun writeMarker(file: File, bytes: Long, version: String) {
    file.parentFile?.mkdirs()
    file.writeText("$bytes|$version")
  }

  private fun readMarker(file: File): Pair<Long, String> {
    if (!file.exists()) return 0L to ""
    val parts = runCatching { file.readText().trim().split("|") }.getOrDefault(emptyList())
    val bytes = parts.getOrNull(0)?.toLongOrNull() ?: 0L
    val ver = parts.getOrNull(1).orEmpty()
    return bytes to ver
  }

  private fun updateState(id: RuntimePackId, transform: (RuntimePackUiState) -> RuntimePackUiState) {
    _packStates.update { map ->
      val cur = map[id] ?: RuntimePackUiState(id = id)
      map + (id to transform(cur))
    }
  }
}
