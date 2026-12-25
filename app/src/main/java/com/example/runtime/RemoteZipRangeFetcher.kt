package com.example.runtime

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class RemoteZipEntryInfo(
  val name: String,
  val method: Int,
  val compressedSize: Long,
  val uncompressedSize: Long,
  val crc32: Long,
  val localHeaderOffset: Long,
)

internal object RemoteZipRangeFetcher {

  private const val SIG_EOCD = 0x06054b50
  private const val SIG_CD = 0x02014b50
  private const val SIG_LFH = 0x04034b50
  private const val EOCD_TAIL_BYTES = 65536L

  fun downloadEntry(
    client: OkHttpClient,
    url: String,
    entryPath: String,
    destFile: File,
    registerCall: (Call) -> Unit,
    onProgress: (compressedRead: Long, compressedTotal: Long) -> Unit,
  ): RemoteZipEntryInfo {
    val totalLength = queryContentLength(client, url, registerCall)
    val tailStart = (totalLength - EOCD_TAIL_BYTES).coerceAtLeast(0L)
    val tailBytes = fetchRangeBytes(client, url, tailStart, totalLength - 1L, registerCall)
    val (cdOffset, cdSize) = parseEocd(tailBytes)
    val cdBytes = fetchRangeBytes(client, url, cdOffset, cdOffset + cdSize - 1L, registerCall)
    val entry =
      findEntryInCentralDirectory(cdBytes, entryPath)
        ?: throw IllegalStateException("لم يُعثر على $entryPath داخل الأرشيف")

    val lfh =
      fetchRangeBytes(
        client,
        url,
        entry.localHeaderOffset,
        entry.localHeaderOffset + 29L,
        registerCall,
      )
    val lfhBuf = ByteBuffer.wrap(lfh).order(ByteOrder.LITTLE_ENDIAN)
    if (lfhBuf.getInt(0) != SIG_LFH) {
      throw IllegalStateException("ترويسة الملف المحلي غير صالحة")
    }
    val lfhNameLen = lfhBuf.getShort(26).toInt() and 0xFFFF
    val lfhExtraLen = lfhBuf.getShort(28).toInt() and 0xFFFF
    val dataStart = entry.localHeaderOffset + 30L + lfhNameLen + lfhExtraLen
    val dataEnd = dataStart + entry.compressedSize - 1L

    destFile.parentFile?.mkdirs()
    val req =
      Request.Builder()
        .url(url)
        .header("Range", "bytes=$dataStart-$dataEnd")
        .build()
    val call = client.newCall(req)
    registerCall(call)
    call.execute().use { resp ->
      if (resp.code != 206 && !resp.isSuccessful) {
        throw IllegalStateException("فشل تنزيل $entryPath (رمز ${resp.code})")
      }
      val rawStream =
        resp.body?.byteStream() ?: throw IllegalStateException("استجابة التنزيل فارغة")
      val countingStream = CountingInputStream(BufferedInputStream(rawStream, 32 * 1024))
      val decodedStream: InputStream =
        when (entry.method) {
          0 -> countingStream
          8 -> InflaterInputStream(countingStream, Inflater(true), 32 * 1024)
          else -> throw IllegalStateException("طريقة ضغط غير مدعومة: ${entry.method}")
        }

      val crc = CRC32()
      val buf = ByteArray(32 * 1024)
      var lastEmit = 0L
      decodedStream.use { input ->
        FileOutputStream(destFile).use { output ->
          while (true) {
            val read = input.read(buf)
            if (read == -1) break
            output.write(buf, 0, read)
            crc.update(buf, 0, read)
            val compNow = countingStream.bytesRead
            if (compNow - lastEmit >= 128 * 1024) {
              lastEmit = compNow
              onProgress(compNow.coerceAtMost(entry.compressedSize), entry.compressedSize)
            }
          }
          output.fd.sync()
        }
      }
      onProgress(entry.compressedSize, entry.compressedSize)
      if (crc.value != entry.crc32) {
        destFile.delete()
        throw SecurityException("فشل التحقق من CRC-32 للملف $entryPath")
      }
    }
    return entry
  }

