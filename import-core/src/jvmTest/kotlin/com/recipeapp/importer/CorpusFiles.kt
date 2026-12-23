package com.recipeapp.importer

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File

/** Reads a file under `corpus/sources/` (path relative to that directory); skips the test when it is not there. */
fun corpusFile(path: String): ByteArray {
    val dir = System.getProperty("corpus.dir")
    val file = dir?.let { File(it, "sources/$path") }
    assumeTrue(file != null && file.isFile, "corpus sources missing: see corpus/README.md")
    return file!!.readBytes()
}
