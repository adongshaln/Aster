package com.adong.adchat.ui.clawd

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test

class ClawdStabilityAndRhythmTest {
    private class StubImageBitmap : ImageBitmap {
        override val width: Int = 1
        override val height: Int = 1
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = true
        override fun readPixels(
            buffer: IntArray,
            startX: Int,
            startY: Int,
            width: Int,
            height: Int,
            bufferOffset: Int,
            stride: Int,
        ) = Unit
        override fun prepareToDraw() = Unit
    }
    private val json: String by lazy {
        javaClass.getResourceAsStream("/clawd/clawd_data.json")!!.readBytes().decodeToString()
    }
    private val rigData: RigData by lazy { ClawdLoader.loadRigData(json) }
    private val pileData: PileData by lazy { ClawdLoader.loadPileData(json) }

    private fun newPile(
        saved: Map<String, ClawdPileState.SavedPos>? = mapOf(
            "cowboy" to ClawdPileState.SavedPos(-120, emptyList()),
            "shades" to ClawdPileState.SavedPos(-20, emptyList()),
            "wizard" to ClawdPileState.SavedPos(100, emptyList()),
        ),
        onSave: (Map<String, ClawdPileState.SavedPos>) -> Unit = {},
    ): ClawdPileState {
        var now = 1_000L
        val store = object : ClawdPileState.PositionStore {
            override fun load() = saved
            override fun save(positions: Map<String, ClawdPileState.SavedPos>) = onSave(positions)
        }
        val job = SupervisorJob().apply { cancel() }
        return ClawdPileState(
            data = pileData,
            store = store,
            scope = CoroutineScope(job + Dispatchers.Unconfined),
            clock = { now++ },
        ).also { it.ensureLaid(400) }
    }

    private fun newRuntime(
        pile: ClawdPileState = newPile(),
        clock: () -> Long,
    ): ClawdBigRuntime {
        val job = SupervisorJob().apply { cancel() }
        return ClawdBigRuntime(
            rig = rigData,
            pile = pile,
            scope = CoroutineScope(job + Dispatchers.Unconfined),
            clock = clock,
        )
    }

    @Test
    fun pickingUpBigSeatAndDroppingOntoBigWithin200msNeverCyclesOrOverflows() {
        val pile = newPile()
        pile.setBigGrounded(grounded = true, leftDp = 120.0)
        pile.bigSat("cowboy")
        assertEquals("cowboy", pile.bigSatName)

        // Pick up the seated mini Clawd — must clear bigSatName immediately without waiting for runtime.tick().
        pile.pickUp("cowboy")
        assertNull("bigSatName must be cleared immediately on pickUp", pile.bigSatName)
        assertTrue("bigSeatDirty must remain flagged for runtime.lowerBig()", pile.consumeBigSeatDirty())

        // Drop cowboy directly onto big's head before runtime lowers big: zero cycle, zero StackOverflowError.
        pile.drop("cowboy", 120, "big")
        assertTrue(pile.isOnBig("cowboy"))
        assertEquals(ClawdPileState.BIG_REST, pile.liftOf("cowboy"))
        assertTrue(pile.collisionBodies().isNotEmpty())
        assertTrue(pile.seats().none { it.name == "cowboy" })

        // Even if runtime subsequently tries to sit big on cowboy (which is on big), bigSat refuses the cycle.
        pile.bigSat("cowboy")
        assertNull("bigSat must refuse a mini currently riding big", pile.bigSatName)
        assertEquals(ClawdPileState.BIG_REST, pile.liftOf("cowboy"))
    }

    @Test
    fun dropRefusesBigHeadWhenBigStillSitsOnThatActor() {
        val pile = newPile()
        pile.setBigGrounded(grounded = true, leftDp = 100.0)
        pile.bigSat("cowboy")
        assertEquals("cowboy", pile.bigSatName)

        // Direct drop onto "big" while bigSatName == "cowboy" must refuse creating a 2-cycle.
        pile.drop("cowboy", 100, "big")
        val cowboy = pile.snapshot().first { it.name == "cowboy" }
        assertFalse("cowboy must not sit on big while big sits on cowboy", "big" in cowboy.on)
        assertEquals(0, pile.liftOf("cowboy"))
        assertFalse(pile.isOnBig("cowboy"))
    }

