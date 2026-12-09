package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.model.OutputFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val TAG = "PersonalGeminiClient"
private const val PRIMARY_TEXT_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_TEXT_MODEL = "gemini-3.5-flash-lite"
private const val TEXT_TIMEOUT_MS = 65_000L
private const val IMAGE_TIMEOUT_MS = 75_000L

/**
 * Clean REST helper used ONLY when the user explicitly connects their own personal
 * Google AI Studio Gemini API key inside the app. All default requests continue to run
 * through Firebase AI Logic (`Firebase.ai`) with App Check.
 */
object PersonalGeminiClient {

    fun isAppCheckError(e: Throwable?): Boolean {
        if (e == null) return false
        val chain = generateSequence(e) { it.cause }
            .joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            .lowercase(Locale.US)
        return "app check" in chain ||
            "appcheck" in chain ||
            "recaptcha" in chain ||
            ("403" in chain && ("token" in chain || "attestation" in chain))
    }

    fun isAppCheckMessage(message: String?): Boolean {
        val lower = message.orEmpty().lowercase(Locale.US)
        return "app check" in lower || "appcheck" in lower || "recaptcha" in lower
    }

    fun isQuotaLimitZeroMessage(message: String?): Boolean {
        val lower = message.orEmpty().lowercase(Locale.US)
        return ("limit: 0" in lower || "limit:0" in lower) ||
            ("free_tier" in lower && ("quota" in lower || "429" in lower || "exceeded" in lower)) ||
            ("free tier" in lower && ("quota" in lower || "429" in lower || "exceeded" in lower))
    }

    fun isQuotaOrBillingError(e: Throwable?): Boolean {
        if (e == null) return false
        if (e is QuotaLimitZeroException) return true
        val chain = generateSequence(e) { it.cause }
            .joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            .lowercase(Locale.US)
        return isQuotaLimitZeroMessage(chain) ||
            "429" in chain ||
            "quota exceeded" in chain ||
            "resource_exhausted" in chain ||
            "rate-limits" in chain ||
            "billing" in chain
    }

    fun formatCleanQuotaError(rawMessage: String?): String {
        val lower = rawMessage.orEmpty().lowercase(Locale.US)
        return if (isQuotaLimitZeroMessage(lower)) {
            "Your connected Google AI Studio key is on the Free Tier (image quota limit: 0). Enable Pay-As-You-Go billing on Google AI Studio or tap 'Use AI Logic & Retry' to generate with Firebase AI Logic."
        } else {
            "Gemini image quota or rate limit was reached (HTTP 429). Wait a moment, switch to Nano Banana 2 Lite, or check your Google AI Studio plan & billing."
        }
    }

    suspend fun generateJsonObject(
        apiKey: String,
        promptText: String,
        systemInstruction: String,
        schemaContract: String,
        maxOutputTokens: Int = 8192
    ): JSONObject = withContext(Dispatchers.IO) {
        val fullPrompt = buildString {
            appendLine(promptText)
            appendLine()
            appendLine("STRICT JSON OUTPUT CONTRACT (return ONLY valid raw JSON matching this exact structure, no markdown fences):")
            appendLine(schemaContract)
        }
        val raw = generateTextInternal(
            apiKey = apiKey,
            promptText = fullPrompt,
            systemInstruction = systemInstruction,
            expectJson = true,
            maxOutputTokens = maxOutputTokens
        )
        JSONObject(extractCleanJson(raw))
    }

    suspend fun generateText(
        apiKey: String,
        promptText: String,
        systemInstruction: String,
        maxOutputTokens: Int = 1024
    ): String = withContext(Dispatchers.IO) {
        generateTextInternal(
            apiKey = apiKey,
            promptText = promptText,
            systemInstruction = systemInstruction,
            expectJson = false,
            maxOutputTokens = maxOutputTokens
        )
    }

