package com.adong.adchat.island

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandStatusTest {
    @Test fun grantsCannotBeConfusedWithALiveWindow() {
        for (runtime in IslandRuntime.entries) {
            assertEquals(IslandStatus.Off, islandStatus(false, true, true, runtime))
            assertEquals(IslandStatus.Overlay, islandStatus(true, false, false, runtime))
            assertEquals(IslandStatus.Notifications, islandStatus(true, true, false, runtime))
        }
        assertEquals(IslandStatus.Blocked, islandStatus(true, true, true, IslandRuntime.Stopped))
        assertEquals(IslandStatus.MissingWindow, islandStatus(true, true, true, IslandRuntime.WindowFailed))
        assertEquals(IslandStatus.Visible, islandStatus(true, true, true, IslandRuntime.Attached))
        assertEquals(IslandStatus.Hidden, islandStatus(true, true, true, IslandRuntime.Hidden))
        assertEquals(IslandStatus.Blocked, islandStatus(true, true, true, IslandRuntime.StartFailed))
    }
}
