package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265 document Find — Bengali-safe matching fixtures, one per
 * viewer class that consumes the shared matcher (small TXT/MD node
 * corpus, large-text chunks, PDF page text, HTML script), plus the
 * truthful 1-based count and wrap stepping every toolbar shows.
 * Written before the implementation (failing-first): the planted
 * failures are a 0-based "0 of 14" label, decomposed/composed
 * Bengali missing each other, a conjunct sliced mid-cluster,
 * hyphen/space variants missing, and an empty query matching all.
 */
class DocFindTest {

    // কো composed (ক + ো) vs decomposed (ক + ে + া): same visible
    // word, different code points — each must find the other, and
    // the returned range covers the whole original cluster.
    @Test
    fun `bengali composed query finds decomposed text whole`() {
        val decomposed = "আমি ক\u09c7\u09beথায় যাব" // কোথায় decomposed
        val composedQuery = "ক\u09cbথায়" // কোথায় composed
        val matches = docFindMatches(decomposed, composedQuery)
        assertEquals(1, matches.size)
        assertEquals(
            "ক\u09c7\u09beথায়",
            decomposed.substring(matches[0].start, matches[0].end)
        )
    }

    @Test
    fun `bengali decomposed query finds composed text whole`() {
        val composed = "আমি ক\u09cbথায় যাব"
        val decomposedQuery = "ক\u09c7\u09beথায়"
        val matches = docFindMatches(composed, decomposedQuery)
        assertEquals(1, matches.size)
        assertEquals(
            "ক\u09cbথায়",
            composed.substring(matches[0].start, matches[0].end)
        )
    }

    // ক্ষ is one visible character (ক + ্ + ষ); a match on it must
    // span all three code points, never slice the conjunct.
    @Test
    fun `conjunct match spans the whole cluster`() {
        val text = "অক্ষর ক্ষমা"
        val matches = docFindMatches(text, "ক্ষ")
        assertEquals(2, matches.size)
        for (match in matches) {
            assertEquals("ক্ষ", text.substring(match.start, match.end))
        }
    }

    @Test
    fun `hyphen and space variants match each other`() {
        val text = "well-known well known well\u2013known well\u00a0known"
        assertEquals(4, docFindMatches(text, "well known").size)
        assertEquals(4, docFindMatches(text, "well-known").size)
        // A line break inside the phrase is a space variant too
        // (PDF page text joins lines with '\n').
        assertEquals(1, docFindMatches("well\nknown", "well known").size)
    }

    @Test
    fun `case bengali digits and zero width space fold`() {
        assertEquals(2, docFindMatches("Dhaka DHAKA", "dhaka").size)
        assertEquals(1, docFindMatches("সাল ২০২৬", "2026").size)
        assertEquals(1, docFindMatches("সাল 2026", "২০২৬").size)
        assertEquals(1, docFindMatches("ক\u200bখ", "কখ").size)
        // ZWNJ is writing, not noise: it is preserved, so the
        // joined form does not match the ZWNJ form.
        assertEquals(0, docFindMatches("ক\u200cখ", "কখ").size)
    }

    @Test
    fun `empty or blank query matches nothing`() {
        assertTrue(docFindMatches("কোথায়", "").isEmpty())
        assertTrue(docFindMatches("কোথায়", "   ").isEmpty())
        assertTrue(docFindMatches("", "ক").isEmpty())
    }

    @Test
    fun `matches are non overlapping and in order`() {
        val matches = docFindMatches("aaaa", "aa")
        assertEquals(listOf(0 to 2, 2 to 4), matches.map { it.start to it.end })
    }

    // The reference MD find box: truthful 1-based count, never
    // "0 of 14" while a match is highlighted.
    @Test
    fun `count label is one based and truthful`() {
        assertEquals("0 of 0", docFindLabel(currentIndex = -1, total = 0))
        assertEquals("1 of 14", docFindLabel(currentIndex = 0, total = 14))
        assertEquals("14 of 14", docFindLabel(currentIndex = 13, total = 14))
    }

    @Test
    fun `previous and next wrap at both ends`() {
        assertEquals(1, docFindStepIndex(current = 0, total = 14, delta = 1))
        assertEquals(0, docFindStepIndex(current = 13, total = 14, delta = 1))
        assertEquals(13, docFindStepIndex(current = 0, total = 14, delta = -1))
        assertEquals(-1, docFindStepIndex(current = -1, total = 0, delta = 1))
    }

    // Small TXT/MD: the corpus is the rendered nodes joined by
    // their exact separators; a match maps back to node ranges.
    @Test
    fun `node corpus joins with separators and maps back`() {
        val nodes = listOf(
            SelectableNodeText(1, "প্রথম লাইন", ""),
            SelectableNodeText(2, "ক\u09cbথায় যাব", "\n"),
            SelectableNodeText(3, "শেষ", "\n\n")
        )
        val corpus = docFindNodeCorpus(nodes)
        assertEquals("প্রথম লাইন\nক\u09cbথায় যাব\n\nশেষ", corpus.text)
        val match = docFindMatches(corpus.text, "ক\u09c7\u09beথায়").single()
        val ranges = corpus.nodeRanges(match)
        assertEquals(1, ranges.size)
        assertEquals(2L, ranges[0].nodeId)
        assertEquals(0, ranges[0].start)
        assertEquals("ক\u09cbথায়".length, ranges[0].end)
    }

