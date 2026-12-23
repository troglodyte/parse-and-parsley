package com.recipeapp.core.markdown

/** Zip archives of named byte entries. Entry names use `/`. Platform-specific, because there is no common zip. */
expect object ZipFiles {
    fun pack(entries: Map<String, ByteArray>): ByteArray

    /** Skips directories. Throws [IllegalArgumentException] for an unsafe name (`..`, absolute) or an archive over 256 MB. */
    fun unpack(bytes: ByteArray): Map<String, ByteArray>
}
