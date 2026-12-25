package com.nabd.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {
    private val sha = "ab".repeat(32)
    private fun github(digest: String = "sha256:$sha", asset: String = "Trova-IPTV.apk", tag: String = "v2.0.780") = JSONObject(
        """{"tag_name":"$tag","body":"notes","assets":[{"name":"mapping.txt"},
           {"name":"$asset","digest":"$digest","browser_download_url":"https://github.com/o/r/releases/download/$tag/$asset"}]}"""
    )

    @Test fun readsTheReleaseFromGithub() {
        val r = Updater.parseGithub(github())!!
        assertEquals("v2.0.780", r.tag)
        assertEquals(780, r.build)
        assertEquals("https://github.com/o/r/releases/download/v2.0.780/Trova-IPTV.apk", r.apkUrl)
        assertEquals(sha, r.sha256)
    }

    @Test fun aReleaseWithoutAnApkOrAChecksumIsNotOffered() {
        assertNull(Updater.parseGithub(github(asset = "notes.txt")))
        assertNull(Updater.parseGithub(github(digest = "")))
        assertNull(Updater.parseGithub(github(digest = "sha256:xyz")))
        assertNull(Updater.parseGithub(github(tag = "preview")))
        assertNull(Updater.parseGithub(JSONObject("{}")))
    }

    @Test fun readsTheReleaseFromTheUpdateServer() {
        val r = Updater.parseServer(JSONObject("""{"tag":"v2.0.780","version":"2.0.780","downloadUrl":"/api/v1/releases/download","sha256":"$sha"}"""))!!
        assertEquals(780, r.build)
        assertEquals("https://nabdtv-update-server.onrender.com/api/v1/releases/download", r.apkUrl)
        assertNull(Updater.parseServer(JSONObject("""{"tag":"v2.0.780","version":"2.0.780","downloadUrl":"/x"}""")))
    }
}
