package com.adong.adchat.ui.screens

import com.adong.adchat.data.ApiModel
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.ModelContextLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEditorLogicTest {

    @Test fun syncMetadataUpdatesDoNotTriggerProfileDirtyState() {
        val initial = ApiProfile(
            id = "p1",
            name = "主服务",
            baseUrl = "https://api.example.com",
            apiKey = "sk-test",
            chatModel = "gpt-5",
            cachedModels = emptyList(),
            lastLatencyMs = null
        )
        val afterTestSync = initial.copy(
            cachedModels = listOf(ApiModel("gpt-5", "openai"), ApiModel("gpt-image-1", "openai")),
            lastLatencyMs = 142L
        )

        assertFalse(hasEditableProfileChanges(afterTestSync, initial))
    }

    @Test fun revertingEditedFieldAfterCacheClearIsNotDirty() {
        val initial = ApiProfile(
            id = "p1",
            name = "主服务",
            baseUrl = "https://api.example.com",
            cachedModels = listOf(ApiModel("gpt-5")),
            lastLatencyMs = 88L
        )
        // Editing baseUrl clears cachedModels and lastLatencyMs; typing the original URL back should be clean.
        val reverted = initial.copy(baseUrl = "https://api.example.com", cachedModels = emptyList(), lastLatencyMs = null)

        assertFalse(hasEditableProfileChanges(reverted, initial))
    }

    @Test fun changingEditableFieldsTriggersDirtyState() {
        val initial = ApiProfile(
            id = "p1",
            name = "主服务",
            baseUrl = "https://api.example.com",
            apiKey = "sk-test",
            chatModel = "gpt-5"
        )

        assertTrue(hasEditableProfileChanges(initial.copy(name = "新名称"), initial))
        assertTrue(hasEditableProfileChanges(initial.copy(name = ""), initial))
        assertTrue(hasEditableProfileChanges(initial.copy(baseUrl = "https://api2.example.com"), initial))
        assertTrue(hasEditableProfileChanges(initial.copy(apiKey = "sk-other"), initial))
        assertTrue(hasEditableProfileChanges(initial.copy(chatModel = "claude-sonnet-4"), initial))
        assertTrue(hasEditableProfileChanges(initial.copy(webSearchEnabled = true), initial))
    }

    @Test fun profileDraftUsesOpaqueSavedStateAndRemainsAvailableAcrossRotation() {
        val original = ApiProfile(
            id = "prof-42",
            name = "自定义网关",
            baseUrl = "https://gw.example.com",
            apiKey = "sk-secret",
            chatModel = "claude-sonnet-4",
            imageModel = "nai-diffusion-4",
            extraHeaders = "X-Org: aster",
            webSearchEnabled = true,
            modelContexts = mapOf("claude-sonnet-4" to ModelContextLimits(200_000, 16_000))
        )
        val drafts = ProfileDrafts()
        val encoded = drafts.store(original)
        assertFalse(encoded.contains(original.apiKey))
        assertFalse(encoded.contains(original.baseUrl))
        assertFalse(encoded.contains(original.extraHeaders))
        val decoded = drafts.restore(encoded)

        assertNotNull(decoded)
        assertFalse(hasEditableProfileChanges(decoded!!, original))
        assertEquals(original.id, decoded.id)
        assertEquals(original.modelContexts, decoded.modelContexts)
        assertNull(ProfileDrafts().restore(encoded))
        drafts.discard(original.id)
        assertNull(drafts.restore(encoded))
    }

    @Test fun connectionSetupSupportsLocalServersAndCustomAuthentication() {
        val profile = ApiProfile(chatModel = "demo", baseUrl = "https://api.openai.com/")
        assertTrue(profile.needsChatSetup())
        assertFalse(profile.copy(extraHeaders = "Authorization: test").needsChatSetup())
        assertFalse(profile.copy(apiKey = "example").needsChatSetup())
        assertFalse(profile.copy(baseUrl = "http://localhost:8800").needsChatSetup())
        assertTrue(profile.copy(baseUrl = "localhost").needsChatSetup())
        assertTrue(profile.copy(baseUrl = "http://localhost", chatModel = "").needsChatSetup())
    }

    @Test fun billingRateInputValidationRejectsNegativeAndNonNumericValues() {
        assertTrue(isValidBillingRateInput(""))
        assertTrue(isValidBillingRateInput("   "))
        assertTrue(isValidBillingRateInput("0"))
        assertTrue(isValidBillingRateInput("12.5"))
        assertTrue(isValidBillingRateInput("0.0025"))

        assertFalse(isValidBillingRateInput("-1"))
        assertFalse(isValidBillingRateInput("-0.01"))
        assertFalse(isValidBillingRateInput("abc"))
        assertFalse(isValidBillingRateInput("1.2.3"))
        assertFalse(isValidBillingRateInput("NaN"))
        assertFalse(isValidBillingRateInput("Infinity"))
    }
}
