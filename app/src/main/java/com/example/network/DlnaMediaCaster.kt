package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DlnaDevice(
  val udn: String,
  val friendlyName: String,
  val manufacturer: String,
  val avTransportControlUrl: String,
  val locationUrl: String,
)

/**
 * Real SSDP (239.255.255.250:1900) UPnP MediaRenderer discovery and SOAP AVTransport:1
 * casting controller for Smart TVs on the local Wi-Fi network.
 */
object DlnaMediaCaster {

  private const val SSDP_ADDRESS = "239.255.255.250"
  private const val SSDP_PORT = 1900
  private const val MAX_HTTP_RESPONSE_BYTES = 2 * 1024 * 1024

  suspend fun discoverSmartTvs(context: Context, timeoutMs: Int = 3_200): List<DlnaDevice> =
    withContext(Dispatchers.IO) {
      val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
      val multicastLock = wifiManager?.createMulticastLock("videhatak_ssdp")?.apply {
        setReferenceCounted(false)
        runCatching { acquire() }
      }

      val locations = linkedSetOf<String>()
      var socket: DatagramSocket? = null

      try {
        socket =
          DatagramSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(0))
            soTimeout = 700
          }

        val searchTargets =
          listOf(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "urn:schemas-upnp-org:device:MediaRenderer:1",
          )

        val group = InetAddress.getByName(SSDP_ADDRESS)
        for (st in searchTargets) {
          val query =
            "M-SEARCH * HTTP/1.1\r\n" +
              "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
              "MAN: \"ssdp:discover\"\r\n" +
              "MX: 2\r\n" +
              "ST: $st\r\n\r\n"
          val bytes = query.toByteArray(Charsets.UTF_8)
          socket.send(DatagramPacket(bytes, bytes.size, group, SSDP_PORT))
        }

