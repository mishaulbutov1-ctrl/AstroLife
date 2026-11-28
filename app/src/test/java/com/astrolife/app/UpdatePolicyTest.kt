package com.astrolife.app
import org.junit.Test
import org.junit.Assert.*
class UpdatePolicyTest {
    @Test fun urls() {
        for (u in listOf("https://github.com/path", "https://release-assets.githubusercontent.com/path?q=1", "https://objects.githubusercontent.com/path")) assertTrue(u, UpdatePolicy.permittedUrl(u))
        for (u in listOf("http://github.com/a", "https://github.com.evil.example/a", "https://github.com@evil.example/a", "https://evil@github.com/a", "https://github.com:444/a", "https://github.com/a#x", "file:///a", "https://github.com\\@evil/a")) assertFalse(u, UpdatePolicy.permittedUrl(u))
    }
    @Test fun bounds() {
        val h = "a".repeat(64)
        assertTrue(UpdatePolicy.valid(1001, 200, h)); assertTrue(UpdatePolicy.valid(1, UpdatePolicy.MAX_APK, h))
        for (c in listOf(-1L, 0L, UpdatePolicy.MAX_CODE+1)) assertFalse(UpdatePolicy.valid(c, 200, h))
        for (s in listOf(-1L, 0L, UpdatePolicy.MAX_APK+1)) assertFalse(UpdatePolicy.valid(1001, s, h))
        for (v in listOf("", "A".repeat(64), "g".repeat(64), h+"a")) assertFalse(UpdatePolicy.valid(1001, 200, v))
    }
    @Test fun newerOnly() { assertTrue(UpdatePolicy.newer(1002,1001)); assertFalse(UpdatePolicy.newer(1001,1001)); assertFalse(UpdatePolicy.newer(1000,1001)); assertFalse(UpdatePolicy.newer(Long.MAX_VALUE,1001)) }
    @Test fun signers() { assertTrue(UpdatePolicy.sameSigners(setOf("a"),setOf("a"))); assertFalse(UpdatePolicy.sameSigners(emptySet(),emptySet())); assertFalse(UpdatePolicy.sameSigners(setOf("a"),setOf("b"))); assertFalse(UpdatePolicy.sameSigners(setOf("a"),setOf("a","b"))) }
    @Test fun strictIntegers() {
        assertEquals(1L, UpdatePolicy.exactInteger(1)); assertEquals(1000L, UpdatePolicy.exactInteger(1000L))
        for (v in listOf(null, "1000", 1000.0, 1000.9, true, emptyList<Int>())) assertNull(UpdatePolicy.exactInteger(v))
        assertFalse(UpdatePolicy.newer(0,-1)); assertFalse(UpdatePolicy.newer(1,-1)); assertFalse(UpdatePolicy.newer(-1,-2))
    }
    @Test fun asset() { assertEquals("https://github.com/mishaulbutov1-ctrl/AstroLife/releases/download/build-1001/AstroLife.apk",UpdatePolicy.apkUrl(1001)) }
    @Test fun releaseManifest() {
        val h = "a".repeat(64)
        assertEquals(UpdatePolicy.Release(1010, 1000, h), UpdatePolicy.release(1,"com.astrolife.app","0.3.5",1010,1000,h))
        for (v in listOf(null, 0, 2, "1", 1.0, true)) assertNull(UpdatePolicy.release(v,"com.astrolife.app","0.3.5",1010,1000,h))
        assertNull(UpdatePolicy.release(1,"com.other.app","0.3.5",1010,1000,h))
        assertNull(UpdatePolicy.release(1,"com.astrolife.app","0.3.6",1010,1000,h))
        for (v in listOf(null, "1010", 1010.0, -1, 0, Long.MAX_VALUE)) assertNull(UpdatePolicy.release(1,"com.astrolife.app","0.3.5",v,1000,h))
        assertNull(UpdatePolicy.release(1,"com.astrolife.app","0.3.5",1010,"1000",h))
        assertNull(UpdatePolicy.release(1,"com.astrolife.app","0.3.5",1010,1000,"bad"))
    }
    @Test fun manifestRedirects() {
        assertTrue(UpdatePolicy.manifestUrlAllowed(UpdatePolicy.MANIFEST))
        assertTrue(UpdatePolicy.manifestUrlAllowed(UpdatePolicy.REPO+"/download/build-1010/update.json"))
        assertTrue(UpdatePolicy.manifestUrlAllowed("https://release-assets.githubusercontent.com/file?x=y"))
        for (url in listOf("https://github.com/other/AstroLife/releases/latest/download/update.json", UpdatePolicy.REPO+"/download/build-1010/AstroLife.apk",UpdatePolicy.MANIFEST+"?x=1", "https://evil.example/a", "http://github.com/a", "https://github.com@evil.example/a", "https://github.com.evil.example/a")) assertFalse(url, UpdatePolicy.manifestUrlAllowed(url))
        assertEquals(UpdatePolicy.REPO+"/tag/build-1010", UpdatePolicy.releasePage(1010))
    }
}
