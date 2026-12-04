package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.example.model.OutputFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

enum class SceneImageFilter(val displayName: String) {
    ORIGINAL("Original"),
    ARCHIVAL_SEPIA("Archival Sepia"),
    CINEMA_GOLD("Cinema Gold"),
    NOIR_MONO("Noir Mono"),
    COOL_MUSEUM("Cool Museum"),
    VIVID_HERITAGE("Vivid Heritage")
}

data class SceneImageEditSpec(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val vignette: Float = 0f,
    val filter: SceneImageFilter = SceneImageFilter.ORIGINAL,
    val overlayCaption: String = "",
    val outputFormat: OutputFormat = OutputFormat.YOUTUBE_16_9
) {
    fun hasAnyEdits(): Boolean =
        zoom != 1f ||
            panX != 0f ||
            panY != 0f ||
            ((rotationDegrees % 360) + 360) % 360 != 0 ||
            flipHorizontal ||
            flipVertical ||
            brightness != 0f ||
            contrast != 1f ||
            saturation != 1f ||
            warmth != 0f ||
            vignette != 0f ||
            filter != SceneImageFilter.ORIGINAL ||
            overlayCaption.isNotBlank()
}

object SceneImageEditorEngine {

    /**
     * Pure Kotlin 4x5 color matrix builder used identically by both the live Compose preview
     * and the final off-screen Canvas bitmap renderer.
     */
    fun buildColorMatrixValues(spec: SceneImageEditSpec): FloatArray {
        var matrix = presetMatrix(spec.filter)

        if (spec.saturation != 1f) {
            matrix = multiplyColorMatrices(saturationMatrix(spec.saturation.coerceIn(0f, 2f)), matrix)
        }
        if (spec.warmth != 0f) {
            matrix = multiplyColorMatrices(warmthMatrix(spec.warmth.coerceIn(-0.45f, 0.45f)), matrix)
        }
        if (spec.contrast != 1f || spec.brightness != 0f) {
            matrix = multiplyColorMatrices(
                contrastBrightnessMatrix(
                    contrast = spec.contrast.coerceIn(0.5f, 1.85f),
                    brightness = spec.brightness.coerceIn(-0.5f, 0.5f)
                ),
                matrix
            )
        }
        return matrix
    }

    fun targetDimensionsFor(format: OutputFormat): Pair<Int, Int> = when (format) {
        OutputFormat.YOUTUBE_16_9 -> 1280 to 720
        OutputFormat.SHORTS_9_16 -> 720 to 1280
        OutputFormat.SQUARE_1_1 -> 1080 to 1080
    }

    /**
     * Copies a picked content:// or file:// URI into app cache in a single read pass so temporary
     * Photo Picker / SAF URI grants never expire between previewing and saving.
     */
    suspend fun stageUriToCacheFile(
        context: Context,
        uri: Uri
    ): File = withContext(Dispatchers.IO) {
        val stagingDir = File(context.applicationContext.cacheDir, "editor_staging").apply { mkdirs() }
        // Prune stale staging files older than 2 hours
        val cutoff = System.currentTimeMillis() - 2L * 60L * 60L * 1000L
        stagingDir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { runCatching { it.delete() } }

        val target = File(stagingDir, "picked_${UUID.randomUUID().toString().take(10)}.img")

        if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
            val src = File(uri.path!!)
            if (src.exists() && src.canRead()) {
                src.copyTo(target, overwrite = true)
                return@withContext target
            }
        }

        val input: InputStream = openUriInputStreamRobust(context, uri)
            ?: throw IllegalStateException("Could not open selected image from storage. Try selecting a local photo from Gallery or Internal Files.")

        try {
            input.use { src ->
                FileOutputStream(target).use { dst ->
                    src.copyTo(dst)
                }
            }
        } catch (e: Exception) {
            runCatching { target.delete() }
            throw IllegalStateException("Failed reading image bytes from storage: ${e.localizedMessage ?: "I/O error"}")
        }

