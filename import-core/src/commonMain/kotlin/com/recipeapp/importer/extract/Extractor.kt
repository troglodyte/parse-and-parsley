package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.RecipeDraft

/** Turns an [ImportDocument] into a draft; null means "not my kind of input". */
fun interface Extractor {
    fun extract(doc: ImportDocument): RecipeDraft?

    /** Like [extract], plus source lines the extractor could not place in the draft. */
    fun extractWithLeftovers(doc: ImportDocument): Pair<RecipeDraft, List<String>>? =
        extract(doc)?.let { it to emptyList() }
}
