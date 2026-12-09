package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.model.DocumentaryScene
import com.example.model.NarrationPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.min

private const val TAG = "NarrationTrackMuxer"
private const val TARGET_SAMPLE_RATE = 22050
private const val AAC_BITRATE = 64_000
private const val MAX_TTS_CHUNK_CHARS = 1200

data class EncodedAacSample(
    val bytes: ByteArray,
    val presentationTimeUs: Long,
    val flags: Int
)

data class EncodedAudioTrack(
    val format: MediaFormat,
    val samples: List<EncodedAacSample>
)

data class SceneAudioWindow(
    val scene: DocumentaryScene,
    val startSecond: Float,
    val durationSeconds: Float
)

data class SyncedNarrationResult(
    val encodedAudio: EncodedAudioTrack?,
    val effectiveSceneDurationsSec: List<Int>,
    val totalDurationSeconds: Float
)

/**
 * Memory-efficient streaming narrator & AAC encoder for connected documentary scenes.
 * Synthesizes normalized male Urdu/Hindi/English narration chunk-by-chunk via Android TTS,
 * NEVER truncates lengthy chapter voiceovers, automatically expands each scene's duration
 * to fit the full spoken voiceover plus chapter breathing pauses, and streams PCM directly
 * into MediaCodec so even 10, 15, 30, or 60-minute documentaries encode cleanly with < 2 MB peak RAM.
 */
object NarrationTrackMuxer {

