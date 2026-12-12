package com.adong.adchat.ui.clawd

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test

class ClawdReducedMotionTest {
    private val json by lazy {
        javaClass.getResourceAsStream("/clawd/clawd_data.json")!!.bufferedReader().use { it.readText() }
    }
    private var reduced = true
    private var now = 5_000L
    private var saves = 0
    // No coroutine or frame clock can finish a throw on behalf of these assertions.
    private val scope = CoroutineScope(SupervisorJob().apply { cancel() } + Dispatchers.Unconfined)
    private val pile by lazy {
        ClawdPileState(ClawdLoader.loadPileData(json), object : ClawdPileState.PositionStore {
            override fun load(): Map<String, ClawdPileState.SavedPos>? = null
            override fun save(positions: Map<String, ClawdPileState.SavedPos>) { saves++ }
        }, scope, isReducedMotion = { reduced }, clock = { now }).also { it.ensureLaid(400) }
    }

    @Test fun smallMascotCanBeMovedAndSavedWithoutAFlight() {
        pile.pickUp("wizard")
        pile.throwAt("wizard", 80.0, -130.0, 8.0, 50.0, pile::drop)
        assertFalse(pile.hasFlights)
        val actor = pile.snapshot().single { it.name == "wizard" }
        assertEquals(ClawdPileState.Mode.SIT, actor.mode)
        assertEquals(PilePose.CROUCH, actor.pose)
        assertEquals(0L, actor.squashAt)
        assertEquals(1, saves)
    }

    @Test fun disablingMotionDuringAThrowSettlesItExactlyOnce() {
        reduced = false
        pile.pickUp("wizard")
        var landings = 0
        pile.throwAt("wizard", 90.0, -40.0, 9.0, -2.0) { name, x, head ->
            landings++
            pile.drop(name, x, head)
        }
        assertTrue(pile.hasFlights)
        reduced = true
        pile.finishMotion()
        pile.finishMotion()
        assertEquals(1, landings)
        assertFalse(pile.hasFlights)
        assertTrue(pile.snapshot().none { it.mode == ClawdPileState.Mode.HELD })
    }

    @Test fun releaseAndCancelLandTheBigMascotImmediatelyWithoutRotationOrBounce() {
        val runtime = ClawdBigRuntime(
            ClawdLoader.loadRigData(json), pile, scope, isReducedMotion = { reduced }, clock = { now }
        )
        runtime.viewportW = 400.0
        runtime.viewportH = 800.0
        runtime.formRect = ClawdBigRuntime.RectF(16f, 700f, 384f, 760f)
        runtime.chatRect = ClawdBigRuntime.RectF(0f, 0f, 400f, 700f)
        for (id in 1L..2L) {
            runtime.a2Down(350f, 690f, id)
            now += 32
            runtime.a2Move(265f, 570f, id)
            assertTrue(runtime.visualAt(now).dy < 0.0)
            if (id == 1L) runtime.a2Up(id) else runtime.a2Cancel(id)
            assertFalse(runtime.isHeld)
            assertTrue(runtime.isBigGrounded())
            val pose = runtime.visualAt(now)
            assertEquals(0.0, pose.rot, 0.0)
            assertEquals(1.0, pose.sqx, 0.0)
            assertEquals(1.0, pose.sqy, 0.0)
        }
    }
}
