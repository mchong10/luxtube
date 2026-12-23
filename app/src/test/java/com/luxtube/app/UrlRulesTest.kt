package com.luxtube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlRulesTest {
    @Test
    fun blocksAdHostsAndPaths() {
        assertTrue(UrlRules.isAd("ad.doubleclick.net", "/x"))
        assertTrue(UrlRules.isAd("m.youtube.com", "/pagead/adview"))
        assertTrue(UrlRules.isAd("www.youtube.com", "/api/stats/ads"))
    }

    @Test
    fun leavesVideoTrafficAlone() {
        assertFalse(UrlRules.isAd("rr1---sn-abc.googlevideo.com", "/videoplayback"))
        assertFalse(UrlRules.isAd("m.youtube.com", "/youtubei/v1/player"))
        assertFalse(UrlRules.isAd("notdoubleclick.net", "/"))
    }

    @Test
    fun onlyYouTubeStaysInApp() {
        assertTrue(UrlRules.staysInApp("https", "m.youtube.com"))
        assertTrue(UrlRules.staysInApp("https", "youtu.be"))
        assertFalse(UrlRules.staysInApp("http", "m.youtube.com"))
        assertFalse(UrlRules.staysInApp("https", "youtube.com.example.org"))
        assertTrue(UrlRules.staysInApp("https", "accounts.google.com"))
        assertFalse(UrlRules.staysInApp("https", "mail.google.com"))
    }

    @Test
    fun readsSharedLinksAndIds() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ", UrlRules.sharedLink("Look: https://youtu.be/dQw4w9WgXcQ"))
        assertNull(UrlRules.sharedLink("https://example.org/watch"))
        assertTrue(UrlRules.isVideoId("dQw4w9WgXcQ"))
        assertFalse(UrlRules.isVideoId("../../etc"))
    }
}
