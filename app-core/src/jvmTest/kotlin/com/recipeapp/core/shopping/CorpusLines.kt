package com.recipeapp.core.shopping

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Every raw ingredient line of `corpus/expected`, each with the file it came from. */
fun corpusLines(): List<Pair<String, String>> {
    val dir = File(checkNotNull(System.getProperty("corpus.dir")) { "corpus.dir not set" }, "expected")
    val files = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
    val lines = files.flatMap { file ->
        Json.parseToJsonElement(file.readText()).jsonObject.getValue("ingredientGroups").jsonArray
            .flatMap { it.jsonObject.getValue("items").jsonArray }
            .map { file.name to it.jsonObject.getValue("raw").jsonPrimitive.content }
    }
    check(files.size >= 11 && lines.size >= 90) { "corpus not loaded: ${files.size} files, ${lines.size} lines" }
    return lines
}

fun line(raw: String, id: String = raw, addition: String? = "a1", title: String? = "Soup", checked: Boolean = false) =
    ShoppingLine(id, addition, addition?.let { "r-$it" }, if (addition == null) null else title, raw, checked)
