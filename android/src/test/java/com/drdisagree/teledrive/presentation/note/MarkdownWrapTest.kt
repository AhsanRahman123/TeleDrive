package com.drdisagree.teledrive.presentation.note

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc189 (Note 5): markdown wrap actions toggle, and an empty selection parks
 * the caret between the markers instead of inserting the literal word "text".
 */
class MarkdownWrapTest {

    private fun value(text: String, start: Int, end: Int = start) =
        TextFieldValue(text, TextRange(start, end))

    @Test
    fun `empty selection inserts markers with the caret between them`() {
        val result = value("hello ", 6).apply(MarkdownAction.Wrap("**"), "text", "https://")
        assertEquals("hello ****", result.text)
        assertEquals(TextRange(8), result.selection)
    }

    @Test
    fun `empty selection never inserts the placeholder word`() {
        val result = value("", 0).apply(MarkdownAction.Wrap("**"), "text", "https://")
        assertEquals("****", result.text)
        assertEquals(TextRange(2), result.selection)
    }

    @Test
    fun `selection wraps and stays selected`() {
        val result = value("say bold now", 4, 8).apply(MarkdownAction.Wrap("**"), "text", "https://")
        assertEquals("say **bold** now", result.text)
        assertEquals(TextRange(6, 10), result.selection)
    }

    @Test
    fun `wrap toggles off when markers sit outside the selection`() {
        val result = value("say **bold** now", 6, 10).apply(MarkdownAction.Wrap("**"), "text", "https://")
        assertEquals("say bold now", result.text)
        assertEquals(TextRange(4, 8), result.selection)
    }

    @Test
    fun `wrap toggles off when the selection includes the markers`() {
        val result = value("say **bold** now", 4, 12).apply(MarkdownAction.Wrap("**"), "text", "https://")
        assertEquals("say bold now", result.text)
        assertEquals(TextRange(4, 8), result.selection)
    }

    @Test
    fun `italic toggles with its single marker`() {
        val wrapped = value("word", 0, 4).apply(MarkdownAction.Wrap("_"), "text", "https://")
        assertEquals("_word_", wrapped.text)
        val unwrapped = wrapped.apply(MarkdownAction.Wrap("_"), "text", "https://")
        assertEquals("word", unwrapped.text)
        assertEquals(TextRange(0, 4), unwrapped.selection)
    }
}
