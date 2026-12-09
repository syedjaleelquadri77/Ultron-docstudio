package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.model.NarrationPreset
import com.example.model.SoundscapePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "DocumentaryAudioEngine"

private data class PendingNarration(
    val text: String,
    val preset: NarrationPreset,
    val utteranceId: String,
    val pronunciationGuide: List<String>,
    val onComplete: () -> Unit
)

/**
 * Intelligent male-first neural voice selector for free Android / Google Speech Services TTS voices.
 * Avoids female voices when a male preset is selected and ranks high-quality local/network voices.
 */
object TtsMaleVoiceSelector {

    private val KNOWN_GOOGLE_MALE_CODES = setOf(
        // Hindi (hi-IN) male neural voice IDs
        "hi-in-x-hid", "hi-in-x-hie", "hi-in-x-cfn",
        // Indian English (en-IN) male neural voice IDs
        "en-in-x-end", "en-in-x-ene",
        // British English (en-GB) male neural voice IDs
        "en-gb-x-gbb", "en-gb-x-gbd", "en-gb-x-rjs",
        // US English (en-US) male neural voice IDs
        "en-us-x-iom", "en-us-x-tpd", "en-us-x-iob",
        // Australian English (en-AU) male neural voice IDs
        "en-au-x-aub", "en-au-x-aud",
        // Arabic / Urdu male neural voice IDs (Jaleel Urdu male voices)
        "ar-xa-x-ard", "ar-xa-x-arc",
        "ur-pk-x-urm", "ur-pk-x-urd", "ur-pk-x-ure", "ur-pk-x-urc",
        "ur-in-x-urm", "ur-in-x-urd", "ur-in-x-ure"
    )

    private val KNOWN_GOOGLE_FEMALE_CODES = setOf(
        "hi-in-x-hia", "hi-in-x-hic",
        "en-in-x-ena", "en-in-x-enc",
        "en-gb-x-gba", "en-gb-x-gbc", "en-gb-x-fis",
        "en-us-x-sfg", "en-us-x-iog", "en-us-x-tpc", "en-us-x-tpf",
        "en-au-x-aua", "en-au-x-auc",
        // Google Urdu default female voice codes (cfn/urf/ura)
        "ur-pk-x-cfn", "ur-in-x-cfn",
        "ur-pk-x-urf", "ur-pk-x-ura", "ur-in-x-ura", "ur-in-x-urf"
    )

    fun selectBestVoice(engine: TextToSpeech, preset: NarrationPreset): Voice? {
        val available = runCatching { engine.voices }.getOrNull().orEmpty()
        if (available.isEmpty()) return null

        val targetLocale = Locale.forLanguageTag(preset.languageTag)
        val targetLang = targetLocale.language.lowercase(Locale.US)
        val targetCountry = targetLocale.country.lowercase(Locale.US)

        // Score ALL matching-language voices (local AND network) together so a genuine male
        // voice (even network neural) ALWAYS beats a local female voice!
        val sameLang = available.filter { v ->
            v.locale?.language?.lowercase(Locale.US) == targetLang
        }
        if (sameLang.isEmpty()) return null

        return sameLang.maxByOrNull { voice ->
            scoreVoice(voice, preset, targetCountry)
        }
    }

    internal fun isKnownMaleVoiceName(voiceNameRaw: String): Boolean {
        val name = voiceNameRaw.lowercase(Locale.US)
        return KNOWN_GOOGLE_MALE_CODES.any { name.contains(it) } ||
            (name.contains("male") && !name.contains("female")) ||
            name.contains("_m_") || name.contains("-m-") || name.endsWith("-m") ||
            name.contains("urdu_m") || name.contains("ur_m")
    }

    internal fun isKnownFemaleVoiceName(voiceNameRaw: String): Boolean {
        val name = voiceNameRaw.lowercase(Locale.US)
        return KNOWN_GOOGLE_FEMALE_CODES.any { name.contains(it) } ||
            name.contains("female") ||
            name.contains("_f_") || name.contains("-f-") || name.endsWith("-f")
    }

