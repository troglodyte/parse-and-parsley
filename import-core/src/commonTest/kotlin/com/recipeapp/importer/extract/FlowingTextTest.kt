package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word
import kotlin.test.Test
import kotlin.test.assertEquals

class FlowingTextTest {
    /** One drawn line: text, baseline, left edge and glyph height; every character is 5 points wide. */
    private class L(val text: String, val y: Double, val x: Double = 40.0, val h: Double = 7.0)

    private fun page(index: Int, vararg lines: L) = Page(index, 600.0, 800.0, lines.flatMap { l ->
        var x = l.x
        l.text.split(" ").map { t -> Word(t, x, x + t.length * 5, l.y, l.y - l.h).also { x += (t.length + 1) * 5 } }
    })

    private fun text(vararg pages: Page, title: String? = null) =
        ImportDocument(SourceKind.PDF, null, title, pages.toList(), null, emptyList(), emptyList(), false).flowingText().lines()

    private val wide = "Stir the pot slowly for as long as the page is wide and"

    @Test fun aStepBrokenByThePageEndIsJoinedAcrossTheFooter() = assertEquals(
        listOf("1. $wide then serve.", "2. Eat."),
        text(
            page(0, L("1. $wide", 700.0), L("https://example.com/soup 1/2", 780.0, h = 5.0)),
            page(1, L("then serve.", 80.0), L("2. Eat.", 93.0), L("https://example.com/soup 2/2", 780.0, h = 5.0)),
        ),
    )

    @Test fun marginLinesRepeatedOnEveryPageAreDropped() = assertEquals(
        listOf("One.", "Two."),
        text(page(0, L("The Tin Kettle", 20.0), L("One.", 100.0)), page(1, L("The Tin Kettle", 20.0), L("Two.", 100.0))),
    )

    @Test fun aLineRepeatedOutsideTheMarginIsKept() = assertEquals(
        listOf("Salt", "Salt"), text(page(0, L("Salt", 300.0)), page(1, L("Salt", 300.0))),
    )

    @Test fun aCapitalisedWordThatDidNotFitIsJoined() = assertEquals(
        listOf("$wide Parmesan goes in."), text(page(0, L(wide, 100.0), L("Parmesan goes in.", 113.0))),
    )

    @Test fun aSidebarDoesNotWidenTheColumnBesideIt() = assertEquals(
        listOf("About me and my one good pan", "$wide Parmesan goes in."),
        text(page(0, L("About me and my one good pan", 100.0, x = 400.0), L(wide, 100.0), L("Parmesan goes in.", 113.0))),
    )

    @Test fun ingredientsWithoutBulletsStayApart() = assertEquals(
        listOf("2 cups finely grated sharp cheddar cheese", "Salt and pepper", "1 egg"),
        text(page(0, L("2 cups finely grated sharp cheddar cheese", 100.0), L("Salt and pepper", 113.0), L("1 egg", 126.0))),
    )

    @Test fun aParagraphGapIsNotJoined() = assertEquals(
        listOf("$wide so on", wide, "Then rest it."),
        text(page(0, L(wide, 100.0), L("so on", 113.0), L(wide, 137.0), L("Then rest it.", 161.0))),
    )

    @Test fun tickBoxesBecomeBullets() = assertEquals(
        listOf("• 1 egg", "• 2 limes"), text(page(0, L("▢ 1 egg", 100.0), L("☐ 2 limes", 113.0))),
    )

    @Test fun onlyHeadingsAsLargeAsIngredientsEndTheSection() = assertEquals(
        listOf("# Plum Pie", "Ingredients", "Dough", "2 cups flour, sifted", "# Comments"),
        text(page(0, L("Plum Pie", 90.0, h = 15.0), L("Ingredients", 130.0, h = 12.0), L("Dough", 160.0, h = 9.0),
            L("2 cups flour, sifted", 180.0), L("Comments", 220.0, h = 12.0))),
    )

    @Test fun theHeadingNamedInTheDocumentTitleComesFirst() = assertEquals(
        listOf("# Plum Pie", "# THE TIN KETTLE", "A pie for late summer, when plums are cheap."),
        text(page(0, L("THE TIN KETTLE", 70.0, h = 20.0), L("Plum Pie", 110.0, h = 15.0),
            L("A pie for late summer, when plums are cheap.", 140.0)), title = "Plum Pie - The Tin Kettle"),
    )

    @Test fun shortIngredientsStayApartInLowerCaseAndAcrossPages() = assertEquals(
        listOf(wide + " so on.", "2 tablespoons olive oil", "salt and pepper", "1 onion", "kosher salt"),
        text(
            page(0, L(wide, 100.0), L("so on.", 113.0)),
            page(1, L("2 tablespoons olive oil", 100.0), L("salt and pepper", 113.0), L("1 onion", 126.0)),
            page(2, L("kosher salt", 100.0)),
        ),
    )

    @Test fun aLongIngredientThatIsNotFullStaysApart() = assertEquals(
        listOf("$wide so on.", "3 tablespoons olive oil, plus more", "kosher salt"),
        text(page(0, L(wide, 100.0), L("so on.", 113.0), L("3 tablespoons olive oil, plus more", 140.0), L("kosher salt", 153.0))),
    )

    @Test fun slightlyTallerBoldWordsDoNotSplitALine() = assertEquals(
        listOf("$wide then serve."), text(page(0, L(wide, 100.0, h = 7.5), L("then serve.", 113.0))),
    )

    @Test fun pageNumbersOfOtherBrowsersAreDropped() = assertEquals(
        listOf("1. $wide then serve."),
        text(
            page(0, L("1. $wide", 700.0), L("1 of 2 12/23/26, 11:18", 780.0)),
            page(1, L("then serve.", 80.0), L("https://example.com/soup Page 2 of 2", 780.0)),
        ),
    )

    @Test fun aSidebarLineJustAboveDoesNotHideTheLineStep() = assertEquals(
        listOf("About me", "$wide then serve."),
        text(page(0, L("About me", 96.0, x = 400.0), L(wide, 100.0), L("then serve.", 113.0))),
    )

    @Test fun oddWordsAreHarmless() {
        assertEquals(listOf("a b"), text(page(0, L("a  b", 100.0, h = 0.0))))
        assertEquals(listOf(""), text(page(0)))
    }
}
