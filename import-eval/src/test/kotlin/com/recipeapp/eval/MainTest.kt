package com.recipeapp.eval

import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MainTest {
    @Test fun keyInEnvironmentWithoutCloudFlagMakesNoCloudCalls() {
        assertNull(cloudApiKey(cloudFlag = false, envKey = "k"))
    }

    @Test fun cloudFlagUsesEnvironmentKey() {
        assertEquals("k", cloudApiKey(cloudFlag = true, envKey = "k"))
    }

    @Test fun saveDraftWritesPrettyJsonAndCreatesDir() {
        val dir = Files.createTempDirectory("drafts").toFile().resolve("nested")
        val draft = RecipeDraft("T", null, null, null, listOf(IngredientGroup(null, emptyList())), listOf("s"), emptyList(), null, null, Provenance.CLOUD_AI)
        val file = saveDraft(dir, "abc", "cloud", draft)
        assertEquals("abc.cloud.json", file.name)
        val text = file.readText()
        assertEquals(true, '\n' in text)
        assertEquals(draft, Json.decodeFromString(RecipeDraft.serializer(), text))
        dir.parentFile.deleteRecursively()
    }
}
