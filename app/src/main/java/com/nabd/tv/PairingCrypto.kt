package com.nabd.tv

import java.net.URLDecoder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts the pairing form so a listener on the LAN sees ciphertext, not the provider password.
 * The AES-256 key is carried only in the URL fragment (after #). Browsers never send the fragment,
 * so it does not appear in the GET or the POST. Pure JDK so unit tests can run without Android.
 */
internal object PairingCrypto {
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val MAX_PLAIN = 4096
    private val allowed = setOf("t", "host", "user", "pass", "url")
    private val kinds = setOf("xtream", "m3u")

    fun randomKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

    fun encode(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i + 3 <= data.size) {
            val n = ((data[i].toInt() and 255) shl 16) or ((data[i + 1].toInt() and 255) shl 8) or (data[i + 2].toInt() and 255)
            out.append(alphabet[(n ushr 18) and 63])
            out.append(alphabet[(n ushr 12) and 63])
            out.append(alphabet[(n ushr 6) and 63])
            out.append(alphabet[n and 63])
            i += 3
        }
        when (data.size - i) {
            1 -> {
                val n = (data[i].toInt() and 255) shl 16
                out.append(alphabet[(n ushr 18) and 63])
                out.append(alphabet[(n ushr 12) and 63])
            }
            2 -> {
                val n = ((data[i].toInt() and 255) shl 16) or ((data[i + 1].toInt() and 255) shl 8)
                out.append(alphabet[(n ushr 18) and 63])
                out.append(alphabet[(n ushr 12) and 63])
                out.append(alphabet[(n ushr 6) and 63])
            }
        }
        return out.toString()
    }

    /** Base64url, padding optional. Rejects anything that is not the pairing ciphertext alphabet. */
    fun decode(text: String): ByteArray? {
        val clean = text.trim()
        if (clean.isEmpty() || clean.length > 12000) return null
        val sextets = ByteArray(clean.length)
        var n = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '-' -> 62
                '_' -> 63
                '=' -> continue
                else -> return null
            }
            sextets[n++] = v.toByte()
        }
        if (n == 0 || n % 4 == 1) return null
        val out = ByteArray(n / 4 * 3 + when (n % 4) { 2 -> 1; 3 -> 2; else -> 0 })
        var o = 0
        var i = 0
        while (i + 4 <= n) {
            val v = ((sextets[i].toInt() and 63) shl 18) or ((sextets[i + 1].toInt() and 63) shl 12) or
                ((sextets[i + 2].toInt() and 63) shl 6) or (sextets[i + 3].toInt() and 63)
            out[o++] = (v ushr 16).toByte()
            out[o++] = (v ushr 8).toByte()
            out[o++] = v.toByte()
            i += 4
        }
        if (n - i == 2) {
            val v = ((sextets[i].toInt() and 63) shl 18) or ((sextets[i + 1].toInt() and 63) shl 12)
            out[o] = (v ushr 16).toByte()
        } else if (n - i == 3) {
            val v = ((sextets[i].toInt() and 63) shl 18) or ((sextets[i + 1].toInt() and 63) shl 12) or ((sextets[i + 2].toInt() and 63) shl 6)
            out[o] = (v ushr 16).toByte()
            out[o + 1] = (v ushr 8).toByte()
        }
        return out
    }

    fun seal(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val ct = c.doFinal(plain)
        return ByteArray(iv.size + ct.size).also {
            System.arraycopy(iv, 0, it, 0, iv.size)
            System.arraycopy(ct, 0, it, iv.size, ct.size)
        }
    }

    /** packed is iv (12) || ciphertext || tag (16), the same layout the phone page sends. */
    fun open(key: ByteArray, packed: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES || packed.size < IV_BYTES + TAG_BITS / 8 || packed.size > IV_BYTES + TAG_BITS / 8 + MAX_PLAIN) return null
        return try {
            val iv = packed.copyOfRange(0, IV_BYTES)
            val ct = packed.copyOfRange(IV_BYTES, packed.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            c.doFinal(ct)
        } catch (_: Exception) {
            null
        }
    }

    fun fields(body: String): Map<String, String>? {
        if (body.length > MAX_PLAIN) return null
        val map = LinkedHashMap<String, String>()
        for (part in body.split('&')) {
            if (part.isEmpty()) continue
            if (map.size >= 8) return null
            val kv = part.split('=', limit = 2)
            if (kv.size != 2) return null
            val k = runCatching { URLDecoder.decode(kv[0], "UTF-8") }.getOrNull() ?: return null
            val v = runCatching { URLDecoder.decode(kv[1], "UTF-8") }.getOrNull()?.trim() ?: return null
            if (k !in allowed || k in map || v.length > MAX_PLAIN) return null
            map[k] = v
        }
        if (map["t"] !in kinds) return null
        return map
    }
}
