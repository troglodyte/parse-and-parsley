package com.recipeapp.eval

import com.recipeapp.importer.ai.AiResult
import com.recipeapp.importer.ai.GeminiCloudProvider
import com.recipeapp.importer.ai.OnDeviceAiProvider
import com.recipeapp.importer.extract.ExtractorChain
import com.recipeapp.importer.extract.LayoutRuleExtractor
import com.recipeapp.importer.extract.RuleTextExtractor
import com.recipeapp.importer.extract.StructuredDataExtractor
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.readingOrderText
import io.ktor.client.HttpClient
import io.ktor.client.call.save
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.plugin
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.system.exitProcess

/** Cheapest stable Flash-Lite model per https://aistudio.google.com/docs/models and /docs/pricing, checked 2026-12-21. */
const val DEFAULT_GEMINI_MODEL = "gemini-3.1-flash-lite"

private const val USAGE = "usage: import-eval [--cloud] [--model <gemini-model-id>] [--save-drafts <dir>] [--check-page <out.html>]\n" +
    "       import-eval --export-inputs <dir>              (text for the phone)\n" +
    "       import-eval --score-drafts <dir>               (score <id>.json drafts from the phone)\n" +
    "       import-eval --ollama <model> [--save-drafts <dir>]  (on-device path, desktop stand-in model)\n" +
    "       import-eval --gemma <model> [--save-drafts <dir>]   (on-device path, Gemma on the Gemini API; needs GEMINI_API_KEY)"

private data class Options(
    val cloud: Boolean,
    val model: String,
    val checkPage: File?,
    val saveDrafts: File?,
    val exportInputs: File? = null,
    val scoreDrafts: File? = null,
    val ollama: String? = null,
    val gemma: String? = null,
)

private fun parseArgs(args: List<String>): Options? {
    var cloud = false
    var model = DEFAULT_GEMINI_MODEL
    var checkPage: File? = null
    var saveDrafts: File? = null
    var exportInputs: File? = null
    var scoreDrafts: File? = null
    var ollama: String? = null
    var gemma: String? = null
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--cloud" -> cloud = true
            "--model" -> model = args.getOrNull(++i) ?: return null
            "--check-page" -> checkPage = File(args.getOrNull(++i) ?: return null)
            "--save-drafts" -> saveDrafts = File(args.getOrNull(++i) ?: return null)
            "--export-inputs" -> exportInputs = File(args.getOrNull(++i) ?: return null)
            "--score-drafts" -> scoreDrafts = File(args.getOrNull(++i) ?: return null)
            "--ollama" -> ollama = args.getOrNull(++i) ?: return null
            "--gemma" -> gemma = args.getOrNull(++i) ?: return null
            else -> return null
        }
        i++
    }
    return Options(cloud, model, checkPage, saveDrafts, exportInputs, scoreDrafts, ollama, gemma)
}

fun main(args: Array<String>) {
    val options = parseArgs(args.toList()) ?: run { System.err.println(USAGE); exitProcess(2) }
    if (options.checkPage != null) {
        val corpusDir = System.getProperty("corpus.dir") ?: run {
            System.err.println("system property corpus.dir is not set"); exitProcess(2)
        }
        val corpus = Corpus(File(corpusDir))
        val html = CheckPage.render(CheckPage.load(corpus), CheckPage.skippedCount(corpus))
        options.checkPage.absoluteFile.also { it.parentFile?.mkdirs() }.writeText(html)
        println("wrote ${options.checkPage} (${html.length} chars)")
        return
    }
    if (options.exportInputs != null || options.scoreDrafts != null || options.ollama != null || options.gemma != null) {
        runBlocking { onDevice(corpusFromProperty(), options) }
        return
    }
    val apiKey = System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }
    if (options.cloud && apiKey == null) {
        System.err.println("--cloud requires the GEMINI_API_KEY environment variable")
        exitProcess(2)
    }
    val corpusDir = System.getProperty("corpus.dir") ?: run {
        System.err.println("system property corpus.dir is not set"); exitProcess(2)
    }
    runBlocking { evaluate(Corpus(File(corpusDir)), options, cloudApiKey(options.cloud, apiKey)) }
}

private fun corpusFromProperty(): Corpus = Corpus(File(System.getProperty("corpus.dir") ?: run {
    System.err.println("system property corpus.dir is not set"); exitProcess(2)
}))

