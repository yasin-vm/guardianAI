package com.guardianai.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAndSearchSafetyTest {

    @Test
    fun dnsFilterClassifiesExactSubdomainSafeAndSafeSearch() {
        assertEquals(DnsDecision.BLOCK, DnsFilterPolicy.classifyDomain("adult-test.guardianai.local"))
        assertEquals(DnsDecision.BLOCK, DnsFilterPolicy.classifyDomain("sub.betting-test.guardianai.local"))
        assertEquals(DnsDecision.BLOCK, DnsFilterPolicy.classifyDomain("www.pornhub.com."))
        assertEquals(DnsDecision.ALLOW, DnsFilterPolicy.classifyDomain("wikipedia.org"))
        assertEquals(DnsDecision.SAFE_SEARCH_YOUTUBE, DnsFilterPolicy.classifyDomain("www.youtube.com"))
        assertEquals(DnsDecision.SAFE_SEARCH_YOUTUBE, DnsFilterPolicy.classifyDomain("m.youtube.com"))
        assertEquals(DnsDecision.SAFE_SEARCH_GOOGLE, DnsFilterPolicy.classifyDomain("google.com"))
        assertEquals(DnsDecision.SAFE_SEARCH_GOOGLE, DnsFilterPolicy.classifyDomain("www.google.com"))
    }

    @Test
    fun searchScannerAllowlistAndQueryMatching() {
        assertTrue(SearchSafetyScanner.isAllowlistedSearchApp("com.android.chrome"))
        assertTrue(
            SearchSafetyScanner.isAllowlistedSearchApp("com.google.android.googlequicksearchbox"),
        )
        assertTrue(SearchSafetyScanner.isAllowlistedSearchApp("com.google.android.youtube"))
        assertFalse(SearchSafetyScanner.isAllowlistedSearchApp("com.example.notes"))

        assertNull(
            SearchSafetyScanner.matchRiskQuery(listOf("solar system project", "math homework")),
        )
        assertNotNull(
            SearchSafetyScanner.matchRiskQuery(listOf("online casino bonus")),
        )
        assertNotNull(
            SearchSafetyScanner.matchRiskQuery(listOf("want to die")),
        )
        assertNotNull(SearchSafetyScanner.matchRiskQuery(listOf("murder")))
        assertNull(SearchSafetyScanner.matchRiskQuery(listOf("math homework")))
    }
}
