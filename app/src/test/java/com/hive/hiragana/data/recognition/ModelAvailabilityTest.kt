package com.hive.hiragana.data.recognition

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ModelAvailabilityTest {
    @Test
    fun concurrentWaitersBackOffThenShareRecoveredModel() = runTest {
        var time = 0L
        var calls = 0
        val gate = ModelAvailability(this) { time }
        val requests = List(3) {
            async {
                gate.ensure {
                    calls++
                    delay(40)
                    error("offline")
                }
            }
        }
        requests.forEach { assertFalse(it.await()) }
        assertFalse(gate.ensure { calls++ })
        assertEquals(1, calls)
        time = 30_001L
        assertTrue(gate.ensure { calls++ })
        assertTrue(gate.ensure { calls++ })
        assertEquals(2, calls)
    }
}
