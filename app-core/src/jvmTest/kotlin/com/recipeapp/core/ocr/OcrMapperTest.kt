package com.recipeapp.core.ocr

import com.recipeapp.importer.model.SourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OcrMapperTest {
    private fun line(text: String, left: Int, top: Int, confidence: Float = 0.95f, charWidth: Int = 20): OcrLine {
        var x = left
        val elements = text.split(' ').map { w ->
            OcrElement(w, OcrBox(x, top, x + charWidth * w.length, top + 30)).also { x += charWidth * (w.length + 1) }
        }
        return OcrLine(text, OcrBox(left, top, x - charWidth, top + 30), confidence, elements)
    }

    private fun page(vararg lines: OcrLine, width: Int = 1000, height: Int = 1400) = OcrPage(width, height, lines.toList())

    @Test
    fun singleColumnReadsTopToBottomEvenWhenInputIsShuffled() {
        val p = page(line("third", 100, 300), line("first", 100, 100), line("second", 100, 200))
        assertEquals("first\nsecond\nthird", OcrMapper.map(listOf(p)).document.plainText)
    }

    @Test
    fun twoColumnsReadLeftColumnThenRightColumn() {
        val p = page(
            line("L1 left one", 60, 200), line("R1 right one", 560, 200),
            line("L2 left two", 60, 260), line("R2 right two", 560, 260),
            line("L3 left three", 60, 320), line("R3 right three", 560, 320),
        )
        assertEquals(
            "L1 left one\nL2 left two\nL3 left three\nR1 right one\nR2 right two\nR3 right three",
            OcrMapper.map(listOf(p)).document.plainText,
        )
    }

    @Test
    fun aFullWidthTitleComesFirstAndAFullWidthLineSeparatesBands() {
        val p = page(
            line("Big title across both columns of the page", 60, 60, charWidth = 22),
            line("L1 left col a", 60, 200), line("R1 right col b", 560, 200), line("L2 left col c", 60, 260), line("R2 right col d", 560, 260),
            line("Full width caption that crosses the gutter between", 60, 400, charWidth = 17),
            line("L3 left col e", 60, 500), line("R3 right col f", 560, 500), line("L4 left col g", 60, 560), line("R4 right col h", 560, 560),
        )
        val text = OcrMapper.map(listOf(p)).document.plainText!!.lines()
        assertEquals(
            listOf(
                "Big title across both columns of the page",
                "L1 left col a", "L2 left col c", "R1 right col b", "R2 right col d",
                "Full width caption that crosses the gutter between",
                "L3 left col e", "L4 left col g", "R3 right col f", "R4 right col h",
            ),
            text,
        )
    }

    @Test
    fun aRaggedSingleColumnIsNotSplitIntoColumns() {
        val p = page(
            line("short", 100, 100), line("A much longer line of text here", 100, 160),
            line("Mid length line", 100, 220), line("x", 100, 280),
        )
        assertEquals("short\nA much longer line of text here\nMid length line\nx", OcrMapper.map(listOf(p)).document.plainText)
    }

    @Test
    fun pagesKeepTheirOrderAndAreScaledToPdfLikeUnits() {
        val p1 = page(line("alpha", 100, 100), width = 1224, height = 1584)
        val p2 = page(line("beta", 100, 100), width = 1224, height = 1584)
        val doc = OcrMapper.map(listOf(p1, p2)).document
        assertEquals(SourceKind.IMAGE, doc.kind)
        assertFalse(doc.needsOcr)
        assertEquals("alpha\nbeta", doc.plainText)
        assertEquals(listOf(0, 1), doc.pages.map { it.index })
        // 1224 px wide -> 612 units: scale 0.5.
        assertEquals(612.0, doc.pages[0].width)
        assertEquals(792.0, doc.pages[0].height)
        val w = doc.pages[0].words.single()
        assertEquals("alpha", w.text)
        assertEquals(50.0, w.x)
        assertEquals(100.0, w.x2)
    }

    @Test
    fun wordsOfOneLineShareTheLineBaseline() {
        val jittery = OcrLine(
            "two words", OcrBox(0, 100, 400, 140), 0.9f,
            listOf(OcrElement("two", OcrBox(0, 103, 150, 141)), OcrElement("words", OcrBox(200, 98, 400, 139))),
        )
        val words = OcrMapper.map(listOf(OcrPage(612, 792, listOf(jittery)))).document.pages.single().words
        assertEquals(1, words.map { it.y }.toSet().size)
        assertEquals(1, words.map { it.y2 }.toSet().size)
        assertTrue(words.all { it.y > it.y2 }, "y is the bottom (baseline), y2 the top, like PDF words")
    }

    @Test
    fun aLineWithoutElementsGetsWordsSplitFromItsText() {
        val bare = OcrLine("a b c", OcrBox(0, 0, 300, 20), 0.9f, emptyList())
        val words = OcrMapper.map(listOf(OcrPage(612, 792, listOf(bare)))).document.pages.single().words
        assertEquals(listOf("a", "b", "c"), words.map { it.text })
        assertTrue(words[0].x2 <= words[1].x && words[1].x2 <= words[2].x)
    }

    @Test
    fun lowConfidenceLinesAreReportedAtTheNamedThreshold() {
        assertEquals(0.6f, OcrMapper.LOW_CONFIDENCE_THRESHOLD)
        val p = page(
            line("clear", 100, 100, confidence = 0.9f),
            line("borderline", 100, 160, confidence = OcrMapper.LOW_CONFIDENCE_THRESHOLD),
            line("smudged", 100, 220, confidence = 0.59f),
        )
        assertEquals(listOf("smudged"), OcrMapper.map(listOf(p)).lowConfidenceLines)
    }

    @Test
    fun aDigitInsideAWordIsReportedHoweverSureTheReaderWas() {
        fun reported(text: String) = OcrMapper.map(listOf(page(line(text, 100, 100, confidence = 0.95f)))).lowConfidenceLines
        listOf("1 teasp00n ground cumin", "1 teasp0on salt", "(chopped t0matoes)", "2 cups fl0ur, sifted").forEach {
            assertEquals(listOf(it), reported(it))
        }
        listOf(
            "1 teaspoon cumin", "500g flour", "1lb2oz beef", "2x4 inch pieces", "vitamin B12", "H2O", "Serves 4-6",
            "1½ cups milk", "www.cook4you.com",
        ).forEach { assertEquals(emptyList(), reported(it), it) }
    }

    @Test
    fun aLineBothUnsureAndGarbledIsReportedOnce() {
        val p = page(line("1 teasp00n cumin", 100, 100, confidence = 0.3f))
        assertEquals(listOf("1 teasp00n cumin"), OcrMapper.map(listOf(p)).lowConfidenceLines)
    }

    @Test
    fun blankLinesAreDroppedAndEmptyInputGivesAnEmptyDocument() {
        val blank = OcrLine("  ", OcrBox(0, 0, 10, 10), 0.9f, emptyList())
        val doc = OcrMapper.map(listOf(OcrPage(100, 100, listOf(blank)), OcrPage(0, 0, emptyList()))).document
        assertEquals("", doc.plainText)
        assertTrue(doc.pages.all { it.words.isEmpty() })
        assertEquals(emptyList(), OcrMapper.map(emptyList()).document.pages)
    }
}
