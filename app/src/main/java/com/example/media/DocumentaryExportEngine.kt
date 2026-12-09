package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.core.content.FileProvider
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.OutputFormat
import com.example.model.TransitionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.hypot

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.FileInputStream

import com.example.model.EditingEffect
import com.example.model.NarrationPreset
import java.nio.ByteBuffer
import android.graphics.RadialGradient

private const val TAG = "DocumentaryExportEngine"

data class VideoStitchOptions(
    val includeIntroSlate: Boolean = true,
    val includeOutroCredits: Boolean = true,
    val burnSubtitles: Boolean = true,
    val burnChapterHeaders: Boolean = true,
    val includeNarrationAudio: Boolean = true,
    val transitionDurationSeconds: Float = 0.75f,
    val overrideOutputFormat: OutputFormat? = null,
    val overrideColorGrade: ColorGradePreset? = null,
    val overrideNarrationPreset: NarrationPreset? = null,
    val overrideEditingEffect: EditingEffect? = null
)

data class ExportArtifacts(
    val videoFile: File,
    val subtitleFile: File,
    val screenplayFile: File
)

object DocumentaryExportEngine {

    private const val EXPORT_FPS_SHORT = 24
    private const val EXPORT_FPS_MEDIUM = 15
    private const val EXPORT_FPS_LONG = 12
    private const val INTRO_SECONDS = 3
    private const val OUTRO_SECONDS = 3

    fun selectAdaptiveFps(totalDurationSeconds: Int): Int = when {
        totalDurationSeconds <= 240 -> EXPORT_FPS_SHORT
        totalDurationSeconds <= 720 -> EXPORT_FPS_MEDIUM
        else -> EXPORT_FPS_LONG
    }

    fun estimateTotalDurationSeconds(
        scenes: List<DocumentaryScene>,
        options: VideoStitchOptions = VideoStitchOptions()
    ): Int {
        if (scenes.isEmpty()) return 0
        val totalScenesSec = scenes.sumOf { it.durationSeconds.coerceIn(4, 300) }
        val intro = if (options.includeIntroSlate) INTRO_SECONDS else 0
        val outro = if (options.includeOutroCredits) OUTRO_SECONDS else 0
        return intro + totalScenesSec + outro
    }

    fun buildSrtContent(
        scenes: List<DocumentaryScene>,
        includeIntroSlate: Boolean = true,
        sceneDurationsOverride: List<Int>? = null
    ): String {
        val sb = StringBuilder()
        var cursorSec = if (includeIntroSlate) INTRO_SECONDS else 0
        scenes.forEachIndexed { idx, scene ->
            val duration = (sceneDurationsOverride?.getOrNull(idx) ?: scene.durationSeconds).coerceIn(4, 300)
            val start = formatSrtTime(cursorSec)
            val end = formatSrtTime(cursorSec + duration)
            sb.appendLine(idx + 1)
            sb.appendLine("$start --> $end")
            val caption = scene.subtitleCue.ifBlank { scene.narrationText }
            sb.appendLine(caption)
            sb.appendLine()
            cursorSec += duration
        }
        return sb.toString()
    }

