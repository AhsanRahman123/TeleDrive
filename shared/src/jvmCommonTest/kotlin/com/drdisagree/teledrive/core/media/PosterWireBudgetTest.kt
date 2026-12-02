package com.drdisagree.teledrive.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 (S12): the per-poster WIRE budget. Invariants under test (the S12
 * ledger): (1) charges accumulate across attempts sharing one budget —
 * a retry never resets the accounting; (2) the first crossing charge is
 * refused, marks the budget exhausted forever, and fires the abort action
 * exactly once per attempt; (3) settle() fires the abort (a poster attempt
 * must never leave a download running) without exhausting the budget.
 * PLANTED FAILURE: a zero budget refuses its very first charge.
 */
class PosterWireBudgetTest {

    @Test
    fun `charges within the budget accumulate and are allowed`() {
        val budget = PosterWireBudget(budgetBytes = 1_000)
        assertTrue(budget.charge(400))
        assertTrue(budget.charge(600))
        assertEquals(1_000L, budget.wireBytes)
        assertFalse(budget.isExhausted)
    }

    @Test
    fun `crossing charge is refused, exhausts forever, and aborts exactly once`() {
        var aborts = 0
        val budget = PosterWireBudget(budgetBytes = 1_000) { aborts++ }
        assertTrue(budget.charge(700))
        // The crossing charge: refused, budget exhausted, abort fired.
        assertFalse(budget.charge(301))
        assertTrue(budget.isExhausted)
        assertEquals(1, aborts)
        // Later charges in the same attempt are refused with no new reads
        // and no second abort.
        assertFalse(budget.charge(1))
        assertEquals(1, aborts)
        // Overshoot is bounded by the one crossing charge.
        assertTrue(budget.wireBytes <= 1_000 + 301)
    }

    @Test
    fun `zero budget refuses its first charge - planted failure`() {
        var aborts = 0
        val budget = PosterWireBudget(budgetBytes = 0) { aborts++ }
        assertFalse(budget.charge(1))
        assertTrue(budget.isExhausted)
        assertEquals(1, aborts)
    }

    @Test
    fun `settle aborts the download without exhausting the budget`() {
        var aborts = 0
        val budget = PosterWireBudget(budgetBytes = 1_000) { aborts++ }
        assertTrue(budget.charge(500))
        budget.settle()
        assertEquals(1, aborts)
        assertFalse(budget.isExhausted)
        // Settling twice in one attempt does not abort twice.
        budget.settle()
        assertEquals(1, aborts)
    }

    @Test
    fun `a retry shares the accounting - only the remainder can be spent`() {
        var aborts = 0
        val budget = PosterWireBudget(budgetBytes = 1_000) { aborts++ }
        // Attempt 1 spends 700 and settles (its download is cancelled).
        assertTrue(budget.charge(700))
        budget.settle()
        assertEquals(1, aborts)
        // Attempt 2 (e.g. the SELECTION rescue retry): begins with the
        // SAME 700 already spent; the abort is re-armed for its downloads.
        budget.beginAttempt()
        assertTrue(budget.charge(300))
        assertEquals(1_000L, budget.wireBytes)
        // One more byte crosses the shared budget: refused + aborted.
        assertFalse(budget.charge(1))
        assertTrue(budget.isExhausted)
        assertEquals(2, aborts)
        // Attempt 3 gets nothing at all: exhausted is terminal.
        budget.beginAttempt()
        assertFalse(budget.charge(1))
        assertEquals(1_001L, budget.wireBytes)
    }
}