    internal fun scoreVoiceNameForPreset(
        voiceNameRaw: String,
        voiceCountryRaw: String,
        quality: Int,
        requiresNetwork: Boolean,
        preset: NarrationPreset
    ): Int {
        val name = voiceNameRaw.lowercase(Locale.US)
        val country = voiceCountryRaw.lowercase(Locale.US)
        val targetCountry = Locale.forLanguageTag(preset.languageTag).country.lowercase(Locale.US)
        var score = 0

        // 1. Exact preferred token match for this specific male persona
        preset.preferredVoiceTokens.forEachIndexed { idx, token ->
            if (name.contains(token.lowercase(Locale.US))) {
                score += (120 - idx * 16).coerceAtLeast(30)
            }
        }

        // 2. Strict gender alignment — genuine male voice ALWAYS outranks female voice (even local vs network)
        val isKnownMale = isKnownMaleVoiceName(name)
        val isKnownFemale = isKnownFemaleVoiceName(name)

        if (preset.isMale) {
            if (isKnownMale) score += 260
            if (isKnownFemale) score -= 280
        } else {
            if (isKnownFemale) score += 220
            if (isKnownMale) score -= 220
        }

        // 3. Regional accent match (e.g., ur-PK vs ur-IN, en-IN vs en-GB vs en-US, hi-IN)
        if (targetCountry.isNotBlank() && country == targetCountry) {
            score += 35
        }

        // 4. Neural / high-quality voice preference & offline reliability tie-breaker
        score += when {
            quality >= Voice.QUALITY_VERY_HIGH -> 30
            quality >= Voice.QUALITY_HIGH -> 20
            quality >= Voice.QUALITY_NORMAL -> 10
            else -> 0
        }
        if (!requiresNetwork) score += 20
        if (name.contains("local")) score += 10
        if (name.contains("network")) score += 6

        return score
    }

    private fun scoreVoice(voice: Voice, preset: NarrationPreset, targetCountry: String): Int {
        val features = runCatching { voice.features }.getOrNull().orEmpty()
        var score = scoreVoiceNameForPreset(
            voiceNameRaw = voice.name.orEmpty(),
            voiceCountryRaw = voice.locale?.country.orEmpty(),
            quality = voice.quality,
            requiresNetwork = voice.isNetworkConnectionRequired,
            preset = preset
        )
        if (preset.isMale && features.any { it.equals("male", ignoreCase = true) }) score += 120
        if (preset.isMale && features.any { it.equals("female", ignoreCase = true) }) score -= 180
        if (!preset.isMale && features.any { it.equals("female", ignoreCase = true) }) score += 120
        if (targetCountry.isNotBlank() && voice.locale?.country.equals(targetCountry, ignoreCase = true)) {
            score += 5
        }
        return score
    }

    /**
     * Computes guaranteed baritone/male pitch calibration:
     * - Native male voice: keeps preset's natural resonant male pitch.
     * - Device only has a female voice for Urdu/Hindi: shifts pitch cleanly into genuine male baritone
     *   register (~0.62–0.70) so Jaleel Male ALWAYS sounds authentically male on every Android phone.
     */
    internal fun computeTunedPitch(
        preset: NarrationPreset,
        voiceNameRaw: String,
        hasMaleFeature: Boolean = false,
        hasFemaleFeature: Boolean = false
    ): Float {
        if (!preset.isMale) return preset.ttsPitch.coerceIn(0.85f, 1.18f)
        val confirmedMale = hasMaleFeature || isKnownMaleVoiceName(voiceNameRaw)
        val confirmedFemale = hasFemaleFeature || isKnownFemaleVoiceName(voiceNameRaw)
        return when {
            confirmedMale && !confirmedFemale -> preset.ttsPitch.coerceIn(0.72f, 1.05f)
            confirmedFemale -> {
                val baseDrop = if (preset == NarrationPreset.URDU_MALE_JALEEL_DEEP) 0.24f else 0.20f
                (preset.ttsPitch - baseDrop).coerceIn(0.58f, 0.70f)
            }
            else -> {
                val unknownDrop = if (preset == NarrationPreset.URDU_MALE_JALEEL_DEEP) 0.16f else 0.12f
                (preset.ttsPitch - unknownDrop).coerceIn(0.64f, 0.78f)
            }
        }
    }

    fun applyVoiceAndTuning(engine: TextToSpeech, preset: NarrationPreset): Voice? {
        val locale = Locale.forLanguageTag(preset.languageTag)
        val bestVoice = selectBestVoice(engine, preset)
        if (bestVoice != null) {
            val voiceStatus = runCatching { engine.setVoice(bestVoice) }.getOrDefault(TextToSpeech.ERROR)
            if (voiceStatus != TextToSpeech.SUCCESS) {
                setLocaleWithFallback(engine, locale)
            }
        } else {
            setLocaleWithFallback(engine, locale)
        }

        val features = runCatching { bestVoice?.features }.getOrNull().orEmpty()
        val tunedPitch = computeTunedPitch(
            preset = preset,
            voiceNameRaw = bestVoice?.name.orEmpty(),
            hasMaleFeature = features.any { it.equals("male", ignoreCase = true) },
            hasFemaleFeature = features.any { it.equals("female", ignoreCase = true) }
        )
        engine.setPitch(tunedPitch)
        engine.setSpeechRate(preset.ttsSpeechRate.coerceIn(0.75f, 1.08f))
        return bestVoice
    }

