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

    private fun legacyBuiltInPreset() = PromptInjectionDefaults.builtInNyGeminiPreset.let { preset ->
        preset.copy(entries = preset.entries.filterNot { it.id == PromptInjectionDefaults.NY_OUTPUT_LENGTH_ID })
    }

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

    @Test fun legacyBuiltInPresetGetsOneDisabledOutputLengthEntryBeforeOrder() {
        val store = PromptInjectionStore(context)
        val legacy = legacyBuiltInPreset()
        val custom = PromptInjectionEntry(
            id = "custom-depth", name = "Style", content = "保留场景视角。",
            role = "user", position = "in_chat", depth = 3, enabled = false
        )
        val saved = legacy.copy(
            pureMode = false,
            zeroWidthObfuscation = false,
            recentHistoryWindow = 20,
            entries = listOf(custom) + legacy.entries
        )
        store.savePreset(saved)

        val entry = PromptInjectionDefaults.defaultOutputLengthEntry
        val expected = saved.copy(entries = saved.entries.toMutableList().apply {
            add(indexOfFirst { it.id == "ny-order-block" }, entry)
        })
        val migrated = PromptInjectionStore(context).loadPreset()
        assertEquals(expected, migrated)
        assertEquals(saved.enabledCount, migrated.enabledCount)
        assertFalse(migrated.entries.single { it.id == entry.id }.enabled)
        assertEquals(expected, PromptInjectionStore(context).loadPreset())

        store.savePreset(saved)
        assertEquals(saved, PromptInjectionStore(context).loadPreset())
    }

    @Test fun migrationWithoutOrderUsesLastAfterHistoryEntry() {
        val store = PromptInjectionStore(context)
        val legacy = legacyBuiltInPreset()
        val trailing = PromptInjectionEntry(id = "trailing", name = "Style", position = "before_history", content = "保留语气。")
        val saved = legacy.copy(entries = legacy.entries.filterNot { it.id == "ny-order-block" } + trailing)
        store.savePreset(saved)

        assertEquals(
            saved.entries.dropLast(1) + PromptInjectionDefaults.defaultOutputLengthEntry + trailing,
            PromptInjectionStore(context).loadPreset().entries
        )
    }

    @Test fun migrationWithoutOrderOrAfterHistoryAppendsToExistingEntries() {
        val store = PromptInjectionStore(context)
        val legacy = legacyBuiltInPreset()
        val saved = legacy.copy(entries = legacy.entries.filter { it.position == "before_history" })
        store.savePreset(saved)

        assertEquals(saved.entries + PromptInjectionDefaults.defaultOutputLengthEntry, store.loadPreset().entries)
    }

    @Test fun deletingOutputLengthEntryBeforeAnyMigrationPreventsRestorationOnReload() {
        val store = PromptInjectionStore(context)
        val entryId = PromptInjectionDefaults.NY_OUTPUT_LENGTH_ID
        assertTrue(store.loadPreset().entries.any { it.id == entryId })

        val deleted = store.deleteEntry(entryId)
        assertEquals(legacyBuiltInPreset(), deleted)
        val reloaded = PromptInjectionStore(context)
        assertEquals(deleted, reloaded.loadPreset())
        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, reloaded.resetToDefault())
        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, PromptInjectionStore(context).loadPreset())
    }

    @Test fun emptyBuiltInAndNonemptyCustomPresetsDoNotGetAnOutputLengthEntry() {
        val store = PromptInjectionStore(context)
        val legacy = legacyBuiltInPreset()
        val empty = legacy.copy(entries = emptyList(), recentHistoryWindow = 8)
        val custom = preset(listOf(PromptInjectionEntry(id = "style", name = "Style", content = "保留语气。")))

        listOf(empty, custom).forEach { saved ->
            store.savePreset(saved)
            assertEquals(saved, PromptInjectionStore(context).loadPreset())
        }
        store.savePreset(legacy)
        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, store.loadPreset())
    }

    @Test fun editedOutputLengthEntrySurvivesReloadAndResetMarksMigrationComplete() {
        val store = PromptInjectionStore(context)
        val legacy = legacyBuiltInPreset()
        val editedEntry = PromptInjectionDefaults.defaultOutputLengthEntry.copy(
            name = "自定义篇幅", content = "正文写 3200–4100 字，保留第一人称。", enabled = true
        )
        val editedPreset = legacy.copy(entries = legacy.entries + editedEntry)
        store.savePreset(editedPreset)
        assertEquals(editedPreset, PromptInjectionStore(context).loadPreset())

        assertEquals(PromptInjectionDefaults.builtInNyGeminiPreset, store.resetToDefault())
        store.savePreset(legacy)
        assertEquals(legacy, PromptInjectionStore(context).loadPreset())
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
