package com.recipeapp.importer.extract

import com.recipeapp.importer.pdf.PdfBoxReader
import java.io.File
import kotlin.test.Test

/** The committed browser printouts in `corpus/pdf`, through the desktop reader. */
class SingleColumnPdfTest {
    private fun read(name: String) =
        PdfBoxReader().read(File(checkNotNull(System.getProperty("corpus.dir")), "pdf/$name.pdf").readBytes())

    @Test fun plainPage() = SingleColumnExpectations.lemonBarleySoup(read("lemon-barley-soup"))
    @Test fun blogPageWithSidebarAndPageBreak() = SingleColumnExpectations.appleOatBars(read("apple-oat-bars"))
    @Test fun unnumberedSteps() = SingleColumnExpectations.skilletGreens(read("skillet-greens"))
    @Test fun recipeCardWithControls() = SingleColumnExpectations.beanAndSquashStew(read("bean-and-squash-stew"))
}
