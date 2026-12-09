package com.example.ui.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.DocumentaryAiService
import com.example.ai.ScriptAutoSuggestEngine
import com.example.ai.ScriptVoiceoverAutomationEngine
import com.example.media.SceneImageEditSpec
import com.example.model.CameraMotion
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.EditingEffect
import com.example.model.TransitionMode
import com.example.service.GeminiImageStudioUiState
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.DisputedAmber
import com.example.ui.theme.DisputedContainer
import com.example.ui.theme.DocumentaryCrimson
import com.example.ui.theme.FuturisticGlassCard
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.viewmodel.StoryboardCreatorUiState
import java.io.File

private data class SceneImageEditorTarget(
    val scene: DocumentaryScene,
    val sourceUri: Uri?,
    val sourceFilePath: String?
)

@Composable
fun StoryboardTabContent(
    project: DocumentaryProject,
    scenes: List<DocumentaryScene>,
    storyboardCreatorState: StoryboardCreatorUiState,
    geminiImageState: GeminiImageStudioUiState,
    busySceneIds: Set<String>,
    sceneErrors: Map<String, String>,
    onSyncFullScriptVoiceover: () -> Unit,
    onBuildStoryboardFromScript: (String, Int, TransitionMode?, Boolean) -> Unit,
    onGenerateMissingFrames: () -> Unit,
    onCancelStoryboardCreator: () -> Unit,
    onDismissStoryboardError: () -> Unit,
    onUpdateTransitionMotionEffect: (DocumentaryScene, TransitionMode, CameraMotion, EditingEffect) -> Unit,
    onGenerateGeminiChapterShortcut: (String) -> Unit,
    onGenerateGeminiAllChaptersShortcut: () -> Unit,
    onOpenGeminiStudioForScene: (Int) -> Unit,
    onCancelGeminiTask: () -> Unit,
    onMoveScene: (Int, Int) -> Unit,
    onDeleteScene: (DocumentaryScene) -> Unit,
    onRegenerateVisual: (DocumentaryScene) -> Unit,
    onSaveCustomSceneImage: (DocumentaryScene, Uri?, String?, SceneImageEditSpec, Boolean, () -> Unit) -> Unit,
    onReviseWithAi: (DocumentaryScene, String, Boolean) -> Unit,
    onSaveManualEdit: (DocumentaryScene, String, String, String, String, String, Boolean) -> Unit
) {
    var editingScene by remember { mutableStateOf<DocumentaryScene?>(null) }
    var transitionEditScene by remember { mutableStateOf<DocumentaryScene?>(null) }
    var imageEditorTarget by remember { mutableStateOf<SceneImageEditorTarget?>(null) }
    var pendingUploadScene by remember { mutableStateOf<DocumentaryScene?>(null) }
    var creatorExpanded by remember { mutableStateOf(false) }

    val scenePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = pendingUploadScene
        pendingUploadScene = null
        if (uri != null && target != null) {
            imageEditorTarget = SceneImageEditorTarget(
                scene = target,
                sourceUri = uri,
                sourceFilePath = null
            )
        }
    }

    val defaultScript = remember(project.id, project.userTranscript, scenes.size) {
        project.userTranscript.ifBlank {
            scenes.joinToString("\n\n") { "[${it.chapterTitle}] ${it.narrationText}" }
        }
    }
    var scriptInput by remember(project.id) { mutableStateOf(defaultScript) }
    val scriptMatch = remember(project.topic, scriptInput) {
        ScriptAutoSuggestEngine.analyzeInstant(project.topic, scriptInput)
    }
    var targetFrames by remember(project.id, project.durationMinutes) {
        mutableIntStateOf(
            ScriptAutoSuggestEngine.analyzeInstant(project.topic, defaultScript)?.recommendedFrameCount
                ?: DocumentaryAiService.computeTargetStoryboardPlan(project.durationMinutes, defaultScript).frameCount
        )
    }
    var selectedTransition by remember(project.id) {
        mutableStateOf<TransitionMode?>(
            ScriptAutoSuggestEngine.analyzeInstant(project.topic, defaultScript)?.preferredTransition
        )
    }
    var autoRenderAll by remember { mutableStateOf(true) }

    val renderedCount = remember(scenes) {
        scenes.count { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
    }
    val missingCount = (scenes.size - renderedCount).coerceAtLeast(0)
    val voiceoverSummary = remember(scenes, project.narrationPreset) {
        ScriptVoiceoverAutomationEngine.computeVoiceoverSummary(scenes, project.narrationEnum())
    }
    val totalVideoSeconds = remember(scenes) { scenes.sumOf { it.durationSeconds.coerceIn(4, 300) } }
    val formattedVideoDuration = remember(totalVideoSeconds) {
        if (totalVideoSeconds >= 60) {
            val mins = totalVideoSeconds / 60
            val secs = totalVideoSeconds % 60
            if (secs == 0) "~${mins}m Video" else "~${mins}m ${secs}s Video"
        } else {
            "~${totalVideoSeconds}s Video"
        }
    }

    val chapterGroups = remember(scenes) {
        scenes.groupBy { it.chapterTitle.ifBlank { "Chapter 1" } }
            .entries
            .map { (title, chScenes) ->
                val ready = chScenes.count { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
                Triple(title, chScenes.size, ready)
            }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 0. GEMINI PER-CHAPTER IMAGE CREATION & AUTO-APPLY SHORTCUT CARD
        if (chapterGroups.isNotEmpty()) {
            item(key = "gemini_chapter_shortcuts_panel") {
                FuturisticGlassCard(
                    accentCyan = true,
                    cornerRadius = 20.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier.testTag("gemini_chapter_shortcut_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GEMINI CHAPTER ART SHORTCUT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "1-tap Gemini image creation & auto-apply per chapter from your script",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (geminiImageState.batchRunning || geminiImageState.generating) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = {
                                if (geminiImageState.batchRunning) geminiImageState.batchProgress.coerceIn(0.05f, 1f)
                                else 0.55f
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = geminiImageState.statusText.ifBlank { "Generating chapter visuals with Gemini..." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onCancelGeminiTask) {
                                Text("Cancel", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            chapterGroups.forEachIndexed { chIdx, (chapterTitle, totalInCh, readyInCh) ->
                                val allReady = readyInCh >= totalInCh
                                Surface(
                                    color = if (allReady) VerifiedContainer.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .border(
                                            1.dp,
                                            if (allReady) VerifiedEmerald.copy(alpha = 0.55f)
                                            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onGenerateGeminiChapterShortcut(chapterTitle) }
                                        .testTag("shortcut_gemini_chapter_$chIdx")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (allReady) Icons.Filled.CheckCircle else Icons.Filled.AutoAwesome,
                                            contentDescription = "Generate Gemini art for $chapterTitle",
                                            tint = if (allReady) VerifiedEmerald else MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Column {
                                            Text(
                                                text = chapterTitle,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (allReady) "$readyInCh/$totalInCh ready • Tap to refresh" else "$readyInCh/$totalInCh • Tap to create & apply",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (allReady) VerifiedEmerald else MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onGenerateGeminiAllChaptersShortcut,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("shortcut_gemini_all_chapters_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "CREATE & APPLY ALL ${chapterGroups.size} CHAPTERS (GEMINI)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // AI SCRIPT-TO-STORYBOARD CREATOR PANEL
        item(key = "ai_storyboard_creator_panel") {
            FuturisticGlassCard(
                cornerRadius = 18.dp,
                contentPadding = 14.dp,
                modifier = Modifier.testTag("ai_storyboard_creator_card")
            ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BurstMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI STORYBOARD CREATOR",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${scenes.size} Unique Frames • $renderedCount Rendered • $formattedVideoDuration",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                if (scriptInput.isBlank()) scriptInput = defaultScript
                                creatorExpanded = !creatorExpanded
                            },
                            modifier = Modifier.testTag("toggle_storyboard_creator_button")
                        ) {
                            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (creatorExpanded) "Hide" else "Script Studio",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (storyboardCreatorState.running) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { storyboardCreatorState.progress.coerceIn(0.04f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = storyboardCreatorState.statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onCancelStoryboardCreator) {
                                Text("Cancel", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else if (storyboardCreatorState.statusText.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = storyboardCreatorState.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = VerifiedEmerald
                        )
                    }

                    if (!storyboardCreatorState.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = CrimsonContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = storyboardCreatorState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DocumentaryCrimson,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onDismissStoryboardError) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }

                    // Automated Full-Length Chapter Voiceover Status + 1-Tap Re-Sync
                    if (scenes.isNotEmpty() && !storyboardCreatorState.running) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = VerifiedEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "AUTO FULL-LENGTH VOICEOVER (${voiceoverSummary.formattedRuntime})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = VerifiedEmerald
                                    )
                                    Text(
                                        text = "${voiceoverSummary.totalWords} words • ${voiceoverSummary.chapterCount} chapters • ${project.narrationEnum().displayName.substringBefore(" —")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = onSyncFullScriptVoiceover,
                                    modifier = Modifier.testTag("auto_sync_full_script_voiceover_button")
                                ) {
                                    Text("Auto-Sync", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    if (missingCount > 0 && !storyboardCreatorState.running) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onGenerateMissingFrames,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("generate_missing_frames_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate All $missingCount Missing Unique Frames")
                        }
                    }

                    AnimatedVisibility(visible = creatorExpanded) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Text(
                                text = "Paste or edit your full documentary script below. AI breaks it beat-by-beat into unique non-repeating video frames with varied camera motion and smooth transitions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = scriptInput,
                                onValueChange = { scriptInput = it },
                                label = { Text("Full Documentary Script") },
                                placeholder = { Text("Paste full narration script or edit existing script...") },
                                minLines = 4,
                                maxLines = 8,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("storyboard_script_input")
                            )

                            Spacer(Modifier.height(10.dp))
                            if (scriptMatch != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Auto-Suggested for Script: ${scriptMatch.recommendedFrameCount} Frames (~${scriptMatch.durationMinutes}m)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = "${scriptMatch.detectedLanguage} • ${scriptMatch.preferredTransition.displayName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                targetFrames = scriptMatch.recommendedFrameCount
                                                selectedTransition = scriptMatch.preferredTransition
                                            },
                                            modifier = Modifier.testTag("storyboard_apply_script_match_button")
                                        ) {
                                            Text("Auto-Match", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            Text(
                                text = "FULL-LENGTH FRAME COUNT (ZERO REPEATED IMAGES)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val frameChoices = remember(scriptMatch?.recommendedFrameCount) {
                                (listOf(6, 8, 12, 16, 20, 24, 28, 36) + listOfNotNull(scriptMatch?.recommendedFrameCount))
                                    .distinct()
                                    .sorted()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                frameChoices.forEach { count ->
                                    FilterChip(
                                        selected = targetFrames == count,
                                        onClick = { targetFrames = count },
                                        label = { Text("$count Frames") }
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "SMOOTH TRANSITION PRESET",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedTransition == null,
                                    onClick = { selectedTransition = null },
                                    label = { Text("Auto Cinema Mix") }
                                )
                                TransitionMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = selectedTransition == mode,
                                        onClick = { selectedTransition = mode },
                                        label = { Text(mode.displayName) }
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = autoRenderAll,
                                    onCheckedChange = { autoRenderAll = it }
                                )
                                Text(
                                    text = "Auto-generate unique AI artwork for every frame",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onBuildStoryboardFromScript(
                                        scriptInput,
                                        targetFrames,
                                        selectedTransition,
                                        autoRenderAll
                                    )
                                },
                                enabled = !storyboardCreatorState.running && scriptInput.trim().length >= 20,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("build_full_storyboard_button")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "CREATE $targetFrames-FRAME AI STORYBOARD",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

        itemsIndexed(scenes, key = { idx, s -> s.id.ifBlank { "idx_$idx" } }) { idx, scene ->
            val isBusy = scene.id in busySceneIds
            val errorMsg = sceneErrors[scene.id]
            val imageFile = remember(scene.localImagePath) {
                scene.localImagePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
            }

            FuturisticGlassCard(
                cornerRadius = 18.dp,
                contentPadding = 14.dp,
                modifier = Modifier.testTag("scene_card_${scene.orderIndex}")
            ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "FRAME ${idx + 1} • ${scene.chapterTitle.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = if (scene.reconstructionLabeled) "RECONSTRUCTION" else scene.factStatus,
                            color = if (scene.factStatus == "DISPUTED") DisputedAmber else VerifiedEmerald,
                            container = if (scene.factStatus == "DISPUTED") DisputedContainer else VerifiedContainer
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = scene.sceneTitle,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onMoveScene(idx, -1) },
                            enabled = idx > 0 && !storyboardCreatorState.running,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.ArrowUpward, "Move frame up", modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { onMoveScene(idx, 1) },
                            enabled = idx < scenes.lastIndex && !storyboardCreatorState.running,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.ArrowDownward, "Move frame down", modifier = Modifier.size(16.dp))
                        }
                        IconButton(
                            onClick = { onDeleteScene(scene) },
                            enabled = scenes.size > 1 && !storyboardCreatorState.running,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Filled.DeleteOutline, "Delete frame", modifier = Modifier.size(16.dp))
                        }
                    }

                    val meta = listOf(scene.dateLabel, scene.locationLabel, "${scene.durationSeconds}s")
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    if (meta.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Transition, Camera Motion & Cinematic Editing Effect Pill Bar
                    Spacer(Modifier.height(6.dp))
                    val activeFx = scene.editingEffect()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MovieFilter,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = buildString {
                                append("${scene.transitionMode().displayName} • ${scene.cameraMotion().displayName}")
                                if (activeFx != EditingEffect.NONE) {
                                    append(" • FX: ${activeFx.displayName}")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { transitionEditScene = scene },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("scene_motion_fx_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Motion & FX", maxLines = 1, softWrap = false)
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Generated Historical Visual Preview or Transparent Loading / Error State
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isBusy -> {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "Generating unique AI frame (30–60s)...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            imageFile != null -> {
                                AsyncImage(
                                    model = imageFile,
                                    contentDescription = scene.sceneTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(16.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = errorMsg ?: "No historical visual generated yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (errorMsg != null) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (errorMsg != null && imageFile != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "NARRATION (${scene.visualStyleEnum().displayName})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(scene.narrationText, style = MaterialTheme.typography.bodyMedium)

                    if (scene.citationRef.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Citation: ${scene.citationRef}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (scene.disputedNote.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Disputed Account Note: ${scene.disputedNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DisputedAmber
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pendingUploadScene = scene
                                scenePhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("upload_scene_image_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Upload Photo", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = {
                                imageEditorTarget = SceneImageEditorTarget(
                                    scene = scene,
                                    sourceUri = null,
                                    sourceFilePath = imageFile?.absolutePath
                                )
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("edit_scene_image_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (imageFile != null) "Edit Image" else "Image Studio",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingScene = scene },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("revise_scene_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.Edit, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Revise", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onOpenGeminiStudioForScene(idx) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_gemini_scene_shortcut_${scene.orderIndex}")
                        ) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Gemini", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { onRegenerateVisual(scene) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.1f)
                                .testTag("regen_visual_button_${scene.orderIndex}")
                        ) {
                            Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (imageFile == null) "Generate" else "Regen AI",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

    editingScene?.let { scene ->
        SceneRevisionDialog(
            scene = scene,
            onDismiss = { editingScene = null },
            onAiRevise = { note, regenVisual ->
                onReviseWithAi(scene, note, regenVisual)
                editingScene = null
            },
            onManualSave = { title, narration, visualPrompt, date, loc, recLabel ->
                onSaveManualEdit(scene, title, narration, visualPrompt, date, loc, recLabel)
                editingScene = null
            }
        )
    }

    transitionEditScene?.let { scene ->
        TransitionMotionEffectDialog(
            scene = scene,
            onDismiss = { transitionEditScene = null },
            onSave = { transition, motion, effect ->
                onUpdateTransitionMotionEffect(scene, transition, motion, effect)
                transitionEditScene = null
            }
        )
    }

    imageEditorTarget?.let { target ->
        SceneImageEditorDialog(
            scene = target.scene,
            defaultFormat = project.outputFormatEnum(),
            initialSourceUri = target.sourceUri,
            initialSourceFilePath = target.sourceFilePath,
            isSaving = target.scene.id in busySceneIds,
            onDismiss = { imageEditorTarget = null },
            onSave = { sourceUri, sourceFilePath, editSpec, keepRecLabel ->
                onSaveCustomSceneImage(
                    target.scene,
                    sourceUri,
                    sourceFilePath,
                    editSpec,
                    keepRecLabel
                ) {
                    imageEditorTarget = null
                }
            }
        )
    }
}

@Composable
private fun TransitionMotionEffectDialog(
    scene: DocumentaryScene,
    onDismiss: () -> Unit,
    onSave: (TransitionMode, CameraMotion, EditingEffect) -> Unit
) {
    var selectedTransition by remember(scene.id) { mutableStateOf(scene.transitionMode()) }
    var selectedMotion by remember(scene.id) { mutableStateOf(scene.cameraMotion()) }
    var selectedEffect by remember(scene.id) { mutableStateOf(scene.editingEffect()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transition, Camera & Editing FX") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Cinematic Editing Effect (Live & MP4 Export)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
                EditingEffect.entries.forEach { fx ->
                    FilterChip(
                        selected = selectedEffect == fx,
                        onClick = { selectedEffect = fx },
                        label = { Text("${fx.displayName} — ${fx.description}") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("Transition into Next Frame", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                TransitionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedTransition == mode,
                        onClick = { selectedTransition = mode },
                        label = { Text(mode.displayName) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("Frame Camera Motion", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                CameraMotion.entries.forEach { motion ->
                    FilterChip(
                        selected = selectedMotion == motion,
                        onClick = { selectedMotion = motion },
                        label = { Text(motion.displayName) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedTransition, selectedMotion, selectedEffect) }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SceneRevisionDialog(
    scene: DocumentaryScene,
    onDismiss: () -> Unit,
    onAiRevise: (String, Boolean) -> Unit,
    onManualSave: (String, String, String, String, String, Boolean) -> Unit
) {
    var aiMode by remember { mutableStateOf(true) }
    var directorNote by remember { mutableStateOf("") }
    var regenVisual by remember { mutableStateOf(true) }

    var title by remember { mutableStateOf(scene.sceneTitle) }
    var narration by remember { mutableStateOf(scene.narrationText) }
    var visualPrompt by remember { mutableStateOf(scene.visualPrompt) }
    var dateLabel by remember { mutableStateOf(scene.dateLabel) }
    var locationLabel by remember { mutableStateOf(scene.locationLabel) }
    var reconstructionLabeled by remember { mutableStateOf(scene.reconstructionLabeled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Revise Scene ${scene.orderIndex + 1}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { aiMode = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("AI Revision", fontWeight = if (aiMode) FontWeight.Bold else FontWeight.Normal)
                    }
                    OutlinedButton(
                        onClick = { aiMode = false },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Manual Edit", fontWeight = if (!aiMode) FontWeight.Bold else FontWeight.Normal)
                    }
                }

                if (aiMode) {
                    OutlinedTextField(
                        value = directorNote,
                        onValueChange = { directorNote = it },
                        label = { Text("Director Revision Note") },
                        placeholder = { Text("e.g., Switch visual to an animated map and cite primary chronicle") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = regenVisual, onCheckedChange = { regenVisual = it })
                        Text("Also regenerate historical visual", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Scene Title") }, singleLine = true)
                    OutlinedTextField(value = dateLabel, onValueChange = { dateLabel = it }, label = { Text("Date Label") }, singleLine = true)
                    OutlinedTextField(value = locationLabel, onValueChange = { locationLabel = it }, label = { Text("Location") }, singleLine = true)
                    OutlinedTextField(value = narration, onValueChange = { narration = it }, label = { Text("Narration") }, minLines = 3, maxLines = 5)
                    OutlinedTextField(value = visualPrompt, onValueChange = { visualPrompt = it }, label = { Text("Visual Prompt") }, minLines = 2, maxLines = 4)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = reconstructionLabeled, onCheckedChange = { reconstructionLabeled = it })
                        Text("Label as AI Historical Reconstruction", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (aiMode) {
                        if (directorNote.isNotBlank()) onAiRevise(directorNote, regenVisual)
                    } else {
                        onManualSave(title, narration, visualPrompt, dateLabel, locationLabel, reconstructionLabeled)
                    }
                }
            ) {
                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (aiMode) "Apply AI Revision" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ResearchSourcesTabContent(project: DocumentaryProject) {
    val sources = remember(project.sources) { project.parsedSources() }
    val timeline = remember(project.timelineEvents) { project.parsedTimeline() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            InfoBlockCard(title = "Verified Research Synthesis", icon = Icons.AutoMirrored.Filled.MenuBook) {
                Text(
                    text = project.researchSummary.ifBlank { "No research summary recorded." },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (project.establishedFacts.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Established Historical Consensus", icon = Icons.Filled.CheckCircle) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        project.establishedFacts.forEach { fact ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text("• ", color = VerifiedEmerald, fontWeight = FontWeight.Bold)
                                Text(fact, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        if (project.disputedAccounts.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Disputed Accounts & Scholarly Debates", icon = Icons.Filled.WarningAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        project.disputedAccounts.forEach { item ->
                            Surface(
                                color = DisputedContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DisputedAmber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (timeline.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Chronological Timeline", icon = Icons.Filled.Timeline) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        timeline.forEach { ev ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "${ev.dateLabel}  •  ${ev.location}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        ev.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (project.pronunciationGuide.isNotEmpty()) {
            item {
                InfoBlockCard(title = "Historical Name Pronunciation Guide", icon = Icons.Filled.RecordVoiceOver) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        project.pronunciationGuide.forEach { entry ->
                            Text("• $entry", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        item {
            InfoBlockCard(title = "Citations & Bibliography (${sources.size})", icon = Icons.AutoMirrored.Filled.MenuBook) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEachIndexed { idx, src ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${idx + 1}. ${src.title}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${src.authorOrOrigin} (${src.year}) • ${src.reliability}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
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
fun QualityControlTabContent(
    project: DocumentaryProject,
    qcRunning: Boolean,
    onRerunAudit: () -> Unit
) {
    val checks = remember(project.qcChecks) { project.parsedQcChecks() }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PRE-RENDER QUALITY CONTROL",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (project.qcScore > 0) "Audit Score: ${project.qcScore} / 100" else "Audit Pending",
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                        Button(
                            onClick = onRerunAudit,
                            enabled = !qcRunning,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("rerun_qc_audit_button")
                        ) {
                            if (qcRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Filled.FactCheck, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Re-run QC")
                            }
                        }
                    }
                    if (project.qcSummary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = project.qcSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(checks) { item ->
            val (fg, bg, icon) = when (item.status.uppercase()) {
                "PASS" -> Triple(VerifiedEmerald, VerifiedContainer, Icons.Filled.CheckCircle)
                "WARNING" -> Triple(DisputedAmber, DisputedContainer, Icons.Filled.WarningAmber)
                else -> Triple(DocumentaryCrimson, CrimsonContainer, Icons.Filled.ErrorOutline)
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(icon, contentDescription = item.status, tint = fg, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.category, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(label = item.status.uppercase(), color = fg, container = bg)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBlockCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    FuturisticGlassCard(
        cornerRadius = 18.dp,
        contentPadding = 15.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun StatusPill(label: String, color: Color, container: Color) {
    Surface(color = container, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
