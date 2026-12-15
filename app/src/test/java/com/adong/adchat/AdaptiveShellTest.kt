package com.adong.adchat

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class AdaptiveShellTest {
    @Test fun keepsEnoughSpaceForTheTwoPaneEditorAtTheBreakpoint() {
        assertEquals(0.dp, workspaceRailWidth(865.dp, 850.dp, 1f))
        assertEquals(86.dp, workspaceRailWidth(866.dp, 850.dp, 1f))
        assertEquals(0.dp, workspaceRailWidth(866.dp, 850.dp, 1.4f))
        assertEquals(104.dp, workspaceRailWidth(900.dp, 850.dp, 1.4f))
        assertEquals(0.dp, workspaceRailWidth(1100.dp, 420.dp, 1f))
    }

    @Test fun retainsPersonalOrderWithoutRestoringRemovedModesOrDuplicatingTabs() {
        val result = workspaceOrder("Rp,Story,Chat,Projects,Rp,Other")
        assertEquals(listOf(AppPage.Rp, AppPage.Projects, AppPage.Library, AppPage.Draw, AppPage.Media), result)
    }
}
