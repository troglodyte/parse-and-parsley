package com.recipeapp.app

import android.content.Context
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.app.importing.PickResult
import com.recipeapp.core.importing.ImageScaler
import com.recipeapp.core.importing.PdfPageRenderer
import com.recipeapp.core.ocr.ImageTextReader
import com.recipeapp.core.ocr.OcrPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import java.io.File

/**
 * Debug builds only: picks images, runs them through the same scale-then-OCR steps as an import, and writes the pages as
 * `{"pages":[...]}` (the format of the `corpus/ocr` JSON fixtures) to `getExternalFilesDir("ocr-fixtures")`. Fetch with
 * `adb pull /sdcard/Android/data/<applicationId>/files/ocr-fixtures` (see app/README.md).
 */
class OcrFixtureRecorder(
    private val context: Context,
    private val picker: ImagePicker,
    private val scaler: ImageScaler,
    private val reader: ImageTextReader,
) {
    private val json = Json { prettyPrint = true }

    suspend fun record(): String {
        val picked = picker.pick() ?: return "Cancelled."
        val images = (picked as? PickResult.Pages)?.pages ?: return (picked as PickResult.Refused).message
        val dir = context.getExternalFilesDir("ocr-fixtures") ?: return "No external files directory."
        val pages = ArrayList<OcrPage>()
        for (bytes in images) {
            val scaled = withContext(Dispatchers.Default) { scaler.scale(bytes, PdfPageRenderer.WIDTH_PX, PdfPageRenderer.MAX_HEIGHT_PX) }
            pages += scaled?.let { reader.read(it) } ?: return "Could not read page ${pages.size + 1}."
        }
        val doc = JsonObject(mapOf("pages" to json.encodeToJsonElement(ListSerializer(OcrPage.serializer()), pages)))
        val file = File(dir, "fixture-${System.currentTimeMillis()}.json")
        withContext(Dispatchers.IO) { dir.mkdirs(); file.writeText(json.encodeToString(JsonObject.serializer(), doc)) }
        return "Wrote ${file.name} (${pages.size} page(s)) to ocr-fixtures."
    }
}
