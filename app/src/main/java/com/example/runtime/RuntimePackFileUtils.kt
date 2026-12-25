package com.example.runtime

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

internal object RuntimePackFileUtils {

  private const val MAX_EXTRACT_BYTES = 500L * 1024L * 1024L

  fun safeUnzip(zipFile: File, destDir: File) {
    destDir.mkdirs()
    val canonicalRoot = destDir.canonicalFile.path + File.separator
    var extractedTotal = 0L
    val buffer = ByteArray(16 * 1024)

    ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        val outFile = File(destDir, entry.name)
        val canonicalOut = outFile.canonicalFile.path
        if (!canonicalOut.startsWith(canonicalRoot) && canonicalOut != destDir.canonicalFile.path) {
          throw SecurityException("تم رفض مسار غير آمن داخل الأرشيف: ${entry.name}")
        }
        if (entry.isDirectory) {
          outFile.mkdirs()
        } else {
          outFile.parentFile?.mkdirs()
          FileOutputStream(outFile).use { fos ->
            while (true) {
              val read = zis.read(buffer)
              if (read == -1) break
              extractedTotal += read
              if (extractedTotal > MAX_EXTRACT_BYTES) {
                throw SecurityException("تجاوز حجم الحزمة بعد الفك الحد المسموح به")
              }
              fos.write(buffer, 0, read)
            }
          }
        }
        zis.closeEntry()
      }
    }
  }

  fun computeSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(32 * 1024)
    FileInputStream(file).use { input ->
      while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        digest.update(buffer, 0, read)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  fun markTreeReadOnly(root: File) {
    root.walkBottomUp().forEach { f ->
      f.setReadable(true, false)
      if (f.isFile) f.setWritable(false, false)
    }
  }

  fun deleteWritable(root: File) {
    if (!root.exists()) return
    root.walkBottomUp().forEach { f ->
      runCatching { f.setWritable(true, true) }
      runCatching { f.delete() }
    }
  }
}
