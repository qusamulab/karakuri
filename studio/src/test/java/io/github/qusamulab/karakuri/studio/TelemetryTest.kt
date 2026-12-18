package io.github.qusamulab.karakuri.studio

import org.junit.Assert.*
import org.junit.Test

class TelemetryTest {
    @Test fun boundedBufferAndFrequency() {
        val r = Recorder(2)
        for (t in 1L..3L) { r.add(Point(t, "hp", "$t")); r.mark("hp", t) }
        assertEquals(listOf(2L,3L), r.data().map { it.ms })
        assertEquals(2, r.frequency("hp", 60002))
        assertEquals(0, r.frequency("hp", 70000))
    }
    @Test fun thresholdCrossingsOnly() {
        assertTrue(Alarm(10.0, true).crossed("10","12"))
        assertFalse(Alarm(10.0, true).crossed("11","12"))
        assertTrue(Alarm(10.0, false).crossed("10","9"))
        assertFalse(Alarm(10.0, false).crossed("a","0"))
    }
    @Test fun clockTimeScaleAndSingleStep() {
        val clock = GameClock()
        assertEquals(6, clock.advance(100000000))
        clock.scale = 2f
        assertEquals(12, clock.advance(100000000))
        clock.paused = true
        assertEquals(0,clock.advance(100000000))
        assertEquals(1,clock.advance(0,true))
        assertEquals(19L, clock.elapsed)
    }
    @Test fun exportSafelyQuotesText() {
        val data = csv(listOf(Point(1, "=a", "x\"y"),Point(2,"id","-5")))
        assertTrue(data.contains("\"'=a\""))
        assertTrue(data.contains("\"x\"\"y\""))
        assertTrue(data.contains("\"-5\""))
    }
}
