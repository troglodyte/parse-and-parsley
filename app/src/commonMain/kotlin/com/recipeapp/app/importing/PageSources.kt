package com.recipeapp.app.importing

/**
 * Takes photos of recipe pages with a document scanner. Android (C4): ML Kit Document Scanner, falling back to the
 * gallery. Returns the pages in order as JPEG/PNG/WebP bytes, a refusal with the reason, or null when cancelled.
 */
fun interface DocumentScanner {
    suspend fun scan(): PickResult?
}

/** Lets the user pick one or more existing images (screenshots, photos). Android (C4): `PickMultipleVisualMedia`. Null = cancelled. */
fun interface ImagePicker {
    suspend fun pick(): PickResult?
}
