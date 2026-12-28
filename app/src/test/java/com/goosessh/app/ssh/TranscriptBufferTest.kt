package com.goosessh.app.ssh

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptBufferTest {
    @Test
    fun keepsOnlyTheLatestBytesAcrossChunks() {
        val buffer = TranscriptBuffer(maxBytes = 5)
        buffer.append("abc".toByteArray())
        buffer.append("def".toByteArray())
        buffer.append("ghij".toByteArray())
        assertEquals("fghij", String(buffer.snapshot()))
        assertEquals(5, buffer.snapshot().size)
    }

    @Test
    fun oversizedChunkKeepsItsTail() {
        val buffer = TranscriptBuffer(maxBytes = 4)
        buffer.append("0123456789".toByteArray())
        assertArrayEquals("6789".toByteArray(), buffer.snapshot())
    }

    @Test
    fun clearEmptiesTheBuffer() {
        val buffer = TranscriptBuffer(maxBytes = 8)
        buffer.append("hello".toByteArray())
        buffer.clear()
        assertEquals(0, buffer.snapshot().size)
        buffer.append("ok".toByteArray())
        assertEquals("ok", String(buffer.snapshot()))
    }
}
