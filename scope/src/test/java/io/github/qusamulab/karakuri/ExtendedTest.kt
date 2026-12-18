package io.github.qusamulab.karakuri

import org.junit.Assert.*
import org.junit.Test

class ExtendedTest {
    private val bank = ValueBank()
    private var name by bank.string("name", "Name", "One AND Two", 16)
    private var ready by bank.boolean("ready", "Ready", true)
    private var hp by bank.int("hp", "Health", 94, 0, 100)
    private val api = DebugSession(bank)

    @Test fun typedBatchAndUndo() {
        val initial = api.readings()
        api.edit(listOf("ready"), "false", true)
        ready = true
        assertFalse(ready)
        api.edit(listOf("name"), "2.0")
        assertEquals("2.0", name)
        api.restore("Restore", initial).apply()
        assertTrue(ready)
        assertEquals("One AND Two", name)
        api.undo()
        assertEquals("2.0",name)
        assertFalse(ready)
    }

    @Test fun invalidTypesDoNotCommit() {
        assertThrows(IllegalArgumentException::class.java) { api.edit(listOf("name","ready"), "no") }
        assertEquals("One AND Two",name)
        assertThrows(IllegalArgumentException::class.java) { name = "x".repeat(17) }
        api.edit(listOf("name"), "")
        assertEquals("",name)
    }

    @Test fun queryLogic() {
        bank.category("Combat","hp")
        fun ids(q: String): List<String> {
            val query = FieldQuery(q)
            return api.readings().filter { query.matches(QueryInput(it, if (it.id=="hp") 3 else 0,"95")) }.map { it.id }
        }
        assertEquals(listOf("hp"), ids("value~100:6 AND category:com AND changes>=3"))
        assertEquals(listOf("ready","hp"),ids("type=BOOLEAN OR name~^healt[h] AND value<100"))
        assertEquals(listOf("name"),ids("value=\"One AND Two\""))
        assertEquals(listOf("hp"),ids("decreased"))
        assertEquals(emptyList<String>(),ids("value~100:5"))
        assertThrows(IllegalArgumentException::class.java) { FieldQuery("name~[") }
        assertThrows(IllegalArgumentException::class.java) { FieldQuery("value~0:-1") }
    }

    @Test fun facadeHonorsFreeze() {
        val binding = GameApi()
        binding.register("p","Player","STRING","P1","User")
        binding.edit("p","P2",true)
        assertEquals("P2",binding.put("p","P3"))
        binding.close()
    }

    @Test fun bridgeCoalescesFramesAndAcceptsEdits() {
        val channel = Exchange("1")
        assertTrue(channel.offer("2").schedule)
        assertFalse(channel.offer("3").schedule)
        assertEquals("3", channel.take("1"))
        channel.publish("3", "3")
        channel.offer("4")
        assertNull(channel.take("77"))
        assertEquals("77", channel.offer("5").value)
        assertEquals("77", channel.take("77"))
        channel.publish("77", "77")
        channel.offer("78")
        channel.take("77")
        channel.publish("78", "77")
        assertEquals("77", channel.offer("79").value)
    }
}
