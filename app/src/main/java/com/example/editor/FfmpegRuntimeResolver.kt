package com.example.editor

import android.content.Context
import com.example.download.YoutubeDlExtractorService
import com.example.runtime.RuntimePackId
import com.example.runtime.RuntimePackManager
import java.io.File

/**
 * Unified FFmpeg binary & dynamic library path resolver backed by the on-demand
 * `youtubedl-android` FFmpeg runtime pack, eliminating duplicate process setup across engines.
 */
object FfmpegRuntimeResolver {

  fun findExecutable(context: Context, initializeIfNeeded: Boolean = true): File? {
    if (!RuntimePackManager.isPackInstalled(context, RuntimePackId.FFMPEG)) {
      return null
    }
    if (initializeIfNeeded) {
      YoutubeDlExtractorService.ensureFfmpegInitialized(context)
    }
    return listOf(
      File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so"),
      File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
      File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"),
    ).firstOrNull { it.exists() && it.canExecute() }
  }

  fun buildLibraryPath(context: Context): String =
    listOf(
      File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
      File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath,
      context.applicationInfo.nativeLibraryDir,
    ).joinToString(":")

  fun runCommand(
    context: Context,
    args: List<String>,
    outputFile: File,
    initializeIfNeeded: Boolean = true,
  ): Boolean {
    val bin = findExecutable(context, initializeIfNeeded) ?: return false
    return runCatching {
      val cmd = ArrayList<String>(args.size + 1)
      cmd.add(bin.absolutePath)
      cmd.addAll(args)
      val pb = ProcessBuilder(cmd)
      pb.environment()["LD_LIBRARY_PATH"] = buildLibraryPath(context)
      pb.redirectErrorStream(true)
      val proc = pb.start()
      proc.inputStream.bufferedReader().readText()
      proc.waitFor() == 0 && outputFile.exists() && outputFile.length() > 0L
    }.getOrDefault(false)
  }
}
