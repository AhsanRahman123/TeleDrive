package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc209 (1b) — the pure chunking behind LargeTextPreview.
 *
 * The load-bearing property is EXACTNESS: concatenating the chunks must
 * reproduce the original string char-for-char, for every input shape —
 * the renderer shows chunks instead of the whole text, so a lost or
 * duplicated char here is lost/duplicated content on screen. The other
 * properties are the renderer's reason to exist: every chunk is bounded
 * (no chunk can re-create the single-giant-Text layout block), chunks
 * break on line boundaries in the normal case, and the threshold routes
 * exactly the sizes the vc208 field evidence separates (≤ ~70 KB good,
 * 1.1 MB fatal).
 */
class LargeTextChunksTest {

    private fun assertExactPartition(text: String, target: Int = 64, max: Int = 128) {
        val chunks = splitLargeText(text, targetChars = target, maxChars = max)
        assertEquals(
            "concatenation must reproduce the original exactly",
            text,
            chunks.joinToString("")
        )
        chunks.forEach { chunk ->
            assertTrue("chunk must be non-empty", chunk.isNotEmpty())
            assertTrue(
                "chunk of ${chunk.length} exceeds max $max",
                chunk.length <= max
            )
        }
        if (text.isEmpty()) {
            assertTrue(chunks.isEmpty())
        } else {
            assertTrue(chunks.isNotEmpty())
        }
    }

    @Test
    fun `empty text yields no chunks`() {
        assertExactPartition("")
        assertEquals(emptyList<String>(), splitLargeText(""))
    }

    @Test
    fun `short text is a single chunk`() {
        assertExactPartition("hello world")
        assertEquals(listOf("hello world"), splitLargeText("hello world"))
    }

    @Test
    fun `exact partition holds for many lines`() {
        val text = (1..5_000).joinToString("\n") { "line $it of the log" }
        assertExactPartition(text)
    }

    @Test
    fun `exact partition holds with no newlines at all`() {
        assertExactPartition("x".repeat(100_000))
    }

    @Test
    fun `exact partition holds for one giant line then normal lines`() {
        val text = "a".repeat(50_000) + "\n" + (1..500).joinToString("\n") { "tail $it" }
        assertExactPartition(text)
    }

    @Test
    fun `exact partition holds for trailing newline and CRLF`() {
        assertExactPartition("one\r\ntwo\r\nthree\r\n")
        assertExactPartition("ends with newline\n")
        assertExactPartition("\n\n\n")
        assertExactPartition("\n")
    }

    @Test
    fun `exact partition holds at exact multiples of the cap`() {
        assertExactPartition("y".repeat(128))
        assertExactPartition("y".repeat(256))
        assertExactPartition("z".repeat(129))
    }

    @Test
    fun `chunks break after newlines in the normal case`() {
        // Lines well under the target: every chunk but the last must end
        // just after a '\n' — never mid-line.
        val text = (1..1_000).joinToString("\n") { "short line $it" } + "\n"
        val chunks = splitLargeText(text, targetChars = 200, maxChars = 400)
        assertTrue(chunks.size > 1)
        chunks.dropLast(1).forEach { chunk ->
            assertTrue("chunk must end after a newline", chunk.endsWith("\n"))
        }
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun `a single over-long line is hard-split at the cap`() {
        val chunks = splitLargeText("q".repeat(1_000), targetChars = 100, maxChars = 300)
        assertEquals(listOf(300, 300, 300, 100), chunks.map { it.length })
    }

    @Test
    fun `default constants partition the fatal 1_1 MB shape exactly`() {
        // The vc208 Death-4 file shape: ~1.1 MB of log lines.
        val line = "2026-12-05 20:35:12.123 INFO  teledrive sync engine heartbeat ok\n"
        val text = line.repeat(1_100_000 / line.length + 1)
        val chunks = splitLargeText(text)
        assertEquals(text, chunks.joinToString(""))
        chunks.forEach { chunk ->
            assertTrue(chunk.length <= LARGE_TEXT_CHUNK_MAX_CHARS)
        }
        // ~140 bounded items, not one 1.1 MB layout.
        assertTrue("expected >50 chunks, was ${chunks.size}", chunks.size > 50)
    }

    @Test
    fun `threshold separates the field-proven sizes`() {
        // Largest vc208 survivor: 69.8 KB. Fatal: 1.1 MB.
        assertFalse(isLargeText("a".repeat(69_800)))
        assertFalse(isLargeText("a".repeat(LARGE_TEXT_THRESHOLD_CHARS)))
        assertTrue(isLargeText("a".repeat(LARGE_TEXT_THRESHOLD_CHARS + 1)))
        assertTrue(isLargeText("a".repeat(1_100_000)))
        assertFalse(isLargeText(""))
    }

    @Test
    fun `invalid chunk sizes are rejected`() {
        assertThrowsIllegalArgument { splitLargeText("abc", targetChars = 0) }
        assertThrowsIllegalArgument { splitLargeText("abc", targetChars = 10, maxChars = 5) }
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
        } catch (expected: IllegalArgumentException) {
            return
        }
        throw AssertionError("expected IllegalArgumentException")
    }
}
