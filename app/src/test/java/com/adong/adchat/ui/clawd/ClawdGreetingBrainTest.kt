package com.adong.adchat.ui.clawd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun allScenesSignaturesAndAmbientClipsAcrossAllLooksExistInRealRig() {
        val checkedClips = mutableSetOf<String>()
        for (look in ClawdGreetingLook.ALL) {
            for (hasModel in listOf(false, true)) {
                for (band in -1..4) {
                    for (roll in listOf(-2, 0, 1, 2)) {
                        val scene = ClawdGreetingChoreography.sceneFor(band, roll, hasModel, look)
                        assertTrue("Missing opening clip ${scene.openingClipId} for $look", scene.openingClipId in rig.clips)
                        assertTrue("Empty subtitle for $look", scene.subtitle.isNotBlank())
                        checkedClips += scene.openingClipId
                        scene.followUpClipId?.let { follow ->
                            assertTrue("Missing follow-up clip $follow for $look", follow in rig.clips)
                            checkedClips += follow
                        }
                    }
                    for (ambient in ClawdGreetingChoreography.ambientPool(band, look)) {
                        assertTrue("Missing ambient clip $ambient for $look", ambient in rig.clips)
                        checkedClips += ambient
                    }
                }
            }
            for (fromSwitch in listOf(true, false)) {
                val sig = ClawdGreetingChoreography.signatureReactionFor(look, rig, fromSwitch)
                assertTrue("Missing signature clip ${sig.clipId} for $look", sig.clipId in rig.clips)
                assertTrue("Empty whisper for $look", sig.whisper.isNotBlank())
                checkedClips += sig.clipId
                sig.followUpClipId?.let { follow ->
                    assertTrue("Missing signature follow-up $follow for $look", follow in rig.clips)
                    checkedClips += follow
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
    fun allCostumeOverlaysRenderPixelsAndExtraPosesAcrossIdleAndSignatureMotion() {
        val anchor = ClawdCostumeArt.anchorFor(
            bodyFrame = "stand",
            bodyDx = 0.0,
            bodyDy = 0.0,
            eyesDx = 0.0,
            eyesDy = 0.0,
            rootDx = 0.0,
            rootDy = 0.0,
        )
        val squashAnchor = ClawdCostumeArt.anchorFor("squash", 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        assertTrue("Squash body should lower hat anchor", squashAnchor.headY > anchor.headY)

        for (look in ClawdGreetingLook.ALL) {
            val activeMotion = ClawdSignatureMotion(look = look, progress = 0.35f, phaseSec = 1.2f)
            val idleMotion = ClawdSignatureMotion(look = look, progress = -1f, phaseSec = 4.1f)
            val activePixels = ClawdCostumeArt.overlayPixels(look, anchor, activeMotion, night = false)
            val nightPixels = ClawdCostumeArt.overlayPixels(look, anchor, idleMotion, night = true)
            if (look == ClawdGreetingLook.CLASSIC) {
                assertTrue(activePixels.isEmpty())
            } else {
                assertTrue("Costume $look must draw non-empty pixels", activePixels.size >= 15)
                assertTrue("Costume $look must draw non-empty night pixels", nightPixels.size >= 15)
            }
            val pose = ClawdCostumeArt.extraPoseFor(activeMotion)
            assertTrue("Scale must stay positive for $look", pose.sx > 0.5f && pose.sy > 0.5f)
        }
    }

    @Test
    fun autoLookMatchesTimeOfDayAndManualSelectionCyclesAllLooks() {
        assertEquals(ClawdGreetingLook.SPROUT, ClawdGreetingLook.autoFor(band = 0, roll = 0))
        assertEquals(ClawdGreetingLook.SHADES, ClawdGreetingLook.autoFor(band = 1, roll = 0))
        assertEquals(ClawdGreetingLook.NIGHTCAP, ClawdGreetingLook.autoFor(band = 3, roll = 0))

        val brain = ClawdGreetingBrain(initialBand = 0, initialRoll = 1, hasModel = true)
        brain.syncStartClock(1_000L)
        assertEquals(ClawdGreetingLook.CLASSIC, brain.state.look)
        assertNull(brain.state.pinnedLook)

        val seen = mutableSetOf<ClawdGreetingLook>()
        var now = 2_000L
        repeat(ClawdGreetingLook.ALL.size) {
            val chosen = brain.cycleLook(nowMs = now, rig = rig, step = 1)
            seen += chosen
            assertEquals(chosen, brain.state.look)
            assertEquals(chosen, brain.state.pinnedLook)
            assertTrue("Look switch should trigger signature animation", brain.state.signatureProgressAt(now + 100L) > 0f)
            now += 1_000L
        }
        assertEquals(ClawdGreetingLook.ALL.toSet(), seen)

        // Switching back to null restores automatic time-based look
        brain.selectLook(null, nowMs = now, rig = rig)
        assertNull(brain.state.pinnedLook)
        assertEquals(ClawdGreetingLook.autoFor(0, 1), brain.state.look)
    }

    @Test
    fun lateNightNightcapOpeningWakesOnFirstTapWithNightcapLine() {
        val brain = ClawdGreetingBrain(initialBand = 3, initialRoll = 0, hasModel = true)
        brain.syncStartClock(1_000L)
        assertEquals(ClawdGreetingLook.NIGHTCAP, brain.state.look)
        assertTrue(brain.state.drowsy)
        assertEquals("drowsy", brain.state.clipId)

        val reaction = brain.onTap(nowMs = 2_000L, rig = rig)
        assertEquals("wake", reaction.clipId)
        assertFalse(reaction.cycleGreeting)
        assertFalse(brain.state.drowsy)
        assertTrue(reaction.whisper.contains("睡帽"))
    }

    @Test
    fun shadesTapTriggersSignatureReactionAndRapidTapsEscalateToSulk() {
        val brain = ClawdGreetingBrain(
            initialBand = 1,
            initialRoll = 0,
            hasModel = true,
            initialPinnedLook = ClawdGreetingLook.SHADES,
        )
        brain.syncStartClock(1_000L)
        // Advance past opening clip + followUp into idle
        brain.tick(nowMs = 3_000L, rig = rig, allowAmbient = false)
        brain.tick(nowMs = 6_000L, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)

        val r1 = brain.onTap(6_100L, rig)
        assertTrue("First tap should cycle greeting", r1.cycleGreeting)
        assertTrue("First tap on SHADES should trigger signature motion", r1.triggerSignature)
        assertEquals("spin", r1.clipId)

        val r2 = brain.onTap(6_600L, rig)
        assertTrue(r2.cycleGreeting)
        assertEquals("poke2", r2.clipId)
        assertTrue(r2.whisper.contains("墨镜"))

        val r3 = brain.onTap(7_100L, rig)
        assertFalse(r3.cycleGreeting)
        assertTrue(r3.clipId == "tramp" || r3.clipId == "poke3")

        val r4 = brain.onTap(7_600L, rig)
        assertEquals("glowstick", r4.clipId)
        assertTrue(r4.rerollSticks)
        assertTrue(brain.state.stickRollSeq > 0)

        val r5 = brain.onTap(8_100L, rig)
        assertTrue(r5.sulking)
        assertTrue(brain.state.sulking)
        assertTrue(r5.clipId == "sulk" || r5.clipId == "facepalm")

        val endAt = maxOf(brain.state.clipEndMs, brain.state.signatureEndMs) + 10L
        brain.tick(endAt, rig = rig, allowAmbient = false)
        assertFalse(brain.state.sulking)
        assertNull(brain.state.clipId)
        assertEquals(
            ClawdGreetingChoreography.sceneFor(1, 0, true, ClawdGreetingLook.SHADES).subtitle,
            brain.state.subtitle
        )
    }

    @Test
    fun petTriggersLookSpecificWarmthFollowedByHeart() {
        val brain = ClawdGreetingBrain(
            initialBand = 2,
            initialRoll = 1,
            hasModel = true,
            userName = "阿东",
            initialPinnedLook = ClawdGreetingLook.WIZARD,
        )
        brain.syncStartClock(1_000L)

        val reaction = brain.onPet(2_000L, rig)
        assertEquals("pet", reaction.clipId)
        assertEquals("heart", reaction.followUpClipId)
        assertTrue(reaction.triggerSignature)
        assertNotNull(brain.state.whisper)

        val afterPet = brain.state.clipEndMs + 1L
        brain.tick(afterPet, rig = rig, allowAmbient = false)
        assertEquals("heart", brain.state.clipId)
        assertNull(brain.state.followUpClipId)

        val settledAt = maxOf(brain.state.clipEndMs, brain.state.whisperEndMs, brain.state.signatureEndMs) + 1L
        brain.tick(settledAt, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)
        assertNull(brain.state.whisper)
        assertTrue(brain.state.signatureProgressAt(settledAt) < 0f)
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
    fun ambientIdleScheduleUsesCurrentLookPoolAndRespectsAllowAmbient() {
        val brain = ClawdGreetingBrain(
            initialBand = 1,
            initialRoll = 2,
            hasModel = true,
            initialPinnedLook = ClawdGreetingLook.HEADPHONES,
        )
        brain.syncStartClock(1_000L)
        val afterOpening = brain.state.clipEndMs + 1L
        brain.tick(afterOpening, rig = rig, allowAmbient = true)
        assertNull(brain.state.clipId)

        brain.tick(afterOpening + 60_000L, rig = rig, allowAmbient = false)
        assertNull(brain.state.clipId)

        brain.tick(afterOpening + 60_100L, rig = rig, allowAmbient = true)
        assertNotNull(brain.state.clipId)
        assertTrue(brain.state.clipId in ClawdGreetingChoreography.ambientPool(1, ClawdGreetingLook.HEADPHONES))
        assertNotEquals(-1f, brain.state.signatureProgressAt(afterOpening + 60_200L))
    }

    @Test
    fun lookFromIdRoundTripsAllLooksAndHandlesUnknownGracefully() {
        for (look in ClawdGreetingLook.ALL) {
            assertEquals(look, ClawdGreetingLook.fromId(look.id))
        }
        assertNull(ClawdGreetingLook.fromId(null))
        assertNull(ClawdGreetingLook.fromId("nonexistent"))
    }

    @Test
    fun finishingAnActionTransitionsCleanlyToIdleWithHalfOpenSignatureAndPositiveSleep() {
        val brain = ClawdGreetingBrain(
            initialBand = 0,
            initialRoll = 0,
            hasModel = true,
            initialPinnedLook = ClawdGreetingLook.SPROUT,
        )
        brain.syncStartClock(1_000L)
        val endMs = maxOf(brain.state.clipEndMs, brain.state.signatureEndMs)
        // At exact boundary timestamp, signature must already report inactive (< 0f)
        assertTrue(brain.state.signatureProgressAt(endMs) < 0f)

        val nextWait = brain.tick(endMs, rig = rig, allowAmbient = true)
        assertNull(brain.state.clipId)
        assertTrue("Idle transition must return positive sleep budget", nextWait >= 16L)
        assertTrue(brain.state.signatureProgressAt(endMs) < 0f)

        // Calling tick again at the exact same timestamp must stay idle and still yield a positive sleep wait
        val repeatWait = brain.tick(endMs, rig = rig, allowAmbient = true)
        assertNull(brain.state.clipId)
        assertTrue(repeatWait >= 16L)
    }
}
