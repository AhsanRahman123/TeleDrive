package com.drdisagree.teledrive.presentation.transfers

import org.junit.Test
import org.junit.Assert.assertEquals

/** vc189 Note 8: the lift counter behind the strip's displacement in Files. */
class SelectionBarPresenceTest {

    @Test
    fun `no claims means no lift`() {
        val counter = SelectionBarLiftCounter()
        assertEquals(0f, counter.liftDp.value)
    }

    @Test
    fun `a claim lifts and its release restores`() {
        val counter = SelectionBarLiftCounter()
        val token = counter.acquire(FILES_SELECTION_BAR_LIFT_DP)
        assertEquals(FILES_SELECTION_BAR_LIFT_DP, counter.liftDp.value)
        counter.release(token)
        assertEquals(0f, counter.liftDp.value)
    }

    @Test
    fun `overlapping claims take the max and survive each other's release`() {
        val counter = SelectionBarLiftCounter()
        val small = counter.acquire(40f)
        val large = counter.acquire(64f)
        assertEquals(64f, counter.liftDp.value)
        counter.release(large)
        assertEquals(40f, counter.liftDp.value)
        counter.release(small)
        assertEquals(0f, counter.liftDp.value)
    }

    @Test
    fun `releasing an unknown or spent token is a no-op`() {
        val counter = SelectionBarLiftCounter()
        val token = counter.acquire(64f)
        counter.release(Any())
        assertEquals(64f, counter.liftDp.value)
        counter.release(token)
        counter.release(token)
        assertEquals(0f, counter.liftDp.value)
    }

    @Test
    fun `negative lifts are clamped to zero`() {
        val counter = SelectionBarLiftCounter()
        counter.acquire(-10f)
        assertEquals(0f, counter.liftDp.value)
    }
}