        if (!target.exists() || target.length() == 0L) {
            runCatching { target.delete() }
            throw IllegalStateException("Selected image file was empty or unavailable.")
        }
        target
    }

    private fun openUriInputStreamRobust(context: Context, uri: Uri): InputStream? {
        val resolver = context.contentResolver
        runCatching { resolver.openInputStream(uri) }.getOrNull()?.let { return it }
        runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()?.let { return it }
        runCatching {
            resolver.openFileDescriptor(uri, "r")?.let { pfd ->
                ParcelFileDescriptor.AutoCloseInputStream(pfd)
            }
        }.getOrNull()?.let { return it }
        return null
    }

    suspend fun decodeSampledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxEdge: Int = 2048
    ): Bitmap = withContext(Dispatchers.IO) {
        // Primary path: stage URI once into local cache and decode safely (supports HEIC/AVIF/EXIF & avoids revoked grants)
        val stagedResult = runCatching { stageUriToCacheFile(context, uri) }
        val stagedFile = stagedResult.getOrNull()
        if (stagedFile != null) {
            try {
                return@withContext decodeSampledBitmapFromFile(stagedFile, maxEdge = maxEdge)
            } finally {
                runCatching { stagedFile.delete() }
            }
        }

        // Secondary fallback on Android 9+: direct ImageDecoder from ContentResolver (handles virtual cloud URIs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                decodeWithImageDecoder(source, maxEdge)
            }.getOrNull()
            if (decoded != null) return@withContext decoded
        }

        throw stagedResult.exceptionOrNull()
            ?: IllegalStateException("Could not open selected image from storage.")
    }

    suspend fun decodeSampledBitmapFromFile(
        file: File,
        maxEdge: Int = 2048
    ): Bitmap = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() == 0L) {
            throw IllegalStateException("Scene image file was not found on device.")
        }

        // Prefer ImageDecoder on Android 9+ (handles HEIC, HEIF, AVIF, WebP, EXIF rotation & software allocation cleanly)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(file)
                decodeWithImageDecoder(source, maxEdge)
            }.getOrNull()
            if (decoded != null) return@withContext decoded
        }

        // Fallback to BitmapFactory + ExifInterface (note: decodeFile returns null when inJustDecodeBounds = true)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: throw IllegalStateException("Selected file is not a supported image format.")

        val exifOrientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        applyExifOrientation(raw, exifOrientation)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(source: ImageDecoder.Source, maxEdge: Int): Bitmap {
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > maxEdge && longest > 0) {
                val scale = maxEdge.toFloat() / longest.toFloat()
                decoder.setTargetSize(
                    (w * scale).roundToInt().coerceAtLeast(1),
                    (h * scale).roundToInt().coerceAtLeast(1)
                )
            }
        }
    }

    /**
     * Renders the edited documentary scene frame into a crisp HD bitmap matching the chosen aspect ratio.
     */
    fun renderEditedSceneBitmap(
        source: Bitmap,
        spec: SceneImageEditSpec
    ): Bitmap {
        val (targetW, targetH) = targetDimensionsFor(spec.outputFormat)
        val output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(12, 13, 18))

        val normalizedRot = ((spec.rotationDegrees % 360) + 360) % 360
        val swapped = normalizedRot == 90 || normalizedRot == 270
        val effectiveSrcW = if (swapped) source.height.toFloat() else source.width.toFloat()
        val effectiveSrcH = if (swapped) source.width.toFloat() else source.height.toFloat()

        // Center-crop base scale guarantees full-bleed framing at zoom == 1f
        val baseScale = max(
            targetW.toFloat() / effectiveSrcW.coerceAtLeast(1f),
            targetH.toFloat() / effectiveSrcH.coerceAtLeast(1f)
        )
        val finalScale = baseScale * spec.zoom.coerceIn(1f, 3.5f)
        val flipX = if (spec.flipHorizontal) -1f else 1f
        val flipY = if (spec.flipVertical) -1f else 1f

        val drawMatrix = Matrix().apply {
            postTranslate(-source.width / 2f, -source.height / 2f)
            if (normalizedRot != 0) {
                postRotate(normalizedRot.toFloat())
            }
            postScale(finalScale * flipX, finalScale * flipY)
            postTranslate(
                targetW / 2f + spec.panX.coerceIn(-1f, 1f) * (targetW * 0.5f),
                targetH / 2f + spec.panY.coerceIn(-1f, 1f) * (targetH * 0.5f)
            )
        }

        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrixValues(spec))
        }
        canvas.drawBitmap(source, drawMatrix, imagePaint)

        // Optional radial cinema vignette
        val vignetteStrength = spec.vignette.coerceIn(0f, 0.95f)
        if (vignetteStrength > 0.01f) {
            val radius = hypot(targetW.toDouble(), targetH.toDouble()).toFloat() * 0.58f
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    targetW / 2f,
                    targetH / 2f,
                    radius.coerceAtLeast(1f),
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb((vignetteStrength * 95f).toInt().coerceIn(0, 255), 0, 0, 0),
                        Color.argb((vignetteStrength * 225f).toInt().coerceIn(0, 255), 0, 0, 0)
                    ),
                    floatArrayOf(0.45f, 0.78f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), vignettePaint)
        }

        // Optional archival plate caption burned neatly onto the lower third
        val caption = spec.overlayCaption.trim().take(90)
        if (caption.isNotBlank()) {
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (targetH * 0.036f).coerceIn(22f, 40f)
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val textWidth = textPaint.measureText(caption)
            val padX = 32f
            val padY = 16f
            val boxW = (textWidth + padX * 2f).coerceAtMost(targetW * 0.88f)
            val boxH = textPaint.textSize + padY * 2f
            val left = (targetW - boxW) / 2f
            val top = targetH - boxH - (targetH * 0.06f)

            val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(185, 14, 15, 20)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(215, 212, 168, 83)
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
            }
            val rect = RectF(left, top, left + boxW, top + boxH)
            canvas.drawRoundRect(rect, 14f, 14f, platePaint)
            canvas.drawRoundRect(rect, 14f, 14f, borderPaint)

            val fm = textPaint.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(caption, rect.centerX(), baseline, textPaint)
        }

        return output
    }

    /**
     * Loads from URI or existing file, applies all edits, and writes a unique PNG inside app-private storage.
     */
    suspend fun processAndSaveSceneImage(
        context: Context,
        docId: String,
        sceneIndex: Int,
        sourceUri: Uri?,
        sourceFilePath: String?,
        spec: SceneImageEditSpec
    ): String = withContext(Dispatchers.IO) {
        val sourceBitmap = when {
            sourceUri != null -> decodeSampledBitmapFromUri(context, sourceUri, maxEdge = 2048)
            !sourceFilePath.isNullOrBlank() -> decodeSampledBitmapFromFile(File(sourceFilePath), maxEdge = 2048)
            else -> throw IllegalArgumentException("No source image provided for scene editing.")
        }

        val rendered = try {
            renderEditedSceneBitmap(sourceBitmap, spec)
        } finally {
            if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
        }

        val outDir = File(context.applicationContext.filesDir, "documentaries/$docId").apply { mkdirs() }
        val uniqueSuffix = UUID.randomUUID().toString().take(8)
        val outFile = File(outDir, "custom_frame_${sceneIndex}_$uniqueSuffix.png")
        try {
            FileOutputStream(outFile).use { fos ->
                rendered.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
        } finally {
            if (!rendered.isRecycled) rendered.recycle()
        }
        outFile.absolutePath
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        val longest = max(width, height)
        if (longest <= 0) return 1
        while (longest / sample > maxEdge) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun identityMatrix(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    private fun presetMatrix(filter: SceneImageFilter): FloatArray = when (filter) {
        SceneImageFilter.ORIGINAL -> identityMatrix()
        SceneImageFilter.ARCHIVAL_SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 8f,
            0.349f, 0.686f, 0.168f, 0f, 4f,
            0.272f, 0.534f, 0.131f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
        SceneImageFilter.CINEMA_GOLD -> floatArrayOf(
            1.14f, 0.05f, 0f, 0f, 8f,
            0.02f, 1.04f, 0f, 0f, 2f,
            0f, 0.02f, 0.86f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f
        )
        SceneImageFilter.NOIR_MONO -> floatArrayOf(
            0.28f, 0.58f, 0.14f, 0f, -10f,
            0.28f, 0.58f, 0.14f, 0f, -10f,
            0.28f, 0.58f, 0.14f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
        SceneImageFilter.COOL_MUSEUM -> floatArrayOf(
            0.92f, 0f, 0.02f, 0f, -4f,
            0f, 1.01f, 0.03f, 0f, 0f,
            0.03f, 0.05f, 1.14f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f
        )
        SceneImageFilter.VIVID_HERITAGE -> floatArrayOf(
            1.18f, -0.05f, -0.04f, 0f, 4f,
            -0.04f, 1.16f, -0.04f, 0f, 4f,
            -0.04f, -0.04f, 1.14f, 0f, 4f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun saturationMatrix(sat: Float): FloatArray {
        val inv = 1f - sat
        val r = 0.2126f * inv
        val g = 0.7152f * inv
        val b = 0.0722f * inv
        return floatArrayOf(
            r + sat, g, b, 0f, 0f,
            r, g + sat, b, 0f, 0f,
            r, g, b + sat, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun warmthMatrix(warmth: Float): FloatArray {
        val rGain = 1f + warmth * 0.35f
        val gGain = 1f + warmth * 0.08f
        val bGain = 1f - warmth * 0.35f
        return floatArrayOf(
            rGain, 0f, 0f, 0f, warmth * 14f,
            0f, gGain, 0f, 0f, warmth * 4f,
            0f, 0f, bGain, 0f, -warmth * 14f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun contrastBrightnessMatrix(contrast: Float, brightness: Float): FloatArray {
        val translate = (1f - contrast) * 128f + brightness * 255f
        return floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    }

    internal fun multiplyColorMatrices(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            val rowOffset = row * 5
            for (col in 0 until 5) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += a[rowOffset + k] * b[k * 5 + col]
                }
                if (col == 4) {
                    sum += a[rowOffset + 4]
                }
                out[rowOffset + col] = sum
            }
        }
        return out
    }
}
