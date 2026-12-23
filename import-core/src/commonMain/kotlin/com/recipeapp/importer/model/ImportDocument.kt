package com.recipeapp.importer.model

import kotlinx.serialization.Serializable

@Serializable
enum class SourceKind { PDF, WEB, TEXT, IMAGE, YOUTUBE, MARKDOWN }

/** [structuredData] holds raw JSON-LD blocks. */
@Serializable
data class ImportDocument(
    val kind: SourceKind,
    val sourceUrl: String?,
    val title: String?,
    val pages: List<Page>,
    val plainText: String?,
    val images: List<ImageRef>,
    val structuredData: List<String>,
    val needsOcr: Boolean,
)

@Serializable
data class Page(
    val index: Int,
    val width: Double,
    val height: Double,
    val words: List<Word>,
)

@Serializable
data class Word(
    val text: String,
    val x: Double,
    val x2: Double,
    val y: Double,
    val y2: Double,
)

@Serializable
class ImageRef(
    val id: String,
    val mimeType: String,
    val bytes: ByteArray?,
    val url: String?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ImageRef) return false
        return id == other.id &&
            mimeType == other.mimeType &&
            url == other.url &&
            (bytes == null && other.bytes == null ||
                bytes != null && other.bytes != null && bytes.contentEquals(other.bytes))
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + (bytes?.contentHashCode() ?: 0)
        result = 31 * result + (url?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ImageRef(id=$id, mimeType=$mimeType, bytes=${bytes?.size ?: "null"} bytes, url=$url)"
}