    @Test
    fun persistedTwoCycleAndThreeCycleDataBreakCleanlyInEnsureLaid() {
        var savedAfterTwoCycle: Map<String, ClawdPileState.SavedPos>? = null
        val twoCycle = newPile(
            saved = mapOf(
                "cowboy" to ClawdPileState.SavedPos(-40, listOf("shades")),
                "shades" to ClawdPileState.SavedPos(-40, listOf("cowboy")),
                "wizard" to ClawdPileState.SavedPos(80, emptyList()),
            ),
            onSave = { savedAfterTwoCycle = it },
        )
        assertTrue(twoCycle.isLaid)
        for (actor in twoCycle.snapshot()) {
            assertTrue(twoCycle.liftOf(actor.name) >= 0)
            assertFalse(twoCycle.isOnBig(actor.name))
        }
        assertNotNull("corrupted 2-cycle should persist repaired positions", savedAfterTwoCycle)

        var savedAfterThreeCycle: Map<String, ClawdPileState.SavedPos>? = null
        val threeCycle = newPile(
            saved = mapOf(
                "cowboy" to ClawdPileState.SavedPos(-40, listOf("shades")),
                "shades" to ClawdPileState.SavedPos(0, listOf("wizard")),
                "wizard" to ClawdPileState.SavedPos(40, listOf("cowboy")),
            ),
            onSave = { savedAfterThreeCycle = it },
        )
        assertTrue(threeCycle.isLaid)
        for (actor in threeCycle.snapshot()) {
            assertTrue(threeCycle.liftOf(actor.name) >= 0)
        }
        threeCycle.relayout(320)
        assertNotNull("corrupted 3-cycle should persist repaired positions", savedAfterThreeCycle)
        // Ensure at least one actor in the former 3-cycle is now grounded (no cycle remains).
        assertTrue(threeCycle.snapshot().any { it.on.isEmpty() })
    }

    @Test
    fun a2CancelReleasesHeldStateAndRestoresTouchInteractivity() {
        var clockMs = 5_000L
        val runtime = newRuntime(clock = { clockMs })
        runtime.viewportW = 400.0
        runtime.viewportH = 800.0
        runtime.formRect = ClawdBigRuntime.RectF(16f, 700f, 384f, 760f)
        runtime.chatRect = ClawdBigRuntime.RectF(0f, 0f, 400f, 700f)

        // Start a press+drag with pointer 1, then cancel (simulating coroutine cancellation on drawer/config change).
        runtime.a2Down(350f, 690f, id = 1L)
        assertTrue(runtime.isHeld)
        clockMs += 32L
        runtime.a2Move(280f, 610f, id = 1L)
        assertTrue(runtime.isHeld)

        runtime.a2Cancel(id = 1L)
        assertFalse("a2Cancel must release held lock", runtime.isHeld)

        // A brand-new pointer must be accepted immediately after cancellation.
        clockMs += 32L
        runtime.a2Down(280f, 610f, id = 2L)
        assertTrue("subsequent pointer must work after a2Cancel", runtime.isHeld)

        // Cancelling without drag movement must also cleanly release held.
        runtime.a2Cancel(id = 2L)
        assertFalse(runtime.isHeld)
    }

    @Test
    fun stepWriteRateScalesTiersWithAssistantOutputVelocity() {
        var clockMs = 10_000L
        val runtime = newRuntime(clock = { clockMs })
        runtime.lastAssistantText = ""
        runtime.setGeneration(active = true, hasText = false, outcome = null)
        assertEquals("write", runtime.visualAt(clockMs).clipId)

        // Baseline sample at t=10_100ms with empty text -> quiet -> tier 0 (0.6x)
        clockMs = 10_100L
        runtime.stepWriteRate(clockMs)
        assertEquals(0.6, runtime.currentWriteRate, 1e-6)

        // Moderate streaming burst (~18 chars/sec) -> tier 1 (1.0x)
        clockMs = 11_000L
        runtime.lastAssistantText = "a".repeat(18)
        runtime.stepWriteRate(clockMs)
        assertEquals(1.0, runtime.currentWriteRate, 1e-6)
        assertEquals(1.0, runtime.visualAt(clockMs).rate, 1e-6)

        // Fast streaming burst (>32 chars/sec after hold window) -> tier 2 (1.6x)
        clockMs = 11_900L
        runtime.lastAssistantText = "a".repeat(60)
        runtime.stepWriteRate(clockMs)
        assertEquals(1.6, runtime.currentWriteRate, 1e-6)
        assertEquals(1.6, runtime.visualAt(clockMs).rate, 1e-6)

        // Pause longer than RHYTHM_QUIET_MS (600ms) -> drops back to tier 0 (0.6x)
        clockMs = 12_600L
        runtime.stepWriteRate(clockMs)
        assertEquals(0.6, runtime.currentWriteRate, 1e-6)

        // Settling with explicit "stopped" / "error" outcome plays the matching clip.
        runtime.setGeneration(active = false, hasText = true, outcome = "stopped")
        assertEquals("stopped", runtime.visualAt(clockMs).clipId)
    }