    private fun setLocaleWithFallback(engine: TextToSpeech, locale: Locale) {
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            val lang = locale.language.lowercase(Locale.US)
            val fallbacks = when (lang) {
                "ur" -> listOf(
                    Locale.forLanguageTag("ur-PK"),
                    Locale.forLanguageTag("ur-IN"),
                    Locale.forLanguageTag("ur"),
                    Locale.forLanguageTag("hi-IN")
                )
                "hi" -> listOf(Locale.forLanguageTag("hi-IN"))
                "ar" -> listOf(Locale.forLanguageTag("ar-SA"), Locale.forLanguageTag("ar"))
                else -> listOf(Locale.US)
            }
            for (candidate in fallbacks) {
                val status = engine.setLanguage(candidate)
                if (status != TextToSpeech.LANG_MISSING_DATA && status != TextToSpeech.LANG_NOT_SUPPORTED) {
                    return
                }
            }
            engine.setLanguage(Locale.US)
        }
    }
}

class DocumentaryAudioEngine(context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var pendingNarration: PendingNarration? = null
    private var ambientJob: Job? = null
    private var audioTrack: AudioTrack? = null
    @Volatile
    private var musicMuted = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                val pending = pendingNarration
                pendingNarration = null
                if (pending != null) {
                    mainHandler.post {
                        speakSceneNarration(
                            text = pending.text,
                            preset = pending.preset,
                            utteranceId = pending.utteranceId,
                            pronunciationGuide = pending.pronunciationGuide,
                            onComplete = pending.onComplete
                        )
                    }
                }
            } else {
                Log.w(TAG, "TextToSpeech engine initialization status=$status")
            }
        }
    }

    fun auditionVoice(
        preset: NarrationPreset,
        onComplete: () -> Unit = {}
    ) {
        val sample = preset.auditionSample.ifBlank {
            when (preset.languageName) {
                "Urdu" -> "السلام علیکم، میں جلیل ہوں۔ یہ آپ کی ڈاکیومنٹری کے لیے ایک پُرسکون اور صاف اردو آواز کا نمونہ ہے۔"
                "Hindi" -> "नमस्ते, मैं आपकी डॉक्यूमेंट्री के लिए एक शांत और स्पष्ट आवाज़ में कथावाचन कर रहा हूँ।"
                else -> "Hello, this is a calm, natural documentary voice narration preview."
            }
        }
        speakSceneNarration(
            text = sample,
            preset = preset,
            utteranceId = "audition_${preset.name}_${System.currentTimeMillis()}",
            pronunciationGuide = emptyList(),
            onComplete = onComplete
        )
    }

    fun speakSceneNarration(
        text: String,
        preset: NarrationPreset,
        utteranceId: String,
        pronunciationGuide: List<String> = emptyList(),
        onComplete: () -> Unit
    ) {
        if (text.isBlank()) return
        val engine = tts ?: return
        if (!ttsReady) {
            pendingNarration = PendingNarration(text, preset, utteranceId, pronunciationGuide, onComplete)
            return
        }
        pendingNarration = null
        try {
            TtsMaleVoiceSelector.applyVoiceAndTuning(engine, preset)
            val sentences = NarrationPronunciationNormalizer.splitIntoSmoothSentences(
                rawText = text,
                preset = preset,
                pronunciationGuide = pronunciationGuide
            )
            if (sentences.isEmpty()) {
                mainHandler.post { onComplete() }
                return
            }

            val finalChunkId = "${utteranceId}_final"
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == finalChunkId) mainHandler.post { onComplete() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == finalChunkId) mainHandler.post { onComplete() }
                }
                override fun onError(id: String?, errorCode: Int) {
                    if (id == finalChunkId) mainHandler.post { onComplete() }
                }
            })

            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }

            sentences.forEachIndexed { idx, sentence ->
                val isFirst = idx == 0
                val isLast = idx == sentences.lastIndex
                val queueMode = if (isFirst) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val chunkId = if (isLast) finalChunkId else "${utteranceId}_c$idx"
                engine.speak(sentence, queueMode, params, chunkId)
                // Add calm natural breathing pause between sentences (extra soothing 330ms pause for Jaleel Urdu)
                if (!isLast) {
                    val pauseMs = if (preset.isJaleelUrdu()) 330L else 260L
                    engine.playSilentUtterance(pauseMs, TextToSpeech.QUEUE_ADD, "${utteranceId}_p$idx")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to speak narration", e)
            mainHandler.post { onComplete() }
        }
    }

    fun stopNarration() {
        pendingNarration = null
        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping TTS", e)
        }
    }

    fun setMusicMuted(muted: Boolean) {
        musicMuted = muted
        if (muted) {
            stopAmbientScore()
        }
    }

    fun startAmbientScore(scope: CoroutineScope, preset: SoundscapePreset) {
        stopAmbientScore()
        if (musicMuted) return

        ambientJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 22050
            val bufferSamples = 2048
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(bufferSamples * 2)

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                Log.w(TAG, "Could not create AudioTrack for ambient score", e)
                return@launch
            }

            audioTrack = track
            val pcm = ShortArray(bufferSamples)
            var sampleIndex = 0L
            val f1 = preset.baseFreqHz
            val f2 = preset.harmonicFreqHz
            val f3 = preset.baseFreqHz * 2.0

            try {
                track.play()
                while (isActive && !musicMuted) {
                    for (i in 0 until bufferSamples) {
                        val t = sampleIndex.toDouble() / sampleRate.toDouble()
                        // Slow cinema swell LFO (0.14 Hz) for warm non-fatiguing orchestral pad
                        val swell = 0.65 + 0.35 * sin(2.0 * PI * 0.14 * t)
                        val fundamental = sin(2.0 * PI * f1 * t) * 0.55
                        val fifth = sin(2.0 * PI * f2 * t) * 0.30
                        val octave = sin(2.0 * PI * f3 * t) * 0.15
                        // Low background bed (~-22dB) so documentary voiceover stays crystal clear
                        val sample = ((fundamental + fifth + octave) * swell * 1850.0)
                            .toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                        pcm[i] = sample
                        sampleIndex++
                    }
                    track.write(pcm, 0, bufferSamples)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Ambient score playback interrupted", e)
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                if (audioTrack === track) {
                    audioTrack = null
                }
            }
        }
    }

    fun stopAmbientScore() {
        ambientJob?.cancel()
        ambientJob = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    fun release() {
        stopNarration()
        stopAmbientScore()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
    }

    companion object {
        /**
         * Offline-safe helper used by Final Video stitching to synthesize a normalized narration WAV
         * using the selected male Hindi or English neural voice. Returns null cleanly if unavailable.
         */
        suspend fun synthesizeNarrationWav(
            context: Context,
            text: String,
            preset: NarrationPreset,
            pronunciationGuide: List<String>,
            outFile: File
        ): File? {
            val cleaned = NarrationPronunciationNormalizer.normalizeForSpeech(text, preset, pronunciationGuide)
            if (cleaned.isBlank()) return null

            var engine: TextToSpeech? = null
            return try {
                val ready = withTimeoutOrNull(8_000L) {
                    suspendCancellableCoroutine<Boolean> { cont ->
                        engine = TextToSpeech(context.applicationContext) { status ->
                            if (cont.isActive) cont.resume(status == TextToSpeech.SUCCESS)
                        }
                    }
                } ?: false
                val ttsInstance = engine
                if (!ready || ttsInstance == null) return null

                TtsMaleVoiceSelector.applyVoiceAndTuning(ttsInstance, preset)
                val utteranceId = "synth_${UUID.randomUUID().toString().take(8)}"

                val ok = withTimeoutOrNull(25_000L) {
                    suspendCancellableCoroutine<Boolean> { cont ->
                        ttsInstance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) = Unit
                            override fun onDone(id: String?) {
                                if (id == utteranceId && cont.isActive) cont.resume(true)
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (id == utteranceId && cont.isActive) cont.resume(false)
                            }
                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId && cont.isActive) cont.resume(false)
                            }
                        })
                        val res = ttsInstance.synthesizeToFile(cleaned, Bundle(), outFile, utteranceId)
                        if (res != TextToSpeech.SUCCESS && cont.isActive) {
                            cont.resume(false)
                        }
                    }
                } ?: false

                if (ok && outFile.exists() && outFile.length() > 44L) outFile else null
            } catch (e: Exception) {
                Log.w(TAG, "TTS WAV synthesis skipped gracefully", e)
                null
            } finally {
                runCatching { engine?.shutdown() }
            }
        }
    }
}
