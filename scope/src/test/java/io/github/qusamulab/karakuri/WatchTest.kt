package io.github.qusamulab.karakuri

import org.junit.Assert.*
import org.junit.Test

class WatchTest {
    private val bank = ValueBank()
    private val session = Session(bank)
    private val watch = session.watch
    private var gold by bank.int("gold", "Gold", 120, 0, 10_000)
    private var hp by bank.int("hp", "Player HP", 85, 0, 100)
    private var enemy by bank.int("enemyHp", "Slime HP", 120, 0, 120)
    private var score by bank.long("score", "Score", 9_007_199_254_740_993L)

    private fun invalid(action: () -> Unit) = assertThrows(IllegalArgumentException::class.java, action)

    @Test fun namesMatchLabelsAndIdsCaseInsensitively() {
        val search = session.search
        invalid { search.scan(Mode.NAME, null, "   ") }
        search.scan(Mode.NAME, null, "  hP ")
        assertEquals(listOf("hp", "enemyHp"), search.candidates.map { it.id })
        enemy -= 25
        search.scan(Mode.LOWER, Kind.INT)
        assertEquals(listOf("enemyHp"), search.candidates.map { it.id })
        search.back()
        search.scan(Mode.NAME, null, "PLAY")
        assertEquals(listOf("hp"), search.candidates.map { it.id })
        search.clear()
        search.scan(Mode.NAME, null, "eneMY")
        assertEquals(listOf("enemyHp"), search.candidates.map { it.id })
    }

    @Test fun updateEmitsChangedIdsOnceAndOnlyRecordsFinalValues() {
        watch.add("hp")
        val events = mutableListOf<Set<String>>()
        val stop = bank.observeChanges { ids ->
            events += ids
            watch.record(ids)
        }
        bank.update {
            hp = 50
            bank.update { hp = 70; gold = 400 }
            hp = 90
        }
        assertEquals(listOf(setOf("hp", "gold")), events)
        assertEquals(listOf(85, 90), watch.samples("hp"))
        assertTrue(watch.samples("gold").isEmpty())
        stop()
        hp = 20
        assertEquals(1, events.size)
    }

    @Test fun consecutiveDuplicatesAreSkippedAndWatchesAreBounded() {
        watch.add("gold")
        assertFalse(watch.add("gold"))
        bank.observeChanges(watch::record)
        session.edit(listOf("gold"), freeze = true)
        gold = 333
        session.undo()
        assertEquals(listOf(120), watch.samples("gold"))
        repeat(75) { gold = it }
        assertEquals((27..74).toList(), watch.samples("gold"))
        watch.remove("gold")
        assertTrue(watch.samples("gold").isEmpty())
        watch.add("gold")
        assertEquals(listOf(74), watch.samples("gold"))
    }

    @Test fun onlyChangedWatchChartsAreRebuilt() {
        watch.add("gold")
        watch.add("hp")
        bank.observeChanges(watch::record)
        val goldChart = watch.trend("gold")
        val hpChart = watch.trend("hp")
        gold += 10
        assertNotSame(goldChart, watch.trend("gold"))
        assertSame(hpChart, watch.trend("hp"))
        assertEquals("10", watch.trend("gold").lastDelta.toString())
        watch.remove("gold")
        watch.add("gold")
        assertNull(watch.trend("gold").lastDelta)
    }

    @Test fun trendKeepsAdjacentLongValuesDistinct() {
        val samples = listOf(Long.MAX_VALUE - 2, Long.MAX_VALUE, Long.MAX_VALUE - 1)
        assertArrayEquals(floatArrayOf(0f, 1f, .5f), Trend(samples).points, .00001f)
        assertArrayEquals(floatArrayOf(.5f), Trend(listOf(0)).points, .00001f)
        assertArrayEquals(floatArrayOf(), Trend(emptyList()).points, .00001f)
    }

    @Test fun presetCanBeRestoredAndUndoneAsOneEdit() {
        watch.add("hp")
        watch.add("gold")
        watch.add("score")
        session.edit(listOf("hp"), freeze = true)
        val saved = Preset.capture(session)
        session.edit(listOf("hp"), freeze = false)
        hp = 20
        gold = 35
        score = 0
        val original = session.snapshot()
        val pending = saved.preview("Start", session)
        assertEquals(original, session.snapshot())
        session.applyPreview(pending.snapshot, pending.change)
        assertEquals(120, gold)
        assertEquals(85, hp)
        assertEquals(9_007_199_254_740_993L, score)
        assertEquals(1, bank.frozenCount)
        session.undo()
        assertEquals(original, session.snapshot())
        assertEquals(0, bank.frozenCount)
        session.redo()
        assertEquals(1, bank.frozenCount)
    }

    @Test fun incompatibleOrEmptyPresetCannotPartiallyApply() {
        invalid { Preset.capture(session) }
        val good = "gold" to PresetValue(Kind.INT, "50", true)
        val invalid = listOf(
            "hp" to PresetValue(Kind.INT, "900", false),
            "hp" to PresetValue(Kind.FLOAT, "50", false),
            "obsolete" to PresetValue(Kind.INT, "50", false)
        )
        for (bad in invalid) {
            invalid { Preset(mapOf(good, bad)).preview("Broken", session) }
        }
        assertTrue(session.history.isEmpty())
        assertEquals(120, gold)
        assertEquals(0, bank.frozenCount)
    }

    @Test fun stalePresetCannotOverwriteGameplay() {
        watch.add("gold")
        val saved = Preset.capture(session)
        gold += 10
        val pending = saved.preview("Before mining", session)
        gold += 10
        invalid { session.applyPreview(pending.snapshot, pending.change) }
        assertEquals(140, gold)
        assertTrue(session.history.isEmpty())
    }

    @Test fun frozenCountIsCorrectAfterBatchesAndReset() {
        val ids = listOf("gold", "hp", "enemyHp")
        session.edit(ids, freeze = true)
        assertEquals(3, bank.frozenCount)
        session.edit(ids, "50")
        assertEquals(3, bank.frozenCount)
        session.edit(ids, reset = true)
        assertEquals(0, bank.frozenCount)
        assertEquals(120, gold)
        session.undo()
        assertEquals(3, bank.frozenCount)
        assertEquals(50, hp)
    }
}
