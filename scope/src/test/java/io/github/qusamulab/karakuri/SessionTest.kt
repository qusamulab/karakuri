package io.github.qusamulab.karakuri

import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    private val bank = ValueBank()
    private val session = Session(bank)
    private val search = session.search
    private var gold by bank.int("gold", "Gold", 120, 0, 99999)
    private var hp by bank.int("hp", "Health", 120, 0, 120)
    private var score by bank.long("score", "Score", 9007199254740993L)
    private var rate by bank.float("rate", "Speed", 1.5f)
    private var weight by bank.double("weight", "Weight", 1.5)
    private fun candidates() = search.candidates.map { it.id }
    private fun invalid(action: () -> Unit) = assertThrows(IllegalArgumentException::class.java, action)

    @Test fun repeatedScanAndStepBack() {
        search.scan(Mode.EXACT, null, "120")
        gold += 10
        search.scan(Mode.HIGHER, null)
        assertEquals(listOf("gold"), candidates())
        search.back()
        assertEquals(2, candidates().size)
        search.scan(Mode.SAME, null)
        assertEquals(listOf("hp"), candidates())
        search.clear()
        assertEquals(5, candidates().size)
    }

    @Test fun changedAndDelta() {
        invalid { search.scan(Mode.LOWER, null) }
        search.scan(Mode.BASE, null)
        gold -= 10; hp -= 5
        search.scan(Mode.CHANGED, null)
        assertEquals(2, candidates().size)
        gold -= 2
        search.scan(Mode.DELTA, null, "-2")
        assertEquals(listOf("gold"), candidates())
    }

    @Test fun boundsAndTypes() {
        invalid { search.scan(Mode.BETWEEN, null, "4", "1") }
        assertFalse(search.active)
        search.scan(Mode.BETWEEN, Kind.FLOAT, "1.5", "2")
        assertEquals(listOf("rate"), candidates())
        search.clear()
        search.scan(Mode.MORE, null, "120")
        assertEquals(listOf("score"), candidates())
        search.clear()
        search.scan(Mode.LESS, null, "120")
        assertEquals(listOf("rate", "weight"), candidates())
    }

    @Test fun freezeAndUndo() {
        session.edit(listOf("gold"), "800", true)
        gold -= 100
        assertEquals(800, gold)
        session.undo()
        assertEquals(120, gold)
        session.redo()
        assertEquals(800, gold)
        session.edit(listOf("gold"), freeze = false)
        gold -= 1
        invalid { session.undo() }
        assertEquals(799, gold)
    }

    @Test fun atomicMixedEdit() {
        var redraws = 0
        val stop = bank.observe { redraws++ }
        invalid { session.edit(listOf("gold", "hp"), "140") }
        assertEquals(120, gold)
        assertTrue(session.history.isEmpty())
        session.edit(listOf("gold", "hp"), "100")
        assertEquals(1, redraws)
        session.undo()
        assertEquals(120, gold)
        assertEquals(120, hp)
        stop()
        session.redo()
        assertEquals(2, redraws)
    }

    @Test fun invalidInput() {
        for (str in listOf("nan", "Inf", "", "0x10", "-1", "1.9", "100000", "1e123456789"))
            invalid { session.edit(listOf("gold"), str) }
        invalid { session.edit(listOf("rate"), "1e-200") }
        invalid { session.edit(listOf("weight"), "1e400") }
        invalid { bank.int("gold", "Duplicate", 0) }
    }

    @Test fun fullPrecision() {
        search.scan(Mode.EXACT, null, "9007199254740993")
        assertEquals(listOf("score"), candidates())
        session.edit(listOf("score"), Long.MAX_VALUE.toString())
        assertEquals(Long.MAX_VALUE, score)
        session.edit(listOf("rate", "weight"), "0.25")
        assertEquals(0.25f, rate)
        assertEquals(0.25, weight, 0.0)
    }

    @Test fun newEditDiscardsRedo() {
        session.edit(listOf("gold"), "230")
        session.undo()
        session.edit(listOf("hp"), "50")
        assertFalse(session.canRedo)
        session.edit(listOf("hp"), reset = true)
        assertEquals(120, hp)
    }

    @Test fun lowerAndExactDifference() {
        search.scan(Mode.BASE, null)
        weight = 1.4
        search.scan(Mode.LOWER, null)
        assertEquals(listOf("weight"), candidates())
        weight = 1.3
        search.scan(Mode.DELTA, null, "-0.1")
        assertEquals(listOf("weight"), candidates())
    }

    @Test fun historyLimits() {
        repeat(150) { session.edit(listOf("gold"), it.toString()) }
        assertEquals(100, session.history.size)
        repeat(40) { search.scan(Mode.BASE, null) }
        repeat(32) { search.back() }
        assertFalse(search.active)
    }

    @Test fun scriptPreviewIsAtomicAndReversible() {
        val input = session.snapshot()
        val edits = mapOf("hp" to ("110" to true), "gold" to ("620" to false))
        val change = session.preview(input, edits)
        assertEquals(120, gold)
        assertEquals(120, hp)
        assertTrue(session.history.isEmpty())
        session.applyPreview(input, change)
        hp = 1
        assertEquals(110, hp)
        assertEquals(620, gold)
        session.undo()
        assertEquals(120, hp)
        assertEquals(120, gold)
        assertFalse(bank["hp"].state.frozen)
    }

    @Test fun previewRejectsStaleStateAndBadValues() {
        val input = session.snapshot()
        val change = session.preview(input,mapOf("hp" to ("50" to true)))
        gold++
        invalid { session.applyPreview(input,change) }
        invalid { session.preview(input,mapOf("unregistered" to ("0" to false))) }
        invalid { session.preview(input,mapOf("gold" to ("100" to true),"hp" to ("140" to true))) }
        assertTrue(session.history.isEmpty())
        assertEquals(120,hp)
    }

    @Test fun documentSizeAndEncoding() {
        val source = "// UTF-8 ✓\ngame.add(\"hp\", 1);"
        assertEquals(source,readScript(("\uFEFF"+source).byteInputStream()))
        assertEquals(24000,readScript("1".repeat(24000).byteInputStream()).length)
        invalid { readScript("1".repeat(24001).byteInputStream()) }
        invalid { readScript("a\u0000".byteInputStream()) }
        assertThrows(java.nio.charset.MalformedInputException::class.java) {
            readScript(byteArrayOf(0xff.toByte()).inputStream())
        }
    }

    @Test fun noChangeDoesNotEraseHistory() {
        session.edit(listOf("gold"),"1")
        session.undo()
        assertFalse(session.edit(listOf("gold"),"120"))
        assertTrue(session.canRedo)
    }
}
