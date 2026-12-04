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
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.OutputFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "DocumentaryExportEngine"

data class ExportArtifacts(
    val videoFile: File,
    val subtitleFile: File,
    val screenplayFile: File
)

object DocumentaryExportEngine {

    fun buildSrtContent(scenes: List<DocumentaryScene>): String {
        val sb = StringBuilder()
        var cursorSec = 3 // Account for 3-second opening title slate
        scenes.forEachIndexed { idx, scene ->
            val duration = scene.durationSeconds.coerceIn(4, 60)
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
        sb.appendLine("## Scene-by-Scene Script & Storyboard")
        scenes.forEachIndexed { idx, scene ->
            sb.appendLine("### Scene ${idx + 1}: ${scene.sceneTitle} (${scene.chapterTitle})")
            sb.appendLine("- **Date / Location:** ${scene.dateLabel} — ${scene.locationLabel}")
            sb.appendLine("- **Visual Style:** ${scene.visualStyleEnum().displayName} | **Disclosure:** ${if (scene.reconstructionLabeled) "AI Historical Reconstruction" else scene.factStatus}")
            sb.appendLine("- **Narration:** ${scene.narrationText}")
            sb.appendLine("- **Visual Direction:** ${scene.visualPrompt}")
            sb.appendLine("- **Sound Cue:** ${scene.soundCue} | **Transition:** ${scene.transitionStyle}")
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
        onProgress: (Float, String) -> Unit
    ): ExportArtifacts = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "documentaries/${project.id.ifBlank { "export" }}")
        if (!dir.exists()) dir.mkdirs()

        val subtitleFile = File(dir, "subtitles.srt")
        subtitleFile.writeText(buildSrtContent(scenes))

        val screenplayFile = File(dir, "screenplay_and_sources.md")
        screenplayFile.writeText(buildScreenplayMarkdown(project, scenes))

        val videoFile = File(dir, "ultron_documentary.mp4")
        renderMp4Video(
            project = project,
            scenes = scenes,
            outputFile = videoFile,
            onProgress = onProgress
        )

        ExportArtifacts(
            videoFile = videoFile,
            subtitleFile = subtitleFile,
            screenplayFile = screenplayFile
        )
    }

    fun getShareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun renderMp4Video(
        project: DocumentaryProject,
        scenes: List<DocumentaryScene>,
        outputFile: File,
        onProgress: (Float, String) -> Unit
    ) {
        val formatEnum = project.outputFormatEnum()
        // Safe hardware-compatible H.264 encoder dimensions (multiples of 16)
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
        val fps = 12
        val bitRate = 2_400_000
        val colorGrade = project.colorGradeEnum()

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
        var muxerStarted = false
        var inputSurface: android.view.Surface? = null

        try {
            codec.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            inputSurface = surface
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / fps
            var outputFrameIndex = 0L

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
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
                                bufferInfo.presentationTimeUs = outputFrameIndex * frameDurationUs
                                outputFrameIndex++
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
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

            val totalSteps = (scenes.size + 2).coerceAtLeast(3)

            // 1. Opening Title Sequence (3 seconds)
            onProgress(0.08f, "Encoding opening cinema slate...")
            val introFrames = fps * 3
            for (f in 0 until introFrames) {
                val alpha = ((f.toFloat() / fps.toFloat()).coerceIn(0f, 1f) * 255).toInt()
                renderFrame { canvas ->
                    drawOpeningSlate(canvas, width, height, project, alpha)
                }
            }

            // 2. Storyboard Scenes (3.5s condensed export preview per scene with Ken Burns + Overlays + Subtitles)
            val sceneFrames = (fps * 3.5f).toInt()
            scenes.forEachIndexed { idx, scene ->
                onProgress(
                    0.12f + 0.76f * ((idx + 1).toFloat() / totalSteps.toFloat()),
                    "Rendering scene ${idx + 1}/${scenes.size}: ${scene.sceneTitle}"
                )
                val bitmap = loadSceneBitmap(scene.localImagePath)
                try {
                    for (f in 0 until sceneFrames) {
                        val progress = f.toFloat() / sceneFrames.toFloat()
                        renderFrame { canvas ->
                            drawSceneFrame(
                                canvas = canvas,
                                width = width,
                                height = height,
                                scene = scene,
                                bitmap = bitmap,
                                progress = progress,
                                colorGrade = colorGrade
                            )
                        }
                    }
                } finally {
                    bitmap?.recycle()
                }
            }

            // 3. Ending Credits & Verified Sources (3 seconds)
            onProgress(0.94f, "Encoding sources & end credits...")
            val outroFrames = fps * 3
            for (f in 0 until outroFrames) {
                renderFrame { canvas ->
                    drawCreditsSlate(canvas, width, height, project)
                }
            }

            drainEncoder(true)
            onProgress(1f, "Documentary MP4 rendered successfully.")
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

    private fun loadSceneBitmap(path: String): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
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

    private fun drawSceneFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: DocumentaryScene,
        bitmap: Bitmap?,
        progress: Float,
        colorGrade: ColorGradePreset
    ) {
        canvas.drawColor(Color.parseColor("#0B0E14"))

        if (bitmap != null) {
            val scale = 1.0f + 0.08f * progress // Smooth Ken Burns zoom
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
            val panX = (width - drawW) * (0.35f + 0.30f * progress)
            val panY = (height - drawH) * 0.5f

            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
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
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    Color.parseColor("#141923"), Color.parseColor("#241C11"),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fallbackPaint)
        }

        // Top & bottom cinema vignette gradients
        val topShade = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height * 0.24f,
                Color.argb(190, 8, 10, 14), Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.24f, topShade)

