package com.nabd.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** Tiny LAN web server: the TV shows a QR, the phone opens the page and sends the login details. */
class PairingServer(private val onReceived: (Map<String, String>) -> Unit) {
    @Volatile private var badRequests = 0
    @Volatile private var server: ServerSocket? = null
    @Volatile private var token = ""
    @Volatile private var expiresAt = 0L
    @Volatile private var key = ByteArray(0)
    /** Set by the first page load. Later requests must come from that phone, so a sniffed path cannot be reused. */
    @Volatile private var clientIp: String? = null
    private val consumed = AtomicBoolean(false)

    private companion object {
        const val PAIRING_TTL_MS = 5 * 60 * 1000L
        const val MAX_BAD_REQUESTS = 5
        const val MAX_BODY_BYTES = 8192
    }

    /** Full address for the QR, including the fragment key. The fragment is not a secret on the TV screen; it must not be sent on the wire. */
    @Volatile var url: String? = null; private set

    private fun newToken(): String = ByteArray(24).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }

    fun start(): String? {
        stop()
        val ip = lanAddress() ?: return null
        token = newToken()
        val fresh = PairingCrypto.randomKey()
        key = fresh
        expiresAt = System.currentTimeMillis() + PAIRING_TTL_MS
        consumed.set(false)
        badRequests = 0
        clientIp = null
        val ss = (8765..8775).firstNotNullOfOrNull { port -> runCatching { ServerSocket(port, 4, InetAddress.getByName(ip)) }.getOrNull() }
            ?: run {
                key.fill(0)
                key = ByteArray(0)
                token = ""
                return null
            }
        ss.soTimeout = 1000
        server = ss
        // The key stays after #. Browsers do not transmit the fragment, so the POST can be ciphertext without putting the key on the network.
        url = "http://$ip:${ss.localPort}/$token#${PairingCrypto.encode(fresh)}"
        Thread {
            while (!ss.isClosed && System.currentTimeMillis() <= expiresAt) {
                val s = try { ss.accept() } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                runCatching { handle(s) }
                runCatching { s.close() }
            }
            if (!ss.isClosed) stop()
        }.apply { isDaemon = true }.start()
        return url
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        url = null
        token = ""
        expiresAt = 0L
        clientIp = null
        key.fill(0)
        key = ByteArray(0)
        consumed.set(true)
    }

    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun readLine(i: InputStream, deadline: Long): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            if (System.currentTimeMillis() > deadline) return null   // a slow client cannot hold the single-threaded server
            val c = i.read()
            if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
            if (b.size() > 4096) return null
            b.write(c)
        }
    }

    private fun tokenOk(path: String): Boolean {
        val expect = "/$token"
        if (token.isEmpty() || path.length != expect.length) return false
        return MessageDigest.isEqual(path.toByteArray(Charsets.ISO_8859_1), expect.toByteArray(Charsets.ISO_8859_1))
    }

    private fun handle(s: Socket) {
        s.soTimeout = 5000
        val deadline = System.currentTimeMillis() + 8000
        val input = s.getInputStream().buffered()
        val first = readLine(input, deadline) ?: return
        val parts = first.split(' ')
        if (parts.size != 3 || parts[2] !in setOf("HTTP/1.0", "HTTP/1.1")) return
        var len = -1
        var host = ""
        var origin: String? = null
        var contentType = ""
        var transferEncoding = ""
        while (true) {
            val h = readLine(input, deadline) ?: return
            if (h.isEmpty()) break
            when {
                h.startsWith("content-length:", ignoreCase = true) -> {
                    if (len != -1) return
                    len = h.substringAfter(':').trim().toIntOrNull() ?: return
                }
                h.startsWith("host:", ignoreCase = true) -> host = h.substringAfter(':').trim()
                h.startsWith("origin:", ignoreCase = true) -> origin = h.substringAfter(':').trim()
                h.startsWith("content-type:", ignoreCase = true) -> contentType = h.substringAfter(':').trim().substringBefore(';').lowercase()
                h.startsWith("transfer-encoding:", ignoreCase = true) -> transferEncoding = h.substringAfter(':').trim().lowercase()
            }
        }
        val path = parts[1].substringBefore('?')
        val out = s.getOutputStream()
        fun send(code: String, body: String) {
            val bytes = body.toByteArray()
            out.write(("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store, max-age=0\r\nPragma: no-cache\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
            out.write(bytes); out.flush()
        }
        fun reject(code: String, body: String) {
            send(code, body)
            if (++badRequests >= MAX_BAD_REQUESTS) stop()
        }
        val expectedHost = "${s.localAddress.hostAddress}:${s.localPort}"
        if (System.currentTimeMillis() > expiresAt || consumed.get()) {
            send("410 Gone", "This pairing link has expired. Generate a new QR code on the TV.")
            return
        }
        if (host.isBlank() || !host.equals(expectedHost, ignoreCase = true) || transferEncoding.isNotBlank()) {
            send("400 Bad Request", "Invalid request")
            return
        }
        if (!tokenOk(path)) {
            reject("404 Not Found", "404")
            return
        }
        val remote = s.inetAddress.hostAddress ?: ""
        when (parts[0]) {
            "POST" -> {
                val pinned = clientIp
                val expectedOrigin = "http://$expectedHost"
                if (pinned.isNullOrBlank() || pinned != remote || origin.isNullOrBlank() || !origin.equals(expectedOrigin, ignoreCase = true)) {
                    reject("403 Forbidden", "Forbidden"); return
                }
                if (contentType != "text/plain" || len !in 1..MAX_BODY_BYTES) {
                    reject("400 Bad Request", "Invalid form"); return
                }
                val buf = ByteArray(len)
                var n = 0
                while (n < len) {
                    if (System.currentTimeMillis() > deadline) return
                    val r = input.read(buf, n, len - n); if (r < 0) break; n += r
                }
                if (n != len || System.currentTimeMillis() > expiresAt) {
                    send("410 Gone", "This pairing link has expired or was already used."); return
                }
                val packed = PairingCrypto.decode(String(buf, Charsets.UTF_8).trim())
                buf.fill(0)
                val plain = packed?.let { PairingCrypto.open(key.copyOf(), it) }
                packed?.fill(0)
                val fields = plain?.let { PairingCrypto.fields(String(it, Charsets.UTF_8)) }
                plain?.fill(0)
                if (fields == null) {
                    reject("400 Bad Request", "Invalid form"); return
                }
                if (!consumed.compareAndSet(false, true)) {
                    send("410 Gone", "This pairing link has expired or was already used."); return
                }
                send("200 OK", page(S(R.string.x_pair_sent_title), "<p>${S(R.string.x_pair_sent_body)}</p>"))
                runCatching { onReceived(fields) }
                stop()
            }
            "GET" -> {
                val pinned = clientIp
                if (pinned != null && pinned != remote) {
                    reject("403 Forbidden", "Forbidden"); return
                }
                // The time to type starts when the phone opens the page, however long the code was already on the TV.
                if (pinned == null) { clientIp = remote; expiresAt = System.currentTimeMillis() + PAIRING_TTL_MS }
                send("200 OK", form())
            }
            else -> reject("405 Method Not Allowed", "Method not allowed")
        }
    }

    private fun page(title: String, body: String) = """<!doctype html><html dir="${if (Lang.rtl) "rtl" else "ltr"}" lang="${Lang.code}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Trova</title>
<style>body{font-family:system-ui,sans-serif;background:#06121f;color:#fff;margin:0;padding:24px}
h1{color:#eaf7ff}input,select{width:100%;box-sizing:border-box;padding:14px;margin:6px 0 14px;border-radius:10px;border:1px solid #2a3b4d;background:#13212f;color:#fff;font-size:16px}
button{width:100%;padding:15px;border:0;border-radius:10px;background:#eaf7ff;color:#06121f;font-size:17px;font-weight:700}
#m{color:#f5c16c;min-height:1.2em}</style></head>
<body><h1>$title</h1>$body</body></html>"""

    private fun form() = page("Trova", """<form method="post" action="#" autocomplete="off" onsubmit="try{send(this.querySelector('button'))}catch(e){}return false">
<label>${S(R.string.x_pair_type)}</label><select name="t" onchange="x(this.value)"><option value="xtream">Xtream Codes</option><option value="m3u">${S(R.string.x_pair_m3u)}</option></select>
<div id="xt"><label>${S(R.string.x_pair_server)}</label><input name="host" placeholder="http://server:port" autocapitalize="none" autocomplete="off">
<label>${S(R.string.x_pair_user)}</label><input name="user" autocapitalize="none" autocomplete="off"><label>${S(R.string.x_pair_pass)}</label><input name="pass" type="password" autocapitalize="none" autocomplete="off"></div>
<div id="m3" style="display:none"><label>${S(R.string.x_pair_m3u)}</label><input name="url" placeholder="http://.../playlist.m3u" autocapitalize="none" autocomplete="off"></div>
<p id="m"></p>
<button type="submit">${S(R.string.x_pair_send)}</button></form>
<script>function x(v){document.getElementById('xt').style.display=v=='xtream'?'block':'none';document.getElementById('m3').style.display=v=='m3u'?'block':'none'}</script>
<script>${PairingScript.js}</script>""")
}

/** Renders [text] as a QR code. */
@Composable
fun QrCode(text: String, size: Dp = 220.dp) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1))
    }
    Canvas(Modifier.size(size).background(Color.White)) {
        val cell = this.size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width)
            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}
