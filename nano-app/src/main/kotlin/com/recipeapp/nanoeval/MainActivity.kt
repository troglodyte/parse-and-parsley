package com.recipeapp.nanoeval

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.prompt.Generation
import com.recipeapp.importer.ai.AiResult
import com.recipeapp.importer.ai.GeminiNanoProvider
import com.recipeapp.importer.ai.NanoStatus
import com.recipeapp.importer.ai.nanoStatus
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.time.measureTimedValue

/**
 * Runs every `inputs/<id>.txt` in this app's external files dir through Gemini Nano and writes `drafts/<id>.json`
 * plus `drafts/log.txt`. Runs in the foreground with the screen kept on: Nano blocks background use.
 * See nano-app/README.md for the adb push / pull commands.
 */
class MainActivity : ComponentActivity() {
    private lateinit var log: TextView
    private val model by lazy { Generation.getClient() }
    private val json = Json { prettyPrint = true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log = TextView(this).apply { setTextIsSelectable(true) }
        val download = Button(this).apply { text = "Download model"; setOnClickListener { download() } }
        val run = Button(this).apply { text = "Run all inputs"; setOnClickListener { runAll(this) } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(download)
            addView(run)
            addView(ScrollView(context).apply { addView(log) })
        })
        lifecycleScope.launch {
            val status = runCatching { model.nanoStatus() }.getOrElse { "error: ${it.message}" }
            say("Nano status: $status${if (status == NanoStatus.AVAILABLE) " (base model ${model.getBaseModelName()})" else ""}")
            say("Inputs: ${inputs().size} files in ${inputDir()}")
        }
    }

    private fun download() = lifecycleScope.launch {
        model.download().collect { s ->
            when (s) {
                is DownloadStatus.DownloadStarted -> say("download started")
                is DownloadStatus.DownloadProgress -> say("downloaded ${s.totalBytesDownloaded} bytes")
                is DownloadStatus.DownloadCompleted -> say("download complete")
                is DownloadStatus.DownloadFailed -> say("download failed: ${s.e.message}")
                else -> say("download: $s")
            }
        }
    }

    private fun runAll(button: Button) = lifecycleScope.launch {
        button.isEnabled = false
        val out = File(getExternalFilesDir(null), "drafts").apply { mkdirs() }
        val logFile = File(out, "log.txt").apply { writeText("") }
        val provider = GeminiNanoProvider(model)
        for (input in inputs()) {
            val id = input.nameWithoutExtension
            val (result, took) = measureTimedValue {
                runCatching { provider.fromText(input.readText(), null) }
                    .getOrElse { AiResult.Failure(com.recipeapp.importer.ai.AiFailureKind.NETWORK, "threw ${it::class.simpleName}: ${it.message}") }
            }
            val line = when (result) {
                is AiResult.Ok -> {
                    File(out, "$id.json").writeText(json.encodeToString(RecipeDraft.serializer(), result.draft))
                    "$id | ok | ${took.inWholeMilliseconds} ms | ${result.draft.ingredientGroups.sumOf { it.items.size }} ingredients, ${result.draft.steps.size} steps"
                }
                is AiResult.Failure -> "$id | FAILED ${result.kind}: ${result.detail} | ${took.inWholeMilliseconds} ms"
            }
            logFile.appendText(line + "\n")
            say(line)
        }
        say("done: results in $out")
        button.isEnabled = true
    }

    private fun inputDir() = File(getExternalFilesDir(null), "inputs")
    private fun inputs() = inputDir().listFiles { f -> f.extension == "txt" }.orEmpty().sortedBy { it.name }

    private fun say(text: String) { log.append(text + "\n") }
}
