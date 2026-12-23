package com.recipeapp.core.importing

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.pdf.PdfBoxReader

/** Desktop [PdfReader]. */
class PdfBoxPdfReader(private val reader: PdfBoxReader = PdfBoxReader()) : PdfReader {
    override fun read(bytes: ByteArray): ImportDocument = reader.read(bytes)
}
