package com.adong.adchat.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConfigStoreCacheTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences("adchat_api_config", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        ConfigStore.clearCachesForTesting()
    }

    @Test
    fun loadWithEmptyUndecryptableSetSkipsRedundantPrefsWrite() {
        val store = ConfigStore(context)
        val profile = ApiProfile(
            id = "p-clean",
            name = "Clean API",
            baseUrl = "https://api.example.com",
            apiKey = "",
            chatModel = "gpt-5"
        )
        store.save(AppConfig(profiles = listOf(profile), activeChatProfileId = profile.id, activeImageProfileId = profile.id))

        val writtenKeys = CopyOnWriteArrayList<String>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != null) writtenKeys += key
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        try {
            // Cold load (cache cleared) must not write apiKeyReentryProfileIds when empty set is unchanged.
            ConfigStore.clearCachesForTesting()
            val firstLoad = ConfigStore(context).load()
            assertEquals("Clean API", firstLoad.chatProfile().name)

            // Warm load (cache hit) must also avoid touching SharedPreferences.
            val secondLoad = ConfigStore(context).load()
            assertEquals(firstLoad, secondLoad)

            assertTrue(
                "Expected zero SharedPreferences writes during clean loads, got: $writtenKeys",
                writtenKeys.isEmpty()
            )
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    @Test
    fun externalSharedPreferencesClearInvalidatesDecodedCache() {
        val store = ConfigStore(context)
        val customProfile = ApiProfile(
            id = "custom-p",
            name = "Custom Service",
            baseUrl = "https://custom.example.com",
            chatModel = "custom-model"
        )
        val saved = AppConfig(
            profiles = listOf(customProfile),
            activeChatProfileId = customProfile.id,
            activeImageProfileId = customProfile.id,
            userName = "AsterUser",
            userNamePromptDone = true,
            enterToSend = true
        )
        store.save(saved)
        val rawBeforeClear = prefs.getString("appConfigV2", null)!!
        assertTrue(ConfigStore.hasCachedDecodedJson(rawBeforeClear))
        assertEquals("AsterUser", store.load().userName)

        // Simulate test or external clear of SharedPreferences directly.
        assertTrue(prefs.edit().clear().commit())

        val afterClear = ConfigStore(context).load()
        assertEquals("", afterClear.userName)
        assertFalse(afterClear.enterToSend)
        assertEquals("default", afterClear.chatProfile().id)
    }

    @Test
    fun externalRawJsonEditInvalidatesDecodedCache() {
        val store = ConfigStore(context)
        val profile = ApiProfile(id = "p1", name = "Service A", baseUrl = "https://a.example.com")
        store.save(AppConfig(profiles = listOf(profile), activeChatProfileId = "p1", activeImageProfileId = "p1", userName = "OldName"))
        assertEquals("OldName", store.load().userName)

        val mutated = JSONObject(prefs.getString("appConfigV2", "{}")!!).put("userName", "NewName")
        assertTrue(prefs.edit().putString("appConfigV2", mutated.toString()).commit())

        assertEquals("NewName", store.load().userName)
        assertEquals("NewName", ConfigStore(context).load().userName)
    }

    @Test
    fun synchronousSaveFollowedByImmediateReadIsConsistent() {
        val store = ConfigStore(context)
        val p1 = ApiProfile(id = "sync-1", name = "First", baseUrl = "https://one.example.com", chatModel = "m1")
        val p2 = ApiProfile(id = "sync-2", name = "Second", baseUrl = "https://two.example.com", chatModel = "m2")

        val cfg1 = AppConfig(profiles = listOf(p1), activeChatProfileId = p1.id, activeImageProfileId = p1.id, enterToSend = false)
        store.save(cfg1)
        assertEquals(cfg1, ConfigStore(context).load())

        val cfg2 = cfg1.copy(
            profiles = listOf(p1, p2),
            activeChatProfileId = p2.id,
            enterToSend = true,
            themeMode = THEME_MODE_DARK
        )
        store.save(cfg2)
        val readBack = ConfigStore(context).load()
        assertEquals(cfg2, readBack)
        assertEquals("Second", readBack.chatProfile().name)
        assertTrue(readBack.enterToSend)
    }
}
