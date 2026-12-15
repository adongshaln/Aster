package com.adong.adchat.data

import android.content.ClipboardManager
import android.content.Context
import com.adong.adchat.ui.components.safeCopyText
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class ProfileTransferTest {
    private val profile = ApiProfile(
        name = "我的连接", baseUrl = "https://demo:private@service.test:999/v1?key=opaque",
        apiKey = "private-credential", extraHeaders = "Authorization: Bearer credential\nX-Custom: confidential",
        modelsPath = "/api?custom=hidden", chatPath = "https://other:pass@service.test/t#hidden",
        messagesPath = "/v1/messages", imagePath = "/image?token=example", suggestionModel = "fast"
    )

    @Test fun safeExportOmitsHeadersPasswordsQueriesAndFragments() {
        val json = encodeProfiles(listOf(profile), false)
        val item = JSONObject(json).getJSONArray("profiles").getJSONObject(0)
        assertEquals("https://service.test:999/v1", item.getString("baseUrl"))
        assertEquals("/api", item.getString("modelsPath"))
        assertEquals("https://service.test/t", item.getString("chatPath"))
        assertEquals("/image", item.getString("imagePath"))
        assertEquals("", item.getString("apiKey"))
        assertEquals("", item.getString("extraHeaders"))
        assertEquals("fast", item.getString("suggestionModel"))
        listOf("private", "credential", "opaque", "confidential", "hidden", "pass@").forEach { assertFalse(json.contains(it)) }
    }

    @Test fun sensitiveExportNeedsExplicitOptInAndKeepsCustomHeaders() {
        val item = JSONObject(encodeProfiles(listOf(profile), true)).getJSONArray("profiles").getJSONObject(0)
        assertEquals(profile.apiKey, item.getString("apiKey"))
        assertEquals(profile.extraHeaders, item.getString("extraHeaders"))
        assertEquals(profile.baseUrl, item.getString("baseUrl"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ProfilePrivacyTest {
    @get:Rule val keys = TestKeyStore()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("adchat_api_config", Context.MODE_PRIVATE)
    private val profile = ApiProfile(id = "one", name = "测试", baseUrl = "https://service.test", chatModel = "chat",
        apiKey = "sample-credential", extraHeaders = "X-Test: sample-header")
    private val config = AppConfig(listOf(profile), "one", "one")

    @Test fun migratesMixedLegacyJsonAndProtectsHeadersAfterAColdLoad() {
        val store = ConfigStore(context)
        assertTrue(store.save(config))
        val original = JSONObject(prefs.getString("appConfigV2", null)!!)
        original.getJSONArray("profiles").getJSONObject(0).apply {
            remove("secureHeaders")
            put("extraHeaders", profile.extraHeaders)
        }
        prefs.edit().putString("appConfigV2", original.toString()).putString("apiKey", profile.apiKey)
            .putString("extraHeaders", profile.extraHeaders).commit()
        ConfigStore.clearCachesForTesting()
        assertEquals(profile, store.load().chatProfile())
        val stored = prefs.all.toString()
        assertFalse(stored.contains("sample-credential"))
        assertFalse(stored.contains("sample-header"))
        assertTrue(stored.contains("enc:v1:"))
        ConfigStore.clearCachesForTesting()
        assertEquals(profile, ConfigStore(context).load().chatProfile())
    }

    @Test fun undecryptableCredentialsSurviveThemeChangesWithoutFollowingAChangedDestination() {
        val store = ConfigStore(context)
        assertTrue(store.save(config))
        val original = FixtureKeyStore.key
        FixtureKeyStore.key = javax.crypto.KeyGenerator.getInstance("AES").generateKey()
        ConfigStore.clearCachesForTesting()
        val locked = store.load()
        assertEquals("", locked.chatProfile().apiKey)
        assertEquals("", locked.chatProfile().extraHeaders)
        assertEquals(setOf("one"), store.profilesWithUndecryptableKeys())
        assertTrue(store.save(locked.copy(themeMode = THEME_MODE_DARK)))
        FixtureKeyStore.key = original
        ConfigStore.clearCachesForTesting()
        assertEquals(profile, store.load().chatProfile())
        assertTrue(store.profilesWithUndecryptableKeys().isEmpty())

        val before = org.json.JSONArray().put(JSONObject().put("id","one").put("baseUrl","https://a.test").put("apiKey","enc:v1:a:b"))
        val after = org.json.JSONArray().put(JSONObject().put("id","one").put("baseUrl","https://b.test"))
        preserveLockedCredentials(before, after, setOf("one"))
        assertFalse(after.getJSONObject(0).has("apiKey"))
    }

    @Test fun marksConfigurationCopiesSensitive() {
        assertTrue(safeCopyText(context, "Test", "sample", sensitive = true))
        val clip = context.getSystemService(ClipboardManager::class.java)!!.primaryClip!!
        assertEquals(true, clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConfigStorageFailureTest {
    @Test fun failedEncryptionDoesNotReplaceSavedProfilesOrWritePlaintext() {
        val context = RuntimeEnvironment.getApplication()
        val store = ConfigStore(context)
        ConfigStore.clearCachesForTesting()
        val config = store.load()
        assertTrue(store.save(config))
        val prefs = context.getSharedPreferences("adchat_api_config", Context.MODE_PRIVATE)
        val before = prefs.getString("appConfigV2", "")
        val changed = config.copy(profiles = listOf(config.chatProfile().copy(apiKey = "only-in-memory")))
        assertFalse(store.save(changed))
        assertEquals(before, prefs.getString("appConfigV2", ""))
        assertFalse(prefs.all.toString().contains("only-in-memory"))
    }
}
