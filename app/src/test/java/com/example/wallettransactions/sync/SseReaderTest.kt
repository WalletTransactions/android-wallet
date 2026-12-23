package com.example.wallettransactions.sync

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [SseReader]: поля событий, пульс, переводы строк, оборванный хвост. */
class SseReaderTest {

    private fun reader(text: String) = SseReader(Buffer().writeUtf8(text))

    @Test
    fun readsIdTypeAndMultilineData() {
        val r = reader("id: 7\nevent: delta\ndata: раз\ndata: два\n\nevent:done\ndata:{}\n\n")
        val first = r.next()!!
        assertEquals("7", first.id)
        assertEquals("delta", first.type)
        assertEquals("раз\nдва", first.data)
        val second = r.next()!!
        assertEquals("id прежнего события не переносится", "", second.id)
        assertEquals("done", second.type)
        assertEquals("{}", second.data)
        assertNull(r.next())
    }

    @Test
    fun skipsPingsAndUnknownFields() {
        val r = reader(": ping\n\n: ping\n\nretry: 5\nevent: delta\n: внутри\ndata: x\n\n")
        assertEquals("x", r.next()!!.data)
        assertNull(r.next())
    }

    @Test
    fun acceptsCrLf() {
        val e = reader("event: delta\r\ndata: x\r\n\r\n").next()!!
        assertEquals("delta", e.type)
        assertEquals("x", e.data)
    }

    @Test
    fun unfinishedTailIsNotAnEvent() {
        val r = reader("data: a\n\nevent: done\ndata: {\"answer\"")
        assertEquals("message", r.next()!!.type)
        assertNull(r.next())
    }

    @Test
    fun eventWithoutDataIsDropped() {
        val r = reader("event: delta\n\ndata: y\n\n")
        val e = r.next()!!
        assertEquals("тип пустого события не переносится", "message", e.type)
        assertEquals("y", e.data)
    }
}
