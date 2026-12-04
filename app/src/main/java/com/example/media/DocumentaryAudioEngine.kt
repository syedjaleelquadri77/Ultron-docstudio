package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.model.NarrationPreset
import com.example.model.SoundscapePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "DocumentaryAudioEngine"

private data class PendingNarration(
    val text: String,
    val preset: NarrationPreset,
    val utteranceId: String,
    val onComplete: () -> Unit
)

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
                            onComplete = pending.onComplete
                        )
                    }
                }
            } else {
                Log.w(TAG, "TextToSpeech engine initialization status=$status")
            }
        }
    }

    fun speakSceneNarration(
        text: String,
        preset: NarrationPreset,
        utteranceId: String,
        onComplete: () -> Unit
    ) {
        if (text.isBlank()) return
        val engine = tts ?: return
        if (!ttsReady) {
            pendingNarration = PendingNarration(text, preset, utteranceId, onComplete)
            return
        }
        pendingNarration = null
        try {
            val locale = Locale.forLanguageTag(preset.languageTag)
            val result = engine.setLanguage(locale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.US)
            }
            engine.setPitch(preset.ttsPitch)
            engine.setSpeechRate(preset.ttsSpeechRate)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utteranceId) mainHandler.post { onComplete() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) mainHandler.post { onComplete() }
                }
            })
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to speak narration", e)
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
                        // Low background bed (~-20dB) so documentary voiceover stays crystal clear
                        val sample = ((fundamental + fifth + octave) * swell * 2100.0)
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
}