/** The on-device (Nano) hand-off modes; see [DraftFiles]. */
private suspend fun onDevice(corpus: Corpus, options: Options) {
    options.exportInputs?.let { dir ->
        val files = DraftFiles.export(corpus, dir)
        println("wrote ${files.size} inputs to ${dir.absoluteFile}")
    }
    options.scoreDrafts?.let { dir -> println(DraftFiles.report(DraftFiles.score(corpus, dir), "ON-DEVICE drafts from ${dir.absoluteFile}")) }
    val standIn = options.ollama?.let { "OLLAMA $it" to { http: HttpClient -> OllamaTextModel(http, it) } }
        ?: options.gemma?.let { name ->
            val key = System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }
                ?: run { System.err.println("--gemma requires the GEMINI_API_KEY environment variable"); exitProcess(2) }
            "GEMMA $name" to { http: HttpClient -> GemmaTextModel(http, key, name) }
        }
        ?: return
    val (label, makeModel) = standIn
    val dir = options.saveDrafts ?: File("build/standin-drafts")
    dir.mkdirs()
    HttpClient(CIO) { install(HttpTimeout) { requestTimeoutMillis = LLM_REQUEST_TIMEOUT_MS; socketTimeoutMillis = LLM_REQUEST_TIMEOUT_MS } }.use { http ->
        val provider = OnDeviceAiProvider(makeModel(http))
        for (entry in DraftFiles.textEntries(corpus)) {
            val started = System.currentTimeMillis()
            val draftFile = File(dir, "${entry.id}.json")
            when (val r = provider.fromText(DraftFiles.inputText(corpus, entry), null)) {
                is AiResult.Ok -> { draftFile.writeText(draftJson.encodeToString(RecipeDraft.serializer(), r.draft)); println("${entry.id}: ok in ${System.currentTimeMillis() - started} ms") }
                is AiResult.Failure -> { draftFile.delete(); println("${entry.id}: FAILED ${r.kind}: ${r.detail}") }
            }
        }
    }
    println(DraftFiles.report(DraftFiles.score(corpus, dir), "$label (Nano stand-in, 4k budget), drafts in ${dir.absoluteFile}"))
}

/** The key for cloud calls: only with `--cloud`, so a key merely present in the environment never spends quota. */
internal fun cloudApiKey(cloudFlag: Boolean, envKey: String?): String? = envKey.takeIf { cloudFlag }

private class Row(
    val entry: ManifestEntry,
    val provenance: String,
    val passed: String,
    val warnings: String,
    val rule: SampleScore?,
    val ruleDraft: RecipeDraft?,
    val cloud: CloudOutcome?,
)

private class CloudOutcome(val draft: RecipeDraft?, val failure: String?, val score: SampleScore?, val usage: Usage)

private data class Usage(val prompt: Int = 0, val output: Int = 0) {
    operator fun plus(o: Usage) = Usage(prompt + o.prompt, output + o.output)
}

private suspend fun evaluate(corpus: Corpus, options: Options, apiKey: String?) {
    val chain = ExtractorChain(
        listOf(StructuredDataExtractor(), LayoutRuleExtractor(), RuleTextExtractor()),
        ai = emptyList(),
        cloudConsent = { false },
    )
    val usage = UsageRecorder()
    val http = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = LLM_REQUEST_TIMEOUT_MS
            socketTimeoutMillis = LLM_REQUEST_TIMEOUT_MS
        }
    }.also { usage.attachTo(it) }
    val gemini = apiKey?.let { GeminiCloudProvider(it, options.model, http) }

    val rows = try {
        corpus.entries().map { entry ->
            val doc = corpus.document(entry)
            val expected = corpus.expected(entry)
            val result = chain.run(doc)
            val cloud = gemini?.let { runCloud(it, usage, doc, expected) }
            toRow(entry, result, expected, cloud)
        }
    } finally {
        http.close()
    }
    print(rows, options)
    options.saveDrafts?.let { dir ->
        for (r in rows) {
            r.ruleDraft?.let { saveDraft(dir, r.entry.id, "rules", it) }
            r.cloud?.draft?.let { saveDraft(dir, r.entry.id, "cloud", it) }
        }
        println("drafts saved to ${dir.absoluteFile}")
    }
}

private val draftJson = Json { prettyPrint = true }

/** Writes [draft] as pretty JSON to `<dir>/<id>.<kind>.json`, creating [dir] if needed. */
internal fun saveDraft(dir: File, id: String, kind: String, draft: RecipeDraft): File {
    dir.mkdirs()
    return File(dir, "$id.$kind.json").also { it.writeText(draftJson.encodeToString(RecipeDraft.serializer(), draft)) }
}

