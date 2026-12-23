package com.recipeapp.core.importing

import android.content.Context
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.pdf.AndroidPdfBoxReader

/** Android [PdfReader] (pdfbox-android). */
class AndroidPdfReader(context: Context) : PdfReader {
    private val reader = AndroidPdfBoxReader(context)
    override fun read(bytes: ByteArray): ImportDocument = reader.read(bytes)
}
