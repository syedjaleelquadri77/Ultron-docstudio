package com.example.ui.workspace

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.ai.ScriptAutoSuggestEngine
import com.example.ai.ScriptVoiceoverAutomationEngine
import com.example.media.DocumentaryAudioEngine
import com.example.media.DocumentaryExportEngine
import com.example.media.VideoStitchOptions
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.EditingEffect
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.TransitionMode
import com.example.ui.theme.DisputedAmber
import com.example.ui.theme.FuturisticGlassCard
import com.example.ui.theme.VerifiedEmerald
import com.example.viewmodel.ExportUiState
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun FinalVideoAssemblyTab(
    project: DocumentaryProject,
    scenes: List<DocumentaryScene>,
    exportState: ExportUiState,
    onMoveScene: (Int, Int) -> Unit,
    onUpdateSceneDuration: (DocumentaryScene, Int) -> Unit,
    onUpdateTransitionAndMotion: (DocumentaryScene, TransitionMode, CameraMotion) -> Unit,
    onApplyTransitionToAll: (TransitionMode) -> Unit,
    onApplyEditingEffectToAll: (EditingEffect) -> Unit,
    onStitchFinalVideo: (List<DocumentaryScene>, VideoStitchOptions) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auditionEngine = remember(context) { DocumentaryAudioEngine(context) }

    DisposableEffect(auditionEngine) {
        onDispose { auditionEngine.release() }
    }

    // Track excluded scene IDs so newly added scenes are connected automatically
    var excludedSceneIds by remember(project.id) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFormat by remember(project.id, project.outputFormat) {
        mutableStateOf(project.outputFormatEnum())
    }
    var selectedGrade by remember(project.id, project.colorGrade) {
        mutableStateOf(project.colorGradeEnum())
    }
    var selectedMasterEffect by remember(project.id) { mutableStateOf<EditingEffect?>(null) }
    var selectedVoice by remember(project.id, project.narrationPreset) {
        mutableStateOf(project.narrationEnum())
    }
    var voiceFilterTab by remember(project.id) {
        mutableIntStateOf(
            when {
                project.narrationEnum().languageTag.startsWith("ur", ignoreCase = true) -> 2
                project.narrationEnum().languageTag.startsWith("hi", ignoreCase = true) -> 1
                project.narrationEnum().languageTag.startsWith("en", ignoreCase = true) && project.narrationEnum().isMale -> 0
                else -> 3
            }
        )
    }
    var includeIntro by remember(project.id) { mutableStateOf(true) }
    var includeOutro by remember(project.id) { mutableStateOf(true) }
    var burnSubtitles by remember(project.id) { mutableStateOf(true) }
    var burnHeaders by remember(project.id) { mutableStateOf(true) }
    var includeNarrationAudio by remember(project.id) { mutableStateOf(true) }
    var transitionDurationSec by remember(project.id) { mutableFloatStateOf(0.75f) }

    var showInlinePlayer by remember(project.id) { mutableStateOf(false) }
    var savingToMovies by remember { mutableStateOf(false) }
    var savedMoviesMessage by remember { mutableStateOf<String?>(null) }

    // Keep excludedSceneIds pruned to current scene IDs
    LaunchedEffect(scenes) {
        val validIds = scenes.map { it.id }.toSet()
        excludedSceneIds = excludedSceneIds.intersect(validIds)
    }

    val connectedScenes = remember(scenes, excludedSceneIds) {
        scenes.filter { it.id !in excludedSceneIds }
    }
    val connectedVisualsCount = remember(connectedScenes) {
        connectedScenes.count { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
    }
    val scriptMatch = remember(project.id, project.topic, project.userTranscript, scenes) {
        val combinedScript = project.userTranscript.ifBlank {
            scenes.joinToString("\n") { it.narrationText }
        }
        ScriptAutoSuggestEngine.analyzeInstant(project.topic, combinedScript)
    }

    val stitchOptions = remember(
        includeIntro,
        includeOutro,
        burnSubtitles,
        burnHeaders,
        includeNarrationAudio,
        transitionDurationSec,
        selectedFormat,
        selectedGrade,
        selectedVoice,
        selectedMasterEffect
    ) {
        VideoStitchOptions(
            includeIntroSlate = includeIntro,
            includeOutroCredits = includeOutro,
            burnSubtitles = burnSubtitles,
            burnChapterHeaders = burnHeaders,
            includeNarrationAudio = includeNarrationAudio,
            transitionDurationSeconds = transitionDurationSec,
            overrideOutputFormat = selectedFormat,
            overrideColorGrade = selectedGrade,
            overrideNarrationPreset = selectedVoice,
            overrideEditingEffect = selectedMasterEffect
        )
    }

    val voiceoverSummary = remember(connectedScenes, selectedVoice) {
        ScriptVoiceoverAutomationEngine.computeVoiceoverSummary(connectedScenes, selectedVoice)
    }

    val estimatedDurationSec = remember(connectedScenes, stitchOptions) {
        DocumentaryExportEngine.estimateTotalDurationSeconds(connectedScenes, stitchOptions)
    }
    val formattedRuntime = remember(estimatedDurationSec) {
        val m = estimatedDurationSec / 60
        val s = estimatedDurationSec % 60
        String.format(Locale.US, "%02d:%02d", m, s)
    }

    var pendingStitchAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val stitchNotifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val action = pendingStitchAction
        pendingStitchAction = null
        action?.invoke()
    }

    fun startStitchWithNotificationCheck(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingStitchAction = action
                stitchNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        action()
    }

    val readyArtifacts = exportState.artifacts
    val existingVideo = remember(project.exportedVideoPath, readyArtifacts) {
        readyArtifacts?.videoFile
            ?: project.exportedVideoPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("final_video_assembly_tab")
    ) {
        // 1. CONNECTED FILMSTRIP HEADER CARD
        item(key = "stitcher_summary_card") {
            FuturisticGlassCard(accentCyan = true, cornerRadius = 20.dp, contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "FINAL VIDEO CONNECTOR & STITCHER",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${connectedScenes.size}/${scenes.size} Scenes Connected • $formattedRuntime Total • ${selectedFormat.ratioLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Readiness badge row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val allHaveVisuals = connectedScenes.isNotEmpty() && connectedVisualsCount == connectedScenes.size
                        Icon(
                            imageVector = if (allHaveVisuals) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = if (allHaveVisuals) VerifiedEmerald else DisputedAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (allHaveVisuals) {
                                "All $connectedVisualsCount connected scenes have visuals ready to stitch."
                            } else {
                                "$connectedVisualsCount/${connectedScenes.size} connected scenes have images (scenes without images render with cinematic title plates)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (allHaveVisuals) VerifiedEmerald else DisputedAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Quick Connect Filters
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { excludedSceneIds = emptySet() },
                            enabled = excludedSceneIds.isNotEmpty() && !exportState.exporting,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("connect_all_scenes_button")
                        ) {
                            Text("Connect All (${scenes.size})", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = {
                                val visualIds = scenes
                                    .filter { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
                                    .map { it.id }
                                    .toSet()
                                if (visualIds.isNotEmpty()) {
                                    excludedSceneIds = scenes.map { it.id }.toSet() - visualIds
                                } else {
                                    Toast.makeText(context, "Generate or upload scene images first.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = !exportState.exporting && scenes.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("connect_visual_scenes_button")
                        ) {
                            Text("Visuals Only", maxLines = 1, softWrap = false)
                        }
                    }

                    // Visual Horizontal Connected Filmstrip
                    if (connectedScenes.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "CONNECTED SEQUENCE FILMSTRIP (TAP CONNECTOR TO CHANGE TRANSITION)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            connectedScenes.forEachIndexed { idx, scene ->
                                val thumbFile = remember(scene.localImagePath) {
                                    scene.localImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.width(86.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(86.dp)
                                            .height(50.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumbFile != null) {
                                            AsyncImage(
                                                model = thumbFile,
                                                contentDescription = scene.sceneTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                Icons.Filled.Image,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Surface(
                                            color = Color(0xCC0B0E14),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(3.dp)
                                        ) {
                                            Text(
                                                text = "#${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                        Surface(
                                            color = Color(0xCC0B0E14),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(3.dp)
                                        ) {
                                            Text(
                                                text = "${scene.durationSeconds}s",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = scene.sceneTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Transition connector link into the next connected scene
                                if (idx < connectedScenes.lastIndex) {
                                    val mode = scene.transitionMode()
                                    val nextMode = TransitionMode.entries[(mode.ordinal + 1) % TransitionMode.entries.size]
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !exportState.exporting) {
                                                onUpdateTransitionAndMotion(scene, nextMode, scene.cameraMotion())
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = "Cycle transition from ${mode.displayName}",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = mode.displayName.substringBefore(" "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bulk transition setter
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "APPLY UNIFORM TRANSITION TO ALL JUNCTIONS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TransitionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = connectedScenes.isNotEmpty() && connectedScenes.all { it.transitionMode() == mode },
                                onClick = { if (!exportState.exporting) onApplyTransitionToAll(mode) },
                                label = { Text(mode.displayName) }
                            )
                        }
                    }
                }
            }

        // 2. SINGLE-VIDEO STITCH & MASTER RENDER CARD (PROMINENT ABOVE OR BELOW QUEUE)
        item(key = "master_stitch_settings_card") {
            FuturisticGlassCard(cornerRadius = 20.dp, contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "MASTER VIDEO SETTINGS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (scriptMatch != null) {
                            TextButton(
                                onClick = {
                                    selectedFormat = scriptMatch.outputFormat
                                    selectedGrade = scriptMatch.colorGrade
                                    selectedVoice = scriptMatch.narrationPreset
                                    voiceFilterTab = when {
                                        scriptMatch.narrationPreset.languageTag.startsWith("ur", ignoreCase = true) -> 2
                                        scriptMatch.narrationPreset.languageTag.startsWith("hi", ignoreCase = true) -> 1
                                        scriptMatch.narrationPreset.languageTag.startsWith("en", ignoreCase = true) && scriptMatch.narrationPreset.isMale -> 0
                                        else -> 3
                                    }
                                    if (!exportState.exporting) {
                                        onApplyTransitionToAll(scriptMatch.preferredTransition)
                                    }
                                    Toast.makeText(
                                        context,
                                        "Matched to script: ${scriptMatch.narrationPreset.displayName.substringBefore(" —")} • ${scriptMatch.colorGrade.displayName} • ${scriptMatch.outputFormat.ratioLabel}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.testTag("final_tab_auto_match_script_button")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Auto-Match to Script", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    if (scriptMatch != null) {
                        Text(
                            text = "Script suggestion: ${scriptMatch.narrationPreset.displayName.substringBefore(" —")} (${scriptMatch.detectedLanguage}) • ${scriptMatch.colorGrade.displayName} • ${scriptMatch.preferredTransition.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    Text("Output Aspect Ratio", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutputFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt.displayName) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Master Color Grading LUT", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ColorGradePreset.entries.forEach { grade ->
                            FilterChip(
                                selected = selectedGrade == grade,
                                onClick = { selectedGrade = grade },
                                label = { Text(grade.displayName) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Master Cinematic Editing Effect",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedMasterEffect == null,
                            onClick = { selectedMasterEffect = null },
                            label = { Text("Per-Scene FX") },
                            modifier = Modifier.testTag("final_fx_per_scene")
                        )
                        EditingEffect.entries.forEach { fx ->
                            FilterChip(
                                selected = selectedMasterEffect == fx,
                                onClick = {
                                    selectedMasterEffect = fx
                                    if (!exportState.exporting) onApplyEditingEffectToAll(fx)
                                },
                                label = { Text(fx.displayName) },
                                modifier = Modifier.testTag("final_fx_${fx.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Smooth Transition Blend Duration", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0.40f to "Crisp (0.4s)",
                            0.75f to "Cinema (0.75s)",
                            1.20f to "Slow Dissolve (1.2s)"
                        ).forEach { (sec, label) ->
                            FilterChip(
                                selected = transitionDurationSec == sec,
                                onClick = { transitionDurationSec = sec },
                                label = { Text(label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    StitchToggleRow(
                        label = "Include Free Male AI Voiceover Track (Synced)",
                        checked = includeNarrationAudio,
                        onCheckedChange = { includeNarrationAudio = it }
                    )

                    AnimatedVisibility(visible = includeNarrationAudio) {
                        Column(modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Voiceover Narrator (Free Male Voices)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = { auditionEngine.auditionVoice(selectedVoice) },
                                    modifier = Modifier.testTag("final_tab_audition_voice_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Test Voice", maxLines = 1, softWrap = false)
                                }
                            }
                            Text(
                                text = "Full Automated Voiceover: ${voiceoverSummary.totalWords} words across ${voiceoverSummary.chapterCount} chapters (~${voiceoverSummary.formattedRuntime}) — never clipped or shortened.",
                                style = MaterialTheme.typography.bodySmall,
                                color = VerifiedEmerald
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("English Male", "Hindi Male (हिन्दी)", "Urdu Male (اردو)", "All Voices").forEachIndexed { idx, label ->
                                    FilterChip(
                                        selected = voiceFilterTab == idx,
                                        onClick = { voiceFilterTab = idx },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            val visibleVoices = when (voiceFilterTab) {
                                0 -> NarrationPreset.englishMalePresets
                                1 -> NarrationPreset.hindiMalePresets
                                2 -> NarrationPreset.urduMalePresets
                                else -> NarrationPreset.entries
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                visibleVoices.forEach { preset ->
                                    FilterChip(
                                        selected = selectedVoice == preset,
                                        onClick = { selectedVoice = preset },
                                        label = { Text(preset.displayName) }
                                    )
                                }
                            }
                        }
                    }

                    StitchToggleRow(
                        label = "Opening Cinema Title Slate (3s)",
                        checked = includeIntro,
                        onCheckedChange = { includeIntro = it }
                    )
                    StitchToggleRow(
                        label = "Closing Verified Sources & Credits (3s)",
                        checked = includeOutro,
                        onCheckedChange = { includeOutro = it }
                    )
                    StitchToggleRow(
                        label = "Burn-in Synced Subtitles",
                        checked = burnSubtitles,
                        onCheckedChange = { burnSubtitles = it }
                    )
                    StitchToggleRow(
                        label = "Chapter, Date & Reconstruction Overlays",
                        checked = burnHeaders,
                        onCheckedChange = { burnHeaders = it }
                    )

                    Spacer(Modifier.height(14.dp))

                    if (exportState.exporting) {
                        LinearProgressIndicator(
                            progress = { exportState.progress.coerceIn(0.04f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp)),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = exportState.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Button(
                            onClick = {
                                startStitchWithNotificationCheck {
                                    showInlinePlayer = false
                                    savedMoviesMessage = null
                                    onStitchFinalVideo(connectedScenes, stitchOptions)
                                }
                            },
                            enabled = connectedScenes.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("stitch_final_video_button")
                        ) {
                            Icon(Icons.Filled.MovieCreation, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "MAKE SINGLE VIDEO (${connectedScenes.size} SCENES • $formattedRuntime)",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!exportState.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = exportState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (existingVideo != null) {
                        Spacer(Modifier.height(14.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, VerifiedEmerald.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.CheckCircle, null, tint = VerifiedEmerald, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Final Stitched MP4 Ready (${existingVideo.length() / 1024} KB)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = VerifiedEmerald,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = { showInlinePlayer = !showInlinePlayer },
                                        modifier = Modifier.testTag("toggle_inline_video_player_button")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (showInlinePlayer) "Hide" else "Watch", maxLines = 1, softWrap = false)
                                    }
                                }

                                AnimatedVisibility(visible = showInlinePlayer) {
                                    val aspect = when (selectedFormat) {
                                        OutputFormat.YOUTUBE_16_9 -> 16f / 9f
                                        OutputFormat.SHORTS_9_16 -> 9f / 16f
                                        OutputFormat.SQUARE_1_1 -> 1f
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 10.dp)
                                            .aspectRatio(aspect.coerceAtLeast(0.75f))
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.Black),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AndroidView(
                                            factory = { ctx ->
                                                VideoView(ctx).apply {
                                                    val controller = MediaController(ctx)
                                                    controller.setAnchorView(this)
                                                    setMediaController(controller)
                                                    setVideoPath(existingVideo.absolutePath)
                                                    setOnPreparedListener { mp ->
                                                        mp.isLooping = true
                                                        start()
                                                    }
                                                }
                                            },
                                            update = { view ->
                                                if (!view.isPlaying) {
                                                    view.setVideoPath(existingVideo.absolutePath)
                                                    view.start()
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            savingToMovies = true
                                            scope.launch {
                                                val res = DocumentaryExportEngine.saveVideoToDeviceMovies(
                                                    context = context,
                                                    videoFile = existingVideo,
                                                    projectTitle = project.title
                                                )
                                                savingToMovies = false
                                                res.onSuccess { msg ->
                                                    savedMoviesMessage = msg
                                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(
                                                        context,
                                                        err.localizedMessage ?: "Failed to save video.",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        },
                                        enabled = !savingToMovies,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("save_video_to_movies_button")
                                    ) {
                                        Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (savingToMovies) "Saving..." else "Save to Movies",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { openVideoExternal(context, existingVideo) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("open_external_player_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Player", maxLines = 1, softWrap = false)
                                    }
                                }

                                if (!savedMoviesMessage.isNullOrBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = savedMoviesMessage!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VerifiedEmerald
                                    )
                                }

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { shareExportFile(context, existingVideo, "video/mp4", "Share Final Documentary MP4") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("final_share_mp4_button")
                                    ) {
                                        Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Share MP4", maxLines = 1, softWrap = false)
                                    }
                                    if (readyArtifacts != null) {
                                        OutlinedButton(
                                            onClick = { shareExportFile(context, readyArtifacts.subtitleFile, "text/plain", "Share SRT Subtitles") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Subtitles, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("SRT", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = { shareExportFile(context, readyArtifacts.screenplayFile, "text/plain", "Share Script & Sources") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Script", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

        // 3. INTERACTIVE SCENE CONNECTOR LIST (TOGGLE, REORDER, DURATION & TRANSITION PER SCENE)
        item(key = "scene_connector_section_header") {
            Text(
                text = "SCENE TIMELINE CONNECTOR (${scenes.size} SCENES)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        itemsIndexed(scenes, key = { idx, s -> "stitch_${s.id.ifBlank { idx.toString() }}" }) { idx, scene ->
            val isConnected = scene.id !in excludedSceneIds
            val thumbFile = remember(scene.localImagePath) {
                scene.localImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
            }
            val connectedRank = if (isConnected) connectedScenes.indexOfFirst { it.id == scene.id } + 1 else null

            Surface(
                color = if (isConnected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = if (isConnected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .testTag("stitch_scene_row_${scene.orderIndex}")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = isConnected,
                            enabled = !exportState.exporting && (!isConnected || connectedScenes.size > 1),
                            onCheckedChange = { checked ->
                                excludedSceneIds = if (checked) {
                                    excludedSceneIds - scene.id
                                } else {
                                    excludedSceneIds + scene.id
                                }
                            }
                        )

                        Box(
                            modifier = Modifier
                                .width(72.dp)
                                .height(46.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbFile != null) {
                                AsyncImage(
                                    model = thumbFile,
                                    contentDescription = scene.sceneTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    Icons.Filled.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (connectedRank != null) "CLIP #$connectedRank • ${scene.sceneTitle}" else "EXCLUDED • ${scene.sceneTitle}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isConnected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${scene.chapterTitle} • ${if (thumbFile != null) "Visual Ready" else "Title Slate"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (thumbFile != null) VerifiedEmerald else DisputedAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = { onMoveScene(idx, -1) },
                            enabled = idx > 0 && !exportState.exporting,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.ArrowUpward, "Move scene earlier", modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { onMoveScene(idx, 1) },
                            enabled = idx < scenes.lastIndex && !exportState.exporting,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.ArrowDownward, "Move scene later", modifier = Modifier.size(16.dp))
                        }
                    }

                    if (isConnected) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Duration stepper
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Duration:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val step = if (scene.durationSeconds > 20) 5 else 2
                                IconButton(
                                    onClick = { onUpdateSceneDuration(scene, (scene.durationSeconds - step).coerceAtLeast(4)) },
                                    enabled = scene.durationSeconds > 4 && !exportState.exporting,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.Remove, "Decrease duration", modifier = Modifier.size(15.dp))
                                }
                                Text(
                                    text = "${scene.durationSeconds}s",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { onUpdateSceneDuration(scene, (scene.durationSeconds + step).coerceAtMost(240)) },
                                    enabled = scene.durationSeconds < 240 && !exportState.exporting,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.Add, "Increase duration", modifier = Modifier.size(15.dp))
                                }
                            }

                            // Outgoing smooth transition cycler
                            val mode = scene.transitionMode()
                            val nextMode = TransitionMode.entries[(mode.ordinal + 1) % TransitionMode.entries.size]
                            FilterChip(
                                selected = true,
                                enabled = !exportState.exporting,
                                onClick = { onUpdateTransitionAndMotion(scene, nextMode, scene.cameraMotion()) },
                                label = {
                                    Text(
                                        text = "Next: ${mode.displayName}",
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StitchToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

private fun openVideoExternal(context: Context, file: File) {
    try {
        val uri = DocumentaryExportEngine.getShareUri(context, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Play Final Documentary Video"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No external video player found; use Watch inline player.", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open video player.", Toast.LENGTH_SHORT).show()
    }
}

private fun shareExportFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
    try {
        val uri = DocumentaryExportEngine.getShareUri(context, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No compatible app found to share this file.", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to share exported file.", Toast.LENGTH_SHORT).show()
    }
}
