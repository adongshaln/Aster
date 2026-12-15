package com.adong.adchat.data

import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTransportTest {
    @Test fun customAuthorityIsOptInAndBoundToOneHttpsOrigin() {
        val trust = ServerTrust("https://example.test:8443", "fixture")
        val profile = ApiProfile(baseUrl = "https://example.test:8443/v1", serverTrust = trust)
        fun request(url: String) = Request.Builder().url(url).build()
        val own = request("https://example.test:8443/v1/models")
        assertTrue(profile.trustFor(own) == trust)
        assertTrue(profile.copy(baseUrl = "https://moved.test").trustFor(own) == null)
        assertTrue(profile.copy(baseUrl = "https://secret@example.test:8443").trustFor(own) == null)
        assertTrue(profile.copy(serverTrust = null).trustFor(own) == null)
        assertTrue(profile.trustFor(request("https://example.test/v1/models")) == null)
        assertTrue(profile.trustFor(request("https://other.example.test:8443/v1/models")) == null)
        assertTrue(profile.trustFor(request("http://example.test:8443/v1/models")) == null)
    }
}
