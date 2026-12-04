package com.example.ui.workspace

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.SceneImageEditSpec
import com.example.media.SceneImageEditorEngine
import com.example.media.SceneImageFilter
import com.example.model.DocumentaryScene
import com.example.model.OutputFormat
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SceneImageEditorDialog(
    scene: DocumentaryScene,
    defaultFormat: OutputFormat,
    initialSourceUri: Uri?,
    initialSourceFilePath: String?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (sourceUri: Uri?, sourceFilePath: String?, spec: SceneImageEditSpec, keepReconstructionLabel: Boolean) -> Unit
) {
    val context = LocalContext.current

    var activeUri by remember(scene.id, initialSourceUri) { mutableStateOf(initialSourceUri) }
    var activeFilePath by remember(scene.id, initialSourceFilePath) { mutableStateOf(initialSourceFilePath) }
    var stagedCachePath by remember(scene.id) { mutableStateOf<String?>(null) }
    var spec by remember(scene.id, defaultFormat) {
        mutableStateOf(SceneImageEditSpec(outputFormat = defaultFormat))
    }
    // When uploading a brand-new photo from storage, default to authentic photo (not AI reconstruction)
    var keepReconstructionLabel by remember(scene.id, initialSourceUri) {
        mutableStateOf(if (initialSourceUri != null) false else scene.reconstructionLabeled)
    }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadingBitmap by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Crop, 1=Filters, 2=Adjust, 3=Caption

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            activeUri = uri
            activeFilePath = null
            stagedCachePath = null
            spec = SceneImageEditSpec(outputFormat = spec.outputFormat)
            keepReconstructionLabel = false
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            activeUri = uri
            activeFilePath = null
            stagedCachePath = null
            spec = SceneImageEditSpec(outputFormat = spec.outputFormat)
            keepReconstructionLabel = false
        }
    }

    LaunchedEffect(activeUri, activeFilePath) {
        loadingBitmap = true
        loadError = null
        val oldBitmap = previewBitmap
        previewBitmap = null
        if (oldBitmap != null && !oldBitmap.isRecycled) {
            oldBitmap.recycle()
        }
        try {
            previewBitmap = when {
                activeUri != null -> {
                    // Stage picked URI once into cache so Save never fails on expired Photo Picker grants
                    val staged = runCatching {
                        SceneImageEditorEngine.stageUriToCacheFile(context, activeUri!!)
                    }.getOrNull()
                    if (staged != null) {
                        stagedCachePath = staged.absolutePath
                        SceneImageEditorEngine.decodeSampledBitmapFromFile(staged, maxEdge = 1440)
                    } else {
                        stagedCachePath = null
                        SceneImageEditorEngine.decodeSampledBitmapFromUri(context, activeUri!!, maxEdge = 1440)
                    }
                }
                !activeFilePath.isNullOrBlank() -> {
                    stagedCachePath = null
                    SceneImageEditorEngine.decodeSampledBitmapFromFile(File(activeFilePath!!), maxEdge = 1440)
                }
                else -> null
            }
        } catch (e: Exception) {
            loadError = e.localizedMessage ?: "Failed to load selected image."
        } finally {
            loadingBitmap = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val bmp = previewBitmap
            previewBitmap = null
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isSaving,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("scene_image_editor_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // STUDIO TOP ACTION BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("image_editor_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel image edits")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Frame ${scene.orderIndex + 1} Image Studio",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = scene.sceneTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { spec = SceneImageEditSpec(outputFormat = spec.outputFormat) },
                        enabled = !isSaving && spec.hasAnyEdits(),
                        modifier = Modifier.testTag("image_editor_reset_button")
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Reset all edits")
                    }
                    Button(
                        onClick = {
                            val resolvedPath = stagedCachePath ?: activeFilePath
                            val resolvedUri = if (stagedCachePath != null) null else activeUri
                            onSave(resolvedUri, resolvedPath, spec, keepReconstructionLabel)
                        },
                        enabled = !isSaving && previewBitmap != null,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("image_editor_save_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save")
                        }
                    }
                }

                // SOURCE SWITCHER BAR (PHOTO PICKER + INTERNAL FILES)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_pick_gallery_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gallery", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("image/*")) },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_pick_storage_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Internal Files", maxLines = 1, softWrap = false)
                    }
                }

                // INTERACTIVE LIVE CINEMA FRAME PREVIEW (PINCH-TO-ZOOM + DRAG-TO-PAN)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val frameAspect = when (spec.outputFormat) {
                        OutputFormat.YOUTUBE_16_9 -> 16f / 9f
                        OutputFormat.SHORTS_9_16 -> 9f / 16f
                        OutputFormat.SQUARE_1_1 -> 1f
                    }
                    val colorFilter = remember(spec.filter, spec.brightness, spec.contrast, spec.saturation, spec.warmth) {
                        ColorFilter.colorMatrix(ColorMatrix(SceneImageEditorEngine.buildColorMatrixValues(spec)))
                    }
                    val imageBitmap = remember(previewBitmap) {
                        previewBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
                    }

                    Box(
                        modifier = Modifier
                            .aspectRatio(frameAspect, matchHeightConstraintsFirst = maxWidth / maxHeight > frameAspect)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0C0D12))
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .clipToBounds()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nextZoom = (spec.zoom * zoomChange).coerceIn(1f, 3.5f)
                                    val nextPanX = (spec.panX + (pan.x / (w * 0.5f))).coerceIn(-1f, 1f)
                                    val nextPanY = (spec.panY + (pan.y / (h * 0.5f))).coerceIn(-1f, 1f)
                                    spec = spec.copy(zoom = nextZoom, panX = nextPanX, panY = nextPanY)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            loadingBitmap -> {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                            loadError != null -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Text(
                                        text = loadError ?: "Unable to open image.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            imageBitmap != null -> {
                                Image(
                                    bitmap = imageBitmap,
                                    contentDescription = "Editable frame preview for ${scene.sceneTitle}",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = colorFilter,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            rotationZ = spec.rotationDegrees.toFloat()
                                            scaleX = spec.zoom * if (spec.flipHorizontal) -1f else 1f
                                            scaleY = spec.zoom * if (spec.flipVertical) -1f else 1f
                                            translationX = spec.panX * (size.width * 0.5f)
                                            translationY = spec.panY * (size.height * 0.5f)
                                        }
                                )

                                // Live radial vignette overlay
                                if (spec.vignette > 0.01f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.radialGradient(
                                                    colorStops = arrayOf(
                                                        0.45f to Color.Transparent,
                                                        0.78f to Color.Black.copy(alpha = (spec.vignette * 0.37f).coerceIn(0f, 0.9f)),
                                                        1.0f to Color.Black.copy(alpha = (spec.vignette * 0.88f).coerceIn(0f, 0.95f))
                                                    )
                                                )
                                            )
                                    )
                                }

                                // Rule-of-thirds crop guide lines
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val guideColor = Color(0x44D4A853)
                                    val thirdW = size.width / 3f
                                    val thirdH = size.height / 3f
                                    drawLine(guideColor, Offset(thirdW, 0f), Offset(thirdW, size.height), strokeWidth = 1f)
                                    drawLine(guideColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), strokeWidth = 1f)
                                    drawLine(guideColor, Offset(0f, thirdH), Offset(size.width, thirdH), strokeWidth = 1f)
                                    drawLine(guideColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), strokeWidth = 1f)
                                }

                                // Live caption plate preview
                                val caption = spec.overlayCaption.trim()
                                if (caption.isNotBlank()) {
                                    Surface(
                                        color = Color(0xBA0E0F14),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .border(1.dp, Color(0xD7D4A853), RoundedCornerShape(10.dp))
                                    ) {
                                        Text(
                                            text = caption,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(20.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.PhotoLibrary,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Pick an image from Gallery or Internal Files above to customize this scene.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Pinch to zoom • Drag to pan inside the ${spec.outputFormat.ratioLabel} documentary frame",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                )

                // BOTTOM EDITING DOCK
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TabRow(
                            selectedTabIndex = activeTab,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Tab(
                                selected = activeTab == 0,
                                onClick = { activeTab = 0 },
                                icon = { Icon(Icons.Filled.Crop, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                text = { Text("Crop", maxLines = 1) }
                            )
                            Tab(
                                selected = activeTab == 1,
                                onClick = { activeTab = 1 },
                                icon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                text = { Text("Filters", maxLines = 1) }
                            )
                            Tab(
                                selected = activeTab == 2,
                                onClick = { activeTab = 2 },
                                icon = { Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                text = { Text("Adjust", maxLines = 1) }
                            )
                            Tab(
                                selected = activeTab == 3,
                                onClick = { activeTab = 3 },
                                icon = { Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                text = { Text("Caption", maxLines = 1) }
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(225.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (activeTab) {
                                0 -> CropAndTransformControls(
                                    spec = spec,
                                    onUpdate = { spec = it }
                                )
                                1 -> FilterPresetControls(
                                    selected = spec.filter,
                                    onSelect = { spec = spec.copy(filter = it) }
                                )
                                2 -> ColorAdjustControls(
                                    spec = spec,
                                    onUpdate = { spec = it }
                                )
                                3 -> CaptionAndBadgeControls(
                                    caption = spec.overlayCaption,
                                    keepReconstructionLabel = keepReconstructionLabel,
                                    onCaptionChange = { spec = spec.copy(overlayCaption = it.take(90)) },
                                    onToggleReconstruction = { keepReconstructionLabel = it }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CropAndTransformControls(
    spec: SceneImageEditSpec,
    onUpdate: (SceneImageEditSpec) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = { onUpdate(spec.copy(rotationDegrees = (spec.rotationDegrees + 270) % 360)) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = "Rotate left 90 degrees", modifier = Modifier.size(18.dp))
        }
        OutlinedButton(
            onClick = { onUpdate(spec.copy(rotationDegrees = (spec.rotationDegrees + 90) % 360)) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate right 90 degrees", modifier = Modifier.size(18.dp))
        }
        OutlinedButton(
            onClick = { onUpdate(spec.copy(flipHorizontal = !spec.flipHorizontal)) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Filled.Flip, contentDescription = "Flip horizontally", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(2.dp))
            Text("H", style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(
            onClick = { onUpdate(spec.copy(flipVertical = !spec.flipVertical)) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Filled.Flip, contentDescription = "Flip vertically", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(2.dp))
            Text("V", style = MaterialTheme.typography.labelSmall)
        }
    }

    EditorSliderRow(
        label = "Zoom & Crop",
        valueText = "${String.format("%.1f", spec.zoom)}x",
        value = spec.zoom,
        valueRange = 1f..3.5f,
        onValueChange = { onUpdate(spec.copy(zoom = it)) }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Frame Ratio", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        TextButton(
            onClick = {
                onUpdate(spec.copy(zoom = 1f, panX = 0f, panY = 0f, rotationDegrees = 0, flipHorizontal = false, flipVertical = false))
            }
        ) {
            Text("Reset Crop")
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutputFormat.entries.forEach { format ->
            FilterChip(
                selected = spec.outputFormat == format,
                onClick = { onUpdate(spec.copy(outputFormat = format)) },
                label = { Text(format.displayName) }
            )
        }
    }
}

@Composable
private fun FilterPresetControls(
    selected: SceneImageFilter,
    onSelect: (SceneImageFilter) -> Unit
) {
    Text(
        text = "DOCUMENTARY COLOR LOOKS",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary
    )
    Text(
        text = "Match your uploaded photograph to your documentary's cinematic aesthetic.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SceneImageFilter.entries.forEach { preset ->
            FilterChip(
                selected = selected == preset,
                onClick = { onSelect(preset) },
                label = { Text(preset.displayName) }
            )
        }
    }
}

@Composable
private fun ColorAdjustControls(
    spec: SceneImageEditSpec,
    onUpdate: (SceneImageEditSpec) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("LIGHT & COLOR GRADING", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        TextButton(
            onClick = {
                onUpdate(spec.copy(brightness = 0f, contrast = 1f, saturation = 1f, warmth = 0f, vignette = 0f))
            }
        ) {
            Text("Reset")
        }
    }

    EditorSliderRow(
        label = "Brightness",
        valueText = "${(spec.brightness * 100).roundToInt()}",
        value = spec.brightness,
        valueRange = -0.45f..0.45f,
        onValueChange = { onUpdate(spec.copy(brightness = it)) }
    )
    EditorSliderRow(
        label = "Contrast",
        valueText = "${(spec.contrast * 100).roundToInt()}%",
        value = spec.contrast,
        valueRange = 0.55f..1.75f,
        onValueChange = { onUpdate(spec.copy(contrast = it)) }
    )
    EditorSliderRow(
        label = "Saturation",
        valueText = "${(spec.saturation * 100).roundToInt()}%",
        value = spec.saturation,
        valueRange = 0f..2f,
        onValueChange = { onUpdate(spec.copy(saturation = it)) }
    )
    EditorSliderRow(
        label = "Warmth",
        valueText = "${(spec.warmth * 100).roundToInt()}",
        value = spec.warmth,
        valueRange = -0.4f..0.4f,
        onValueChange = { onUpdate(spec.copy(warmth = it)) }
    )
    EditorSliderRow(
        label = "Cinema Vignette",
        valueText = "${(spec.vignette * 100).roundToInt()}%",
        value = spec.vignette,
        valueRange = 0f..0.9f,
        onValueChange = { onUpdate(spec.copy(vignette = it)) }
    )
}

@Composable
private fun CaptionAndBadgeControls(
    caption: String,
    keepReconstructionLabel: Boolean,
    onCaptionChange: (String) -> Unit,
    onToggleReconstruction: (Boolean) -> Unit
) {
    OutlinedTextField(
        value = caption,
        onValueChange = onCaptionChange,
        label = { Text("Optional Archival Photo Plate / Caption") },
        placeholder = { Text("e.g., Archival Photograph — Constantinople, 1912") },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("editor_caption_input")
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = keepReconstructionLabel,
            onCheckedChange = onToggleReconstruction
        )
        Text(
            text = "Label this frame as 'AI Historical Reconstruction' (uncheck for authentic archival photos)",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun EditorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(valueText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