        val bottomShade = Paint().apply {
            shader = LinearGradient(
                0f, height * 0.58f, 0f, height.toFloat(),
                Color.TRANSPARENT, Color.argb(230, 8, 10, 14),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, height * 0.58f, width.toFloat(), height.toFloat(), bottomShade)

        // Chapter & Date/Location Header
        val pad = width * 0.045f
        val chapterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5A93C")
            textSize = height * 0.032f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(scene.chapterTitle.uppercase(Locale.US), pad, height * 0.08f, chapterPaint)

        val locDate = listOf(scene.dateLabel, scene.locationLabel).filter { it.isNotBlank() }.joinToString("  •  ")
        if (locDate.isNotBlank()) {
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F4EFE6")
                textSize = height * 0.028f
            }
            canvas.drawText(locDate, pad, height * 0.13f, metaPaint)
        }

        // Reconstruction Disclosure Badge (top right)
        if (scene.reconstructionLabeled) {
            val badgeText = if (scene.factStatus == "DISPUTED") "HISTORICAL RECONSTRUCTION • DISPUTED" else "AI HISTORICAL RECONSTRUCTION"
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F6CB73")
                textSize = height * 0.024f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText(badgeText, width - pad, height * 0.08f, badgePaint)
        }

        // Burned-in Subtitles (bottom)
        val subtitleText = scene.subtitleCue.ifBlank { scene.narrationText }.take(180)
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = height * 0.038f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }
        drawCenteredMultiline(canvas, subtitleText, subPaint, width, height * 0.78f, (width * 0.88f).toInt())
    }

    private fun drawCreditsSlate(
        canvas: Canvas,
        width: Int,
        height: Int,
        project: DocumentaryProject
    ) {
        canvas.drawColor(Color.parseColor("#0B0E14"))
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5A93C")
            textSize = height * 0.044f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("SOURCES & CREDITS", width / 2f, height * 0.18f, headerPaint)

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6DFD3")
            textSize = height * 0.030f
            typeface = Typeface.SANS_SERIF
        }
        val sourcesText = project.parsedSources().take(5).joinToString("\n") {
            "• ${it.title} — ${it.authorOrOrigin} (${it.year})"
        }.ifBlank { "Produced with ULTRON AI Documentary Production Studio" }
        drawCenteredMultiline(canvas, sourcesText, bodyPaint, width, height * 0.28f, (width * 0.84f).toInt())

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8C96AA")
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
