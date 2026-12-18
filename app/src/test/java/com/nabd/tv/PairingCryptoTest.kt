package com.nabd.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.StandardCharsets

class PairingCryptoTest {
    @Test
    fun browserVectorOpens() {
        // Produced by the page script and checked against Node WebCrypto / JCE.
        val key = ByteArray(32) { (it + 1).toByte() }
        val packed = PairingCrypto.decode(
            "oKGio6SlpqeoqaqrzexFEo_QO2lZZs0YhbhI8COnlSoZTVLCAmmTmCovtUVdtLz7ruqADB1QterDRHNGdd8Toerrn6Y72fDDoURiHIlwlZyIXj6d5-ldcsWjZKy2NPnhGFWJU-8"
        )!!
        val plain = String(PairingCrypto.open(key, packed)!!, StandardCharsets.UTF_8)
        assertEquals("t=xtream&host=http%3A%2F%2Fexample%3A8080&user=alice&pass=s3cret%26x&url=", plain)
        assertEquals("s3cret&x", PairingCrypto.fields(plain)!!["pass"])
    }

    @Test
    fun roundTripAndRejectsTamper() {
        val key = PairingCrypto.randomKey()
        val iv = ByteArray(12) { it.toByte() }
        val plain = "t=m3u&url=http%3A%2F%2Fexample%2Flist.m3u".toByteArray()
        val packed = PairingCrypto.seal(key, iv, plain)
        assertEquals(String(plain), String(PairingCrypto.open(key, packed)!!))
        assertArrayEquals(packed, PairingCrypto.decode(PairingCrypto.encode(packed)))
        packed[packed.size - 1] = (packed[packed.size - 1].toInt() xor 1).toByte()
        assertNull(PairingCrypto.open(key, packed))
        val other = PairingCrypto.randomKey()
        val again = PairingCrypto.seal(key, iv, plain)
        assertNull(PairingCrypto.open(other, again))
    }

    @Test
    fun fieldsRejectUnknownAndDuplicates() {
        assertNull(PairingCrypto.fields("t=xtream&token=nope"))
        assertNull(PairingCrypto.fields("t=xtream&t=m3u"))
        assertNull(PairingCrypto.fields("t=other"))
        assertEquals("m3u", PairingCrypto.fields("t=m3u&url=http%3A%2F%2Fx")!!["t"])
    }
}