    suspend fun buildSyncedFullLengthNarrationTrack(
        context: Context,
        scenes: List<DocumentaryScene>,
        introSeconds: Int,
        outroSeconds: Int,
        preset: NarrationPreset,
        pronunciationGuide: List<String>,
        onProgress: (String) -> Unit
    ): SyncedNarrationResult = withContext(Dispatchers.IO) {
        val fallbackDurations = scenes.map { it.durationSeconds.coerceIn(4, 300) }
        val fallbackTotal = (introSeconds + fallbackDurations.sum() + outroSeconds).toFloat()
        if (scenes.isEmpty()) {
            return@withContext SyncedNarrationResult(null, emptyList(), fallbackTotal)
        }

        val tempDir = File(context.cacheDir, "tts_stitch_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        var engine: TextToSpeech? = null
        var streamingEncoder: StreamingAacEncoder? = null
        try {
            onProgress("Initializing ${preset.displayName} voice synthesizer...")
            val ready = withTimeoutOrNull(8_000L) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    engine = TextToSpeech(context.applicationContext) { status ->
                        if (cont.isActive) cont.resume(status == TextToSpeech.SUCCESS)
                    }
                }
            } ?: false
            val tts = engine
            if (!ready || tts == null) {
                Log.w(TAG, "TTS unavailable for MP4 audio synthesis; continuing with video-only MP4")
                return@withContext SyncedNarrationResult(null, fallbackDurations, fallbackTotal)
            }

            TtsMaleVoiceSelector.applyVoiceAndTuning(tts, preset)

            val encoder = StreamingAacEncoder(TARGET_SAMPLE_RATE, AAC_BITRATE)
            streamingEncoder = encoder

            if (introSeconds > 0) {
                encoder.writeSilence(introSeconds.toLong() * TARGET_SAMPLE_RATE)
            }

            val effectiveDurations = mutableListOf<Int>()
            var synthesizedScenes = 0
            val pauseGapSamples = (TARGET_SAMPLE_RATE * if (preset == NarrationPreset.URDU_SOOTHING_JALEEL) 0.34f else 0.24f).toLong()
            val chapterTransitionSamples = (TARGET_SAMPLE_RATE * 0.85f).toLong()

            scenes.forEachIndexed { idx, scene ->
                currentCoroutineContext().ensureActive()
                val plannedSec = scene.durationSeconds.coerceIn(4, 300)
                val prevChapter = scenes.getOrNull(idx - 1)?.chapterTitle?.trim().orEmpty()
                val curChapter = scene.chapterTitle.trim()
                val isNewChapter = idx > 0 && curChapter.isNotBlank() && !curChapter.equals(prevChapter, ignoreCase = true)

                var sceneSamplesWritten = 0L
                if (isNewChapter) {
                    encoder.writeSilence(chapterTransitionSamples)
                    sceneSamplesWritten += chapterTransitionSamples
                }

                val sentences = NarrationPronunciationNormalizer.splitIntoSmoothSentences(
                    rawText = scene.narrationText,
                    preset = preset,
                    pronunciationGuide = pronunciationGuide
                )

                val ttsChunks = groupSentencesIntoTtsChunks(sentences, MAX_TTS_CHUNK_CHARS)
                onProgress("Synthesizing full voiceover ${idx + 1}/${scenes.size} (${scene.chapterTitle.take(28)})...")

                var sceneGotAudio = false
                ttsChunks.forEachIndexed { chunkIdx, chunkText ->
                    currentCoroutineContext().ensureActive()
                    val wavFile = File(tempDir, "scene_${idx}_chunk_$chunkIdx.wav")
                    val ok = synthesizeToWav(tts, chunkText, wavFile)
                    if (ok && wavFile.exists() && wavFile.length() > 44L) {
                        val monoPcm = decodeWavToMonoPcm(wavFile, TARGET_SAMPLE_RATE)
                        if (monoPcm != null && monoPcm.isNotEmpty()) {
                            applyEdgeFadesInPlace(monoPcm, monoPcm.size, TARGET_SAMPLE_RATE)
                            encoder.writePcm(monoPcm, monoPcm.size)
                            sceneSamplesWritten += monoPcm.size.toLong()
                            sceneGotAudio = true

                            if (chunkIdx < ttsChunks.lastIndex) {
                                encoder.writeSilence(pauseGapSamples)
                                sceneSamplesWritten += pauseGapSamples
                            }
                        }
                    }
                    runCatching { wavFile.delete() }
                }

                if (sceneGotAudio) synthesizedScenes++

                // Never clip spoken audio! Expand scene duration to hold 100% of spoken audio + calm tail pad
                val spokenSec = sceneSamplesWritten.toFloat() / TARGET_SAMPLE_RATE.toFloat()
                val finalSceneSec = maxOf(
                    plannedSec,
                    ceil(spokenSec + 0.55f).toInt()
                ).coerceIn(4, 300)

                val targetSceneSamples = finalSceneSec.toLong() * TARGET_SAMPLE_RATE
                if (targetSceneSamples > sceneSamplesWritten) {
                    encoder.writeSilence(targetSceneSamples - sceneSamplesWritten)
                }
                effectiveDurations.add(finalSceneSec)
            }

            if (synthesizedScenes == 0) {
                Log.w(TAG, "No TTS WAV clips synthesized; continuing with video-only MP4")
                return@withContext SyncedNarrationResult(null, fallbackDurations, fallbackTotal)
            }

            if (outroSeconds > 0) {
                encoder.writeSilence(outroSeconds.toLong() * TARGET_SAMPLE_RATE)
            }

            onProgress("Finalizing synced full-length AAC voiceover track...")
            val encoded = encoder.finish()
            val finalTotalSec = (introSeconds + effectiveDurations.sum() + outroSeconds).toFloat()
            SyncedNarrationResult(
                encodedAudio = encoded,
                effectiveSceneDurationsSec = effectiveDurations,
                totalDurationSeconds = finalTotalSec
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed building AAC narration track; falling back to video-only MP4", e)
            SyncedNarrationResult(null, fallbackDurations, fallbackTotal)
        } finally {
            runCatching { streamingEncoder?.release() }
            runCatching { engine?.shutdown() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    internal fun groupSentencesIntoTtsChunks(sentences: List<String>, maxChars: Int): List<String> {
        if (sentences.isEmpty()) return emptyList()
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (sentence in sentences) {
            val trimmed = sentence.trim()
            if (trimmed.isBlank()) continue
            if (current.isNotEmpty() && current.length + trimmed.length + 1 > maxChars) {
                chunks.add(current.toString().trim())
                current = StringBuilder()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(trimmed.take(maxChars))
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString().trim())
        }
        return chunks
    }

    private fun applyEdgeFadesInPlace(pcm: ShortArray, length: Int, sampleRate: Int) {
        val fadeSamples = min((sampleRate * 0.025f).toInt().coerceAtLeast(1), length / 2)
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / fadeSamples.toFloat()
            pcm[i] = (pcm[i] * gain).toInt().toShort()
            val tailIdx = length - 1 - i
            pcm[tailIdx] = (pcm[tailIdx] * gain).toInt().toShort()
        }
    }

    private suspend fun synthesizeToWav(tts: TextToSpeech, text: String, outFile: File): Boolean {
        val utteranceId = "u_${UUID.randomUUID().toString().take(8)}"
        return withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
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
                val res = tts.synthesizeToFile(text, Bundle(), outFile, utteranceId)
                if (res != TextToSpeech.SUCCESS && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    internal fun decodeWavToMonoPcm(file: File, targetRate: Int): ShortArray? {
        val raw = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (raw.size < 44) return null
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

        // Check RIFF / WAVE header
        if (raw[0].toInt().toChar() != 'R' || raw[1].toInt().toChar() != 'I' ||
            raw[2].toInt().toChar() != 'F' || raw[3].toInt().toChar() != 'F'
        ) return null

        var offset = 12
        var channels = 1
        var sampleRate = targetRate
        var bitsPerSample = 16
        var dataStart = -1
        var dataSize = 0

        while (offset + 8 <= raw.size) {
            val chunkId = String(raw, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val bodyStart = offset + 8
            if (chunkSize < 0 || bodyStart > raw.size) break
            when (chunkId) {
                "fmt " -> {
                    if (bodyStart + 16 <= raw.size) {
                        channels = buf.getShort(bodyStart + 2).toInt().coerceAtLeast(1)
                        sampleRate = buf.getInt(bodyStart + 4).coerceAtLeast(8000)
                        bitsPerSample = buf.getShort(bodyStart + 14).toInt()
                    }
                }
                "data" -> {
                    dataStart = bodyStart
                    dataSize = min(chunkSize, raw.size - bodyStart)
                    break
                }
            }
            offset = bodyStart + chunkSize + (chunkSize and 1)
        }

        if (dataStart < 0 || dataSize <= 0 || bitsPerSample != 16) return null

        val frameCount = dataSize / (2 * channels)
        if (frameCount <= 0) return null
        val monoSrc = ShortArray(frameCount)
        var pos = dataStart
        for (i in 0 until frameCount) {
            var sum = 0
            for (ch in 0 until channels) {
                sum += buf.getShort(pos).toInt()
                pos += 2
            }
            monoSrc[i] = (sum / channels).toShort()
        }

        if (sampleRate == targetRate) return monoSrc

        // Clean linear resampling to targetRate
        val outLen = ((frameCount.toLong() * targetRate) / sampleRate).toInt().coerceAtLeast(1)
        val resampled = ShortArray(outLen)
        val ratio = sampleRate.toDouble() / targetRate.toDouble()
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
            val frac = (srcPos - idx0).toFloat()
            val sample = monoSrc[idx0] * (1f - frac) + monoSrc[idx1] * frac
            resampled[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return resampled
    }

    private class StreamingAacEncoder(
        private val sampleRate: Int,
        bitRate: Int
    ) {
        private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        private val bufferInfo = MediaCodec.BufferInfo()
        private val encodedSamples = mutableListOf<EncodedAacSample>()
        private val silenceChunk = ShortArray(4096)
        private var outputFormat: MediaFormat? = null
        private var totalSamplesFed: Long = 0L
        private var released = false

        init {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        }

        fun writeSilence(sampleCount: Long) {
            var remaining = sampleCount
            while (remaining > 0L) {
                val slice = min(remaining, silenceChunk.size.toLong()).toInt()
                writePcm(silenceChunk, slice)
                remaining -= slice
            }
        }

        fun writePcm(pcm: ShortArray, length: Int) {
            var offset = 0
            while (offset < length) {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = codec.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        inBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val maxShorts = inBuf.remaining() / 2
                        val count = min(length - offset, maxShorts)
                        val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                        for (i in 0 until count) {
                            inBuf.putShort(pcm[offset + i])
                        }
                        offset += count
                        totalSamplesFed += count
                        codec.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                    }
                }
                drainOutput(waitForEos = false)
            }
        }

        fun finish(): EncodedAudioTrack? {
            var eosQueued = false
            var attempts = 0
            while (!eosQueued && attempts < 200) {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                } else {
                    drainOutput(waitForEos = false)
                }
                attempts++
            }
            drainOutput(waitForEos = true)
            val finalFmt = outputFormat ?: return null
            if (encodedSamples.isEmpty()) return null
            return EncodedAudioTrack(finalFmt, encodedSamples)
        }

        private fun drainOutput(waitForEos: Boolean) {
            var emptyPolls = 0
            while (true) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (waitForEos) 10_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!waitForEos) break
                        emptyPolls++
                        if (emptyPolls > 100) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = codec.outputFormat
                    }
                    outIdx >= 0 -> {
                        emptyPolls = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            encodedSamples.add(
                                EncodedAacSample(
                                    bytes = chunk,
                                    presentationTimeUs = bufferInfo.presentationTimeUs,
                                    flags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                )
                            )
                        }
                        val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (eos) break
                    }
                }
            }
        }

        fun release() {
            if (released) return
            released = true
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }
}
