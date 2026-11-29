package com.adong.adchat.ui.clawd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClawdGreetingBrainTest {
    private val rig: RigData by lazy {
        val json = javaClass.getResourceAsStream("/clawd/clawd_data.json")!!.readBytes().decodeToString()
        ClawdLoader.loadRigData(json)
    }

    @Test
    fun allScenesAndAmbientClipsExistInRealRigAndSampleCleanly() {
        val checkedClips = mutableSetOf<String>()
        for (hasModel in listOf(false, true)) {
            for (band in -2..5) {
                for (roll in listOf(-3, -1, 0, 1, 2, 7)) {
                    val scene = ClawdGreetingChoreography.sceneFor(band, roll, hasModel)
                    assertTrue("Missing opening clip ${scene.openingClipId}", scene.openingClipId in rig.clips)
                    assertTrue("Empty subtitle for band=$band roll=$roll", scene.subtitle.isNotBlank())
                    checkedClips += scene.openingClipId
                    scene.followUpClipId?.let { follow ->
                        assertTrue("Missing follow-up clip $follow", follow in rig.clips)
                        checkedClips += follow
                    }
                }
                for (ambient in ClawdGreetingChoreography.ambientPool(band)) {
                    assertTrue("Missing ambient clip $ambient", ambient in rig.clips)
                    checkedClips += ambient
                }
            }
        }
        // Sample start, midpoint, and end of every referenced clip to verify zero runtime exceptions
        for (clipId in checkedClips) {
            val clip = rig.clips.getValue(clipId)
            for (t in listOf(0, clip.dur / 2, clip.dur)) {
                val st = ClawdSampler.sampleState(rig, clip, t)
                assertTrue("Sampled parts should not be empty for $clipId@$t", st.parts.isNotEmpty())
                ClawdSampler.flexAt(clip, t)
            }
        }
    }

    @Test
    fun lateNightDrowsyOpeningWakesOnFirstTapWithoutSulking() {
        val brain = ClawdGreetingBrain(initialBand = 3, initialRoll = 0, hasModel = true)
        brain.syncStartClock(1_000L)
        assertTrue(brain.state.drowsy)
        assertEquals("drowsy", brain.state.clipId)

        val reaction = brain.onTap(nowMs = 2_000L, rig = rig)
        assertEquals("wake", reaction.clipId)
        assertFalse(reaction.cycleGreeting)
        assertFalse(brain.state.drowsy)
        assertNotNull(brain.state.whisper)
        assertTrue(reaction.clipId in rig.clips)
    }

    @Test
    fun rapidTapsEscalateThroughFivePersonalityTiersAndRecoverAfterSulk() {
        val brain = ClawdGreetingBrain(initialBand = 0, initialRoll = 0, hasModel = true)
        brain.syncStartClock(1_000L)
        // Advance past opening clip into idle
        brain.tick(nowMs = 5_000L, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)

        val r1 = brain.onTap(5_100L, rig)
        assertTrue("First tap should cycle greeting", r1.cycleGreeting)
        assertFalse(r1.sulking)

        val r2 = brain.onTap(5_600L, rig)
        assertTrue("Second tap should cycle greeting", r2.cycleGreeting)
        assertEquals("poke2", r2.clipId)

        val r3 = brain.onTap(6_100L, rig)
        assertFalse(r3.cycleGreeting)
        assertTrue(r3.clipId == "tramp" || r3.clipId == "poke3")

        val r4 = brain.onTap(6_600L, rig)
        assertEquals("glowstick", r4.clipId)
        assertTrue(r4.rerollSticks)
        assertTrue(brain.state.stickRollSeq > 0)

        val r5 = brain.onTap(7_100L, rig)
        assertTrue(r5.sulking)
        assertTrue(brain.state.sulking)
        assertTrue(r5.clipId == "sulk" || r5.clipId == "facepalm")

        // After sulk finishes, brain calms back down and restores scene subtitle
        val endAt = brain.state.clipEndMs + 10L
        brain.tick(endAt, rig = rig, allowAmbient = false)
        assertFalse(brain.state.sulking)
        assertNull(brain.state.clipId)
        assertEquals(
            ClawdGreetingChoreography.sceneFor(0, 0, true).subtitle,
            brain.state.subtitle
        )
    }

    @Test
    fun petTriggersPetFollowedByHeartAndOptionalUserNameWarmth() {
        val brain = ClawdGreetingBrain(initialBand = 2, initialRoll = 1, hasModel = true, userName = "阿东")
        brain.syncStartClock(1_000L)

        val reaction = brain.onPet(2_000L, rig)
        assertEquals("pet", reaction.clipId)
        assertEquals("heart", reaction.followUpClipId)
        assertNotNull(brain.state.whisper)

        // Advance past pet duration -> transitions seamlessly into heart follow-up
        val afterPet = brain.state.clipEndMs + 1L
        brain.tick(afterPet, rig = rig, allowAmbient = false)
        assertEquals("heart", brain.state.clipId)
        assertNull(brain.state.followUpClipId)

        // Advance past heart + whisper -> settles back to quiet idle
        val settledAt = maxOf(brain.state.clipEndMs, brain.state.whisperEndMs) + 1L
        brain.tick(settledAt, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)
        assertNull(brain.state.whisper)
    }

    @Test
    fun draftPunctuationAndStartersTriggerExpressiveResponses() {
        val brain = ClawdGreetingBrain(initialBand = 1, initialRoll = 0, hasModel = true)
        brain.syncStartClock(1_000L)

        brain.onDraftChanged("为什么天空是蓝色的？", 2_000L, rig)
        assertEquals("tilt", brain.state.clipId)
        assertEquals("untilt", brain.state.followUpClipId)

        brain.onDraftChanged("太棒了！", 3_000L, rig)
        assertEquals("wow", brain.state.clipId)

        brain.onStarterSelected("写点什么", 4_000L, rig)
        assertEquals("letter", brain.state.clipId)

        brain.onStarterSelected("一起想想", 5_000L, rig)
        assertEquals("tilt", brain.state.clipId)
    }

    @Test
    fun ambientIdleScheduleFiresValidClipWhenAllowedAndStaysQuietWhenDisallowed() {
        val brain = ClawdGreetingBrain(initialBand = 1, initialRoll = 2, hasModel = true)
        brain.syncStartClock(1_000L)
        // Finish opening clip
        val afterOpening = brain.state.clipEndMs + 1L
        brain.tick(afterOpening, rig = rig, allowAmbient = true)
        assertNull(brain.state.clipId)

        // Disallowing ambient (e.g. compact keyboard open) keeps idle calm
        brain.tick(afterOpening + 60_000L, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)

        // Allowing ambient triggers an in-band clip from ambientPool
        brain.tick(afterOpening + 60_100L, rig = rig, allowAmbient = true)
        assertNotNull(brain.state.clipId)
        assertTrue(brain.state.clipId in ClawdGreetingChoreography.ambientPool(1))
        assertTrue(brain.state.clipId in rig.clips)
    }

    @Test
    fun unconfiguredModelPromptsConnectionOnTap() {
        val brain = ClawdGreetingBrain(initialBand = 0, initialRoll = 0, hasModel = false)
        brain.syncStartClock(1_000L)
        assertEquals("point", brain.state.clipId)

        val tap = brain.onTap(2_000L, rig)
        assertEquals("point", tap.clipId)
        assertFalse(tap.cycleGreeting)
        assertTrue(tap.whisper.contains("模型"))
    }
}
