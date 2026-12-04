package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.model.DocumentaryCategory
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.DocumentarySource
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.QualityCheckItem
import com.example.model.ReferenceAttachment
import com.example.model.TimelineMilestone
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

private const val TAG = "DocumentaryAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L
private const val MAX_INLINE_BYTES = 18 * 1024 * 1024 // < 20MB Firebase AI inline limit

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class ResearchResult(
    val title: String,
    val logline: String,
    val historicalPeriod: String,
    val researchSummary: String,
    val establishedFacts: List<String>,
    val disputedAccounts: List<String>,
    val pronunciationGuide: List<String>,
    val sources: List<DocumentarySource>,
    val timelineEvents: List<TimelineMilestone>
)

data class QualityAuditResult(
    val qcScore: Int,
    val qcSummary: String,
    val checks: List<QualityCheckItem>
)

class DocumentaryAiService {

    private val systemIntegrityInstruction = content {
        text(
            """
            You are ULTRON AI Documentary Production Studio, an authoritative historical, scientific, and investigative documentary showrunner and fact-checker.
            STRICT EDITORIAL & HISTORICAL INTEGRITY RULES:
            1. Never invent historical events, quotations, dates, archival documents, or scholarly sources.
            2. Clearly distinguish established historical consensus from disputed, uncertain, or legendary accounts.
            3. Every factual claim must trace to real, reputable historical scholarship, primary chronicles, or user-provided sources.
            4. Visual prompts depicting historical scenes must specify period-accurate architecture, clothing, and environments, and clearly mark dramatizations or reconstructions so they are never mislabeled as authentic historical photographs.
            5. Respect the requested narration language and include accurate pronunciation guidance for historical names and places.
            """.trimIndent()
        )
    }

    // --- STRUCTURED SCHEMAS ---