    @Test
    fun viewportShrinkClampsBigClawdBackInsideNewBounds() {
        var clockMs = 2_000L
        val runtime = newRuntime(clock = { clockMs })
        runtime.viewportW = 900.0
        runtime.viewportH = 400.0
        runtime.bandLeftOffset = 840.0
        runtime.formRect = ClawdBigRuntime.RectF(16f, 320f, 884f, 380f)
        runtime.chatRect = ClawdBigRuntime.RectF(0f, 0f, 900f, 320f)
        runtime.x = -700.0

        // Rotate to narrow portrait screen (393dp wide).
        runtime.viewportW = 393.0
        runtime.viewportH = 852.0
        runtime.bandLeftOffset = 335.0
        runtime.formRect = ClawdBigRuntime.RectF(16f, 770f, 377f, 830f)
        runtime.chatRect = ClawdBigRuntime.RectF(0f, 0f, 393f, 770f)
        runtime.onViewportChanged()

        val homeL = 377.0 - 42.0
        assertTrue("big Clawd left edge must stay >= 0 after narrow rotation; x=${runtime.x}", homeL + runtime.x >= -0.01)
    }

    @Test
    fun glowstickCacheRerollPreservesBaseSpriteBitmaps() {
        val stickFrames = findStickFrames(rigData)
        assertTrue("rig must detect glowstick frames", stickFrames.contains("prop" to "stickUp"))
        assertFalse("regular body frame must not be classified as stick frame", stickFrames.contains("body" to "base"))

        val basePal = rigData.pal.mapValues { (_, v) -> ClawdLoader.colorArgb(v) }
        val cache = BigSpriteCache(basePal, stickFrames)

        // Populate both base and stick caches using pure-JVM stub ImageBitmaps.
        val fakeBody: ImageBitmap = StubImageBitmap()
        val fakeStick: ImageBitmap = StubImageBitmap()
        assertSame(fakeBody, cache.getOrCreate("body", PartKey("body", "base", false)) { fakeBody })
        assertSame(fakeStick, cache.getOrCreate("prop", PartKey("propA", "stickUp", false)) { fakeStick })
        assertEquals(1, cache.baseBitmaps.size)
        assertEquals(1, cache.stickBitmaps.size)

        // Rerolling glowstick colors clears ONLY stickBitmaps; baseBitmaps stays intact.
        cache.rerollSticks(0xFF6BE4FF.toInt(), 0xFFFF5C6C.toInt())
        assertEquals("base sprite cache must remain untouched", 1, cache.baseBitmaps.size)
        assertEquals("stick sprite cache must invalidate on color roll", 0, cache.stickBitmaps.size)
        assertEquals(0xFF6BE4FF.toInt(), cache.paletteFor("prop", "stickUp")["G"])
        assertEquals(0xFFFF5C6C.toInt(), cache.paletteFor("prop", "stickUpM")["N"])
    }

    @Test
    fun idleWakeDelaySleepsAcrossQuietIntervalAndStepsExactBlinkBoundaries() {
        // During settle breath (< 2600ms), wake cadence is ~15fps (<= 66ms).
        assertEquals(66L, computeIdleWakeDelayMs(nowMs = 1_000L, idleElapsedMs = 200L))

        // Once settled (>= 2600ms) and outside blink window, sleep all the way to blink start (4000ms).
        assertEquals(3_000L, computeIdleWakeDelayMs(nowMs = 1_000L, idleElapsedMs = 3_000L))

        // Inside blink window (4000..4299ms), step directly to next 100ms eye frame boundary.
        assertEquals(100L, computeIdleWakeDelayMs(nowMs = 4_000L, idleElapsedMs = 5_000L))
        assertEquals(100L, computeIdleWakeDelayMs(nowMs = 4_100L, idleElapsedMs = 5_100L))
        assertEquals(100L, computeIdleWakeDelayMs(nowMs = 4_200L, idleElapsedMs = 5_200L))

        // Immediately after blink ends (4300ms), sleep 4100ms until next blink cycle starts at 8400ms.
        assertEquals(4_100L, computeIdleWakeDelayMs(nowMs = 4_300L, idleElapsedMs = 5_300L))
    }
}
