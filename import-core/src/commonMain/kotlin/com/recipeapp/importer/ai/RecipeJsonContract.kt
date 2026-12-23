package com.recipeapp.importer.ai

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The JSON shape every AI provider is asked to produce, and its mapping to [RecipeDraft]. */
object RecipeJsonContract {

    val prompt: String = """
        Extract the recipe from the source into JSON matching the given schema.
        Rules:
        - Extract only what the source states; never invent quantities, ingredients or steps.
        - Keep each ingredient's wording as written, with its amount if one is stated.
        - List every ingredient that is mentioned.
        - Give the steps as an ordered list, in the order they are performed, without step numbers.
        - If the source numbers its steps or separates them into paragraphs, return exactly one `steps` entry per source step, in order - never split a step into sentences or merge steps.
        - Copy step text verbatim from text sources (only fix line-wrap hyphenation and whitespace).
        - For video, write one step per distinct action.
        - Return one entry per source ingredient line, copied verbatim.
        - Put tips and serving suggestions in "notes".
        - If the source is a video, use both the spoken and the on-screen information.
        - Use null for yield and totalTime when they are not stated.
    """.trimIndent()

    val responseSchema: JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("title") { put("type", "STRING") }
            putJsonObject("yield") { put("type", "STRING"); put("nullable", true) }
            putJsonObject("totalTime") { put("type", "STRING"); put("nullable", true) }
            putJsonObject("ingredientGroups") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("name") { put("type", "STRING"); put("nullable", true) }
                        putJsonObject("items") {
                            put("type", "ARRAY")
                            putJsonObject("items") { put("type", "STRING") }
                        }
                    }
                    putJsonArray("required") { add(JsonPrimitive("items")) }
                }
            }
            putJsonObject("steps") {
                put("type", "ARRAY")
                putJsonObject("items") { put("type", "STRING") }
            }
            putJsonObject("notes") {
                put("type", "ARRAY")
                putJsonObject("items") { put("type", "STRING") }
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("title"))
            add(JsonPrimitive("ingredientGroups"))
        }
    }

    /**
     * Null when [json] is not a JSON object with an `ingredientGroups` array and (when [requireTitle]) a non-blank
     * `title`. Without [requireTitle] a missing title becomes "" (a later chunk of a long source).
     */
    fun toDraft(json: String, provenance: Provenance, sourceUrl: String?, requireTitle: Boolean = true): RecipeDraft? {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
        val title = root.string("title")?.trim()?.ifEmpty { null } ?: if (requireTitle) return null else ""
        val groups = (root["ingredientGroups"] as? JsonArray) ?: return null
        return RecipeDraft(
            title = title,
            yield = root.string("yield")?.ifBlank { null },
            totalTime = root.string("totalTime")?.ifBlank { null },
            description = null,
            ingredientGroups = groups.mapNotNull { (it as? JsonObject)?.toGroup() },
            steps = root.strings("steps").map { it.replace(STEP_NUMBER, "") },
            notes = root.strings("notes"),
            sourceUrl = sourceUrl,
            heroImage = null,
            provenance = provenance,
        )
    }

    /** "1 Heat", "2. Stir", "3) Serve": small models keep source step numbers despite the prompt. */
    private val STEP_NUMBER = Regex("""^(?:[Ss]tep\s*)?\d{1,2}[.):]?\s+(?=\p{Lu})""")

    /** The outermost `{...}` in model output, which small models often wrap in code fences or prose; null if none. */
    fun jsonObjectIn(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start in 0 until end) text.substring(start, end + 1) else null
    }

    private fun JsonObject.toGroup(): IngredientGroup =
        IngredientGroup(
            name = string("name")?.ifBlank { null },
            items = strings("items").map { IngredientLineParser.parse(it) },
        )

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
