package com.adong.adchat.data

import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTransportTest {
    @Test fun certificateExceptionIsOptInAndBoundToOneHttpsOrigin() {
        val profile = ApiProfile(baseUrl = "https://example.test:8443/v1", allowInsecureCertificates = true)
        fun request(url: String) = Request.Builder().url(url).build()
        val own = request("https://example.test:8443/v1/models")
        assertTrue(profile.permitsCertificateException(own))
        assertFalse(profile.copy(allowInsecureCertificates = false).permitsCertificateException(own))
        assertFalse(profile.permitsCertificateException(request("https://example.test/v1/models")))
        assertFalse(profile.permitsCertificateException(request("https://other.example.test:8443/v1/models")))
        assertFalse(profile.permitsCertificateException(request("http://example.test:8443/v1/models")))
    }
}
