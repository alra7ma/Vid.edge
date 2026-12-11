package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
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
          extractHeader(resp, "LOCATION")?.let { locations.add(it) }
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
    return runCatching {
      val envelope =
        """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:$action xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
      $bodyInner
    </u:$action>
  </s:Body>
</s:Envelope>"""
      val conn =
        (URL(controlUrl).openConnection() as HttpURLConnection).apply {
          requestMethod = "POST"
          connectTimeout = 4_000
          readTimeout = 4_000
          doOutput = true
          setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
          setRequestProperty("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
        }
      conn.outputStream.use { it.write(envelope.toByteArray(Charsets.UTF_8)) }
      val code = conn.responseCode
      conn.disconnect()
      code in 200..299
    }.getOrDefault(false)
  }

  private fun fetchAndParseDevice(locationUrl: String): DlnaDevice? {
    return runCatching {
      val conn =
        (URL(locationUrl).openConnection() as HttpURLConnection).apply {
          connectTimeout = 3_000
          readTimeout = 3_000
        }
      conn.inputStream.use { stream -> parseDeviceDescription(locationUrl, stream) }
    }.getOrNull()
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

  private fun resolveRelativeUrl(baseUrl: String, path: String): String {
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    val base = URL(baseUrl)
    return URL(base, path).toString()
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
