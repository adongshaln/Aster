package com.adong.adchat.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ThemeFamilyConfigTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    private val profile = ApiProfile(id = "p1", name = "Service A", baseUrl = "https://a.example.com")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences("adchat_api_config", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        ConfigStore.clearCachesForTesting()
    }

    private fun baseConfig(family: String = THEME_FAMILY_PAPER, mode: String = THEME_MODE_ASTER) = AppConfig(
        profiles = listOf(profile),
        activeChatProfileId = profile.id,
        activeImageProfileId = profile.id,
        themeMode = mode,
        themeFamily = family
    )

    @Test
    fun newConfigsDefaultToPaper() {
        assertEquals(THEME_FAMILY_PAPER, baseConfig().themeFamily)
    }

    @Test
    fun liquidFamilyRoundTrips() {
        ConfigStore(context).save(baseConfig(family = THEME_FAMILY_LIQUID))
        ConfigStore.clearCachesForTesting()
        assertEquals(THEME_FAMILY_LIQUID, ConfigStore(context).load().themeFamily)
    }

    @Test
    fun familyIsIndependentOfAppearance() {
        ConfigStore(context).save(baseConfig(family = THEME_FAMILY_LIQUID, mode = THEME_MODE_DARK))
        ConfigStore.clearCachesForTesting()
        val loaded = ConfigStore(context).load()
        assertEquals(THEME_FAMILY_LIQUID, loaded.themeFamily)
        assertEquals(THEME_MODE_DARK, loaded.themeMode)
    }

    @Test
    fun missingFamilyDecodesAsPaper() {
        prefs.edit().putString("appConfigV2", JSONObject().put("themeMode", THEME_MODE_DARK).toString()).commit()
        ConfigStore.clearCachesForTesting()
        val loaded = ConfigStore(context).load()
        assertEquals(THEME_FAMILY_PAPER, loaded.themeFamily)
        assertEquals(THEME_MODE_DARK, loaded.themeMode)
    }

    @Test
    fun unknownFamilyFallsBackToPaper() {
        prefs.edit().putString("appConfigV2", JSONObject().put("themeFamily", "glass").toString()).commit()
        ConfigStore.clearCachesForTesting()
        assertEquals(THEME_FAMILY_PAPER, ConfigStore(context).load().themeFamily)
    }
}