    private val researchSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Compelling, dignified documentary title"),
            "logline" to Schema.string("1-2 sentence cinematic documentary premise"),
            "historicalPeriod" to Schema.string("Exact era and geographical scope"),
            "researchSummary" to Schema.string("Comprehensive verified historical synthesis"),
            "establishedFacts" to Schema.array(
                Schema.string("Verified consensus factual claim with date/context"),
                "4 to 8 established historical facts"
            ),
            "disputedAccounts" to Schema.array(
                Schema.string("Disputed account, scholarly debate, or historical uncertainty"),
                "2 to 5 disputed or debated points"
            ),
            "pronunciationGuide" to Schema.array(
                Schema.string("Historical Name (PHONETIC-GUIDE) — brief context"),
                "3 to 8 pronunciation entries for historical names and places"
            ),
            "sources" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string("Real book, chronicle, archive, or academic paper title"),
                        "authorOrOrigin" to Schema.string("Author, historian, or archive institution"),
                        "year" to Schema.string("Publication or composition year"),
                        "reliability" to Schema.string("Primary Source / Peer-Reviewed / Academic Archive")
                    )
                ),
                "4 to 8 real cited sources"
            ),
            "timelineEvents" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "dateLabel" to Schema.string("Exact year or era label"),
                        "title" to Schema.string("Milestone event name"),
                        "location" to Schema.string("Geographical location"),
                        "summary" to Schema.string("1 sentence factual summary")
                    )
                ),
                "5 to 8 chronological events"
            )
        )
    )

    private val sceneItemSchema = Schema.obj(
        properties = mapOf(
            "chapterTitle" to Schema.string("Chapter name from the documentary structure"),
            "sceneTitle" to Schema.string("Concise cinematic scene title"),
            "visualStyle" to Schema.enumeration(
                HistoricalVisualStyle.entries.map { it.name },
                "Historical visual generation style preset"
            ),
            "narrationText" to Schema.string("Rich documentary voiceover narration in the requested language"),
            "visualPrompt" to Schema.string("Detailed English art-direction prompt for historically accurate period visuals, forbidding modern objects"),
            "durationSeconds" to Schema.integer("Scene duration in seconds (10 to 30)"),
            "reconstructionLabeled" to Schema.boolean("True whenever the visual is an AI historical reconstruction or dramatization"),
            "factStatus" to Schema.enumeration(
                listOf("ESTABLISHED", "DISPUTED", "RECONSTRUCTION"),
                "Verification classification"
            ),
            "dateLabel" to Schema.string("On-screen date stamp, e.g. '830 CE'"),
            "locationLabel" to Schema.string("On-screen location label, e.g. 'Baghdad, Abbasid Caliphate'"),
            "keyFigures" to Schema.string("Notable historical people shown or referenced"),
            "subtitleCue" to Schema.string("Clean concise subtitle text matching the narration"),
            "soundCue" to Schema.string("Ambient sound design and score transition cue"),
            "transitionStyle" to Schema.enumeration(
                listOf("CROSSFADE", "DIP_TO_BLACK", "KEN_BURNS_PUSH", "MAP_WIPE"),
                "Editing transition style"
            ),
            "citationRef" to Schema.string("Source reference supporting factual claims in this scene"),
            "disputedNote" to Schema.string("Note if any historical detail is debated, or empty string")
        ),
        optionalProperties = listOf("disputedNote", "keyFigures")
    )

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "scenes" to Schema.array(
                sceneItemSchema,
                "Ordered sequence of 6 to 8 documentary scenes covering all selected chapters"
            )
        )
    )

    private val qcSchema = Schema.obj(
        properties = mapOf(
            "qcScore" to Schema.integer("Overall quality score from 0 to 100"),
            "qcSummary" to Schema.string("Executive pre-render quality control assessment"),
            "checks" to Schema.array(
                Schema.obj(
                    properties = mapOf(
                        "category" to Schema.string("Check category name"),
                        "status" to Schema.enumeration(listOf("PASS", "WARNING", "FLAGGED"), "Check status"),
                        "detail" to Schema.string("Specific diagnostic finding and recommendation")
                    )
                ),
                "Exactly 8 documentary quality control checks"
            )
        )
    )

    // --- LAZY MODEL INITIALIZATION WITH EXPLICIT THINKING CONFIG ---

    private fun buildJsonModel(modelName: String, level: ThinkingLevel, schema: Schema, maxTokens: Int): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemIntegrityInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryResearchModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, researchSchema, 8192)
    }
    private val fallbackResearchModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, researchSchema, 8192)
    }

    private val primaryStoryboardModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, storyboardSchema, 8192)
    }
    private val fallbackStoryboardModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, storyboardSchema, 8192)
    }

    private val primarySceneRevisionModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, sceneItemSchema, 4096)
    }
    private val fallbackSceneRevisionModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, sceneItemSchema, 4096)
    }

    private val primaryQcModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, qcSchema, 4096)
    }
    private val fallbackQcModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, qcSchema, 4096)
    }

    private fun createImageModel(format: OutputFormat): GenerativeModel {
        val ratio = when (format) {
            OutputFormat.YOUTUBE_16_9 -> AspectRatio.LANDSCAPE_16x9
            OutputFormat.SHORTS_9_16 -> AspectRatio.PORTRAIT_9x16
            OutputFormat.SQUARE_1_1 -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(ratio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun streamJsonWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content
    ): String {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; switching to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; switching to fallback", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            val sb = StringBuilder()
            fallback.generateContentStream(promptContent).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            sb.toString()
        }
    }

    // --- STAGE 1: HISTORICAL RESEARCH & FACT-CHECK ---

    suspend fun conductResearch(
        context: Context,
        topic: String,
        category: DocumentaryCategory,
        narrationPreset: NarrationPreset,
        userTranscript: String,
        userSources: List<String>,
        attachments: List<ReferenceAttachment>
    ): ResearchResult = withContext(Dispatchers.IO) {
        val prompt = buildMultimodalResearchContent(
            context = context,
            topic = topic,
            category = category,
            narrationPreset = narrationPreset,
            userTranscript = userTranscript,
            userSources = userSources,
            attachments = attachments
        )
        val rawJson = streamJsonWithFallback(primaryResearchModel, fallbackResearchModel, prompt)
        require(rawJson.isNotBlank()) { "AI research returned an empty response." }

        val json = JSONObject(rawJson)
        val sources = parseSourcesArray(json.optJSONArray("sources"))
        val timeline = parseTimelineArray(json.optJSONArray("timelineEvents"))
        ResearchResult(
            title = json.optString("title", topic).ifBlank { topic },
            logline = json.optString("logline", ""),
            historicalPeriod = json.optString("historicalPeriod", ""),
            researchSummary = json.optString("researchSummary", ""),
            establishedFacts = parseStringArray(json.optJSONArray("establishedFacts")),
            disputedAccounts = parseStringArray(json.optJSONArray("disputedAccounts")),
            pronunciationGuide = parseStringArray(json.optJSONArray("pronunciationGuide")),
            sources = sources,
            timelineEvents = timeline
        )
    }

    private fun buildMultimodalResearchContent(
        context: Context,
        topic: String,
        category: DocumentaryCategory,
        narrationPreset: NarrationPreset,
        userTranscript: String,
        userSources: List<String>,
        attachments: List<ReferenceAttachment>
    ): Content = content {
        val sourcesBlock = if (userSources.isNotEmpty()) {
            "\nUser-provided historical sources:\n" + userSources.joinToString("\n") { "- $it" }
        } else ""
        val transcriptBlock = if (userTranscript.isNotBlank()) {
            "\nUser-provided transcript / research notes:\n${userTranscript.take(8000)}"
        } else ""

        text(
            """
            Conduct rigorous documentary research and fact-checking for the following production:
            - Topic: $topic
            - Documentary Category: ${category.displayName} (${category.editorialStyle})
            - Narration Language Target: ${narrationPreset.languageName} (${narrationPreset.displayName})
            $sourcesBlock
            $transcriptBlock

            Instructions:
            1. Synthesize reliable historical/scientific facts in chronological sequence.
            2. Cross-check dates, figures, and places; never fabricate events, quotations, or citations.
            3. Explicitly separate established consensus facts from disputed accounts or historiographical debates.
            4. Provide a pronunciation guide for key historical names, dynasties, or terms.
            5. Include real bibliographic sources and a chronological timeline for map/timeline graphics.
            """.trimIndent()
        )

        var accumulatedInlineBytes = 0L
        attachments.take(4).forEach { attachment ->
            try {
                if (attachment.extractedText != null) {
                    text("Attached document (${attachment.name}):\n${attachment.extractedText.take(4000)}")
                } else {
                    val uri = Uri.parse(attachment.uriString)
                    when {
                        attachment.mimeType.startsWith("image/") -> {
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream)
                                if (bmp != null) {
                                    val scaled = downscaleBitmapIfNeeded(bmp, 1024)
                                    if (scaled !== bmp) bmp.recycle()
                                    image(scaled)
                                    text("Reference visual attached: ${attachment.name}")
                                }
                            }
                        }
                        attachment.mimeType == "application/pdf" -> {
                            if (attachment.sizeBytes <= MAX_INLINE_BYTES) {
                                context.contentResolver.openInputStream(uri)?.use { stream ->
                                    val bytes = stream.readBytes()
                                    if (bytes.size + accumulatedInlineBytes < MAX_INLINE_BYTES) {
                                        accumulatedInlineBytes += bytes.size
                                        inlineData(bytes, "application/pdf")
                                        text("Attached research PDF: ${attachment.name}")
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Skipping unreadable attachment ${attachment.name}", e)
            }
        }
    }

    // --- STAGE 2: SCRIPT, STORYBOARD & MULTILINGUAL NARRATION ---

    suspend fun generateStoryboard(
        topic: String,
        research: ResearchResult,
        category: DocumentaryCategory,
        narrationPreset: NarrationPreset,
        chapters: List<String>,
        durationMinutes: Int,
        outputFormat: OutputFormat,
        userTranscript: String
    ): List<DocumentaryScene> = withContext(Dispatchers.IO) {
        val targetSceneCount = when {
            durationMinutes <= 5 -> 6
            durationMinutes <= 15 -> 7
            else -> 8
        }
        val prompt = content {
            text(
                """
                Create a complete, cohesive, broadcast-grade scene-by-scene documentary script and storyboard.
                - Documentary Title: ${research.title}
                - Topic: $topic
                - Historical Period: ${research.historicalPeriod}
                - Category Template: ${category.displayName} — ${category.editorialStyle}
                - Output Format: ${outputFormat.displayName} (${outputFormat.ratioLabel})
                - Target Runtime Profile: $durationMinutes minutes (synthesize $targetSceneCount richly edited core scenes spanning the full narrative arc)
                - Narration Preset: ${narrationPreset.displayName}
                - Narration Language: Write `narrationText` and `subtitleCue` strictly in ${narrationPreset.languageName}. (${narrationPreset.voiceDirection})
                - Visual Prompts: Write `visualPrompt` in English describing historically accurate scenes matching ${research.historicalPeriod} (specify architecture, clothing, geography, lighting, camera composition, and NO modern objects or text).
                - Chapters to cover in order: ${chapters.joinToString(" | ")}
                - Verified Research Summary: ${research.researchSummary}
                - Established Facts: ${research.establishedFacts.joinToString("; ")}
                - Disputed Accounts: ${research.disputedAccounts.joinToString("; ")}
                - Verified Sources: ${research.sources.joinToString("; ") { "${it.title} (${it.authorOrOrigin}, ${it.year})" }}
                ${if (userTranscript.isNotBlank()) "- Incorporate user transcript faithfully: ${userTranscript.take(5000)}" else ""}

                Ensure:
                1. Every scene flows smoothly into the next like a professionally edited cinema documentary (not unrelated slideshow frames).
                2. Vary `visualStyle` thoughtfully across city reconstructions, maps, manuscripts, architecture, period clothing, museum presentations, and timeline graphics.
                3. Set `reconstructionLabeled = true` for all AI-generated historical reconstructions or dramatizations so they are never mistaken for original photographs.
                4. Link each scene's `citationRef` to a real source from the verified sources list.
                """.trimIndent()
            )
        }

        val rawJson = streamJsonWithFallback(primaryStoryboardModel, fallbackStoryboardModel, prompt)
        require(rawJson.isNotBlank()) { "Storyboard generation returned an empty response." }
        val json = JSONObject(rawJson)
        val arr = json.optJSONArray("scenes") ?: JSONArray()
        require(arr.length() > 0) { "Storyboard contained no scenes." }

        (0 until arr.length()).map { idx ->
            parseSceneObject(arr.getJSONObject(idx), idx)
        }
    }

    // --- STAGE 3: HISTORICAL VISUAL GENERATION (NANO BANANA 2.1) ---

    suspend fun generateHistoricalVisual(
        context: Context,
        docId: String,
        sceneIndex: Int,
        scene: DocumentaryScene,
        historicalPeriod: String,
        outputFormat: OutputFormat
    ): String = withContext(Dispatchers.IO) {
        val style = scene.visualStyleEnum()
        val fullPrompt = buildString {
            append("Documentary historical visual (${style.displayName}): ")
            append(scene.visualPrompt)
            append(". Historical era: $historicalPeriod.")
            if (scene.locationLabel.isNotBlank()) append(" Setting: ${scene.locationLabel}.")
            if (scene.dateLabel.isNotBlank()) append(" Period: ${scene.dateLabel}.")
            append(" Visual direction: ${style.promptDirective}.")
            append(" Strict historical authenticity: period-accurate clothing, architecture, and materials only. No modern artifacts, no text, no watermarks.")
        }

        val imageModel = createImageModel(outputFormat)
        val bitmap: Bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = imageModel.generateContent(fullPrompt)
            val part = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            part?.image ?: throw IllegalStateException("Image model returned no bitmap for scene ${sceneIndex + 1}.")
        }

        val dir = File(context.filesDir, "documentaries/$docId")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "scene_${sceneIndex}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
        file.absolutePath
    }

    // --- STAGE 4: DOCUMENTARY QUALITY CONTROL AUDIT ---

    suspend fun runQualityControlAudit(
        project: DocumentaryProject,
        scenes: List<DocumentaryScene>
    ): QualityAuditResult = withContext(Dispatchers.IO) {
        val scenesDigest = scenes.joinToString("\n") { s ->
            "Scene ${s.orderIndex + 1} [${s.chapterTitle}] '${s.sceneTitle}' | Style: ${s.visualStyle} | Date: ${s.dateLabel} | Loc: ${s.locationLabel} | FactStatus: ${s.factStatus} | ReconstructionLabeled: ${s.reconstructionLabeled} | Citation: ${s.citationRef} | Duration: ${s.durationSeconds}s | Narration(${s.narrationText.split(" ").size} words): ${s.narrationText.take(240)} | VisualPrompt: ${s.visualPrompt.take(180)}"
        }
        val prompt = content {
            text(
                """
                Perform a rigorous pre-render Documentary Quality Control (QC) Audit for:
                - Title: ${project.title}
                - Period: ${project.historicalPeriod}
                - Category: ${project.categoryEnum().displayName}
                - Narration Preset: ${project.narrationEnum().displayName} (${project.narrationEnum().languageName})
                - Expected Chapters: ${project.chapters.joinToString(", ")}
                - Sources Count: ${project.sources.size}
                - Disputed Accounts Tracked: ${project.disputedAccounts.joinToString("; ")}
                - Storyboard Scenes:
                $scenesDigest

                Evaluate all 8 mandatory QC dimensions (return exactly 8 items in `checks`):
                1. Narration vs Script Alignment
                2. Scene Visual Relevance
                3. Missing Scene & Chapter Coverage
                4. Subtitle Synchronization & Word-Rate Pacing
                5. Period Clothing & Architecture Consistency
                6. Audio Levels & Soundscape Balance
                7. Citation-to-Claim Verification
                8. Disputed / Uncertain Information & Reconstruction Labeling
                """.trimIndent()
            )
        }
        val rawJson = streamJsonWithFallback(primaryQcModel, fallbackQcModel, prompt)
        require(rawJson.isNotBlank()) { "Quality control audit returned empty response." }
        val json = JSONObject(rawJson)
        val checksArr = json.optJSONArray("checks") ?: JSONArray()
        val checks = (0 until checksArr.length()).map { i ->
            val obj = checksArr.getJSONObject(i)
            QualityCheckItem(
                category = obj.optString("category", "QC Check ${i + 1}"),
                status = obj.optString("status", "PASS"),
                detail = obj.optString("detail", "")
            )
        }
        QualityAuditResult(
            qcScore = json.optInt("qcScore", 85).coerceIn(0, 100),
            qcSummary = json.optString("qcSummary", "Pre-render audit complete."),
            checks = checks
        )
    }

    // --- STAGE 5: SCENE-LEVEL AI REVISION ---

    suspend fun reviseScene(
        project: DocumentaryProject,
        scene: DocumentaryScene,
        directorInstruction: String
    ): DocumentaryScene = withContext(Dispatchers.IO) {
        val prompt = content {
            text(
                """
                Revise this single documentary scene based on the director's note while preserving historical accuracy and continuity.
                - Documentary: ${project.title} (${project.historicalPeriod})
                - Narration Language: ${project.narrationEnum().languageName} (${project.narrationEnum().displayName})
                - Current Scene:
                  Chapter: ${scene.chapterTitle}
                  Title: ${scene.sceneTitle}
                  Visual Style: ${scene.visualStyle}
                  Date: ${scene.dateLabel}
                  Location: ${scene.locationLabel}
                  Narration: ${scene.narrationText}
                  Visual Prompt: ${scene.visualPrompt}
                  Citation: ${scene.citationRef}
                - Director Revision Request: $directorInstruction

                Never invent historical facts or fake quotes. Keep reconstructionLabeled = true for reconstructed visuals.
                """.trimIndent()
            )
        }
        val rawJson = streamJsonWithFallback(primarySceneRevisionModel, fallbackSceneRevisionModel, prompt)
        require(rawJson.isNotBlank()) { "Scene revision returned an empty response." }
        val revised = parseSceneObject(JSONObject(rawJson), scene.orderIndex)
        revised.copy(
            id = scene.id,
            userId = scene.userId,
            docId = scene.docId,
            localImagePath = scene.localImagePath,
            createdAt = scene.createdAt
        )
    }

    // --- JSON PARSERS ---

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    private fun parseSourcesArray(arr: JSONArray?): List<DocumentarySource> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            DocumentarySource(
                title = obj.optString("title", "Archival Reference"),
                authorOrOrigin = obj.optString("authorOrOrigin", "Historical Record"),
                year = obj.optString("year", ""),
                reliability = obj.optString("reliability", "Scholarly")
            )
        }
    }

    private fun parseTimelineArray(arr: JSONArray?): List<TimelineMilestone> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            TimelineMilestone(
                dateLabel = obj.optString("dateLabel", ""),
                title = obj.optString("title", ""),
                location = obj.optString("location", ""),
                summary = obj.optString("summary", "")
            )
        }
    }

    private fun parseSceneObject(obj: JSONObject, index: Int): DocumentaryScene {
        val rawStyle = obj.optString("visualStyle", HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT.name)
        val validStyle = HistoricalVisualStyle.fromRaw(rawStyle).name
        val rawStatus = obj.optString("factStatus", "RECONSTRUCTION")
        val validStatus = if (rawStatus in listOf("ESTABLISHED", "DISPUTED", "RECONSTRUCTION")) rawStatus else "RECONSTRUCTION"
        val narration = obj.optString("narrationText", "")
        return DocumentaryScene(
            orderIndex = index,
            chapterTitle = obj.optString("chapterTitle", "Chapter ${index + 1}"),
            sceneTitle = obj.optString("sceneTitle", "Scene ${index + 1}"),
            visualStyle = validStyle,
            narrationText = narration,
            visualPrompt = obj.optString("visualPrompt", ""),
            durationSeconds = obj.optInt("durationSeconds", 15).coerceIn(6, 45),
            reconstructionLabeled = obj.optBoolean("reconstructionLabeled", true),
            factStatus = validStatus,
            dateLabel = obj.optString("dateLabel", ""),
            locationLabel = obj.optString("locationLabel", ""),
            keyFigures = obj.optString("keyFigures", ""),
            subtitleCue = obj.optString("subtitleCue", narration).ifBlank { narration },
            soundCue = obj.optString("soundCue", "Warm orchestral swell"),
            transitionStyle = obj.optString("transitionStyle", "CROSSFADE"),
            citationRef = obj.optString("citationRef", ""),
            disputedNote = obj.optString("disputedNote", "")
        )
    }

    private fun downscaleBitmapIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxEdge && h <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
