package com.healthify.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

    private val min = 60_000L

    @Test fun offNeverLocks() {
        assertFalse(AppLockPolicy.lockOnReturn(false, hiddenAt = 0, now = 60 * min, afterMinutes = 1, onPurpose = false))
    }

    @Test fun locksOnceAwayLongEnough() {
        assertFalse(AppLockPolicy.lockOnReturn(true, 0, min - 1, 1, false))
        assertTrue(AppLockPolicy.lockOnReturn(true, 0, min, 1, false))
        assertFalse(AppLockPolicy.lockOnReturn(true, 0, 14 * min, 15, false))
        assertTrue(AppLockPolicy.lockOnReturn(true, 0, 15 * min, 15, false))
    }

    @Test fun neverAwayMeansNoLock() {
        // Rotation, or one screen of the app opening another.
        assertFalse(AppLockPolicy.lockOnReturn(true, null, 99 * min, 1, false))
    }

    @Test fun aTripToTheScannerGetsLonger() {
        assertFalse(AppLockPolicy.lockOnReturn(true, 0, 5 * min, 1, onPurpose = true))
        assertTrue(AppLockPolicy.lockOnReturn(true, 0, 10 * min, 1, onPurpose = true))
        assertTrue("never shorter than the choice", AppLockPolicy.lockOnReturn(true, 0, 15 * min, 15, onPurpose = true))
        assertFalse(AppLockPolicy.lockOnReturn(true, 0, 14 * min, 15, onPurpose = true))
    }

    @Test fun choicesReadWell() {
        assertEquals(listOf(1, 5, 15), AppLockPolicy.AFTER_MINUTES)
        assertTrue(AppLockPolicy.DEFAULT_MINUTES in AppLockPolicy.AFTER_MINUTES)
        assertEquals("After 1 minute away", AppLockPolicy.label(1))
        assertEquals("After 5 minutes away", AppLockPolicy.label(5))
    }
}