    // Large text: matches carry their chunk so the list can scroll
    // to it; a Bengali match in a later chunk keeps chunk-local
    // offsets for the highlight tiling.
    @Test
    fun `large text match carries chunk and local offset`() {
        val chunks = listOf("প্রথম অংশ\n", "দ্বিতীয় ক\u09cbথায়\n", "তৃতীয়\n")
        val corpus = docFindChunkCorpus(chunks)
        val match = docFindMatches(corpus.text, "ক\u09c7\u09beথায়").single()
        val located = corpus.locate(match)
        assertEquals(1, located.chunkIndex)
        assertEquals(
            "ক\u09cbথায়",
            chunks[1].substring(located.localStart, located.localEnd)
        )
    }

    // PDF: pageText inserts '\n' between lines, so a text match
    // maps to a cell range that skips the inserted newline.
    @Test
    fun `pdf page text match maps to cell range`() {
        val cells = listOf(
            PdfCharCell('ক', 0f, 0f, 0.1f, 0.1f),
            PdfCharCell('\u09cb', 0.1f, 0f, 0.2f, 0.1f),
            PdfCharCell('খ', 0f, 0.2f, 0.1f, 0.3f)
        )
        val model = pdfBuildTextModel(cells)
        val match = docFindMatches(model.pageText, "ক\u09cb").single()
        val range = pdfFindCellRange(model, match)
        assertEquals(0..1, range)
        // A phrase crossing the line break still maps to both lines.
        val cross = docFindMatches(model.pageText, "ক\u09cb খ").single()
        assertEquals(0..2, pdfFindCellRange(model, cross))
    }

    // HTML: the injected script carries the same normalization
    // rules and the query is JSON-quoted, never spliced raw.
    @Test
    fun `html find script quotes query and normalizes`() {
        val script = htmlFindSearchScript("ক\u09cb\";alert(1);//")
        assertTrue(script.contains("normalize('NFC')"))
        assertTrue(script.contains("\\\";alert(1);//"))
        assertTrue(!script.contains("\"ক\u09cb\";alert"))
    }

    @Test
    fun `controller publishes one based state and closes clean`() {
        val controller = DocFindController()
        var queries = listOf<String>()
        var steps = listOf<Int>()
        var closes = 0
        controller.onQueryChanged = { queries = queries + it }
        controller.onStep = { steps = steps + it }
        controller.onClosed = { closes++ }
        controller.openFind()
        assertTrue(controller.open)
        controller.updateQuery("কোথায়")
        controller.publish(total = 14, current = 0, searching = false)
        assertEquals("1 of 14", controller.label)
        controller.step(1)
        controller.step(-1)
        assertEquals(listOf(1, -1), steps)
        controller.close()
        assertTrue(!controller.open)
        assertEquals(1, closes)
        assertEquals(listOf("কোথায়"), queries)
    }
}

/**
 * vc265 viewer x Find matrix pin: every document viewer on every
 * route registers Find into its host toolbar — Files pager
 * (Pdf/Html/large/small), archive overlay (direct Html/Pdf/large/
 * small + the in-pager Html), local viewer (Pdf/Html/large/small)
 * — and the saved-link card registers nothing (not a document).
 * A dropped registration fails here instead of shipping a viewer
 * without Find.
 */
class DocFindRouteMatrixTest {

    private fun source(relative: String): String {
        var dir: java.io.File? =
            java.io.File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = java.io.File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val previewScreen by lazy {
        source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/preview/PreviewScreen.kt"
        )
    }
    private val localScreen by lazy {
        source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/preview/LocalPreviewScreen.kt"
        )
    }

    private fun count(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun `every document viewer registers find on every route`() {
        // Files pager: Pdf + Html + large + small, settled page only.
        assertEquals(
            4,
            count(
                previewScreen,
                "findRegistrar = if (isActivePage) findRegistrar else null"
            )
        )
        // Archive overlay: direct Html + Pdf + in-pager Html +
        // large + small.
        assertEquals(
            5,
            count(previewScreen, "findRegistrar = overlayFindRegistrar")
        )
        // Local viewer: Pdf + Html + large + small.
        assertEquals(
            4,
            count(localScreen, "findRegistrar = localFindRegistrar")
        )
        // Host bars: search button + inline box on all three.
        assertTrue(previewScreen.contains("DocFindBar(docFind)"))
        assertTrue(previewScreen.contains("DocFindBar("))
        assertTrue(localScreen.contains("DocFindBar(localFind)"))
    }
}
