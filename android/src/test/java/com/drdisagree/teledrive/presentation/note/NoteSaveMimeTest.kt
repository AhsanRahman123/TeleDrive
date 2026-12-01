package com.drdisagree.teledrive.presentation.note

import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.NoteFileMetadata
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 (Note 5): a note saved under its `.md` name must carry the markdown
 * mime/category (the saveNote recompute), and the viewer gate heals rows
 * saved before the recompute existed.
 */
class NoteSaveMimeTest {

    @Test
    fun `saved note name recomputes to markdown mime and document category`() {
        assertEquals("text/markdown", NoteFileMetadata.mimeType("Shopping list.md"))
        assertEquals(FileCategory.DOCUMENT, NoteFileMetadata.category("Shopping list.md"))
        assertEquals("text/markdown", NoteFileMetadata.mimeType("note.MD"))
        assertEquals("text/markdown", NoteFileMetadata.mimeType("note.markdown"))
    }

    @Test
    fun `viewer gate heals a dot-md name stored with a plain text mime`() {
        // The pre-fix row: renamed to .md by saveNote, mime left text/plain.
        assertTrue(MimeTypes.isMarkdown("text/plain", "Shopping list.md"))
        assertTrue(MimeTypes.isMarkdown("text/plain", "Shopping list.MD"))
        assertTrue(MimeTypes.isMarkdown("text/markdown", "anything.txt"))
    }

    @Test
    fun `viewer gate does not widen beyond dot-md text files`() {
        assertFalse(MimeTypes.isMarkdown("text/plain", "notes.txt"))
        assertFalse(MimeTypes.isMarkdown("text/plain", null))
        assertFalse(MimeTypes.isMarkdown("application/octet-stream", "notes.md"))
        assertFalse(MimeTypes.isMarkdown("image/png", "notes.md"))
    }
}
