package com.adong.adchat.ui.screens

import com.adong.adchat.data.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ConnectionGuideTest {
    @Test fun presetsResetSecretsAndCustomPathsAndPermitKeylessLocalChat() {
        val entry = ConnectionPreset.DeepSeek.fresh("first")
        assertEquals("first", entry.id)
        assertTrue(entry.apiKey.isBlank())
        assertEquals("/models", entry.modelsPath)
        assertTrue(entry.copy(chatModel = "test").needsChatSetup())
        assertFalse(entry.copy(chatModel = "test", apiKey = "sample").needsChatSetup())
        assertEquals(ConnectionPreset.Custom, ConnectionPreset.forUrl("https://api.deepseek.com.example.org/"))
        assertTrue(ConnectionPreset.OpenAI.fresh("first").copy(baseUrl = "https://api.openai.com/v1", chatModel = "test").needsChatSetup())
        val local = ConnectionPreset.Custom.fresh("first").copy(baseUrl = "http://127.0.0.1:5000", chatModel = "demo")
        assertFalse(local.needsChatSetup())
        assertEquals(API_FORMAT_ANTHROPIC, ConnectionPreset.Anthropic.fresh("first").apiFormat)
    }

    @Test fun addressReviewNeverRevealsCredentialsOrConfusesAuthorityWithSubstrings() {
        val original = ApiProfile(baseUrl = "https://service.example", apiKey = "sample")
        assertEquals(emptySet<String>(), original.copy(baseUrl = "https://service.example/v1").newCredentialDestinations(original))
        assertEquals(setOf("http://other.example:9000"),
            original.copy(baseUrl = "http://username:password@other.example:9000/api?token=secret").newCredentialDestinations(original))
        assertEquals(setOf("https://service.example:9000"),
            original.copy(modelsPath = "https://service.example:9000/api").newCredentialDestinations(original))
        assertTrue(original.copy(apiKey = "", baseUrl = "http://localhost:8080").newCredentialDestinations(original).isEmpty())
    }

    @Test fun modelListUsesTheSameAnthropicProtocolAsMessages() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":[{"id":"demo"}]}"""))
            val profile = ConnectionPreset.Anthropic.fresh("test").copy(baseUrl = server.url("/").toString(), apiKey = "sample")
            val models = ApiRepository().fetchModels(profile)
            assertEquals("demo", models.models.single().id)
            val request = server.takeRequest()
            assertEquals("/v1/models", request.path)
            assertEquals(AnthropicMessages.VERSION, request.getHeader("anthropic-version"))
            assertEquals("sample", request.getHeader("x-api-key"))
        }
    }

    @Test fun modelProbeStopsAnUnexpectedCrossOriginRedirectButAllowsInternalRouting() = runBlocking {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/actual"))
                server.enqueue(MockResponse().setBody("""{"data":[{"id":"local"}]}"""))
                val profile = ApiProfile(baseUrl = server.url("/").toString(), extraHeaders = "X-Test: private")
                assertEquals("local", ApiRepository().fetchModels(profile).models.single().id)
                server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", other.url("/different")))
                other.enqueue(MockResponse().setBody("""{"data":[]}"""))
                val result = runCatching { ApiRepository().fetchModels(profile) }
                assertTrue(result.isFailure)
                assertEquals(0, other.requestCount)
            }
        }
    }
}