        val deadline = System.currentTimeMillis() + timeoutMs
        val buf = ByteArray(4096)
        while (System.currentTimeMillis() < deadline) {
          val packet = DatagramPacket(buf, buf.size)
          val received =
            runCatching {
              socket.receive(packet)
              true
            }.getOrDefault(false)
          if (!received) continue
          val resp = String(packet.data, 0, packet.length, Charsets.UTF_8)
          extractHeader(resp, "LOCATION")?.let { loc ->
            if (isAllowedLanUrl(loc)) {
              locations.add(loc)
            }
          }
        }
      } catch (_: Exception) {
        // Network unavailable or multicast blocked
      } finally {
        runCatching { socket?.close() }
        runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
      }

      locations.mapNotNull { loc -> fetchAndParseDevice(loc) }.distinctBy { it.avTransportControlUrl }
    }

  suspend fun castVideoUrl(
    device: DlnaDevice,
    streamUrl: String,
    title: String,
  ): Boolean =
    withContext(Dispatchers.IO) {
      val escapedUrl = escapeXml(streamUrl)
      val escapedTitle = escapeXml(title)
      val didlMeta =
        escapeXml(
          "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>$escapedTitle</dc:title>" +
            "<upnp:class>object.item.videoItem</upnp:class>" +
            "<res protocolInfo=\"http-get:*:video/mp4:*\">$escapedUrl</res>" +
            "</item></DIDL-Lite>"
        )

      val setUriOk =
        sendAvTransportSoap(
          controlUrl = device.avTransportControlUrl,
          action = "SetAVTransportURI",
          bodyInner =
            "<InstanceID>0</InstanceID>" +
              "<CurrentURI>$escapedUrl</CurrentURI>" +
              "<CurrentURIMetaData>$didlMeta</CurrentURIMetaData>",
        )
      if (!setUriOk) return@withContext false

      sendAvTransportSoap(
        controlUrl = device.avTransportControlUrl,
        action = "Play",
        bodyInner = "<InstanceID>0</InstanceID><Speed>1</Speed>",
      )
    }

  suspend fun sendTransportCommand(device: DlnaDevice, action: String): Boolean =
    withContext(Dispatchers.IO) {
      val inner =
        if (action == "Play") "<InstanceID>0</InstanceID><Speed>1</Speed>"
        else "<InstanceID>0</InstanceID>"
      sendAvTransportSoap(device.avTransportControlUrl, action, inner)
    }

  private fun sendAvTransportSoap(
    controlUrl: String,
    action: String,
    bodyInner: String,
  ): Boolean {
    val envelope =
      """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:$action xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
      $bodyInner
    </u:$action>
  </s:Body>
</s:Envelope>"""
    val resp =
      executeLocalHttpRequest(
        rawUrl = controlUrl,
        method = "POST",
        headers =
          mapOf(
            "Content-Type" to "text/xml; charset=\"utf-8\"",
            "SOAPACTION" to "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"",
          ),
        bodyBytes = envelope.toByteArray(Charsets.UTF_8),
        timeoutMs = 4_000,
      )
    return resp != null && resp.first in 200..299
  }

  private fun fetchAndParseDevice(locationUrl: String): DlnaDevice? {
    val resp = executeLocalHttpRequest(rawUrl = locationUrl, method = "GET", timeoutMs = 3_000) ?: return null
    if (resp.first !in 200..299 || resp.second.isEmpty()) return null
    return runCatching {
      ByteArrayInputStream(resp.second).use { stream ->
        parseDeviceDescription(locationUrl, stream)
      }
    }.getOrNull()
  }

  internal fun isAllowedLanUrl(rawUrl: String): Boolean {
    val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
    if (!uri.scheme.equals("http", ignoreCase = true)) return false
    val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
    return isAllowedLanHost(host)
  }

  internal fun isAllowedLanHost(host: String): Boolean {
    val cleanHost = host.trim().trimStart('[').trimEnd(']')
    if (cleanHost.isBlank()) return false
    val addresses = runCatching { InetAddress.getAllByName(cleanHost) }.getOrNull() ?: return false
    if (addresses.isEmpty()) return false
    return addresses.all { addr ->
      if (addr.isAnyLocalAddress || addr.isMulticastAddress || addr.isLinkLocalAddress) {
        false
      } else {
        addr.isSiteLocalAddress || addr.isLoopbackAddress || isIpv6Ula(addr)
      }
    }
  }

  private fun isIpv6Ula(addr: InetAddress): Boolean {
    val raw = addr.address
    return raw.size == 16 && (raw[0].toInt() and 0xFE) == 0xFC
  }

  private fun executeLocalHttpRequest(
    rawUrl: String,
    method: String,
    headers: Map<String, String> = emptyMap(),
    bodyBytes: ByteArray? = null,
    timeoutMs: Int = 4_000,
  ): Pair<Int, ByteArray>? {
    if (!isAllowedLanUrl(rawUrl)) return null
    val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
    val host = uri.host?.trimStart('[')?.trimEnd(']') ?: return null
    val port = if (uri.port in 1..65535) uri.port else 80
    val pathWithQuery =
      buildString {
        append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
        if (!uri.rawQuery.isNullOrBlank()) {
          append('?')
          append(uri.rawQuery)
        }
      }
    val hostHeader = if (uri.port in 1..65535) "${uri.host}:${uri.port}" else uri.host

    return runCatching {
      val resolvedAddr = InetAddress.getByName(host)
      Socket().use { socket ->
        socket.connect(InetSocketAddress(resolvedAddr, port), timeoutMs)
        socket.soTimeout = timeoutMs

        val out = socket.getOutputStream()
        val reqBuilder = StringBuilder()
        reqBuilder.append("$method $pathWithQuery HTTP/1.1\r\n")
        reqBuilder.append("Host: $hostHeader\r\n")
        reqBuilder.append("Connection: close\r\n")
        headers.forEach { (k, v) -> reqBuilder.append("$k: $v\r\n") }
        if (bodyBytes != null) {
          reqBuilder.append("Content-Length: ${bodyBytes.size}\r\n")
        }
        reqBuilder.append("\r\n")
        out.write(reqBuilder.toString().toByteArray(Charsets.US_ASCII))
        if (bodyBytes != null) {
          out.write(bodyBytes)
        }
        out.flush()

        val input = BufferedInputStream(socket.getInputStream())
        val statusLine = readAsciiLine(input) ?: return@use null
        val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: return@use null

        val respHeaders = mutableMapOf<String, String>()
        var headerLines = 0
        while (headerLines < 64) {
          val line = readAsciiLine(input) ?: break
          if (line.isEmpty()) break
          headerLines++
          val colon = line.indexOf(':')
          if (colon > 0) {
            respHeaders[line.substring(0, colon).trim().lowercase()] =
              line.substring(colon + 1).trim()
          }
        }

        val isChunked =
          respHeaders["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        val contentLength = respHeaders["content-length"]?.toIntOrNull()
        val body =
          when {
            isChunked -> readChunkedBody(input)
            contentLength != null -> readBoundedBytes(input, contentLength.coerceAtMost(MAX_HTTP_RESPONSE_BYTES))
            else -> readBoundedBytes(input, MAX_HTTP_RESPONSE_BYTES)
          }
        statusCode to body
      }
    }.getOrNull()
  }

  private fun readAsciiLine(input: InputStream): String? {
    val bos = ByteArrayOutputStream()
    var b = input.read()
    if (b == -1) return null
    while (b != -1) {
      if (b == '\n'.code) break
      if (b != '\r'.code && bos.size() < 8192) bos.write(b)
      b = input.read()
    }
    return bos.toString(Charsets.US_ASCII.name())
  }

  private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
    val bos = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var remaining = maxBytes.coerceAtLeast(0)
    while (remaining > 0) {
      val read = input.read(buf, 0, minOf(buf.size, remaining))
      if (read <= 0) break
      bos.write(buf, 0, read)
      remaining -= read
    }
    return bos.toByteArray()
  }

  private fun readChunkedBody(input: InputStream): ByteArray {
    val bos = ByteArrayOutputStream()
    while (bos.size() < MAX_HTTP_RESPONSE_BYTES) {
      val sizeLine = readAsciiLine(input)?.substringBefore(';')?.trim() ?: break
      val chunkSize = sizeLine.toIntOrNull(16) ?: break
      if (chunkSize <= 0) break
      val toRead = minOf(chunkSize, MAX_HTTP_RESPONSE_BYTES - bos.size())
      val chunk = readBoundedBytes(input, toRead)
      bos.write(chunk)
      readAsciiLine(input) // consume trailing CRLF after chunk payload
    }
    return bos.toByteArray()
  }

  fun parseDeviceDescription(locationUrl: String, stream: InputStream): DlnaDevice? {
    val factory =
      DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { isXIncludeAware = false }
        runCatching { isExpandEntityReferences = false }
      }
    val doc = factory.newDocumentBuilder().parse(stream)
    doc.documentElement?.normalize()

    fun firstTagText(tagName: String): String {
      val byAnyNs = doc.getElementsByTagNameNS("*", tagName)
      if (byAnyNs.length > 0) {
        val text = byAnyNs.item(0)?.textContent?.trim().orEmpty()
        if (text.isNotEmpty()) return text
      }
      val direct = doc.getElementsByTagName(tagName)
      return if (direct.length > 0) direct.item(0)?.textContent?.trim().orEmpty() else ""
    }

    val friendlyName = firstTagText("friendlyName")
    val manufacturer = firstTagText("manufacturer")
    val udn = firstTagText("UDN").ifEmpty { locationUrl }

    var foundControlUrl: String? = null
    val serviceNodes =
      doc.getElementsByTagNameNS("*", "service").let { nsList ->
        if (nsList.length > 0) nsList else doc.getElementsByTagName("service")
      }
    for (i in 0 until serviceNodes.length) {
      val serviceNode = serviceNodes.item(i)
      var serviceType = ""
      var controlUrl = ""
      val children = serviceNode.childNodes
      for (j in 0 until children.length) {
        val child = children.item(j)
        val name = child.localName ?: child.nodeName
        when (name) {
          "serviceType" -> serviceType = child.textContent?.trim().orEmpty()
          "controlURL" -> controlUrl = child.textContent?.trim().orEmpty()
        }
      }
      if (serviceType.contains("AVTransport", ignoreCase = true) && controlUrl.isNotEmpty()) {
        foundControlUrl = resolveRelativeUrl(locationUrl, controlUrl)
        break
      }
    }

    val controlUrl = foundControlUrl ?: return null
    return DlnaDevice(
      udn = udn,
      friendlyName = friendlyName.ifEmpty { "Smart TV" },
      manufacturer = manufacturer.ifEmpty { "UPnP Renderer" },
      avTransportControlUrl = controlUrl,
      locationUrl = locationUrl,
    )
  }

  private fun resolveRelativeUrl(baseUrl: String, path: String): String? {
    val resolved =
      runCatching {
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
          URI(path).toString()
        } else {
          URI(baseUrl).resolve(path).toString()
        }
      }.getOrNull() ?: return null
    return if (isAllowedLanUrl(resolved)) resolved else null
  }

  private fun extractHeader(raw: String, headerName: String): String? {
    return raw
      .lines()
      .firstOrNull { it.startsWith("$headerName:", ignoreCase = true) }
      ?.substringAfter(':')
      ?.trim()
  }

  private fun escapeXml(input: String): String =
    input
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;")
}
