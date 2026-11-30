package com.adong.adchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PromptInjectionStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun preset(entries: List<PromptInjectionEntry>) = PromptInjectionPreset(
        id = "custom-style",
        name = "Custom style",
        description = "User preferences",
        builtIn = false,
        pureMode = false,
        zeroWidthObfuscation = false,
        entries = entries
    )

    @Test fun explicitlyEmptyPresetSurvivesReloadWithItsOptions() {
        val saved = preset(emptyList())
        PromptInjectionStore(context).savePreset(saved)

        assertEquals(saved, PromptInjectionStore(context).loadPreset())
    }

    @Test fun deletingLastEntryDoesNotRestoreDefaultsAfterReload() {
        val store = PromptInjectionStore(context)
        val entry = PromptInjectionEntry(id = "style", name = "Style", content = "Use concise wording.")
        store.savePreset(preset(listOf(entry)))
        store.setEnabled(true)

        assertTrue(store.deleteEntry(entry.id).entries.isEmpty())
        val reloaded = PromptInjectionStore(context)
        assertTrue(reloaded.loadPreset().entries.isEmpty())
        assertEquals(0, reloaded.loadPreset().enabledCount)
        assertTrue(reloaded.isEnabled())
    }

    @Test fun disabledEntriesAndMasterSwitchRemainIndependent() {
        val saved = preset(listOf(PromptInjectionEntry(
            id = "style", name = "Style", content = "Use concise wording.", enabled = false
        )))
        val store = PromptInjectionStore(context)
        store.savePreset(saved)
        store.setEnabled(false)

        val reloaded = PromptInjectionStore(context)
        assertEquals(saved, reloaded.loadPreset())
        assertFalse(reloaded.isEnabled())
    }

    @Test fun missingEntriesFieldStillFallsBackToDefaults() {
        context.getSharedPreferences("aster_prompt_injection", 0).edit()
            .putString("injection_preset_v1", "{\"id\":\"incomplete\"}").commit()

        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, PromptInjectionStore(context).loadPreset())
    }

    @Test fun corruptJsonStillFallsBackToDefaults() {
        context.getSharedPreferences("aster_prompt_injection", 0).edit()
            .putString("injection_preset_v1", "{invalid").commit()

        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, PromptInjectionStore(context).loadPreset())
    }

    @Test fun legacyPersistedBuiltInEntriesMigrateOutImagePromptBaitWithoutTouchingCustomEntries() {
        val store = PromptInjectionStore(context)
        val legacyPreset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(
            entries = PromptInjectionDefaults.builtInNyGeminiPreset.entries.map { entry ->
                when (entry.id) {
                    "ny-anti-preach" -> entry.copy(content = PromptInjectionDefaults.LEGACY_NY_ANTI_PREACH)
                    "ny-order-block" -> entry.copy(content = PromptInjectionDefaults.LEGACY_NY_ORDER_BLOCK)
                    else -> entry
                }
            } + PromptInjectionEntry(id = "custom-1", name = "Custom", content = "Keep my custom rule.")
        )
        store.savePreset(legacyPreset)

        val reloaded = PromptInjectionStore(context).loadPreset()
        val orderEntry = reloaded.entries.first { it.id == "ny-order-block" }
        val antiPreachEntry = reloaded.entries.first { it.id == "ny-anti-preach" }
        val customEntry = reloaded.entries.first { it.id == "custom-1" }
        assertEquals(PromptInjectionDefaults.CLEAN_NY_ORDER_BLOCK, orderEntry.content)
        assertEquals(PromptInjectionDefaults.CLEAN_NY_ANTI_PREACH, antiPreachEntry.content)
        assertFalse(orderEntry.content.contains("完整方案与 Tag"))
        assertEquals("Keep my custom rule.", customEntry.content)
    }

    @Test fun reorderDepthModeProfileAndJsonExportImportWorkCleanly() {
        val store = PromptInjectionStore(context)
        val initial = store.resetToDefault()
        val firstId = initial.entries[0].id
        val secondId = initial.entries[1].id

        val moved = store.moveEntry(firstId, +1)
        assertEquals(secondId, moved.entries[0].id)
        assertEquals(firstId, moved.entries[1].id)

        val withInChat = store.addEntry("穿插提醒", "system", "in_chat", "紧扣主线", depth = 4)
        val added = withInChat.entries.last()
        assertEquals("in_chat", added.position)
        assertEquals(4, added.depth)

        val updated = store.updateEntryContent(added.id, "穿插提醒2", "user", "in_chat", "更新内容", newDepth = 99)
        val edited = updated.entries.first { it.id == added.id }
        assertEquals(12, edited.depth) // clamped safely to MAX_INJECTION_DEPTH
        assertEquals("user", edited.role)

        val profiled = store.applyModeProfile(InjectionModeProfile.DirectCompatible)
        assertEquals(InjectionModeProfile.DirectCompatible, profiled.matchingProfile())
        assertFalse(profiled.pureMode)
        assertFalse(profiled.zeroWidthObfuscation)
        assertTrue(profiled.preserveSystemPrompt)

        val exported = store.exportPresetJson()
        store.resetToDefault()
        val imported = store.importPresetJson(exported).getOrThrow()
        assertEquals(profiled.entries.size, imported.entries.size)
        assertEquals(InjectionModeProfile.DirectCompatible, imported.matchingProfile())
        assertEquals(12, imported.entries.first { it.id == added.id }.depth)

        assertTrue(store.importPresetJson("{broken").isFailure)
        assertTrue(store.importPresetJson("").isFailure)
    }
}
