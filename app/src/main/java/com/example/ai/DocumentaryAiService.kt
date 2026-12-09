package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.firebase.AppCheckDiagnostics
import com.example.firebase.ensureAppCheckTokenReady
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryCategory
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.DocumentarySource
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.QualityCheckItem
import com.example.model.ReferenceAttachment
import com.example.model.SoundscapePreset
import com.example.model.TimelineMilestone
import com.example.model.TransitionMode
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
import com.google.firebase.ai.type.SerializationException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

private const val TAG = "DocumentaryAiService"
private const val PRIMARY_TIMEOUT_MS = 65_000L
private const val FALLBACK_STREAM_TIMEOUT_MS = 65_000L
private const val FALLBACK_UNARY_TIMEOUT_MS = 75_000L
private const val IMAGE_TIMEOUT_MS = 75_000L
private const val MAX_INLINE_BYTES = 18 * 1024 * 1024 // < 20MB Firebase AI inline limit

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|500|502|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests",
    "deadline exceeded", "timeout", "timed out", "connection reset", "eof"
)
private val NON_TRANSIENT_PHRASES = listOf(
    "app check", "invalid argument", "permission denied", "unauthenticated", "api key"
)

private val SHOT_TYPES = listOf(
    "EXTREME_WIDE_ESTABLISHING",
    "MEDIUM_NARRATIVE",
    "CLOSE_UP_ARTIFACT",
    "OVERHEAD_MAP",
    "MANUSCRIPT_DETAIL",
    "ARCHITECTURAL_INTERIOR",
    "DRAMATIC_SILHOUETTE",
    "TIMELINE_GRAPHIC"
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

data class StoryboardPlan(
    val frameCount: Int,
    val targetSecondsPerFrame: Int,
    val targetWordsPerFrame: Int
)

class DocumentaryAiService(
    private val appContext: Context? = null
) {

    private fun resolvePersonalApiKey(contextOverride: Context? = null): String? {
        val ctx = contextOverride ?: appContext ?: return null
        return GeminiAccountPrefs.getPersonalApiKey(ctx).takeIf { it.isNotBlank() }
    }

    private val systemIntegrityText = """
        You are ULTRON AI Documentary Production Studio, an authoritative historical, scientific, and investigative documentary showrunner, storyboard director, and fact-checker.
        STRICT EDITORIAL & HISTORICAL INTEGRITY RULES:
        1. Never invent historical events, quotations, dates, archival documents, or scholarly sources.
        2. Clearly distinguish established historical consensus from disputed, uncertain, or legendary accounts.
        3. Every factual claim must trace to real, reputable historical scholarship, primary chronicles, or user-provided sources.
        4. Visual prompts depicting historical scenes must specify period-accurate architecture, clothing, lighting, camera shot type, and environments, and clearly mark dramatizations or reconstructions so they are never mislabeled as authentic historical photographs.
        5. NEVER repeat the same visual composition, subject, or framing across two storyboard frames — every frame must depict a unique concrete visual anchor tied to its exact script lines.
        6. Respect the requested narration language and include accurate pronunciation guidance for historical names and places.
    """.trimIndent()

    private val systemIntegrityInstruction = content {
        text(systemIntegrityText)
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
            "sceneTitle" to Schema.string("Concise cinematic frame title"),
            "visualStyle" to Schema.enumeration(
                HistoricalVisualStyle.entries.map { it.name },
                "Historical visual generation style preset"
            ),
            "shotType" to Schema.enumeration(
                SHOT_TYPES,
                "Distinct camera shot framing; do not repeat consecutively"
            ),
            "cameraMotion" to Schema.enumeration(
                CameraMotion.entries.map { it.name },
                "Smooth cinema camera motion for this frame"
            ),
            "lightingMood" to Schema.string("Distinct lighting & color atmosphere for this frame"),
            "uniqueVisualAnchor" to Schema.string("The unique concrete focal subject depicted ONLY in this frame"),
            "narrationText" to Schema.string("Rich, multi-sentence broadcast documentary voiceover narration in the requested language matching the requested word count and duration"),
            "visualPrompt" to Schema.string("Detailed English art-direction prompt describing the exact unique scene, period architecture/clothing, shot framing, and lighting with NO modern objects or text"),
            "durationSeconds" to Schema.integer("Scene duration in seconds (8 to 240) matching the full narration word count and target documentary length"),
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
                TransitionMode.entries.map { it.name },
                "Smooth editing transition into the next frame"
            ),
            "citationRef" to Schema.string("Source reference supporting factual claims in this scene"),
            "disputedNote" to Schema.string("Note if any historical detail is debated, or empty string")
        ),
        optionalProperties = listOf("disputedNote", "keyFigures", "shotType", "cameraMotion", "lightingMood", "uniqueVisualAnchor")
    )

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "scenes" to Schema.array(
                sceneItemSchema,
                "Ordered sequence of visually distinct documentary storyboard frames"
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

    private val scriptSuggestionSchema = Schema.obj(
        properties = mapOf(
            "suggestedTopic" to Schema.string("Concise, compelling documentary topic or working title"),
            "category" to Schema.enumeration(
                DocumentaryCategory.entries.map { it.name },
                "Best documentary category template matching the script"
            ),
            "narrationPreset" to Schema.enumeration(
                NarrationPreset.entries.map { it.name },
                "Best voiceover preset matching the script language (prefer Hindi male voices for Hindi/Hinglish scripts and calm/decent English male voices for English scripts)"
            ),
            "durationMinutes" to Schema.integer("Recommended target documentary duration in minutes (1 to 60) based on script length and depth"),
            "recommendedFrameCount" to Schema.integer("Recommended number of unique storyboard frames (6 to 36) matching the script beats and runtime"),
            "outputFormat" to Schema.enumeration(
                OutputFormat.entries.map { it.name },
                "Best aspect ratio (YOUTUBE_16_9 for full documentaries, SHORTS_9_16 for short vertical scripts <=90s, SQUARE_1_1 for social posts)"
            ),
            "colorGrade" to Schema.enumeration(
                ColorGradePreset.entries.map { it.name },
                "Best cinematic color grading LUT matching the script era and emotional tone"
            ),
            "soundscape" to Schema.enumeration(
                SoundscapePreset.entries.map { it.name },
                "Best background cinematic score preset matching the script subject and mood"
            ),
            "preferredTransition" to Schema.enumeration(
                TransitionMode.entries.map { it.name },
                "Best smooth editorial transition matching the documentary pacing"
            ),
            "suggestedChapters" to Schema.array(
                Schema.string("Numbered chapter title matching the script's narrative arc"),
                "4 to 10 chapters tailored directly to the script"
            ),
            "reasoning" to Schema.string("Concise 1-sentence summary explaining why these settings best fit the script")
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
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, storyboardSchema, 16384)
    }
    private val fallbackStoryboardModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, storyboardSchema, 16384)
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

    private val primarySuggestModel by lazy {
        buildJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, scriptSuggestionSchema, 4096)
    }
    private val fallbackSuggestModel by lazy {
        buildJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, scriptSuggestionSchema, 4096)
    }

    private val primaryPromptDraftModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            systemInstruction = systemIntegrityInstruction,
            generationConfig = generationConfig {
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }
    private val fallbackPromptDraftModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            systemInstruction = systemIntegrityInstruction,
            generationConfig = generationConfig {
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun createImageModel(
        format: OutputFormat,
        modelOption: GeminiImageModelOption = GeminiImageModelOption.NANO_BANANA_2_1,
        minimalBaseline: Boolean = false
    ): GenerativeModel {
        val ratio = when (format) {
            OutputFormat.YOUTUBE_16_9 -> AspectRatio.LANDSCAPE_16x9
            OutputFormat.SHORTS_9_16 -> AspectRatio.PORTRAIT_9x16
            OutputFormat.SQUARE_1_1 -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai.generativeModel(
            modelName = modelOption.modelId,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                if (!minimalBaseline) {
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(ratio)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
            }
        )
    }

    private fun causeChainText(e: Throwable): String =
        generateSequence(e) { it.cause }
            .joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            .lowercase(Locale.US)

    private fun hasNonTransientAuthOrClientError(e: Throwable): Boolean {
        val full = causeChainText(e)
        return NON_TRANSIENT_HTTP_REGEX.containsMatchIn(full) ||
            NON_TRANSIENT_PHRASES.any { it in full }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (hasNonTransientAuthOrClientError(e)) return false
        if (e is RequestTimeoutException ||
            e is QuotaExceededException ||
            e is SerializationException ||
            e is UnknownException ||
            e is IOException
        ) {
            return true
        }
        if (e is ServerException) {
            val msg = causeChainText(e)
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    fun formatDetailedAiError(e: Throwable, stageLabel: String): String {
        if (e is PersonalGeminiClient.QuotaLimitZeroException) {
            return "$stageLabel failed: ${e.message}"
        }
        if (PersonalGeminiClient.isQuotaLimitZeroMessage(e.message)) {
            return "$stageLabel failed: ${PersonalGeminiClient.formatCleanQuotaError(e.message)}"
        }
        if (PersonalGeminiClient.isAppCheckError(e)) {
            return "$stageLabel failed: Firebase App Check token was rejected on this device (${AppCheckDiagnostics.providerMode}). Tap \"Connect Gemini Key\" below to link your Google AI Studio key."
        }
        val chain = generateSequence(e) { it.cause }.toList()
        val root = chain.lastOrNull() ?: e
        val topMsg = e.localizedMessage?.trim().orEmpty()
        val rootMsg = root.localizedMessage?.trim().orEmpty()

        val coreDetail = when {
            topMsg.equals("Something unexpected happened.", ignoreCase = true) || topMsg.isBlank() -> {
                if (root !== e && rootMsg.isNotBlank()) {
                    "${root.javaClass.simpleName}: $rootMsg"
                } else {
                    val appCheckNote = AppCheckDiagnostics.lastTokenError
                    if (!appCheckNote.isNullOrBlank()) {
                        "App Check (${AppCheckDiagnostics.providerMode}): $appCheckNote"
                    } else {
                        "Network or AI service interrupted (${root.javaClass.simpleName}). Please check your internet connection and retry."
                    }
                }
            }
            root !== e && rootMsg.isNotBlank() && !topMsg.contains(rootMsg, ignoreCase = true) -> {
                "$topMsg ($rootMsg)"
            }
            else -> topMsg
        }
        return "$stageLabel failed: $coreDetail"
    }

    private suspend fun streamJsonObjectWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content,
        personalPromptText: String? = null,
        personalSchemaContract: String? = null,
        contextOverride: Context? = null
    ): JSONObject {
        // 0. If the user explicitly connected their personal Google Gemini API key, route directly
        val personalKey = resolvePersonalApiKey(contextOverride)
        if (!personalKey.isNullOrBlank() && !personalPromptText.isNullOrBlank() && !personalSchemaContract.isNullOrBlank()) {
            return PersonalGeminiClient.generateJsonObject(
                apiKey = personalKey,
                promptText = personalPromptText,
                systemInstruction = systemIntegrityText,
                schemaContract = personalSchemaContract
            )
        }

        // Warm up App Check token before calling Firebase AI Logic to avoid cold-start invalid tokens
        ensureAppCheckTokenReady(forceRefresh = false)

        return try {
            executeFirebaseJsonAttempts(primary, fallback, promptContent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (PersonalGeminiClient.isAppCheckError(e)) {
                Log.w(TAG, "App Check rejected initial call; forcing token refresh and retrying once...", e)
                val (refreshed, _) = ensureAppCheckTokenReady(forceRefresh = true)
                if (refreshed) {
                    return executeFirebaseJsonAttempts(primary, fallback, promptContent)
                }
            }
            throw e
        }
    }

    private suspend fun executeFirebaseJsonAttempts(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content
    ): JSONObject {
        // Attempt 1: Primary model streaming (preferred low-TTFT path)
        var lastError: Exception? = null
        try {
            val result = withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (result.isNotBlank()) {
                return JSONObject(extractCleanJson(result))
            }
            Log.w(TAG, "Primary stream returned empty text; switching to fallback")
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            lastError = e
            Log.w(TAG, "Primary stream timed out after ${PRIMARY_TIMEOUT_MS}ms; switching to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: org.json.JSONException) {
            lastError = e
            Log.w(TAG, "Primary stream returned truncated/invalid JSON; switching to fallback", e)
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            lastError = e
            Log.w(TAG, "Primary stream hit recoverable error (${causeChainText(e)}); switching to fallback", e)
        }

        // Attempt 2: Fallback model streaming
        try {
            val result = withTimeout(FALLBACK_STREAM_TIMEOUT_MS) {
                val sb = StringBuilder()
                fallback.generateContentStream(promptContent).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (result.isNotBlank()) {
                return JSONObject(extractCleanJson(result))
            }
            Log.w(TAG, "Fallback stream returned empty text; retrying unary HTTP request")
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            lastError = e
            Log.w(TAG, "Fallback stream timed out; attempting unary fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: org.json.JSONException) {
            lastError = e
            Log.w(TAG, "Fallback stream returned truncated/invalid JSON; attempting unary HTTP request", e)
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            lastError = e
            Log.w(TAG, "Fallback stream hit SSE/transient error (${causeChainText(e)}); attempting unary HTTP request", e)
        }

        // Attempt 3: Unary generateContent() on fallback model to bypass mobile SSE framing drops
        return try {
            val text = withTimeout(FALLBACK_UNARY_TIMEOUT_MS) {
                val response = fallback.generateContent(promptContent)
                response.text.orEmpty()
            }
            require(text.isNotBlank()) { "AI service returned an empty response." }
            JSONObject(extractCleanJson(text))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unary fallback also failed (${causeChainText(e)})", e)
            throw (if (e is UnknownException && lastError != null && lastError !is UnknownException) lastError else e)
        }
    }

    private fun extractCleanJson(raw: String): String {
        val trimmed = raw.trim()
        val unwrapped = if (trimmed.startsWith("```")) {
            trimmed.substringAfter('\n').substringBeforeLast("```").trim()
        } else {
            trimmed
        }
        val firstBrace = unwrapped.indexOf('{')
        val lastBrace = unwrapped.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            unwrapped.substring(firstBrace, lastBrace + 1)
        } else {
            unwrapped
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
        val researchTextPrompt = buildString {
            val sourcesBlock = if (userSources.isNotEmpty()) {
                "\nUser-provided historical sources:\n" + userSources.joinToString("\n") { "- $it" }
            } else ""
            val transcriptBlock = if (userTranscript.isNotBlank()) {
                "\nUser-provided transcript / research notes:\n${userTranscript.take(8000)}"
            } else ""
            append(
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
            attachments.take(4).forEach { att ->
                if (!att.extractedText.isNullOrBlank()) {
                    append("\n\nAttached document (${att.name}):\n${att.extractedText.take(3500)}")
                }
            }
        }
        val json = streamJsonObjectWithFallback(
            primary = primaryResearchModel,
            fallback = fallbackResearchModel,
            promptContent = prompt,
            personalPromptText = researchTextPrompt,
            personalSchemaContract = """
                {
                  "title": "string",
                  "logline": "string",
                  "historicalPeriod": "string",
                  "researchSummary": "string",
                  "establishedFacts": ["string"],
                  "disputedAccounts": ["string"],
                  "pronunciationGuide": ["string"],
                  "sources": [{"title": "string", "authorOrOrigin": "string", "year": "string", "reliability": "string"}],
                  "timelineEvents": [{"dateLabel": "string", "title": "string", "location": "string", "summary": "string"}]
                }
            """.trimIndent(),
            contextOverride = context
        )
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

    // --- STAGE 2: SCRIPT, FULL-LENGTH STORYBOARD & ANTI-REPETITION ENGINE ---

    suspend fun generateStoryboard(
        topic: String,
        research: ResearchResult,
        category: DocumentaryCategory,
        narrationPreset: NarrationPreset,
        chapters: List<String>,
        durationMinutes: Int,
        outputFormat: OutputFormat,
        userTranscript: String,
        onBatchProgress: (completedBatches: Int, totalBatches: Int, status: String) -> Unit = { _, _, _ -> }
    ): List<DocumentaryScene> {
        val plan = computeTargetStoryboardPlan(durationMinutes, userTranscript)
        val scriptInput = userTranscript.ifBlank {
            buildString {
                appendLine(research.logline)
                appendLine(research.researchSummary)
                research.establishedFacts.forEach { appendLine("- $it") }
                research.timelineEvents.forEach { appendLine("${it.dateLabel} (${it.location}): ${it.title} — ${it.summary}") }
            }
        }
        val userProvidedScript = userTranscript.trim()
        val hasUserScript = ScriptVoiceoverAutomationEngine.countWords(userProvidedScript) >= 35
        return generateFullScriptStoryboard(
            title = research.title,
            topic = topic,
            historicalPeriod = research.historicalPeriod,
            category = category,
            narrationPreset = narrationPreset,
            chapters = chapters,
            outputFormat = outputFormat,
            fullScript = scriptInput,
            verifiedSourcesSummary = research.sources.joinToString("; ") { "${it.title} (${it.authorOrOrigin}, ${it.year})" },
            disputedSummary = research.disputedAccounts.joinToString("; "),
            targetFrameCount = plan.frameCount,
            targetDurationMinutes = durationMinutes.coerceIn(1, 120),
            preferredTransition = null,
            preserveUserScriptVerbatim = hasUserScript,
            onBatchProgress = onBatchProgress
        )
    }

    /**
     * Full-length AI Storyboard Creator:
     * Breaks down an entire documentary script into sequential, non-repeating video frames
     * across safe AI batches so 5, 10, 15, 30, and 60-minute documentaries match the requested runtime
     * without hitting token truncation or duplicate imagery.
     */
    suspend fun generateFullScriptStoryboard(
        title: String,
        topic: String,
        historicalPeriod: String,
        category: DocumentaryCategory,
        narrationPreset: NarrationPreset,
        chapters: List<String>,
        outputFormat: OutputFormat,
        fullScript: String,
        verifiedSourcesSummary: String,
        disputedSummary: String,
        targetFrameCount: Int,
        targetDurationMinutes: Int = 10,
        preferredTransition: TransitionMode?,
        preserveUserScriptVerbatim: Boolean = true,
        onBatchProgress: (completedBatches: Int, totalBatches: Int, status: String) -> Unit = { _, _, _ -> }
    ): List<DocumentaryScene> = withContext(Dispatchers.IO) {
        val totalFrames = targetFrameCount.coerceIn(4, 36)
        val targetTotalSeconds = (targetDurationMinutes.coerceIn(1, 120) * 60)
        val targetSecPerFrame = (targetTotalSeconds / totalFrames).coerceIn(10, 220)
        // Calm documentary narration delivers ~130 words/min (~2.15 words/sec)
        val targetWordsPerFrame = (targetSecPerFrame * 2.15f).toInt().coerceIn(26, 380)
        // Keep batch size smaller for long-form multi-paragraph scenes so JSON never truncates
        val batchSize = if (targetWordsPerFrame >= 65) 4 else 6
        val totalBatches = ((totalFrames + batchSize - 1) / batchSize).coerceAtLeast(1)
        val scriptSegments = splitScriptIntoSegments(fullScript, totalBatches)

        val accumulatedScenes = mutableListOf<DocumentaryScene>()
        val usedAnchors = mutableListOf<String>()

        for (batchIdx in 0 until totalBatches) {
            currentCoroutineContext().ensureActive()
            val startFrame = batchIdx * batchSize
            val countForBatch = minOf(batchSize, totalFrames - startFrame)
            val batchChapters = sliceChaptersForBatch(chapters, batchIdx, totalBatches)
            val segmentText = scriptSegments.getOrElse(batchIdx) { fullScript.take(4500) }

            onBatchProgress(
                batchIdx,
                totalBatches,
                "Writing ${targetDurationMinutes}m script & storyboard frames ${startFrame + 1}–${startFrame + countForBatch} of $totalFrames..."
            )

            val transitionDirective = if (preferredTransition != null) {
                "Set `transitionStyle` to `${preferredTransition.name}` for consistent editorial flow."
            } else {
                "Vary `transitionStyle` smoothly across CROSSFADE, KEN_BURNS_PUSH, MAP_WIPE, DIP_TO_BLACK, and IRIS_DISSOLVE to match narrative pacing."
            }

            val usedBlock = if (usedAnchors.isNotEmpty()) {
                "\nALREADY DEPICTED VISUAL SUBJECTS (STRICTLY FORBIDDEN TO REPEAT ANY OF THESE):\n" +
                    usedAnchors.takeLast(18).joinToString("\n") { "- $it" }
            } else ""

            val urduMasteryDirective = if (narrationPreset.isUrdu()) {
                """
                - MAXIMUM-PROFICIENCY URDU LANGUAGE STANDARD (MANDATORY):
                  Write `narrationText` and `subtitleCue` in pure, fluent, broadcast-grade Nastaliq Urdu (فصیح، شستہ اور مستند اردو) worthy of BBC Urdu / historical television documentaries.
                  Use exact Urdu grammar & gender/number agreement (تذکیر و تانیث), natural Urdu SOV word order, authentic high-frequency & classical Urdu vocabulary, pure Urdu Nastaliq letters (ک، ی، ے، ہ — NEVER raw Arabic ك or ي), and proper Urdu punctuation (۔ full stop, ، comma, ؟ question mark).
                  Transliterate foreign proper nouns cleanly into Urdu script and keep each sentence smooth (12–22 words) for eloquent male baritone narration (Jaleel).
                """.trimIndent()
            } else ""

            val batchPromptText = """
                Create batch ${batchIdx + 1} of $totalBatches for a full-length, broadcast-grade ${targetDurationMinutes}-minute documentary storyboard strictly following the topic, research, and script segment below.
                - Documentary Title: $title
                - Topic: $topic
                - Historical Period: $historicalPeriod
                - Category Template: ${category.displayName} — ${category.editorialStyle}
                - Output Format: ${outputFormat.displayName} (${outputFormat.ratioLabel})
                - Target Full Documentary Runtime: $targetDurationMinutes minutes (~$targetTotalSeconds seconds total across $totalFrames frames)
                - Exact number of scenes to output in this batch: $countForBatch (frames ${startFrame + 1} through ${startFrame + countForBatch} of $totalFrames)
                - Chapters covered in this batch: ${batchChapters.joinToString(" | ")}
                - Narration Language: Write `narrationText` and `subtitleCue` strictly in ${narrationPreset.languageName} (${narrationPreset.voiceDirection}).
                $urduMasteryDirective
                - Verified Sources: ${verifiedSourcesSummary.ifBlank { "Cite reputable primary/academic sources only." }}
                ${if (disputedSummary.isNotBlank()) "- Disputed Accounts: $disputedSummary" else ""}
                $usedBlock

                RESEARCH & SCRIPT SEGMENT FOR THIS BATCH (cover chronologically with deep historical detail):
                ${segmentText.take(6500)}

                STRICT FULL-LENGTH RUNTIME, DEPTH & ANTI-REPETITION RULES:
                1. Return EXACTLY $countForBatch scenes in `scenes`.
                2. FULL-LENGTH SCRIPT DEPTH (CRITICAL): Write substantial, deeply informative, multi-sentence broadcast narration in `narrationText` of approximately $targetWordsPerFrame words per scene (minimum ${(targetWordsPerFrame * 0.75f).toInt()} words) so each scene naturally spans ~$targetSecPerFrame seconds of calm documentary voiceover. NEVER write just one short sentence per scene.
                3. Set `durationSeconds` realistically around $targetSecPerFrame seconds (between ${(targetSecPerFrame * 0.75f).toInt().coerceAtLeast(8)} and ${(targetSecPerFrame * 1.35f).toInt().coerceAtMost(240)} seconds) to match the full spoken length of `narrationText`.
                4. Every single frame MUST depict a 100% UNIQUE visual scene (`uniqueVisualAnchor`), distinct camera angle (`shotType`), distinct lighting (`lightingMood`), and varied `cameraMotion`. NEVER repeat the same location angle, object, or visual prompt twice.
                5. Write `visualPrompt` in rich English art direction tailored specifically to that frame's exact script lines, specifying period-accurate clothing, architecture, lens framing, and NO modern objects or overlaid text.
                6. $transitionDirective
                7. Set `reconstructionLabeled = true` for all AI-generated historical reconstructions or dramatizations.
            """.trimIndent()
            val prompt = content { text(batchPromptText) }

            val json = streamJsonObjectWithFallback(
                primary = primaryStoryboardModel,
                fallback = fallbackStoryboardModel,
                promptContent = prompt,
                personalPromptText = batchPromptText,
                personalSchemaContract = """
                    {
                      "scenes": [
                        {
                          "chapterTitle": "string",
                          "sceneTitle": "string",
                          "visualStyle": "HISTORICAL_CITY_RECONSTRUCTION|ANCIENT_ARCHITECTURE|HISTORICAL_LANDSCAPE|PERIOD_APPROPRIATE_CLOTHING|HISTORICAL_MAP|ANIMATED_GEOGRAPHICAL_MAP|TIMELINE_ANIMATION|MANUSCRIPT_STYLE_GRAPHIC|MUSEUM_STYLE_PRESENTATION|CINEMATIC_ENVIRONMENTAL_SHOT",
                          "shotType": "EXTREME_WIDE_ESTABLISHING|MEDIUM_NARRATIVE|CLOSE_UP_ARTIFACT|OVERHEAD_MAP|MANUSCRIPT_DETAIL|ARCHITECTURAL_INTERIOR|DRAMATIC_SILHOUETTE|TIMELINE_GRAPHIC",
                          "lightingMood": "string",
                          "uniqueVisualAnchor": "string",
                          "narrationText": "string",
                          "visualPrompt": "string",
                          "durationSeconds": 30,
                          "reconstructionLabeled": true,
                          "factStatus": "ESTABLISHED|DISPUTED|RECONSTRUCTION",
                          "dateLabel": "string",
                          "locationLabel": "string",
                          "keyFigures": "string",
                          "subtitleCue": "string",
                          "soundCue": "string",
                          "transitionStyle": "CROSSFADE|DIP_TO_BLACK|KEN_BURNS_PUSH|MAP_WIPE|IRIS_DISSOLVE",
                          "cameraMotion": "ZOOM_IN|ZOOM_OUT|PAN_LEFT|PAN_RIGHT|DRIFT_UP|STATIC_FOCUS",
                          "citationRef": "string",
                          "disputedNote": "string"
                        }
                      ]
                    }
                """.trimIndent()
            )
            val arr = json.optJSONArray("scenes") ?: JSONArray()
            require(arr.length() > 0) { "Storyboard batch ${batchIdx + 1} contained no scenes." }

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val globalIndex = accumulatedScenes.size
                val parsed = parseSceneObject(obj, globalIndex, preferredTransition)
                val anchor = obj.optString("uniqueVisualAnchor", parsed.sceneTitle).ifBlank { parsed.sceneTitle }
                usedAnchors.add("Frame ${globalIndex + 1}: $anchor (${parsed.visualStyleEnum().displayName})")
                accumulatedScenes.add(parsed)
            }
        }

        onBatchProgress(totalBatches, totalBatches, "Automating full-length chapter voiceovers & verifying frame uniqueness...")
        val uniqueScenes = enforceUniqueStoryboardFrames(
            scenes = accumulatedScenes,
            historicalPeriod = historicalPeriod,
            preferredTransition = preferredTransition,
            targetTotalDurationSeconds = targetTotalSeconds
        )
        if (preserveUserScriptVerbatim && ScriptVoiceoverAutomationEngine.countWords(fullScript) >= 35) {
            ScriptVoiceoverAutomationEngine.alignScenesToFullScript(
                scenes = uniqueScenes,
                fullScript = fullScript,
                fallbackChapters = chapters,
                preset = narrationPreset
            )
        } else {
            uniqueScenes
        }
    }

    // --- STAGE 3: UNIQUE HISTORICAL VISUAL GENERATION (NANO BANANA 2.1) ---

    suspend fun generateHistoricalVisual(
        context: Context,
        docId: String,
        sceneIndex: Int,
        scene: DocumentaryScene,
        historicalPeriod: String,
        outputFormat: OutputFormat,
        previousSceneSummaries: List<String> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        val style = scene.visualStyleEnum()
        val motion = scene.cameraMotion()
        val fullPrompt = buildString {
            append("Unique documentary frame #${sceneIndex + 1} (${style.displayName}): ")
            append(scene.visualPrompt)
            append(". Scene subject: ${scene.sceneTitle}.")
            if (historicalPeriod.isNotBlank()) append(" Historical era: $historicalPeriod.")
            if (scene.locationLabel.isNotBlank()) append(" Location: ${scene.locationLabel}.")
            if (scene.dateLabel.isNotBlank()) append(" Period: ${scene.dateLabel}.")
            if (scene.keyFigures.isNotBlank()) append(" Historical context figures: ${scene.keyFigures}.")
            append(" Visual direction: ${style.promptDirective}.")
            append(" Compositional framing tailored for smooth ${motion.displayName.lowercase(Locale.US)} camera motion.")
            if (previousSceneSummaries.isNotEmpty()) {
                append(" IMPORTANT: Create a completely fresh, distinct composition and camera angle that does NOT duplicate earlier frames (${previousSceneSummaries.takeLast(4).joinToString("; ")}).")
            }
            append(" Strict historical authenticity: period-accurate clothing, architecture, and materials only. No modern artifacts, no text overlays, no watermarks, no split-screen collages.")
        }

        val preferredModel = GeminiAccountPrefs.getPreferredImageModel(context)
        val bitmap: Bitmap = generateImageBitmapResilient(
            context = context,
            prompt = fullPrompt,
            outputFormat = outputFormat,
            preferredModel = preferredModel,
            sceneIndex = sceneIndex,
            personalApiKeyOverride = null
        )

        val dir = File(context.filesDir, "documentaries/$docId")
        if (!dir.exists()) dir.mkdirs()
        // Unique UUID filename prevents any file collision or Coil cache aliasing between frames
        val uniqueSuffix = UUID.randomUUID().toString().take(8)
        val file = File(dir, "frame_${sceneIndex}_$uniqueSuffix.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
        bitmap.recycle()
        file.absolutePath
    }

    /**
     * Unified resilient image generation pipeline:
     * 1. If a personal Google AI Studio key is connected, tries all supported Gemini image models
     *    (`preferred` -> `gemini-3.1-flash-lite-image` -> `gemini-nano-banana-2.1` -> `gemini-3-pro-image`).
     * 2. If the personal key hits Free Tier quota (`limit: 0` / HTTP 429) or isn't set, automatically
     *    fails over to Firebase AI Logic across the same supported Gemini image models (with baseline fallback
     *    and App Check token warmup/refresh).
     * 3. Never returns fake/mock drawings — surfaces a concise, actionable error if all real engines fail.
     */
    private suspend fun generateImageBitmapResilient(
        context: Context,
        prompt: String,
        outputFormat: OutputFormat,
        preferredModel: GeminiImageModelOption,
        sceneIndex: Int,
        personalApiKeyOverride: String?
    ): Bitmap {
        val candidateModels = preferredModel.fallbackOrder()
        val effectiveKey = personalApiKeyOverride?.takeIf { it.isNotBlank() } ?: resolvePersonalApiKey(context)
        var personalQuotaError: Exception? = null

        if (!effectiveKey.isNullOrBlank()) {
            try {
                return PersonalGeminiClient.generateImageBitmap(
                    apiKey = effectiveKey.trim(),
                    modelId = preferredModel.modelId,
                    prompt = prompt,
                    outputFormat = outputFormat,
                    candidateModelIds = candidateModels.map { it.modelId }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (PersonalGeminiClient.isQuotaOrBillingError(e)) {
                    personalQuotaError = e
                    Log.w(
                        TAG,
                        "Connected personal Gemini key hit quota/429 on image models; automatically failing over to Firebase AI Logic...",
                        e
                    )
                } else {
                    throw e
                }
            }
        }

        // Firebase AI Logic path (primary when no personal key, or automatic failover when personal key has Free Tier limit: 0)
        ensureAppCheckTokenReady(forceRefresh = false)
        var lastFirebaseError: Exception? = null
        var retriedAppCheck = false

        for (modelOption in candidateModels) {
            currentCoroutineContext().ensureActive()
            try {
                val imageModel = createImageModel(outputFormat, modelOption, minimalBaseline = false)
                return generateBitmapWithSingleTransientRetry(imageModel, prompt, sceneIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFirebaseError = e
                if (!retriedAppCheck && PersonalGeminiClient.isAppCheckError(e)) {
                    retriedAppCheck = true
                    Log.w(TAG, "Firebase AI Logic image call hit App Check error on ${modelOption.modelId}; refreshing token once...", e)
                    val (refreshed, _) = ensureAppCheckTokenReady(forceRefresh = true)
                    if (refreshed) {
                        try {
                            val retryModel = createImageModel(outputFormat, modelOption, minimalBaseline = false)
                            return generateBitmapWithSingleTransientRetry(retryModel, prompt, sceneIndex)
                        } catch (retryErr: CancellationException) {
                            throw retryErr
                        } catch (retryErr: Exception) {
                            lastFirebaseError = retryErr
                        }
                    }
                    // If App Check is still rejected on this build, no need to loop all other Firebase models
                    if (PersonalGeminiClient.isAppCheckError(lastFirebaseError)) break
                }

                // If imageConfig/aspectRatio was rejected by a model, try minimal zero-config baseline
                val errText = causeChainText(e)
                if ("invalid" in errText || "aspect" in errText || "imageconfig" in errText || "400" in errText) {
                    try {
                        val baselineModel = createImageModel(outputFormat, modelOption, minimalBaseline = true)
                        return generateBitmapWithSingleTransientRetry(baselineModel, prompt, sceneIndex)
                    } catch (baseErr: CancellationException) {
                        throw baseErr
                    } catch (baseErr: Exception) {
                        lastFirebaseError = baseErr
                    }
                }
                Log.w(TAG, "Firebase AI Logic model ${modelOption.modelId} failed for frame ${sceneIndex + 1}; trying next image model...", e)
            }
        }

        if (personalQuotaError != null) {
            val firebaseReason = when {
                PersonalGeminiClient.isAppCheckError(lastFirebaseError) ->
                    "Auto-failover to Firebase AI Logic was blocked by App Check on this device."
                PersonalGeminiClient.isQuotaOrBillingError(lastFirebaseError) ->
                    "Firebase AI Logic also reported image quota/billing limits."
                else ->
                    "Auto-failover to Firebase AI Logic failed (${lastFirebaseError?.localizedMessage?.take(120) ?: "unavailable"})."
            }
            throw PersonalGeminiClient.QuotaLimitZeroException(
                "Your connected Google AI Studio key is on the Free Tier (image quota limit: 0). $firebaseReason Enable Pay-As-You-Go billing on Google AI Studio or tap 'Use AI Logic & Retry'."
            )
        }
        throw lastFirebaseError ?: IllegalStateException("Unable to generate image for frame ${sceneIndex + 1}.")
    }

    private suspend fun generateBitmapWithSingleTransientRetry(
        imageModel: GenerativeModel,
        prompt: String,
        sceneIndex: Int
    ): Bitmap {
        var lastException: Exception? = null
        val maxAttempts = 2
        repeat(maxAttempts) { attempt ->
            try {
                return withTimeout(IMAGE_TIMEOUT_MS) {
                    val response = imageModel.generateContent(prompt)
                    val part = response.candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()
                    part?.image ?: throw IllegalStateException("Image model returned no bitmap for frame ${sceneIndex + 1}.")
                }
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException && attempt < maxAttempts - 1) {
                    currentCoroutineContext().ensureActive()
                    lastException = e
                    val backoffMs = 2000L * (attempt + 1)
                    Log.w(TAG, "Frame ${sceneIndex + 1} timed out on attempt ${attempt + 1}; retrying in ${backoffMs}ms...")
                    delay(backoffMs)
                } else {
                    throw e
                }
            } catch (e: Exception) {
                if (PersonalGeminiClient.isQuotaLimitZeroMessage(e.message) || PersonalGeminiClient.isAppCheckError(e)) {
                    throw e
                }
                if (attempt < maxAttempts - 1 && isTransientAiFailure(e)) {
                    lastException = e
                    val backoffMs = 2000L * (attempt + 1)
                    Log.w(TAG, "Frame ${sceneIndex + 1} hit transient error on attempt ${attempt + 1}; retrying after ${backoffMs}ms", e)
                    delay(backoffMs)
                } else {
                    throw e
                }
            }
        }
        throw lastException ?: IllegalStateException("Unable to generate frame ${sceneIndex + 1}.")
    }

    // --- STAGE 3B: MANUAL GEMINI IMAGE CREATOR (FIREBASE AI LOGIC OR PERSONAL GEMINI KEY) ---

    suspend fun draftVisualPromptFromScriptBeat(
        scriptBeat: String,
        chapterTitle: String,
        topic: String,
        historicalPeriod: String,
        style: HistoricalVisualStyle
    ): String = withContext(Dispatchers.IO) {
        val draftPromptText = """
            Write ONE concise, vivid English cinematic image-generation prompt (60–110 words) directly illustrating this documentary script segment.
            - Documentary Topic: $topic
            - Historical Era: ${historicalPeriod.ifBlank { "Period-accurate historical setting" }}
            - Chapter: $chapterTitle
            - Target Visual Style: ${style.displayName} (${style.promptDirective})
            - Script Segment:
            ${scriptBeat.take(2000)}

            RULES:
            1. Specify exact camera framing, lighting atmosphere, period-accurate clothing/architecture/props, and focal subject tied to the script.
            2. Strictly NO text overlays, NO watermarks, NO modern objects, NO split panels.
            3. Output ONLY the final image prompt text with no preamble or bullet points.
        """.trimIndent()

        val personalKey = resolvePersonalApiKey()
        if (!personalKey.isNullOrBlank()) {
            return@withContext PersonalGeminiClient.generateText(
                apiKey = personalKey,
                promptText = draftPromptText,
                systemInstruction = systemIntegrityText,
                maxOutputTokens = 600
            )
        }

        ensureAppCheckTokenReady(forceRefresh = false)
        val promptContent = content { text(draftPromptText) }
        try {
            withTimeout(45_000L) {
                val res = primaryPromptDraftModel.generateContent(promptContent)
                res.text?.trim().takeIf { !it.isNullOrBlank() }
                    ?: fallbackPromptDraftModel.generateContent(promptContent).text?.trim().orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (PersonalGeminiClient.isAppCheckError(e)) {
                val (refreshed, _) = ensureAppCheckTokenReady(forceRefresh = true)
                if (refreshed) {
                    val retryRes = fallbackPromptDraftModel.generateContent(promptContent).text?.trim().orEmpty()
                    if (retryRes.isNotBlank()) return@withContext retryRes
                }
                throw e
            }
            Log.w(TAG, "Primary prompt draft failed; using fallback model", e)
            withTimeout(45_000L) {
                fallbackPromptDraftModel.generateContent(promptContent).text?.trim().orEmpty()
            }
        }.ifBlank {
            throw IllegalStateException("Gemini returned an empty visual prompt.")
        }
    }

    /**
     * Generates a single image manually according to the script using Google Gemini.
     * - When `personalApiKey` is blank, uses the user's connected Google Account via Firebase AI Logic.
     * - When `personalApiKey` is provided by the user in-app, calls their connected Google AI Studio Gemini account endpoint directly.
     */
    suspend fun generateManualGeminiImage(
        context: Context,
        docId: String,
        prompt: String,
        style: HistoricalVisualStyle,
        outputFormat: OutputFormat,
        modelOption: GeminiImageModelOption = GeminiImageModelOption.NANO_BANANA_2_1,
        personalApiKey: String? = null
    ): String = withContext(Dispatchers.IO) {
        val cleanedPrompt = prompt.trim()
        require(cleanedPrompt.isNotBlank()) { "Enter an image prompt or draft one from your script first." }

        val enrichedPrompt = buildString {
            append(cleanedPrompt)
            append(". Art direction: ${style.promptDirective}.")
            append(" Strictly period-accurate details, cinema lighting, zero text overlays, zero watermarks.")
        }

        val bitmap = generateImageBitmapResilient(
            context = context,
            prompt = enrichedPrompt,
            outputFormat = outputFormat,
            preferredModel = modelOption,
            sceneIndex = 0,
            personalApiKeyOverride = personalApiKey
        )

        val dir = File(context.applicationContext.filesDir, "documentaries/${docId.ifBlank { "manual_gemini" }}")
        if (!dir.exists()) dir.mkdirs()
        val uniqueSuffix = UUID.randomUUID().toString().take(8)
        val file = File(dir, "gemini_manual_${System.currentTimeMillis() / 1000}_$uniqueSuffix.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 94, out)
        }
        bitmap.recycle()
        file.absolutePath
    }

    // --- STAGE 4: DOCUMENTARY QUALITY CONTROL AUDIT ---

    suspend fun runQualityControlAudit(
        project: DocumentaryProject,
        scenes: List<DocumentaryScene>
    ): QualityAuditResult = withContext(Dispatchers.IO) {
        val scenesDigest = scenes.joinToString("\n") { s ->
            "Frame ${s.orderIndex + 1} [${s.chapterTitle}] '${s.sceneTitle}' | Style: ${s.visualStyle} | Transition: ${s.transitionStyle} | Date: ${s.dateLabel} | Loc: ${s.locationLabel} | FactStatus: ${s.factStatus} | ReconstructionLabeled: ${s.reconstructionLabeled} | Citation: ${s.citationRef} | Duration: ${s.durationSeconds}s | Narration(${s.narrationText.split(" ").size} words): ${s.narrationText.take(200)} | VisualPrompt: ${s.visualPrompt.take(160)}"
        }
        val qcText = """
            Perform a rigorous pre-render Documentary Quality Control (QC) Audit for:
            - Title: ${project.title}
            - Period: ${project.historicalPeriod}
            - Category: ${project.categoryEnum().displayName}
            - Narration Preset: ${project.narrationEnum().displayName} (${project.narrationEnum().languageName})
            - Expected Chapters: ${project.chapters.joinToString(", ")}
            - Sources Count: ${project.sources.size}
            - Disputed Accounts Tracked: ${project.disputedAccounts.joinToString("; ")}
            - Storyboard Frames (${scenes.size} total):
            $scenesDigest

            Evaluate all 8 mandatory QC dimensions (return exactly 8 items in `checks`):
            1. Narration vs Script Alignment
            2. Scene Visual Relevance & Zero Repeated Imagery
            3. Missing Scene & Chapter Coverage
            4. Subtitle Synchronization & Word-Rate Pacing
            5. Period Clothing & Architecture Consistency
            6. Audio Levels & Soundscape Balance
            7. Citation-to-Claim Verification
            8. Disputed / Uncertain Information & Reconstruction Labeling
        """.trimIndent()
        val prompt = content { text(qcText) }
        val json = streamJsonObjectWithFallback(
            primary = primaryQcModel,
            fallback = fallbackQcModel,
            promptContent = prompt,
            personalPromptText = qcText,
            personalSchemaContract = """
                {
                  "qcScore": 92,
                  "qcSummary": "string",
                  "checks": [{"category": "string", "status": "PASS|WARNING|FLAGGED", "detail": "string"}]
                }
            """.trimIndent()
        )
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
        val revisionText = """
            Revise this single documentary storyboard frame based on the director's note while preserving historical accuracy and continuity.
            - Documentary: ${project.title} (${project.historicalPeriod})
            - Narration Language: ${project.narrationEnum().languageName} (${project.narrationEnum().displayName})
            - Current Frame #${scene.orderIndex + 1}:
              Chapter: ${scene.chapterTitle}
              Title: ${scene.sceneTitle}
              Visual Style: ${scene.visualStyle}
              Transition & Camera: ${scene.transitionStyle}
              Date: ${scene.dateLabel}
              Location: ${scene.locationLabel}
              Narration: ${scene.narrationText}
              Visual Prompt: ${scene.visualPrompt}
              Citation: ${scene.citationRef}
            - Director Revision Request: $directorInstruction

            Never invent historical facts or fake quotes. Keep reconstructionLabeled = true for reconstructed visuals.
        """.trimIndent()
        val prompt = content { text(revisionText) }
        val revisedJson = streamJsonObjectWithFallback(
            primary = primarySceneRevisionModel,
            fallback = fallbackSceneRevisionModel,
            promptContent = prompt,
            personalPromptText = revisionText,
            personalSchemaContract = """
                {
                  "chapterTitle": "string",
                  "sceneTitle": "string",
                  "visualStyle": "string",
                  "shotType": "string",
                  "lightingMood": "string",
                  "uniqueVisualAnchor": "string",
                  "narrationText": "string",
                  "visualPrompt": "string",
                  "durationSeconds": 30,
                  "reconstructionLabeled": true,
                  "factStatus": "ESTABLISHED|DISPUTED|RECONSTRUCTION",
                  "dateLabel": "string",
                  "locationLabel": "string",
                  "keyFigures": "string",
                  "subtitleCue": "string",
                  "soundCue": "string",
                  "transitionStyle": "CROSSFADE|DIP_TO_BLACK|KEN_BURNS_PUSH|MAP_WIPE|IRIS_DISSOLVE",
                  "cameraMotion": "ZOOM_IN|ZOOM_OUT|PAN_LEFT|PAN_RIGHT|DRIFT_UP|STATIC_FOCUS",
                  "citationRef": "string",
                  "disputedNote": "string"
                }
            """.trimIndent()
        )
        val revised = parseSceneObject(revisedJson, scene.orderIndex, null)
        revised.copy(
            id = scene.id,
            userId = scene.userId,
            docId = scene.docId,
            localImagePath = scene.localImagePath,
            createdAt = scene.createdAt
        )
    }

    // --- STAGE 6: AI SCRIPT DIRECTOR AUTO-SUGGESTION ---

    suspend fun suggestProductionSettingsFromScript(
        topic: String,
        script: String
    ): ScriptProductionSuggestion = withContext(Dispatchers.IO) {
        val instantBaseline = ScriptAutoSuggestEngine.analyzeInstant(topic, script)
        val combinedWordCount = script.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        val suggestText = """
            Act as an executive documentary showrunner and audio-visual director.
            Analyze the user's documentary topic and/or script below and recommend the optimal production settings so EVERY control matches the script accurately.

            - Topic Input: ${topic.ifBlank { "(Not provided — infer a compelling working title from the script)" }}
            - Script Word Count: $combinedWordCount words
            - Script / Notes:
            ${script.take(9000).ifBlank { "(Topic only — recommend best defaults for a rich documentary on this topic)" }}

            GUIDELINES:
            1. Language & Voice: If the script is in Urdu (Arabic/Nastaliq script or Roman Urdu), select URDU_MALE_JALEEL_DEEP (for epic/war/historical grandeur) or URDU_SOOTHING_JALEEL (Jaleel — Smooth Soothing Male Urdu). If the script is in Hindi (Devanagari or Hinglish), select one of HINDI_CALM_MALE (Kabir), HINDI_DECENT_SCHOLAR (Raghav), or HINDI_DEEP_STORYTELLER (Vikram) based on tone. If English, select one of CALM_MALE_ENGLISH (Aarav), DECENT_BRITISH_MALE (Arthur), WARM_BARITONE_ENGLISH (Marcus), POWERFUL_STORYTELLER, or DRAMATIC_CINEMATIC. If Arabic, select ARABIC_NARRATION.
            2. Duration & Frames: Estimate realistic speaking duration at ~130 words/min (~2.15 words/sec; ~1.85 words/sec for soothing Urdu) if a full script is provided, or respect any duration explicitly mentioned by the user (e.g., 10 min, 15 min). Choose `recommendedFrameCount` between 6 and 36 so frames are rich and non-repetitive.
            3. Format: Use SHORTS_9_16 only for very short (< 2 min) vertical scripts or explicit Shorts/Reels requests; otherwise use YOUTUBE_16_9.
            4. Color Grade, Soundscape & Transition: Match the historical era, genre, and emotional mood of the script.
            5. Chapters: Provide 4 to 10 concrete chapter titles tailored directly to the script's progression (extracting existing headings if present).
        """.trimIndent()
        val prompt = content { text(suggestText) }

        val json = streamJsonObjectWithFallback(
            primary = primarySuggestModel,
            fallback = fallbackSuggestModel,
            promptContent = prompt,
            personalPromptText = suggestText,
            personalSchemaContract = """
                {
                  "suggestedTopic": "string",
                  "category": "HISTORICAL|ISLAMIC_HISTORY|BIOGRAPHY|WAR_HISTORY|ANCIENT_CIVILIZATIONS|ARCHAEOLOGICAL|SCIENCE|SPACE|NATURE|MYSTERY|EDUCATIONAL|POLITICAL_HISTORY|ARCHITECTURE_HERITAGE",
                  "narrationPreset": "URDU_SOOTHING_JALEEL|URDU_MALE_JALEEL_DEEP|URDU_NARRATION|HINDI_CALM_MALE|HINDI_DECENT_SCHOLAR|HINDI_DEEP_STORYTELLER|CALM_MALE_ENGLISH|DECENT_BRITISH_MALE|WARM_BARITONE_ENGLISH|DEEP_MALE|POWERFUL_STORYTELLER|DRAMATIC_CINEMATIC|ARABIC_NARRATION",
                  "durationMinutes": 10,
                  "recommendedFrameCount": 16,
                  "outputFormat": "YOUTUBE_16_9|SHORTS_9_16|SQUARE_1_1",
                  "colorGrade": "ARCHIVAL_AMBER|CINEMA_TEAL_OCHRE|SEPIA_CHRONICLE|OBSIDIAN_NOIR|NATURAL_MUSEUM",
                  "soundscape": "HISTORICAL_ORCHESTRAL|SACRED_OUD_AMBIENT|CHAMBER_STRINGS|TACTICAL_PERCUSSION|COSMIC_SYNTH|MYSTERY_DRONE|NATURAL_ETHNO_WIND",
                  "preferredTransition": "CROSSFADE|DIP_TO_BLACK|KEN_BURNS_PUSH|MAP_WIPE|IRIS_DISSOLVE",
                  "suggestedChapters": ["string"],
                  "reasoning": "string"
                }
            """.trimIndent()
        )
        val category = DocumentaryCategory.fromRaw(json.optString("category", ""))
        val narration = NarrationPreset.fromRaw(json.optString("narrationPreset", ""))
        val format = OutputFormat.fromRaw(json.optString("outputFormat", ""))
        val colorGrade = ColorGradePreset.fromRaw(json.optString("colorGrade", ""))
        val soundscape = SoundscapePreset.fromRaw(json.optString("soundscape", ""))
        val transition = TransitionMode.fromRaw(json.optString("preferredTransition", ""))
        val durationMin = json.optInt("durationMinutes", instantBaseline?.durationMinutes ?: 10).coerceIn(1, 60)
        val frameCount = json.optInt(
            "recommendedFrameCount",
            computeTargetStoryboardPlan(durationMin, script).frameCount
        ).coerceIn(6, 36)
        val chapters = parseStringArray(json.optJSONArray("suggestedChapters"))
            .take(12)
            .ifEmpty { instantBaseline?.suggestedChapters ?: com.example.model.DEFAULT_DOCUMENTARY_CHAPTERS }
        val suggestedTopic = json.optString("suggestedTopic", topic).trim().ifBlank {
            instantBaseline?.suggestedTopic ?: topic
        }
        val reasoning = json.optString("reasoning", "").trim().ifBlank {
            instantBaseline?.reasoning ?: "Matched category, male voice, runtime, LUT, and score to your script."
        }

        ScriptProductionSuggestion(
            suggestedTopic = suggestedTopic,
            category = category,
            narrationPreset = narration,
            durationMinutes = durationMin,
            recommendedFrameCount = frameCount,
            outputFormat = format,
            colorGrade = colorGrade,
            soundscape = soundscape,
            preferredTransition = transition,
            suggestedChapters = chapters,
            detectedLanguage = narration.languageName,
            wordCount = combinedWordCount,
            reasoning = reasoning,
            fromAi = true
        )
    }

    // --- ANTI-REPETITION & SCRIPT SPLITTING HELPERS ---

    companion object {
        fun computeTargetStoryboardPlan(
            durationMinutes: Int,
            userTranscript: String = ""
        ): StoryboardPlan {
            val safeMinutes = durationMinutes.coerceIn(1, 120)
            val targetTotalSeconds = safeMinutes * 60
            val baseFrames = when {
                safeMinutes <= 2 -> 6
                safeMinutes <= 5 -> 10
                safeMinutes <= 10 -> 16
                safeMinutes <= 15 -> 20
                safeMinutes <= 30 -> 28
                else -> 36
            }
            val transcriptWords = userTranscript.trim()
                .split(Regex("\\s+"))
                .count { it.isNotBlank() }
            val frameCount = if (transcriptWords > 400) {
                (transcriptWords / 80).coerceIn(baseFrames, 36)
            } else {
                baseFrames
            }
            val targetSecPerFrame = (targetTotalSeconds / frameCount).coerceIn(10, 220)
            val targetWordsPerFrame = (targetSecPerFrame * 2.15f).toInt().coerceIn(26, 380)
            return StoryboardPlan(
                frameCount = frameCount,
                targetSecondsPerFrame = targetSecPerFrame,
                targetWordsPerFrame = targetWordsPerFrame
            )
        }

        internal fun enforceUniqueStoryboardFrames(
            scenes: List<DocumentaryScene>,
            historicalPeriod: String,
            preferredTransition: TransitionMode?,
            targetTotalDurationSeconds: Int = 0
        ): List<DocumentaryScene> {
            val result = mutableListOf<DocumentaryScene>()
            val seenPromptTokens = mutableListOf<Set<String>>()
            val allStyles = HistoricalVisualStyle.entries
            val allMotions = CameraMotion.entries
            val allTransitions = TransitionMode.entries
            val targetPerFrameSec = if (targetTotalDurationSeconds > 0 && scenes.isNotEmpty()) {
                (targetTotalDurationSeconds.toFloat() / scenes.size.toFloat()).toInt().coerceIn(8, 220)
            } else {
                0
            }

            scenes.forEachIndexed { idx, scene ->
                val prev = result.lastOrNull()

                // Avoid identical consecutive visual style
                var chosenStyle = scene.visualStyleEnum()
                if (prev != null && prev.visualStyleEnum() == chosenStyle) {
                    chosenStyle = allStyles[(chosenStyle.ordinal + idx + 1) % allStyles.size]
                }

                // Avoid identical consecutive camera motion
                var chosenMotion = scene.cameraMotion()
                if (prev != null && prev.cameraMotion() == chosenMotion) {
                    chosenMotion = allMotions[(chosenMotion.ordinal + 1) % allMotions.size]
                }

                // Smooth transition progression
                val chosenTransition = preferredTransition ?: run {
                    val rawMode = scene.transitionMode()
                    if (prev != null && prev.transitionMode() == rawMode && allTransitions.size > 1) {
                        allTransitions[(idx) % allTransitions.size]
                    } else {
                        rawMode
                    }
                }

                // Deduplicate visual prompt if Jaccard similarity >= 0.62 against any prior frame
                var uniquePrompt = scene.visualPrompt.trim()
                val candidateTokens = tokenizeForSimilarity(uniquePrompt)
                val hasHighOverlap = seenPromptTokens.any { prevTokens ->
                    jaccardSimilarity(prevTokens, candidateTokens) >= 0.62
                }
                if (uniquePrompt.isBlank() || hasHighOverlap) {
                    val angleDirective = when (idx % 6) {
                        0 -> "Sweeping aerial establishing angle"
                        1 -> "Intimate foreground close-up with shallow depth of field"
                        2 -> "Low-angle monumental architectural perspective"
                        3 -> "Detailed overhead cartographic / archival flat-lay perspective"
                        4 -> "Side-lit dramatic chiaroscuro medium composition"
                        else -> "Atmospheric wide horizon silhouette at twilight"
                    }
                    val narrationFocus = scene.narrationText.take(140).trim()
                    uniquePrompt = buildString {
                        append("$angleDirective depicting ${scene.sceneTitle}")
                        if (scene.locationLabel.isNotBlank()) append(" in ${scene.locationLabel}")
                        if (scene.dateLabel.isNotBlank()) append(" (${scene.dateLabel})")
                        if (historicalPeriod.isNotBlank()) append(", $historicalPeriod")
                        if (uniquePrompt.isNotBlank()) append(". $uniquePrompt")
                        if (narrationFocus.isNotBlank()) append(". Visual focus tied to script beat: $narrationFocus")
                    }.take(1800)
                }
                seenPromptTokens.add(tokenizeForSimilarity(uniquePrompt))

                // Calculate script-matched duration (~2.15 words/sec for calm documentary voiceover)
                // without crushing 10/15/30+ minute documentaries down to 1-2 minutes.
                val wordCount = scene.narrationText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                val spokenDuration = if (wordCount >= 12) {
                    (wordCount / 2.15f).toInt().coerceIn(8, 240)
                } else {
                    scene.durationSeconds.coerceIn(8, 240)
                }
                val computedDuration = if (targetPerFrameSec > 0) {
                    val minForTarget = (targetPerFrameSec * 0.85f).toInt().coerceIn(8, 220)
                    maxOf(spokenDuration, scene.durationSeconds.coerceIn(8, 240), minForTarget).coerceIn(8, 240)
                } else {
                    maxOf(spokenDuration, scene.durationSeconds.coerceIn(8, 240)).coerceIn(8, 240)
                }

                result.add(
                    scene.copy(
                        orderIndex = idx,
                        visualStyle = chosenStyle.name,
                        visualPrompt = uniquePrompt,
                        durationSeconds = computedDuration,
                        transitionStyle = DocumentaryScene.encodeTransitionAndMotion(chosenTransition, chosenMotion)
                    )
                )
            }
            return result
        }

        private fun tokenizeForSimilarity(text: String): Set<String> {
            val stopWords = setOf(
                "the", "and", "with", "from", "into", "that", "this", "historical",
                "documentary", "scene", "lighting", "cinematic", "period", "ancient"
            )
            return text.lowercase(Locale.US)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 4 && it !in stopWords }
                .toSet()
        }

        private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val intersection = a.intersect(b).size.toDouble()
            val union = a.union(b).size.toDouble()
            return if (union == 0.0) 0.0 else intersection / union
        }

        internal fun splitScriptIntoSegments(script: String, segmentCount: Int): List<String> {
            val cleaned = script.trim()
            if (segmentCount <= 1 || cleaned.length < 240) return List(segmentCount.coerceAtLeast(1)) { cleaned }
            val units = cleaned.split(Regex("(?<=\\.|\\?|!|\\n)\\s+")).filter { it.isNotBlank() }
            if (units.size < segmentCount) {
                val chunkLen = (cleaned.length + segmentCount - 1) / segmentCount
                return (0 until segmentCount).map { i ->
                    val start = (i * chunkLen).coerceAtMost(cleaned.length)
                    val end = ((i + 1) * chunkLen).coerceAtMost(cleaned.length)
                    cleaned.substring(start, end).ifBlank { cleaned }
                }
            }
            val perSegment = (units.size + segmentCount - 1) / segmentCount
            return (0 until segmentCount).map { i ->
                val from = (i * perSegment).coerceAtMost(units.size)
                val to = ((i + 1) * perSegment).coerceAtMost(units.size)
                if (from < to) units.subList(from, to).joinToString(" ") else units.last()
            }
        }
    }

    private fun sliceChaptersForBatch(chapters: List<String>, batchIdx: Int, totalBatches: Int): List<String> {
        if (chapters.isEmpty()) return listOf("Part ${batchIdx + 1}")
        if (totalBatches <= 1) return chapters
        val start = (batchIdx * chapters.size) / totalBatches
        val end = (((batchIdx + 1) * chapters.size) / totalBatches).coerceAtLeast(start + 1).coerceAtMost(chapters.size)
        return chapters.subList(start.coerceAtMost(chapters.lastIndex), end)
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

    private fun parseSceneObject(
        obj: JSONObject,
        index: Int,
        preferredTransition: TransitionMode?
    ): DocumentaryScene {
        val rawStyle = obj.optString("visualStyle", HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT.name)
        val validStyle = HistoricalVisualStyle.fromRaw(rawStyle).name
        val rawStatus = obj.optString("factStatus", "RECONSTRUCTION")
        val validStatus = if (rawStatus in listOf("ESTABLISHED", "DISPUTED", "RECONSTRUCTION")) rawStatus else "RECONSTRUCTION"
        val narration = obj.optString("narrationText", "")

        val shotType = obj.optString("shotType", "").trim()
        val lightingMood = obj.optString("lightingMood", "").trim()
        val anchor = obj.optString("uniqueVisualAnchor", "").trim()
        val baseVisualPrompt = obj.optString("visualPrompt", "").trim()
        val enrichedPrompt = buildString {
            if (shotType.isNotBlank()) append("[${shotType.replace('_', ' ')}] ")
            append(baseVisualPrompt)
            if (anchor.isNotBlank() && !baseVisualPrompt.contains(anchor, ignoreCase = true)) {
                append(". Primary visual focus: $anchor")
            }
            if (lightingMood.isNotBlank() && !baseVisualPrompt.contains(lightingMood, ignoreCase = true)) {
                append(". Lighting & mood: $lightingMood")
            }
        }.trim().take(1950)

        val transitionMode = preferredTransition ?: TransitionMode.fromRaw(obj.optString("transitionStyle", "CROSSFADE"))
        val cameraMotion = CameraMotion.fromRaw(obj.optString("cameraMotion", ""), fallbackIndex = index)

        return DocumentaryScene(
            orderIndex = index,
            chapterTitle = obj.optString("chapterTitle", "Chapter ${index + 1}"),
            sceneTitle = obj.optString("sceneTitle", "Frame ${index + 1}"),
            visualStyle = validStyle,
            narrationText = narration,
            visualPrompt = enrichedPrompt,
            durationSeconds = obj.optInt("durationSeconds", 30).coerceIn(6, 240),
            reconstructionLabeled = obj.optBoolean("reconstructionLabeled", true),
            factStatus = validStatus,
            dateLabel = obj.optString("dateLabel", ""),
            locationLabel = obj.optString("locationLabel", ""),
            keyFigures = obj.optString("keyFigures", ""),
            subtitleCue = obj.optString("subtitleCue", narration).ifBlank { narration },
            soundCue = obj.optString("soundCue", "Warm orchestral swell"),
            transitionStyle = DocumentaryScene.encodeTransitionAndMotion(transitionMode, cameraMotion),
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
