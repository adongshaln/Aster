package com.adong.adchat.ui

import com.adong.adchat.data.WorkspaceMaterial
import com.adong.adchat.data.WorkspaceProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnMaterialSelectionTest {
    private val item = WorkspaceMaterial(id = "ref", name = "本地资料", text = "private-project-text")

    @Test fun explicitOptOutSurvivesSavingDraftAndChangingProjectDefault() {
        val draft = TurnContext().withMaterial(item.id, false)
        val restored = TurnDrafts.decode(TurnDrafts.encode(draft))
        assertEquals(draft, restored)
        for (enabled in listOf(true, false, true)) {
            val project = WorkspaceProject(name = "旅行", materials = listOf(item.copy(enabled = enabled)))
            val selected = project.materials.filter(restored::includesMaterial)
            assertTrue(selected.isEmpty())
            assertFalse(project.contextText(selected.mapTo(hashSetOf()) { it.id }).contains(item.text))
        }
    }

    @Test fun explicitOptInIsAbsoluteForOneTurnAndClearsAfterSend() {
        val off = item.copy(enabled = false)
        val draft = TurnContext().withMaterial(off.id, true)
        val restored = TurnDrafts.decode(TurnDrafts.encode(draft))
        assertTrue(restored.includesMaterial(off))
        assertTrue(restored.includesMaterial(item))
        assertFalse(restored.afterSend().includesMaterial(off))
        assertTrue(restored.afterSend().includesMaterial(item))
    }

    @Test fun ambiguousLegacyToggleMustNotOptInToSending() {
        val legacy = TurnDrafts.decode("""{"documents":[],"excluded":["ref"]}""")
        assertFalse(legacy.includesMaterial(item))
        assertFalse(legacy.includesMaterial(item.copy(enabled = false)))
        assertTrue(legacy.withMaterial(item.id, true).includesMaterial(item.copy(enabled = false)))
        assertTrue(legacy.includesMaterial(item.copy(id = "other")))
    }
}