  private fun queryContentLength(
    client: OkHttpClient,
    url: String,
    registerCall: (Call) -> Unit,
  ): Long {
    val req = Request.Builder().url(url).header("Range", "bytes=0-0").build()
    val call = client.newCall(req)
    registerCall(call)
    call.execute().use { resp ->
      if (resp.code == 206) {
        val range = resp.header("Content-Range").orEmpty()
        val total = range.substringAfterLast('/', "").trim().toLongOrNull()
        if (total != null && total > 0L) return total
      }
      val len = resp.header("Content-Length")?.toLongOrNull()
      if (resp.isSuccessful && len != null && len > 0L) return len
      throw IllegalStateException("تعذّر قراءة حجم الأرشيف (رمز ${resp.code})")
    }
  }

  private fun fetchRangeBytes(
    client: OkHttpClient,
    url: String,
    start: Long,
    end: Long,
    registerCall: (Call) -> Unit,
  ): ByteArray {
    val req = Request.Builder().url(url).header("Range", "bytes=$start-$end").build()
    val call = client.newCall(req)
    registerCall(call)
    call.execute().use { resp ->
      if (resp.code != 206) {
        throw IllegalStateException("الخادم لا يدعم التنزيل الجزئي HTTP Range (رمز ${resp.code})")
      }
      return resp.body?.bytes() ?: throw IllegalStateException("استجابة جزئية فارغة")
    }
  }

  internal fun parseEocd(tail: ByteArray): Pair<Long, Long> {
    val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
    for (i in tail.size - 22 downTo 0) {
      if (buf.getInt(i) == SIG_EOCD) {
        val cdSize = buf.getInt(i + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = buf.getInt(i + 16).toLong() and 0xFFFFFFFFL
        return cdOffset to cdSize
      }
    }
    throw IllegalStateException("تعذّر العثور على فهرس الأرشيف ZIP")
  }

  internal fun findEntryInCentralDirectory(
    cdBytes: ByteArray,
    targetPath: String,
  ): RemoteZipEntryInfo? {
    val buf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
    var pos = 0
    while (pos + 46 <= cdBytes.size) {
      if (buf.getInt(pos) != SIG_CD) break
      val method = buf.getShort(pos + 10).toInt() and 0xFFFF
      val crc = buf.getInt(pos + 16).toLong() and 0xFFFFFFFFL
      val compSize = buf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
      val uncompSize = buf.getInt(pos + 24).toLong() and 0xFFFFFFFFL
      val nameLen = buf.getShort(pos + 28).toInt() and 0xFFFF
      val extraLen = buf.getShort(pos + 30).toInt() and 0xFFFF
      val commentLen = buf.getShort(pos + 32).toInt() and 0xFFFF
      val lfhOffset = buf.getInt(pos + 42).toLong() and 0xFFFFFFFFL
      val nameStart = pos + 46
      if (nameStart + nameLen > cdBytes.size) break
      val name = String(cdBytes, nameStart, nameLen, Charsets.UTF_8)
      if (name == targetPath) {
        return RemoteZipEntryInfo(
          name = name,
          method = method,
          compressedSize = compSize,
          uncompressedSize = uncompSize,
          crc32 = crc,
          localHeaderOffset = lfhOffset,
        )
      }
      pos = nameStart + nameLen + extraLen + commentLen
    }
    return null
  }

  private class CountingInputStream(private val delegate: InputStream) : InputStream() {
    var bytesRead: Long = 0L
      private set

    override fun read(): Int {
      val b = delegate.read()
      if (b != -1) bytesRead++
      return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
      val n = delegate.read(b, off, len)
      if (n > 0) bytesRead += n
      return n
    }

    override fun close() = delegate.close()
  }
}