private suspend fun runCloud(p: GeminiCloudProvider, usage: UsageRecorder, doc: ImportDocument, expected: RecipeDraft?): CloudOutcome {
    usage.reset()
    val result = try { when {
        doc.kind == SourceKind.YOUTUBE -> p.fromVideoUrl(requireNotNull(doc.sourceUrl))
        else -> p.fromText(doc.plainText ?: doc.readingOrderText(), null)
    } } catch (e: kotlinx.coroutines.CancellationException) { throw e
    } catch (e: Exception) { AiResult.Failure(com.recipeapp.importer.ai.AiFailureKind.NETWORK, "threw ${e::class.simpleName}") }
    return when (result) {
        is AiResult.Ok -> CloudOutcome(result.draft, null, expected?.let { Scorer.score(it, result.draft) }, usage.total)
        is AiResult.Failure -> CloudOutcome(null, "${result.kind}: ${result.detail}", null, usage.total)
    }
}

private fun toRow(entry: ManifestEntry, result: ImportResult, expected: RecipeDraft?, cloud: CloudOutcome?): Row =
    when (result) {
        is ImportResult.Success -> Row(
            entry, result.draft.provenance.name, result.report.passed.toString(),
            result.report.warnings.joinToString(",").ifEmpty { "-" },
            expected?.let { Scorer.score(it, result.draft) }, result.draft, cloud,
        )
        is ImportResult.Failure -> Row(entry, "-", "FAIL:${result.reason}", "-", expected?.let { Scorer.scoreMissing(it) }, null, cloud)
    }

private fun fmt(s: SampleScore) =
    "ing ${s.ingredientsMatched}/${s.ingredientsExpected} (+${s.extraIngredients}) | steps ${s.stepsMatched}/${s.stepsExpected}" +
        if (s.titleOk) "" else " | TITLE MISMATCH"

private fun print(rows: List<Row>, options: Options) {
    println("id | provenance | passed | warnings | ingredients m/e (+extra) | steps m/e | verifiedByUser")
    for (r in rows) {
        val scoreText = when {
            r.entry.expected == null -> "no expected yet"
            r.rule != null -> fmt(r.rule)
            else -> "no draft"
        }
        val gap = r.entry.knownRuleGap?.let { " | knownRuleGap: $it" }.orEmpty()
        println("${r.entry.id} | ${r.provenance} | ${r.passed} | ${r.warnings} | $scoreText | verified=${r.entry.verifiedByUser}$gap")
    }

    val scored = rows.filter { it.rule != null }
    val verified = scored.filter { it.entry.verifiedByUser }
    println()
    println(totals("TOTAL (verified only)", verified))
    val unverified = rows.filter { !it.entry.verifiedByUser }
    println("Unverified (${unverified.size}, not in totals): " + unverified.joinToString(", ") { it.entry.id }.ifEmpty { "none" })
    println(totals("Unverified, for information", scored.filter { !it.entry.verifiedByUser }))

    if (rows.any { it.cloud != null }) {
        println()
        println("CLOUD (${options.model})")
        println("id | ingredients m/e (+extra) | steps m/e | tokens prompt/output")
        var sum = Usage()
        for (r in rows) {
            val c = r.cloud ?: continue
            sum += c.usage
            val body = when {
                c.failure != null -> "FAILED ${c.failure}"
                c.score != null -> fmt(c.score)
                else -> "no expected yet (draft: ${c.draft?.ingredientGroups?.sumOf { it.items.size }} ingredients, ${c.draft?.steps?.size} steps)"
            }
            println("${r.entry.id} | $body | ${c.usage.prompt}/${c.usage.output}")
        }
        println("Cloud tokens total: prompt ${sum.prompt}, output ${sum.output}")
    }
}

private fun totals(label: String, rows: List<Row>): String =
    "$label: ${rows.size} samples | " + Totals.of(rows.mapNotNull { it.rule }).format()

/** Sums `usageMetadata` token counts from Gemini responses passing through the client. */
private class UsageRecorder {
    var total = Usage()
        private set

    fun reset() { total = Usage() }

    fun attachTo(client: HttpClient) {
        client.plugin(HttpSend).intercept { request ->
            val call = execute(request).save()
            val meta = runCatching {
                Json.parseToJsonElement(call.response.bodyAsText()).jsonObject["usageMetadata"] as? JsonObject
            }.getOrNull()
            if (meta != null) {
                total += Usage(
                    meta["promptTokenCount"]?.jsonPrimitive?.intOrNull ?: 0,
                    meta["candidatesTokenCount"]?.jsonPrimitive?.intOrNull ?: 0,
                )
            }
            call
        }
    }
}

/** Gemini (especially video) can take well over Ktor's default 15 s. */
private const val LLM_REQUEST_TIMEOUT_MS = 180_000L
