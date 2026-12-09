package com.example.ai

import android.content.Context

enum class GeminiImageModelOption(
    val modelId: String,
    val displayName: String,
    val subtitle: String
) {
    NANO_BANANA_2_1(
        modelId = "gemini-nano-banana-2.1",
        displayName = "Nano Banana 2.1 (Fast)",
        subtitle = "Fast, crisp historical & documentary image generation"
    ),
    NANO_BANANA_2_LITE(
        modelId = "gemini-3.1-flash-lite-image",
        displayName = "Nano Banana 2 Lite (Lightest)",
        subtitle = "Ultra-low latency, lightweight Gemini image synthesis"
    ),
    GEMINI_3_PRO_IMAGE(
        modelId = "gemini-3-pro-image",
        displayName = "Gemini 3 Pro Image (Cinema)",
        subtitle = "High-detail cinematic framing & archival fidelity"
    );

    fun fallbackOrder(): List<GeminiImageModelOption> = listOf(
        this,
        NANO_BANANA_2_LITE,
        NANO_BANANA_2_1,
        GEMINI_3_PRO_IMAGE
    ).distinct()

    companion object {
        fun fromModelId(id: String?): GeminiImageModelOption =
            entries.firstOrNull { it.modelId == id } ?: NANO_BANANA_2_1
    }
}

/**
 * Private device-local storage for optional personal Google AI Studio Gemini API key
 * and model preferences when the user chooses to connect their personal Gemini account key.
 * Default mode uses the signed-in Google Account via Firebase AI Logic with zero API key needed.
 */
object GeminiAccountPrefs {
    private const val PREFS_NAME = "ultron_gemini_account_prefs"
    private const val KEY_PERSONAL_API_KEY = "personal_gemini_api_key"
    private const val KEY_IMAGE_MODEL = "preferred_gemini_image_model"

    fun getPersonalApiKey(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_PERSONAL_API_KEY, "")?.trim().orEmpty()
    }

    fun setPersonalApiKey(context: Context, apiKey: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_PERSONAL_API_KEY, apiKey.trim()).apply()
    }

    fun clearPersonalApiKey(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_PERSONAL_API_KEY).apply()
    }

    fun hasPersonalApiKey(context: Context): Boolean = getPersonalApiKey(context).isNotBlank()

    fun getPreferredImageModel(context: Context): GeminiImageModelOption {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return GeminiImageModelOption.fromModelId(prefs.getString(KEY_IMAGE_MODEL, null))
    }

    fun setPreferredImageModel(context: Context, option: GeminiImageModelOption) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_IMAGE_MODEL, option.modelId).apply()
    }
}
