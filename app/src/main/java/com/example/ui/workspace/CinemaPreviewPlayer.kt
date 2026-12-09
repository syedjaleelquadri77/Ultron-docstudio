package com.example.ui.workspace

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import coil.compose.AsyncImage
import com.example.media.DocumentaryAudioEngine
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.EditingEffect
import com.example.ui.theme.DisputedAmber
import com.example.ui.theme.DisputedContainer
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun CinemaPreviewPlayer(
    project: DocumentaryProject,
    scenes: List<DocumentaryScene>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioEngine = remember(context) { DocumentaryAudioEngine(context) }

    var currentIndex by remember(project.id) { mutableIntStateOf(0) }
    var playing by remember(project.id) { mutableStateOf(false) }
    var showSubtitles by remember { mutableStateOf(true) }
    var showTimelineRibbon by remember { mutableStateOf(true) }
    var musicMuted by remember { mutableStateOf(false) }

    val safeIndex = currentIndex.coerceIn(0, (scenes.size - 1).coerceAtLeast(0))
    val currentScene = scenes.getOrNull(safeIndex)
    val colorGrade = project.colorGradeEnum()
    val aspectRatio = project.outputFormatEnum().aspectFloat.coerceIn(0.65f, 1.85f)

    DisposableEffect(audioEngine) {
        onDispose {
            audioEngine.release()
        }
    }

    // Play narration + ambient soundscape whenever playing state or scene index updates
    LaunchedEffect(playing, safeIndex, project.narrationPreset, project.soundscape, musicMuted) {
        if (playing && currentScene != null) {
            audioEngine.setMusicMuted(musicMuted)
            if (!musicMuted) {
                audioEngine.startAmbientScore(scope, project.soundscapeEnum())
            } else {
                audioEngine.stopAmbientScore()
            }
            var advanced = false
            audioEngine.speakSceneNarration(
                text = currentScene.narrationText,
                preset = project.narrationEnum(),
                utteranceId = "scene_${project.id}_$safeIndex",
                pronunciationGuide = project.pronunciationGuide,
                onComplete = {
                    if (!advanced) {
                        advanced = true
                        if (safeIndex < scenes.lastIndex) {
                            currentIndex = safeIndex + 1
                        } else {
                            playing = false
                        }
                    }
                }
            )
            // Safety fallback timer in case TTS voice pack isn't installed on emulator
            val fallbackMs = (currentScene.durationSeconds.coerceIn(6, 25) * 1000L)
            delay(fallbackMs)
            if (playing && !advanced) {
                if (safeIndex < scenes.lastIndex) {
                    currentIndex = safeIndex + 1
                } else {
                    playing = false
                }
            }
        } else {
            audioEngine.stopNarration()
            audioEngine.stopAmbientScore()
        }
    }

    val motionTransition = rememberInfiniteTransition(label = "cinemaMotion")
    val motionProgress by motionTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "motionProgress"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        // CINEMA MONITOR FRAME
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF050810))
                .border(
                    1.25.dp,
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        )
                    ),
                    RoundedCornerShape(22.dp)
                )
        ) {
            if (currentScene != null) {
                AnimatedContent(
                    targetState = currentScene,
                    transitionSpec = {
                        when (targetState.transitionMode()) {
                            com.example.model.TransitionMode.DIP_TO_BLACK ->
                                fadeIn(tween(520, delayMillis = 220)) togetherWith fadeOut(tween(340))
                            com.example.model.TransitionMode.KEN_BURNS_PUSH ->
                                (androidx.compose.animation.slideInHorizontally(tween(650)) { it / 4 } + fadeIn(tween(650))) togetherWith
                                    (androidx.compose.animation.slideOutHorizontally(tween(650)) { -it / 4 } + fadeOut(tween(520)))
                            com.example.model.TransitionMode.MAP_WIPE ->
                                (androidx.compose.animation.slideInHorizontally(tween(700)) { it / 2 } + fadeIn(tween(500))) togetherWith
                                    fadeOut(tween(500))
                            com.example.model.TransitionMode.IRIS_DISSOLVE ->
                                (androidx.compose.animation.scaleIn(tween(680), initialScale = 0.94f) + fadeIn(tween(680))) togetherWith
                                    (androidx.compose.animation.scaleOut(tween(520), targetScale = 1.04f) + fadeOut(tween(520)))
                            com.example.model.TransitionMode.CROSSFADE ->
                                fadeIn(tween(750)) togetherWith fadeOut(tween(650))
                        }
                    },
                    label = "sceneSmoothTransition"
                ) { scene ->
                    val imageFile = remember(scene.localImagePath) {
                        scene.localImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                    }
                    val cameraMotion = scene.cameraMotion()

                    Box(modifier = Modifier.fillMaxSize()) {
                        if (imageFile != null) {
                            AsyncImage(
                                model = imageFile,
                                contentDescription = scene.sceneTitle,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(ColorMatrix(colorGrade.matrixValues)),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (playing) {
                                            when (cameraMotion) {
                                                com.example.model.CameraMotion.ZOOM_IN -> {
                                                    val s = 1.0f + 0.10f * motionProgress
                                                    scaleX = s; scaleY = s
                                                }
                                                com.example.model.CameraMotion.ZOOM_OUT -> {
                                                    val s = 1.10f - 0.09f * motionProgress
                                                    scaleX = s; scaleY = s
                                                }
                                                com.example.model.CameraMotion.PAN_LEFT -> {
                                                    scaleX = 1.12f; scaleY = 1.12f
                                                    translationX = 20f - 40f * motionProgress
                                                }
                                                com.example.model.CameraMotion.PAN_RIGHT -> {
                                                    scaleX = 1.12f; scaleY = 1.12f
                                                    translationX = -20f + 40f * motionProgress
                                                }
                                                com.example.model.CameraMotion.DRIFT_UP -> {
                                                    scaleX = 1.10f; scaleY = 1.10f
                                                    translationY = 16f - 32f * motionProgress
                                                }
                                                com.example.model.CameraMotion.STATIC_FOCUS -> {
                                                    val s = 1.02f + 0.03f * motionProgress
                                                    scaleX = s; scaleY = s
                                                }
                                            }
                                        }
                                    }
                            )
                        } else {
                            // Clean archival typography slate (never a fake procedural drawing)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color(0xFF141923), Color(0xFF0B0E14))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Text(
                                        text = scene.visualStyleEnum().displayName.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = scene.sceneTitle,
                                        style = MaterialTheme.typography.headlineSmall,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Generate scene visual in Storyboard tab",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // LIVE EDITING EFFECT OVERLAY
                        LiveEditingEffectLayer(
                            effect = scene.editingEffect(),
                            progress = motionProgress,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Cinematic vignette gradient
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Black.copy(alpha = 0.65f),
                                        0.28f to Color.Transparent,
                                        0.62f to Color.Transparent,
                                        1.0f to Color.Black.copy(alpha = 0.85f)
                                    )
                                )
                        )

                        // TOP OVERLAY: Chapter, Date, Location & Reconstruction Disclosure
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = scene.chapterTitle.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val locDate = listOf(scene.dateLabel, scene.locationLabel)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • ")
                                if (locDate.isNotBlank()) {
                                    Text(
                                        text = locDate,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (scene.reconstructionLabeled || scene.factStatus == "DISPUTED") {
                                Surface(
                                    color = if (scene.factStatus == "DISPUTED") DisputedContainer.copy(alpha = 0.92f)
                                    else Color.Black.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.border(
                                        1.dp,
                                        if (scene.factStatus == "DISPUTED") DisputedAmber else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                        RoundedCornerShape(6.dp)
                                    )
                                ) {
                                    Text(
                                        text = if (scene.factStatus == "DISPUTED") "DISPUTED ACCOUNT" else "RECONSTRUCTION",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (scene.factStatus == "DISPUTED") DisputedAmber else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        // BOTTOM OVERLAY: Synchronized Subtitle + Optional Timeline Ribbon
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (showSubtitles) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = scene.subtitleCue.ifBlank { scene.narrationText },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            if (showTimelineRibbon && project.parsedTimeline().isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                val timeline = project.parsedTimeline()
                                val milestone = timeline[safeIndex % timeline.size]
                                Text(
                                    text = "TIMELINE  ${milestone.dateLabel} — ${milestone.title} (${milestone.location})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // SCENE PROGRESS BAR
        if (scenes.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { (safeIndex + 1).toFloat() / scenes.size.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
            Spacer(Modifier.height(8.dp))
        }

        // CINEMA TRANSPORT BAR
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        )
                    ),
                    RoundedCornerShape(18.dp)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (safeIndex > 0) currentIndex = safeIndex - 1 },
                        enabled = safeIndex > 0,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous scene")
                    }
                    IconButton(
                        onClick = { playing = !playing },
                        enabled = scenes.isNotEmpty(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("cinema_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pause documentary" else "Play documentary",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    IconButton(
                        onClick = { if (safeIndex < scenes.lastIndex) currentIndex = safeIndex + 1 },
                        enabled = safeIndex < scenes.lastIndex,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next scene")
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (scenes.isEmpty()) "0 / 0" else "SCENE ${safeIndex + 1} / ${scenes.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val activeFx = currentScene?.editingEffect() ?: EditingEffect.NONE
                    if (activeFx != EditingEffect.NONE) {
                        Text(
                            text = "FX • ${activeFx.shortName.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showSubtitles = !showSubtitles },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (showSubtitles) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionDisabled,
                            contentDescription = "Toggle subtitles",
                            tint = if (showSubtitles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showTimelineRibbon = !showTimelineRibbon },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timeline,
                            contentDescription = "Toggle timeline overlay",
                            tint = if (showTimelineRibbon) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            musicMuted = !musicMuted
                            audioEngine.setMusicMuted(musicMuted)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (musicMuted) Icons.Filled.MusicOff else Icons.Filled.MusicNote,
                            contentDescription = "Toggle background score",
                            tint = if (!musicMuted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveEditingEffectLayer(
    effect: EditingEffect,
    progress: Float,
    modifier: Modifier = Modifier
) {
    if (effect == EditingEffect.NONE) return
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (effect) {
            EditingEffect.NONE -> Unit
            EditingEffect.CINEMA_BARS -> {
                val barH = h * 0.115f
                drawRect(Color(0xF204060A), Offset.Zero, Size(w, barH))
                drawRect(Color(0xF204060A), Offset(0f, h - barH), Size(w, barH))
                drawLine(Color(0x55F0B94D), Offset(0f, barH), Offset(w, barH), strokeWidth = 1.5f)
                drawLine(Color(0x55F0B94D), Offset(0f, h - barH), Offset(w, h - barH), strokeWidth = 1.5f)
            }
            EditingEffect.FILM_GRAIN -> {
                drawRect(Color(0x16F0BE6E))
                var hash = (progress * 100f).toInt() * 97 + 13
                repeat(90) {
                    hash = (hash * 1103515245 + 12345) and 0x7fffffff
                    val x = (hash % w.toInt().coerceAtLeast(1)).toFloat()
                    hash = (hash * 1103515245 + 12345) and 0x7fffffff
                    val y = (hash % h.toInt().coerceAtLeast(1)).toFloat()
                    drawCircle(
                        color = if ((hash and 1) == 0) Color(0x28FFF4D6) else Color(0x320C0A08),
                        radius = 1.4f,
                        center = Offset(x, y)
                    )
                }
            }
            EditingEffect.GOLDEN_GLOW -> {
                val drift = kotlin.math.sin(progress * Math.PI * 2.0).toFloat() * w * 0.08f
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0x88FFC65C),
                            Color(0x33F08C32),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.14f + drift, h * 0.18f),
                        radius = w * 0.65f
                    )
                )
            }
            EditingEffect.DEEP_VIGNETTE -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.Transparent, Color(0x40000000), Color(0xD804060C)),
                        center = Offset(w / 2f, h / 2f),
                        radius = maxOf(w, h) * 0.72f
                    )
                )
            }
            EditingEffect.DREAMY_BLOOM -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x48FFF5E0), Color(0x1FA0D7FF), Color.Transparent),
                        center = Offset(w / 2f, h * 0.42f),
                        radius = w * 0.72f
                    )
                )
            }
            EditingEffect.ARCHIVAL_FRAME -> {
                val m = w * 0.032f
                drawRect(
                    color = Color(0x8CE6C382),
                    topLeft = Offset(m, m),
                    size = Size(w - m * 2, h - m * 2),
                    style = Stroke(width = 2.5f)
                )
                drawRect(
                    color = Color(0x4DE6C382),
                    topLeft = Offset(m + 6f, m + 6f),
                    size = Size(w - (m + 6f) * 2, h - (m + 6f) * 2),
                    style = Stroke(width = 1f)
                )
            }
            EditingEffect.HOLO_GRID -> {
                var y = 0f
                while (y < h) {
                    drawLine(Color(0x1E38D9F5), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    y += 10f
                }
                val pad = w * 0.035f
                val arm = w * 0.055f
                val hudColor = Color(0xAA38D9F5)
                drawLine(hudColor, Offset(pad, pad), Offset(pad + arm, pad), 2.5f)
                drawLine(hudColor, Offset(pad, pad), Offset(pad, pad + arm), 2.5f)
                drawLine(hudColor, Offset(w - pad - arm, pad), Offset(w - pad, pad), 2.5f)
                drawLine(hudColor, Offset(w - pad, pad), Offset(w - pad, pad + arm), 2.5f)
                drawLine(hudColor, Offset(pad, h - pad), Offset(pad + arm, h - pad), 2.5f)
                drawLine(hudColor, Offset(pad, h - pad - arm), Offset(pad, h - pad), 2.5f)
                drawLine(hudColor, Offset(w - pad - arm, h - pad), Offset(w - pad, h - pad), 2.5f)
                drawLine(hudColor, Offset(w - pad, h - pad - arm), Offset(w - pad, h - pad), 2.5f)
            }
        }
    }
}