    fun buildScreenplayMarkdown(project: DocumentaryProject, scenes: List<DocumentaryScene>): String {
        val sb = StringBuilder()
        sb.appendLine("# ${project.title}")
        sb.appendLine()
        sb.appendLine("**Category:** ${project.categoryEnum().displayName}  ")
        sb.appendLine("**Historical Period:** ${project.historicalPeriod}  ")
        sb.appendLine("**Narration Preset:** ${project.narrationEnum().displayName} (${project.narrationEnum().languageName})  ")
        sb.appendLine("**Format:** ${project.outputFormatEnum().displayName} ${if (project.ultraHdEnabled) "(4K UHD Master Profile)" else ""}  ")
        sb.appendLine("**Color Grade:** ${project.colorGradeEnum().displayName} | **Score:** ${project.soundscapeEnum().displayName}")
        sb.appendLine()
        sb.appendLine("## Logline")
        sb.appendLine(project.logline)
        sb.appendLine()
        sb.appendLine("## Verified Research Summary")
        sb.appendLine(project.researchSummary)
        sb.appendLine()
        if (project.establishedFacts.isNotEmpty()) {
            sb.appendLine("### Established Historical Facts")
            project.establishedFacts.forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (project.disputedAccounts.isNotEmpty()) {
            sb.appendLine("### Disputed Accounts & Scholarly Debates")
            project.disputedAccounts.forEach { sb.appendLine("- [DISPUTED] $it") }
            sb.appendLine()
        }
        if (project.pronunciationGuide.isNotEmpty()) {
            sb.appendLine("### Pronunciation Guide")
            project.pronunciationGuide.forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        sb.appendLine("## Scene-by-Scene Script & Storyboard (${scenes.size} Unique Frames)")
        scenes.forEachIndexed { idx, scene ->
            sb.appendLine("### Frame ${idx + 1}: ${scene.sceneTitle} (${scene.chapterTitle})")
            sb.appendLine("- **Date / Location:** ${scene.dateLabel} — ${scene.locationLabel} (${scene.durationSeconds}s)")
            sb.appendLine("- **Visual Style:** ${scene.visualStyleEnum().displayName} | **Disclosure:** ${if (scene.reconstructionLabeled) "AI Historical Reconstruction" else scene.factStatus}")
            sb.appendLine("- **Transition / Camera:** ${scene.transitionMode().displayName} • ${scene.cameraMotion().displayName}")
            sb.appendLine("- **Narration:** ${scene.narrationText}")
            sb.appendLine("- **Visual Direction:** ${scene.visualPrompt}")
            sb.appendLine("- **Sound Cue:** ${scene.soundCue}")
            if (scene.citationRef.isNotBlank()) sb.appendLine("- **Citation:** ${scene.citationRef}")
            if (scene.disputedNote.isNotBlank()) sb.appendLine("- **Disputed Note:** ${scene.disputedNote}")
            sb.appendLine()
        }
        sb.appendLine("## Verified Sources & Credits")
        project.parsedSources().forEachIndexed { idx, src ->
            sb.appendLine("${idx + 1}. **${src.title}** — ${src.authorOrOrigin} (${src.year}) [${src.reliability}]")
        }
        return sb.toString()
    }

    suspend fun exportFullDocumentaryPackage(
        context: Context,
        project: DocumentaryProject,
        scenes: List<DocumentaryScene>,
        options: VideoStitchOptions = VideoStitchOptions(),
        onProgress: (Float, String) -> Unit
    ): ExportArtifacts = withContext(Dispatchers.IO) {
        require(scenes.isNotEmpty()) { "Connect at least one scene before stitching the final video." }
        val dir = File(context.filesDir, "documentaries/${project.id.ifBlank { "export" }}")
        if (!dir.exists()) dir.mkdirs()

        val screenplayFile = File(dir, "screenplay_and_sources.md")
        screenplayFile.writeText(buildScreenplayMarkdown(project, scenes))

        val videoFile = File(dir, "ultron_documentary.mp4")

        val introSec = if (options.includeIntroSlate) INTRO_SECONDS else 0
        val outroSec = if (options.includeOutroCredits) OUTRO_SECONDS else 0

        val syncedNarration = if (options.includeNarrationAudio) {
            val chosenVoice = options.overrideNarrationPreset ?: project.narrationEnum()
            NarrationTrackMuxer.buildSyncedFullLengthNarrationTrack(
                context = context,
                scenes = scenes,
                introSeconds = introSec,
                outroSeconds = outroSec,
                preset = chosenVoice,
                pronunciationGuide = project.pronunciationGuide,
                onProgress = { msg -> onProgress(0.05f, msg) }
            )
        } else {
            val durations = scenes.map { it.durationSeconds.coerceIn(4, 300) }
            SyncedNarrationResult(
                encodedAudio = null,
                effectiveSceneDurationsSec = durations,
                totalDurationSeconds = (introSec + durations.sum() + outroSec).toFloat()
            )
        }

        val subtitleFile = File(dir, "subtitles.srt")
        subtitleFile.writeText(
            buildSrtContent(
                scenes = scenes,
                includeIntroSlate = options.includeIntroSlate,
                sceneDurationsOverride = syncedNarration.effectiveSceneDurationsSec
            )
        )

        renderMp4Video(
            project = project,
            scenes = scenes,
            effectiveSceneDurationsSec = syncedNarration.effectiveSceneDurationsSec,
            options = options,
            encodedAudio = syncedNarration.encodedAudio,
            outputFile = videoFile,
            onProgress = onProgress
        )

        ExportArtifacts(
            videoFile = videoFile,
            subtitleFile = subtitleFile,
            screenplayFile = screenplayFile
        )
    }

    /**
     * Zero-permission save to Movies/UltronDocStudio via MediaStore on Android 10+ (API 29+).
     * Returns a user-facing confirmation message.
     */
    suspend fun saveVideoToDeviceMovies(
        context: Context,
        videoFile: File,
        projectTitle: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoFile.exists()) { "Rendered video file was not found." }
            val safeTitle = projectTitle
                .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
                .trim()
                .replace(Regex("\\s+"), "_")
                .take(40)
                .ifBlank { "Ultron_Documentary" }
            val displayName = "${safeTitle}_${System.currentTimeMillis() / 1000}.mp4"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/UltronDocStudio")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create video entry in Movies folder.")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(videoFile).use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Could not write video stream to Movies folder.")
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Saved to Movies/UltronDocStudio/$displayName"
            } else {
                val externalMovies = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                    ?: context.filesDir
                val target = File(externalMovies, displayName)
                videoFile.copyTo(target, overwrite = true)
                "Saved video to ${target.name} (use Share MP4 to export to other apps)"
            }
        }
    }

    /**
     * Zero-permission save to Pictures/UltronDocStudio via MediaStore on Android 10+ (API 29+).
     */
    suspend fun saveImageToDeviceGallery(
        context: Context,
        imageFile: File,
        title: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFile.exists()) { "Generated image file was not found." }
            val safeTitle = title
                .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
                .trim()
                .replace(Regex("\\s+"), "_")
                .take(40)
                .ifBlank { "Ultron_Gemini_Frame" }
            val displayName = "${safeTitle}_${System.currentTimeMillis() / 1000}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/UltronDocStudio")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create image entry in Pictures folder.")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(imageFile).use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Could not write image stream to Pictures folder.")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Saved to Pictures/UltronDocStudio/$displayName"
            } else {
                val externalPictures = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: context.filesDir
                val target = File(externalPictures, displayName)
                imageFile.copyTo(target, overwrite = true)
                "Saved image to ${target.name}"
            }
        }
    }

    fun getShareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private suspend fun renderMp4Video(
        project: DocumentaryProject,
        scenes: List<DocumentaryScene>,
        effectiveSceneDurationsSec: List<Int>,
        options: VideoStitchOptions,
        encodedAudio: EncodedAudioTrack?,
        outputFile: File,
        onProgress: (Float, String) -> Unit
    ) {
        val formatEnum = options.overrideOutputFormat ?: project.outputFormatEnum()
        // Hardware-compatible H.264 encoder dimensions (multiples of 16)
        val width = when (formatEnum) {
            OutputFormat.YOUTUBE_16_9 -> 960
            OutputFormat.SHORTS_9_16 -> 544
            OutputFormat.SQUARE_1_1 -> 720
        }
        val height = when (formatEnum) {
            OutputFormat.YOUTUBE_16_9 -> 544
            OutputFormat.SHORTS_9_16 -> 960
            OutputFormat.SQUARE_1_1 -> 720
        }
        val introSec = if (options.includeIntroSlate) INTRO_SECONDS else 0
        val outroSec = if (options.includeOutroCredits) OUTRO_SECONDS else 0
        val estimatedTotalSec = introSec + effectiveSceneDurationsSec.sum() + outroSec
        val fps = selectAdaptiveFps(estimatedTotalSec)
        val bitRate = if (fps >= 20) 3_600_000 else 2_800_000
        val colorGrade = options.overrideColorGrade ?: project.colorGradeEnum()
        val configuredTransitionFrames = (fps * options.transitionDurationSeconds.coerceIn(0.25f, 1.5f))
            .toInt()
            .coerceIn(4, fps * 2)

        val mediaFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }

        if (outputFile.exists()) {
            outputFile.delete()
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var audioTrackIndex = -1
        var audioSampleCursor = 0
        var muxerStarted = false
        var inputSurface: android.view.Surface? = null

        try {
            codec.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            inputSurface = surface
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps
            var outputFrameIndex = 0L

            fun flushAudioUpTo(limitPtsUs: Long) {
                val track = encodedAudio ?: return
                if (!muxerStarted || audioTrackIndex < 0) return
                while (audioSampleCursor < track.samples.size) {
                    val sample = track.samples[audioSampleCursor]
                    if (sample.presentationTimeUs > limitPtsUs) break
                    audioInfo.offset = 0
                    audioInfo.size = sample.bytes.size
                    audioInfo.presentationTimeUs = sample.presentationTimeUs
                    audioInfo.flags = sample.flags
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(sample.bytes), audioInfo)
                    audioSampleCursor++
                }
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                var eosEmptyPolls = 0
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            eosEmptyPolls++
                            if (eosEmptyPolls > 400) {
                                flushAudioUpTo(Long.MAX_VALUE)
                                break
                            }
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
                                if (encodedAudio != null) {
                                    audioTrackIndex = muxer.addTrack(encodedAudio.format)
                                }
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIndex >= 0 -> {
                            val encoded = codec.getOutputBuffer(outIndex)
                            if (encoded != null && bufferInfo.size > 0 && muxerStarted &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                val videoPtsUs = outputFrameIndex * frameDurationUs
                                bufferInfo.presentationTimeUs = videoPtsUs
                                outputFrameIndex++
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                                flushAudioUpTo(videoPtsUs)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                flushAudioUpTo(Long.MAX_VALUE)
                                break
                            }
                        }
                    }
                }
            }

            fun renderFrame(drawBlock: (Canvas) -> Unit) {
                val canvas = surface.lockCanvas(null)
                try {
                    drawBlock(canvas)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                drainEncoder(false)
            }

            // Preserve full scene durations (supports 5, 10, 15, 30+ minute documentaries without shrinking)
            val totalSteps = (scenes.size + (if (options.includeIntroSlate) 1 else 0) + (if (options.includeOutroCredits) 1 else 0)).coerceAtLeast(1)

            // 1. Optional Opening Title Sequence (3 seconds with smooth fade-in & fade-out)
            if (options.includeIntroSlate) {
                onProgress(0.06f, "Encoding ${fps}fps opening cinema slate...")
                val introFrames = fps * INTRO_SECONDS
                for (f in 0 until introFrames) {
                    val t = f.toFloat() / introFrames.toFloat()
                    val fadeIn = (t / 0.30f).coerceIn(0f, 1f)
                    val fadeOut = ((1f - t) / 0.20f).coerceIn(0f, 1f)
                    val alpha = (smoothStep(minOf(fadeIn, fadeOut)) * 255).toInt().coerceIn(0, 255)
                    renderFrame { canvas ->
                        drawOpeningSlate(canvas, width, height, project, alpha)
                    }
                }
            }

            // 2. Connected Storyboard Scenes + Smooth Cinematic Transitions
            // Keep at most 2 scaled bitmaps in memory at once for zero OOM risk
            var currentBitmap: Bitmap? = scenes.firstOrNull()?.let { loadSampledBitmap(it.localImagePath, width, height) }
            try {
                scenes.forEachIndexed { idx, scene ->
                    currentCoroutineContext().ensureActive()
                    val nextScene = scenes.getOrNull(idx + 1)
                    val nextBitmap = nextScene?.let { loadSampledBitmap(it.localImagePath, width, height) }
                    val sceneDurationSec = (effectiveSceneDurationsSec.getOrNull(idx) ?: scene.durationSeconds).coerceIn(4, 300)
                    val totalSceneFrames = (fps * sceneDurationSec).coerceAtLeast(fps * 4)
                    val transitionCount = if (nextScene != null) minOf(configuredTransitionFrames, totalSceneFrames / 3) else 0
                    val bodyFrames = (totalSceneFrames - transitionCount).coerceAtLeast(1)

                    onProgress(
                        0.10f + 0.80f * ((idx + 1).toFloat() / totalSteps.toFloat()),
                        "Stitching scene ${idx + 1}/${scenes.size} (${sceneDurationSec}s, ${scene.transitionMode().displayName}): ${scene.sceneTitle}"
                    )

                    // Main scene body with smooth eased camera motion & progressive subtitles
                    for (f in 0 until bodyFrames) {
                        if (f % fps == 0) currentCoroutineContext().ensureActive()
                        val progress = f.toFloat() / totalSceneFrames.toFloat()
                        val entryFade = if (idx == 0 && f < (fps / 2).coerceAtLeast(6)) {
                            smoothStep(f / (fps / 2f).coerceAtLeast(6f))
                        } else 1f
                        renderFrame { canvas ->
                            drawSceneLayer(
                                canvas = canvas,
                                width = width,
                                height = height,
                                scene = scene,
                                bitmap = currentBitmap,
                                progress = progress,
                                colorGrade = colorGrade,
                                alpha = (entryFade * 255).toInt(),
                                overrideEffect = options.overrideEditingEffect
                            )
                            drawSceneOverlays(canvas, width, height, scene, (entryFade * 255).toInt(), options, progress)
                        }
                    }

                    // Smooth transition blending outgoing scene -> incoming nextScene
                    if (nextScene != null && transitionCount > 0) {
                        val transitionMode = scene.transitionMode()
                        for (tf in 0 until transitionCount) {
                            val rawT = (tf + 1).toFloat() / (transitionCount + 1).toFloat()
                            val easedT = smoothStep(rawT)
                            val outProgress = (bodyFrames + tf).toFloat() / totalSceneFrames.toFloat()
                            val inProgress = (tf.toFloat() / (fps * 6f)).coerceIn(0f, 0.15f)
                            renderFrame { canvas ->
                                drawTransitionFrame(
                                    canvas = canvas,
                                    width = width,
                                    height = height,
                                    outScene = scene,
                                    outBitmap = currentBitmap,
                                    outProgress = outProgress,
                                    inScene = nextScene,
                                    inBitmap = nextBitmap,
                                    inProgress = inProgress,
                                    transitionMode = transitionMode,
                                    t = easedT,
                                    colorGrade = colorGrade,
                                    options = options
                                )
                            }
                        }
                    }

                    // Recycle outgoing bitmap immediately and advance sliding window
                    currentBitmap?.recycle()
                    currentBitmap = nextBitmap
                }
            } finally {
                currentBitmap?.recycle()
            }

            // 3. Optional Ending Credits & Verified Sources (3 seconds with smooth fade-in)
            if (options.includeOutroCredits) {
                onProgress(0.95f, "Encoding verified sources & end credits...")
                val outroFrames = fps * OUTRO_SECONDS
                for (f in 0 until outroFrames) {
                    val alpha = (smoothStep((f.toFloat() / (fps * 0.8f)).coerceIn(0f, 1f)) * 255).toInt()
                    renderFrame { canvas ->
                        drawCreditsSlate(canvas, width, height, project, alpha)
                    }
                }
            }

            drainEncoder(true)
            onProgress(1f, "Stitched ${scenes.size} scenes into final ${fps}fps MP4 video.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "MP4 export failed", e)
            throw e
        } finally {
            try {
                codec.stop()
                codec.release()
            } catch (_: Exception) {
            }
            try {
                inputSurface?.release()
            } catch (_: Exception) {
            }
            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (_: Exception) {
                }
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun drawTransitionFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        outScene: DocumentaryScene,
        outBitmap: Bitmap?,
        outProgress: Float,
        inScene: DocumentaryScene,
        inBitmap: Bitmap?,
        inProgress: Float,
        transitionMode: TransitionMode,
        t: Float,
        colorGrade: ColorGradePreset,
        options: VideoStitchOptions
    ) {
        canvas.drawColor(Color.parseColor("#0B0E14"))
        val outAlpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
        val inAlpha = (t * 255).toInt().coerceIn(0, 255)

        val fx = options.overrideEditingEffect
        when (transitionMode) {
            TransitionMode.CROSSFADE -> {
                drawSceneLayer(canvas, width, height, outScene, outBitmap, outProgress, colorGrade, 255, fx)
                drawSceneLayer(canvas, width, height, inScene, inBitmap, inProgress, colorGrade, inAlpha, fx)
                if (t < 0.5f) {
                    drawSceneOverlays(canvas, width, height, outScene, ((1f - t * 2f) * 255).toInt(), options)
                } else {
                    drawSceneOverlays(canvas, width, height, inScene, (((t - 0.5f) * 2f) * 255).toInt(), options)
                }
            }

            TransitionMode.DIP_TO_BLACK -> {
                if (t < 0.5f) {
                    val alpha = ((1f - t * 2f) * 255).toInt().coerceIn(0, 255)
                    drawSceneLayer(canvas, width, height, outScene, outBitmap, outProgress, colorGrade, alpha, fx)
                    drawSceneOverlays(canvas, width, height, outScene, alpha, options)
                } else {
                    val alpha = (((t - 0.5f) * 2f) * 255).toInt().coerceIn(0, 255)
                    drawSceneLayer(canvas, width, height, inScene, inBitmap, inProgress, colorGrade, alpha, fx)
                    drawSceneOverlays(canvas, width, height, inScene, alpha, options)
                }
            }

            TransitionMode.KEN_BURNS_PUSH -> {
                val shift = width * t
                canvas.save()
                canvas.translate(-shift * 0.35f, 0f)
                drawSceneLayer(canvas, width, height, outScene, outBitmap, outProgress, colorGrade, outAlpha, fx)
                canvas.restore()

                canvas.save()
                canvas.translate((width - shift) * 0.35f, 0f)
                drawSceneLayer(canvas, width, height, inScene, inBitmap, inProgress, colorGrade, inAlpha, fx)
                canvas.restore()

                val activeScene = if (t < 0.5f) outScene else inScene
                val overlayAlpha = if (t < 0.5f) ((1f - t * 2f) * 255).toInt() else (((t - 0.5f) * 2f) * 255).toInt()
                drawSceneOverlays(canvas, width, height, activeScene, overlayAlpha, options)
            }

            TransitionMode.MAP_WIPE -> {
                drawSceneLayer(canvas, width, height, outScene, outBitmap, outProgress, colorGrade, 255, fx)
                val wipeX = width * t
                canvas.save()
                canvas.clipRect(0f, 0f, wipeX, height.toFloat())
                drawSceneLayer(canvas, width, height, inScene, inBitmap, inProgress, colorGrade, 255, fx)
                canvas.restore()

                // Subtle golden editorial edge shimmer along wipe seam
                val seamPaint = Paint().apply {
                    shader = LinearGradient(
                        wipeX - 24f, 0f, wipeX + 8f, 0f,
                        Color.TRANSPARENT, Color.argb(140, 229, 169, 60),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(wipeX - 24f, 0f, wipeX + 8f, height.toFloat(), seamPaint)
                val activeScene = if (t < 0.5f) outScene else inScene
                val overlayAlpha = if (t < 0.5f) ((1f - t * 2f) * 255).toInt() else (((t - 0.5f) * 2f) * 255).toInt()
                drawSceneOverlays(canvas, width, height, activeScene, overlayAlpha, options)
            }

            TransitionMode.IRIS_DISSOLVE -> {
                drawSceneLayer(canvas, width, height, outScene, outBitmap, outProgress, colorGrade, 255, fx)
                val maxRadius = hypot(width / 2.0, height / 2.0).toFloat() * 1.15f
                val path = Path().apply {
                    addCircle(width / 2f, height / 2f, maxRadius * t, Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(path)
                drawSceneLayer(canvas, width, height, inScene, inBitmap, inProgress, colorGrade, (inAlpha.coerceAtLeast(180)), fx)
                canvas.restore()
                val activeScene = if (t < 0.5f) outScene else inScene
                val overlayAlpha = if (t < 0.5f) ((1f - t * 2f) * 255).toInt() else (((t - 0.5f) * 2f) * 255).toInt()
                drawSceneOverlays(canvas, width, height, activeScene, overlayAlpha, options)
            }
        }
    }

    private fun drawSceneLayer(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: DocumentaryScene,
        bitmap: Bitmap?,
        progress: Float,
        colorGrade: ColorGradePreset,
        alpha: Int,
        overrideEffect: EditingEffect? = null
    ) {
        val clampedAlpha = alpha.coerceIn(0, 255)
        if (clampedAlpha == 0) return

        val eased = smoothStep(progress.coerceIn(0f, 1f))
        if (bitmap != null && !bitmap.isRecycled) {
            val motion = scene.cameraMotion()
            val scale = when (motion) {
                CameraMotion.ZOOM_IN -> 1.0f + 0.11f * eased
                CameraMotion.ZOOM_OUT -> 1.11f - 0.10f * eased
                CameraMotion.PAN_LEFT, CameraMotion.PAN_RIGHT -> 1.12f
                CameraMotion.DRIFT_UP -> 1.10f
                CameraMotion.STATIC_FOCUS -> 1.02f + 0.03f * eased
            }
            val bmpRatio = bitmap.width.toFloat() / bitmap.height.toFloat()
            val canvasRatio = width.toFloat() / height.toFloat()

            val drawW: Float
            val drawH: Float
            if (bmpRatio > canvasRatio) {
                drawH = height * scale
                drawW = drawH * bmpRatio
            } else {
                drawW = width * scale
                drawH = drawW / bmpRatio
            }

            val panXFactor = when (motion) {
                CameraMotion.PAN_LEFT -> 0.72f - 0.44f * eased
                CameraMotion.PAN_RIGHT -> 0.28f + 0.44f * eased
                CameraMotion.ZOOM_IN -> 0.46f + 0.08f * eased
                CameraMotion.ZOOM_OUT -> 0.54f - 0.08f * eased
                else -> 0.50f
            }
            val panYFactor = when (motion) {
                CameraMotion.DRIFT_UP -> 0.68f - 0.36f * eased
                else -> 0.50f
            }

            val panX = (width - drawW) * panXFactor
            val panY = (height - drawH) * panYFactor

            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                this.alpha = clampedAlpha
                colorFilter = ColorMatrixColorFilter(ColorMatrix(colorGrade.matrixValues))
            }
            canvas.drawBitmap(
                bitmap,
                Rect(0, 0, bitmap.width, bitmap.height),
                RectF(panX, panY, panX + drawW, panY + drawH),
                paint
            )
        } else {
            val fallbackPaint = Paint().apply {
                this.alpha = clampedAlpha
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    Color.parseColor("#0D1322"), Color.parseColor("#1D263B"),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fallbackPaint)
        }

        val activeEffect = overrideEffect ?: scene.editingEffect()
        if (activeEffect != EditingEffect.NONE) {
            drawEditingEffectOverlay(canvas, width, height, activeEffect, progress, clampedAlpha)
        }
    }

    private fun drawEditingEffectOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        effect: EditingEffect,
        progress: Float,
        alpha: Int
    ) {
        val factor = (alpha / 255f).coerceIn(0f, 1f)
        if (factor < 0.05f) return

        when (effect) {
            EditingEffect.NONE -> Unit

            EditingEffect.CINEMA_BARS -> {
                val barHeight = height * 0.115f
                val barPaint = Paint().apply { color = Color.argb((245 * factor).toInt(), 4, 6, 10) }
                canvas.drawRect(0f, 0f, width.toFloat(), barHeight, barPaint)
                canvas.drawRect(0f, height - barHeight, width.toFloat(), height.toFloat(), barPaint)
                val accentLine = Paint().apply {
                    color = Color.argb((70 * factor).toInt(), 240, 185, 77)
                    strokeWidth = 1.5f
                }
                canvas.drawLine(0f, barHeight, width.toFloat(), barHeight, accentLine)
                canvas.drawLine(0f, height - barHeight, width.toFloat(), height - barHeight, accentLine)
            }

            EditingEffect.FILM_GRAIN -> {
                val seed = (progress * 1000f).toInt() * 31 + 17
                val speckPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                var hash = seed
                repeat(160) {
                    hash = (hash * 1103515245 + 12345) and 0x7fffffff
                    val x = (hash % width).toFloat()
                    hash = (hash * 1103515245 + 12345) and 0x7fffffff
                    val y = (hash % height).toFloat()
                    val bright = (hash and 1) == 0
                    speckPaint.color = if (bright) {
                        Color.argb((32 * factor).toInt(), 255, 244, 214)
                    } else {
                        Color.argb((42 * factor).toInt(), 12, 10, 8)
                    }
                    canvas.drawCircle(x, y, 1.4f, speckPaint)
                }
                // Subtle warm celluloid wash
                val wash = Paint().apply { color = Color.argb((18 * factor).toInt(), 240, 190, 110) }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), wash)
            }

            EditingEffect.GOLDEN_GLOW -> {
                val drift = kotlin.math.sin(progress * Math.PI * 2.0).toFloat() * width * 0.08f
                val flarePaint = Paint().apply {
                    shader = RadialGradient(
                        width * 0.14f + drift,
                        height * 0.18f,
                        width * 0.65f,
                        intArrayOf(
                            Color.argb((135 * factor).toInt(), 255, 198, 92),
                            Color.argb((55 * factor).toInt(), 240, 140, 50),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flarePaint)
            }

            EditingEffect.DEEP_VIGNETTE -> {
                val radius = hypot(width / 2.0, height / 2.0).toFloat() * 1.05f
                val vigPaint = Paint().apply {
                    shader = RadialGradient(
                        width / 2f,
                        height / 2f,
                        radius,
                        intArrayOf(
                            Color.TRANSPARENT,
                            Color.argb((60 * factor).toInt(), 0, 0, 0),
                            Color.argb((215 * factor).toInt(), 4, 6, 12)
                        ),
                        floatArrayOf(0.35f, 0.72f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vigPaint)
            }

            EditingEffect.DREAMY_BLOOM -> {
                val bloomPaint = Paint().apply {
                    shader = RadialGradient(
                        width / 2f,
                        height * 0.42f,
                        width * 0.75f,
                        intArrayOf(
                            Color.argb((68 * factor).toInt(), 255, 245, 224),
                            Color.argb((26 * factor).toInt(), 160, 215, 255),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bloomPaint)
            }

            EditingEffect.ARCHIVAL_FRAME -> {
                val margin = width * 0.032f
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = Color.argb((140 * factor).toInt(), 230, 195, 130)
                }
                canvas.drawRect(margin, margin, width - margin, height - margin, framePaint)
                val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.2f
                    color = Color.argb((80 * factor).toInt(), 230, 195, 130)
                }
                canvas.drawRect(margin + 7f, margin + 7f, width - margin - 7f, height - margin - 7f, innerPaint)
                // Gentle vertical film scratch line
                val scratchX = width * (0.22f + (progress * 0.55f) % 0.55f)
                val scratchPaint = Paint().apply {
                    color = Color.argb((36 * factor).toInt(), 255, 240, 205)
                    strokeWidth = 1f
                }
                canvas.drawLine(scratchX, margin, scratchX, height - margin, scratchPaint)
            }

            EditingEffect.HOLO_GRID -> {
                // Subtle futuristic telemetry scanlines & corner brackets
                val scanPaint = Paint().apply {
                    color = Color.argb((24 * factor).toInt(), 56, 217, 245)
                    strokeWidth = 1f
                }
                var y = 0f
                while (y < height) {
                    canvas.drawLine(0f, y, width.toFloat(), y, scanPaint)
                    y += 10f
                }
                val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((165 * factor).toInt(), 56, 217, 245)
                    strokeWidth = 2.5f
                }
                val pad = width * 0.035f
                val arm = width * 0.045f
                // Top-left
                canvas.drawLine(pad, pad, pad + arm, pad, bracketPaint)
                canvas.drawLine(pad, pad, pad, pad + arm, bracketPaint)
                // Top-right
                canvas.drawLine(width - pad - arm, pad, width - pad, pad, bracketPaint)
                canvas.drawLine(width - pad, pad, width - pad, pad + arm, bracketPaint)
                // Bottom-left
                canvas.drawLine(pad, height - pad, pad + arm, height - pad, bracketPaint)
                canvas.drawLine(pad, height - pad - arm, pad, height - pad, bracketPaint)
                // Bottom-right
                canvas.drawLine(width - pad - arm, height - pad, width - pad, height - pad, bracketPaint)
                canvas.drawLine(width - pad, height - pad - arm, width - pad, height - pad, bracketPaint)
            }
        }
    }

    private fun drawSceneOverlays(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: DocumentaryScene,
        alpha: Int,
        options: VideoStitchOptions,
        sceneProgress: Float = 0f
    ) {
        val clampedAlpha = alpha.coerceIn(0, 255)
        if (clampedAlpha < 8) return
        if (!options.burnChapterHeaders && !options.burnSubtitles) return
        val factor = clampedAlpha / 255f

        if (options.burnChapterHeaders) {
            val topShade = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height * 0.24f,
                    Color.argb((190 * factor).toInt(), 8, 10, 14), Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.24f, topShade)

            val pad = width * 0.045f
            val chapterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E5A93C")
                this.alpha = clampedAlpha
                textSize = height * 0.032f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(scene.chapterTitle.uppercase(Locale.US), pad, height * 0.08f, chapterPaint)

            val locDate = listOf(scene.dateLabel, scene.locationLabel).filter { it.isNotBlank() }.joinToString("  •  ")
            if (locDate.isNotBlank()) {
                val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#F4EFE6")
                    this.alpha = clampedAlpha
                    textSize = height * 0.028f
                }
                canvas.drawText(locDate, pad, height * 0.13f, metaPaint)
            }

            if (scene.reconstructionLabeled) {
                val badgeText = if (scene.factStatus == "DISPUTED") "HISTORICAL RECONSTRUCTION • DISPUTED" else "AI HISTORICAL RECONSTRUCTION"
                val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#F6CB73")
                    this.alpha = clampedAlpha
                    textSize = height * 0.024f
                    textAlign = Paint.Align.RIGHT
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                }
                canvas.drawText(badgeText, width - pad, height * 0.08f, badgePaint)
            }
        }

        if (options.burnSubtitles) {
            val bottomShade = Paint().apply {
                shader = LinearGradient(
                    0f, height * 0.58f, 0f, height.toFloat(),
                    Color.TRANSPARENT, Color.argb((230 * factor).toInt(), 8, 10, 14),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, height * 0.58f, width.toFloat(), height.toFloat(), bottomShade)

            val fullCaption = scene.subtitleCue.ifBlank { scene.narrationText }.trim()
            val subtitleText = selectSubtitleSliceForProgress(fullCaption, sceneProgress)
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.alpha = clampedAlpha
                textSize = height * 0.038f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.argb(clampedAlpha, 0, 0, 0))
            }
            drawCenteredMultiline(canvas, subtitleText, subPaint, width, height * 0.78f, (width * 0.88f).toInt())
        }
    }

    internal fun selectSubtitleSliceForProgress(fullCaption: String, progress: Float): String {
        if (fullCaption.length <= 150) return fullCaption
        val sentences = fullCaption
            .split(Regex("(?<=[.!?।॥۔؟])\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (sentences.size <= 1) return fullCaption.take(170)
        val idx = (progress.coerceIn(0f, 0.999f) * sentences.size).toInt().coerceIn(0, sentences.lastIndex)
        return sentences[idx].take(170)
    }

    private fun loadSampledBitmap(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= reqWidth && bounds.outHeight / (sampleSize * 2) >= reqHeight) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun smoothStep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun drawOpeningSlate(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: DocumentaryProject,
        alpha: Int
    ) {
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                Color.parseColor("#0B0E14"), Color.parseColor("#1D1A12"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5A93C")
            this.alpha = alpha
            textSize = height * 0.036f
            letterSpacing = 0.18f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "ULTRON AI DOCUMENTARY STUDIO",
            width / 2f,
            height * 0.30f,
            goldPaint
        )

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F4EFE6")
            this.alpha = alpha
            textSize = height * 0.072f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        drawCenteredMultiline(canvas, project.title, titlePaint, width, height * 0.42f, (width * 0.84f).toInt())

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C4BDB0")
            this.alpha = alpha
            textSize = height * 0.032f
            typeface = Typeface.SANS_SERIF
        }
        val subtitle = "${project.categoryEnum().displayName}  •  ${project.historicalPeriod}"
        drawCenteredMultiline(canvas, subtitle, subPaint, width, height * 0.72f, (width * 0.82f).toInt())
    }

    private fun drawCreditsSlate(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: DocumentaryProject,
        alpha: Int
    ) {
        canvas.drawColor(Color.parseColor("#0B0E14"))
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5A93C")
            this.alpha = alpha
            textSize = height * 0.044f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("SOURCES & CREDITS", width / 2f, height * 0.18f, headerPaint)

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6DFD3")
            this.alpha = alpha
            textSize = height * 0.030f
            typeface = Typeface.SANS_SERIF
        }
        val sourcesText = project.parsedSources().take(5).joinToString("\n") {
            "• ${it.title} — ${it.authorOrOrigin} (${it.year})"
        }.ifBlank { "Produced with ULTRON AI Documentary Production Studio" }
        drawCenteredMultiline(canvas, sourcesText, bodyPaint, width, height * 0.28f, (width * 0.84f).toInt())

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8C96AA")
            this.alpha = alpha
            textSize = height * 0.025f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "Reconstructions labeled for historical transparency • ULTRON DocStudio",
            width / 2f,
            height * 0.90f,
            footerPaint
        )
    }

    private fun drawCenteredMultiline(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        canvasWidth: Int,
        topY: Float,
        maxWidth: Int
    ) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(4)
            .build()
        canvas.save()
        canvas.translate((canvasWidth - maxWidth) / 2f, topY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun formatSrtTime(totalSeconds: Int): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d,000", hours, minutes, seconds)
    }
}