    suspend fun generateImageBitmap(
        apiKey: String,
        modelId: String,
        prompt: String,
        outputFormat: OutputFormat,
        candidateModelIds: List<String> = listOf(
            modelId,
            GeminiImageModelOption.NANO_BANANA_2_LITE.modelId,
            GeminiImageModelOption.NANO_BANANA_2_1.modelId,
            GeminiImageModelOption.GEMINI_3_PRO_IMAGE.modelId
        ).distinct()
    ): Bitmap = withContext(Dispatchers.IO) {
        val ratioString = when (outputFormat) {
            OutputFormat.YOUTUBE_16_9 -> "16:9"
            OutputFormat.SHORTS_9_16 -> "9:16"
            OutputFormat.SQUARE_1_1 -> "1:1"
        }
        var lastError: Exception? = null
        var sawLimitZero = false

        for (candidateModel in candidateModelIds) {
            currentCoroutineContext().ensureActive()
            try {
                return@withContext requestPersonalImageOnce(
                    apiKey = apiKey,
                    modelId = candidateModel,
                    prompt = prompt,
                    ratioString = ratioString,
                    includeImageConfig = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpGeminiException) {
                lastError = e
                val msg = e.message.orEmpty()
                if (e.httpCode == 400 && ("imageConfig" in msg || "aspectRatio" in msg || "responseModalities" in msg)) {
                    // Retry the same model with minimal baseline payload (no imageConfig)
                    try {
                        return@withContext requestPersonalImageOnce(
                            apiKey = apiKey,
                            modelId = candidateModel,
                            prompt = prompt,
                            ratioString = ratioString,
                            includeImageConfig = false
                        )
                    } catch (retryErr: CancellationException) {
                        throw retryErr
                    } catch (retryErr: Exception) {
                        lastError = retryErr
                        Log.w(TAG, "Baseline retry failed on $candidateModel", retryErr)
                        continue
                    }
                }
                if (e.httpCode in listOf(401, 403)) {
                    // Invalid or restricted API key — fail fast
                    throw e
                }
                if (e.httpCode == 429 && isQuotaLimitZeroMessage(msg)) {
                    sawLimitZero = true
                    Log.w(TAG, "Personal key has free-tier limit: 0 on $candidateModel; trying next supported image model...")
                    continue
                }
                if (e.httpCode == 404) {
                    Log.w(TAG, "Model $candidateModel unavailable on personal key (404); trying next model...")
                    continue
                }
                if (e.httpCode in listOf(429, 500, 502, 503, 504)) {
                    // Brief transient retry once on this model before moving to next
                    currentCoroutineContext().ensureActive()
                    delay(1800L)
                    try {
                        return@withContext requestPersonalImageOnce(
                            apiKey = apiKey,
                            modelId = candidateModel,
                            prompt = prompt,
                            ratioString = ratioString,
                            includeImageConfig = true
                        )
                    } catch (retryErr: CancellationException) {
                        throw retryErr
                    } catch (retryErr: Exception) {
                        lastError = retryErr
                        if (isQuotaLimitZeroMessage(retryErr.message)) sawLimitZero = true
                        Log.w(TAG, "Retry failed on $candidateModel; trying next model...", retryErr)
                    }
                }
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Personal Gemini image error on $candidateModel; trying next model...", e)
            }
        }

        if (sawLimitZero || isQuotaLimitZeroMessage(lastError?.message)) {
            throw QuotaLimitZeroException(formatCleanQuotaError(lastError?.message))
        }
        throw lastError ?: IllegalStateException("Failed to generate Gemini image.")
    }

    private suspend fun requestPersonalImageOnce(
        apiKey: String,
        modelId: String,
        prompt: String,
        ratioString: String,
        includeImageConfig: Boolean
    ): Bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 25_000
            readTimeout = 65_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        try {
            val genConfig = JSONObject().apply {
                if (includeImageConfig) {
                    put("responseModalities", JSONArray().put("IMAGE").put("TEXT"))
                    put("imageConfig", JSONObject().put("aspectRatio", ratioString))
                } else {
                    put("responseModalities", JSONArray().put("IMAGE"))
                }
            }
            val bodyJson = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put("generationConfig", genConfig)
            }
            conn.outputStream.use { out ->
                out.write(bodyJson.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawResponse = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val parsedErr = runCatching {
                    JSONObject(rawResponse).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("")
                val msg = parsedErr.ifBlank { "Google Gemini API returned HTTP $code." }
                throw HttpGeminiException(code, "Connected Gemini Key error ($code): $msg")
            }

            val root = JSONObject(rawResponse)
            val candidates = root.optJSONArray("candidates") ?: JSONArray()
            for (c in 0 until candidates.length()) {
                val parts = candidates.optJSONObject(c)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?: continue
                for (p in 0 until parts.length()) {
                    val partObj = parts.optJSONObject(p) ?: continue
                    val inlineData = partObj.optJSONObject("inlineData")
                        ?: partObj.optJSONObject("inline_data")
                        ?: continue
                    val b64 = inlineData.optString("data", "")
                    if (b64.isNotBlank()) {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) return@withTimeout bmp
                    }
                }
            }
            throw IllegalStateException("Connected Gemini account returned no image data for this prompt.")
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun generateTextInternal(
        apiKey: String,
        promptText: String,
        systemInstruction: String,
        expectJson: Boolean,
        maxOutputTokens: Int
    ): String {
        val models = listOf(PRIMARY_TEXT_MODEL, FALLBACK_TEXT_MODEL)
        var lastError: Exception? = null

        for ((index, modelId) in models.withIndex()) {
            currentCoroutineContext().ensureActive()
            try {
                return withTimeout(TEXT_TIMEOUT_MS) {
                    val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
                    val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 25_000
                        readTimeout = 60_000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                        setRequestProperty("x-goog-api-key", apiKey.trim())
                    }
                    try {
                        val genConfig = JSONObject().apply {
                            put("maxOutputTokens", maxOutputTokens)
                            if (expectJson) {
                                put("responseMimeType", "application/json")
                            }
                        }
                        val bodyJson = JSONObject().apply {
                            if (systemInstruction.isNotBlank()) {
                                put(
                                    "systemInstruction",
                                    JSONObject().put(
                                        "parts",
                                        JSONArray().put(JSONObject().put("text", systemInstruction))
                                    )
                                )
                            }
                            put(
                                "contents",
                                JSONArray().put(
                                    JSONObject().put(
                                        "parts",
                                        JSONArray().put(JSONObject().put("text", promptText))
                                    )
                                )
                            )
                            put("generationConfig", genConfig)
                        }
                        conn.outputStream.use { out ->
                            out.write(bodyJson.toString().toByteArray(Charsets.UTF_8))
                        }
                        val code = conn.responseCode
                        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                        val rawResponse = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                        if (code !in 200..299) {
                            val parsedErr = runCatching {
                                JSONObject(rawResponse).optJSONObject("error")?.optString("message").orEmpty()
                            }.getOrDefault("")
                            val msg = parsedErr.ifBlank { "Google Gemini API returned HTTP $code." }
                            throw HttpGeminiException(code, "Connected Gemini Key error ($code): $msg")
                        }

                        val root = JSONObject(rawResponse)
                        val candidates = root.optJSONArray("candidates") ?: JSONArray()
                        val sb = StringBuilder()
                        for (c in 0 until candidates.length()) {
                            val parts = candidates.optJSONObject(c)
                                ?.optJSONObject("content")
                                ?.optJSONArray("parts")
                                ?: continue
                            for (p in 0 until parts.length()) {
                                val text = parts.optJSONObject(p)?.optString("text").orEmpty()
                                if (text.isNotBlank()) sb.append(text)
                            }
                            if (sb.isNotEmpty()) break
                        }
                        val output = sb.toString().trim()
                        require(output.isNotBlank()) { "Connected Gemini key returned an empty response." }
                        output
                    } finally {
                        conn.disconnect()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val authFailure = e is HttpGeminiException && e.httpCode in listOf(400, 401, 403)
                if (authFailure && e.httpCode != 404) {
                    throw e
                }
                if (index < models.lastIndex) {
                    Log.w(TAG, "Personal Gemini model $modelId failed; switching to ${models[index + 1]}", e)
                }
            }
        }
        throw lastError ?: IllegalStateException("Connected Gemini API request failed.")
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

    class QuotaLimitZeroException(message: String) : IOException(message)

    private class HttpGeminiException(val httpCode: Int, message: String) : IOException(message)
}
