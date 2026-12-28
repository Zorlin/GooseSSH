package com.goosessh.app.ssh

/**
 * Keeps only the most recent [maxBytes] of terminal output without repeatedly copying
 * the whole buffer on every chunk.
 */
internal class TranscriptBuffer(private val maxBytes: Int) {
    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
    }

    private val chunks = ArrayDeque<ByteArray>()
    private var size = 0

    fun append(data: ByteArray) {
        if (data.isEmpty()) return
        if (data.size >= maxBytes) {
            chunks.clear()
            chunks.addLast(data.copyOfRange(data.size - maxBytes, data.size))
            size = maxBytes
            return
        }
        chunks.addLast(data.copyOf())
        size += data.size
        while (size > maxBytes) {
            val excess = size - maxBytes
            val head = chunks.first()
            if (head.size <= excess) {
                chunks.removeFirst()
                size -= head.size
            } else {
                chunks.removeFirst()
                chunks.addFirst(head.copyOfRange(excess, head.size))
                size -= excess
            }
        }
    }

    fun snapshot(): ByteArray {
        val out = ByteArray(size)
        var offset = 0
        for (chunk in chunks) {
            chunk.copyInto(out, offset)
            offset += chunk.size
        }
        return out
    }

    fun clear() {
        chunks.clear()
        size = 0
    }
}
