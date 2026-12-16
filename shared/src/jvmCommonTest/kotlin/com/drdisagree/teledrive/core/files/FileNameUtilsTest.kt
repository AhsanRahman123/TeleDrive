package com.drdisagree.teledrive.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNameUtilsTest {

    @Test
    fun `sanitize strips invalid characters`() {
        assertEquals("a_b_c_.jpg", FileNameUtils.sanitize("a/b\\c?.jpg"))
    }

    @Test
    fun `sanitize of blank yields placeholder`() {
        assertEquals("unnamed", FileNameUtils.sanitize("   "))
    }

    @Test
    fun `sanitize never yields a dot segment`() {
        // vc240 item 6: ".." as a folder/file segment is path traversal.
        assertEquals("unnamed", FileNameUtils.sanitize(".."))
        assertEquals("unnamed", FileNameUtils.sanitize("."))
        assertEquals("unnamed", FileNameUtils.sanitize("..."))
        assertEquals(".hidden", FileNameUtils.sanitize(".hidden"))
    }

    @Test
    fun `safe relative segments drop traversal`() {
        assertEquals(
            listOf("a", "b"),
            FileNameUtils.safeRelativeSegments("../a/./b/../../")
        )
        assertEquals(
            listOf("a", "b"),
            FileNameUtils.safeRelativeSegments("..\\a\\b")
        )
        assertEquals(emptyList<String>(), FileNameUtils.safeRelativeSegments("../.."))
        assertEquals(emptyList<String>(), FileNameUtils.safeRelativeSegments(null))
    }

    @Test
    fun `unique name appends counter before extension`() {
        val existing = setOf("photo.jpg", "photo (1).jpg")
        val result = FileNameUtils.uniqueName("photo.jpg") { it in existing }
        assertEquals("photo (2).jpg", result)
    }

    @Test
    fun `unique name without extension`() {
        val existing = setOf("notes")
        assertEquals("notes (1)", FileNameUtils.uniqueName("notes") { it in existing })
    }

    @Test
    fun `unique name returns original when free`() {
        assertEquals("free.txt", FileNameUtils.uniqueName("free.txt") { false })
    }

    @Test
    fun `extension and base name helpers`() {
        assertEquals("jpg", FileNameUtils.extensionOf("a.b.jpg"))
        assertEquals("a.b", FileNameUtils.baseNameOf("a.b.jpg"))
        assertEquals("", FileNameUtils.extensionOf("noext"))
    }

    @Test
    fun `sanitize caps utf8 bytes not chars and keeps extension`() {
        // vc241: 255 Bengali chars is ~765 bytes — creation would fail.
        val bengali = "\u09AC".repeat(255) + ".jpg"
        val result = FileNameUtils.sanitize(bengali)
        assertTrue(result.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(result.endsWith(".jpg"))
        val emoji = "\uD83D\uDE00".repeat(100) + ".png"
        val emojiResult = FileNameUtils.sanitize(emoji)
        assertTrue(emojiResult.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(emojiResult.endsWith(".png"))
        // No split surrogate pair at the cut.
        assertTrue(!emojiResult.dropLast(4).last().isHighSurrogate())
    }

    @Test
    fun `unique name stays within byte limit`() {
        val long = "\u09AC".repeat(84) + ".jpg" // 256 bytes before counter
        val result = FileNameUtils.uniqueName(long) { it == long }
        assertTrue(result.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(result.endsWith(".jpg"))
    }
}
