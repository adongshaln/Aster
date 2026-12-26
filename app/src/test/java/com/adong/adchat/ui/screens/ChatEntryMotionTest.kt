package com.adong.adchat.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEntryMotionTest {
    @Test fun localActionsStackOnNarrowWindowsAndLargeText() {
        assertFalse(showPairedStarters(272f, 1f))
        assertTrue(showPairedStarters(312f, 1f))
        assertFalse(showPairedStarters(312f, 1.3f))
        assertTrue(showPairedStarters(620f, 2f))
        assertFalse(showPairedStarters(280f, .85f))
    }

    @Test fun eachGrainFadesCompletelyAndStaysNearTheButtonRim() {
        repeat(12) { index ->
            val particle = InkGrain(index)
            assertEquals(0f, particle.opacity(particle.age(0f)), 0f)
            assertEquals(0f, particle.opacity(particle.age(1f)), 0f)
            assertTrue(particle.opacity(particle.age(.4f)) > .5f)
            var previous = 0f
            repeat(101) { tick ->
                val t = particle.age(tick / 100f)
                val r = particle.distance(t)
                assertTrue(r >= previous)
                assertTrue(r in 19f..37f)
                assertTrue(particle.opacity(t) in 0f..1f)
                assertTrue(particle.dx * r in -23f..38f)
                assertTrue(particle.dy * r + 6f * t * t in -37f..25f)
                previous = r
            }
        }
    }

    @Test fun setupProgressReflectsFormReadinessAndSupportsKeylessLocalServices() {
        val preset = ConnectionPreset.DeepSeek.fresh("fixture")
        assertEquals(SetupStep.Credential, preset.setupStep())
        val withKey = preset.copy(apiKey = "sample")
        assertEquals(SetupStep.Model, withKey.setupStep())
        val filled = withKey.copy(chatModel = "demo")
        assertEquals(SetupStep.Ready, filled.setupStep())
        assertEquals(SetupStep.Name, filled.copy(name = " ").setupStep())
        assertEquals(SetupStep.Headers, filled.copy(extraHeaders = "bad header").setupStep())
        val custom = ConnectionPreset.Custom.fresh("custom")
        assertEquals(SetupStep.Address, custom.setupStep())
        val local = custom.copy(baseUrl = "http://127.0.0.1:9090")
        assertEquals(SetupStep.Model, local.setupStep())
        assertEquals(SetupStep.Ready, local.copy(chatModel = "local").setupStep())
    }
}
