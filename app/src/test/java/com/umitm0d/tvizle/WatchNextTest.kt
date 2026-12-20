package com.umitm0d.tvizle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchNextTest {
    @Test fun percentBounds() {
        assertEquals(50, WatchNext.percent(30_000, 60_000))
        assertEquals(100, WatchNext.percent(90_000, 60_000))
        assertEquals(-1, WatchNext.percent(10_000, 0))
        assertEquals(-1, WatchNext.percent(-1, 60_000))
    }

    @Test fun showRules() {
        assertFalse(WatchNext.shouldShow(2_000, 600_000))                        
        assertTrue(WatchNext.shouldShow(120_000, 600_000))              
        assertFalse(WatchNext.shouldShow(580_000, 600_000))                   
        assertTrue(WatchNext.shouldShow(60_000, 0))                              
    }

    @Test fun providerIdStable() {
        assertEquals(WatchNext.providerId("vod", " Film A "), WatchNext.providerId("vod", "film a"))
        assertNotEquals(WatchNext.providerId("vod", "x"), WatchNext.providerId("live", "x"))
    }
}
