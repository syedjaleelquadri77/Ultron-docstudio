package com.example.ui.workspace

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.GeminiAccountPrefs
import com.example.ai.GeminiImageModelOption
import com.example.media.DocumentaryAudioEngine
import com.example.media.DocumentaryExportEngine
import com.example.media.SceneImageEditSpec
import com.example.media.VideoStitchOptions
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.EditingEffect
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.SoundscapePreset
import com.example.model.TransitionMode
import com.example.service.GeminiImageStudioUiState
import com.example.ui.theme.AiEngineConnectionDialog
import com.example.ui.theme.FuturisticGlassCard
import com.example.ui.theme.FuturisticStatusChip
import com.example.ui.theme.FuturisticStudioBackdrop
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.viewmodel.ExportUiState
import com.example.viewmodel.StoryboardCreatorUiState
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentaryWorkspaceScreen(
    project: DocumentaryProject?,
    scenes: List<DocumentaryScene>,
    userEmail: String,
    snackbarHostState: SnackbarHostState,
    storyboardCreatorState: StoryboardCreatorUiState,
    geminiImageState: GeminiImageStudioUiState,
    busySceneIds: Set<String>,
    sceneErrors: Map<String, String>,
    qcRunning: Boolean,
    exportState: ExportUiState,
    onBack: () -> Unit,
    onSwitchGoogleAccount: () -> Unit,
    onUpdateSettings: (ColorGradePreset?, SoundscapePreset?, NarrationPreset?) -> Unit,
    onSyncFullScriptVoiceover: () -> Unit,
    onExportDocumentary: () -> Unit,
    onStitchFinalVideo: (List<DocumentaryScene>, VideoStitchOptions) -> Unit,
    onUpdateSceneDuration: (DocumentaryScene, Int) -> Unit,
    onApplyTransitionToAll: (TransitionMode) -> Unit,
    onApplyEditingEffectToAll: (EditingEffect) -> Unit,
    onBuildStoryboardFromScript: (String, Int, TransitionMode?, Boolean) -> Unit,
    onGenerateMissingFrames: () -> Unit,
    onCancelStoryboardCreator: () -> Unit,
    onDismissStoryboardError: () -> Unit,
    onDraftGeminiPrompt: (DocumentaryScene?, String, HistoricalVisualStyle, (String) -> Unit) -> Unit,
    onGenerateGeminiImage: (String, HistoricalVisualStyle, OutputFormat, GeminiImageModelOption) -> Unit,
    onApplyGeminiImageToScene: (DocumentaryScene, String) -> Unit,
    onBatchGenerateMissingWithGemini: (GeminiImageModelOption, OutputFormat) -> Unit,
    onGenerateGeminiChapterShortcut: (String, GeminiImageModelOption, OutputFormat) -> Unit,
    onGenerateGeminiAllChaptersShortcut: (GeminiImageModelOption, OutputFormat) -> Unit,
    onCancelGeminiTask: () -> Unit,
    onDismissGeminiError: () -> Unit,
    onUpdateTransitionAndMotion: (DocumentaryScene, TransitionMode, CameraMotion) -> Unit,
    onUpdateTransitionMotionEffect: (DocumentaryScene, TransitionMode, CameraMotion, EditingEffect) -> Unit,
    onMoveScene: (Int, Int) -> Unit,
    onDeleteScene: (DocumentaryScene) -> Unit,
    onRegenerateVisual: (DocumentaryScene) -> Unit,
    onSaveCustomSceneImage: (DocumentaryScene, Uri?, String?, SceneImageEditSpec, Boolean, () -> Unit) -> Unit,
    onReviseWithAi: (DocumentaryScene, String, Boolean) -> Unit,
    onSaveManualEdit: (DocumentaryScene, String, String, String, String, String, Boolean) -> Unit,
    onRerunQcAudit: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var geminiTargetSceneIndex by remember { mutableIntStateOf(0) }
    var showAiEngineDialog by remember { mutableStateOf(false) }
    var hasPersonalKey by remember(context) { mutableStateOf(GeminiAccountPrefs.hasPersonalApiKey(context)) }

    val tabs = listOf(
        "Cinema Preview",
        "Storyboard (${scenes.size})",
        "Gemini Images",
        "Research & Sources",
        "Quality Control",
        "Final Video"
    )

    FuturisticStudioBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = project?.title ?: "Loading Production...",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (project != null) {
                                Text(
                                    text = "${project.categoryEnum().displayName} • ${project.outputFormatEnum().ratioLabel} • ${project.durationMinutes}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("workspace_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Studio")
                        }
                    },
                    actions = {
                        FuturisticStatusChip(
                            label = if (hasPersonalKey) "Gemini Key" else "AI Logic",
                            accentColor = if (hasPersonalKey) VerifiedEmerald else MaterialTheme.colorScheme.secondary,
                            containerColor = if (hasPersonalKey) VerifiedContainer else MaterialTheme.colorScheme.secondaryContainer,
                            onClick = { showAiEngineDialog = true },
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .testTag("workspace_ai_engine_chip")
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.88f)
                    )
                )
            }
        ) { innerPadding ->
            if (project == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    ScrollableTabRow(
                        selectedTabIndex = selectedTab,
                        edgePadding = 12.dp,
                        containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                        contentColor = MaterialTheme.colorScheme.secondary
                    ) {
                        tabs.forEachIndexed { idx, label ->
                            Tab(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                text = { Text(label, style = MaterialTheme.typography.labelLarge) },
                                modifier = Modifier.testTag("workspace_tab_$idx")
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 800.dp)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        when (selectedTab) {
                            0 -> CinemaAndExportTab(
                                project = project,
                                scenes = scenes,
                                exportState = exportState,
                                onUpdateSettings = onUpdateSettings,
                                onApplyEditingEffectToAll = onApplyEditingEffectToAll,
                                onOpenGeminiStudioTab = { selectedTab = 2 },
                                onGenerateGeminiAllChaptersShortcut = {
                                    onGenerateGeminiAllChaptersShortcut(
                                        GeminiAccountPrefs.getPreferredImageModel(context),
                                        project.outputFormatEnum()
                                    )
                                },
                                onExportDocumentary = onExportDocumentary,
                                onOpenFinalVideoTab = { selectedTab = 5 }
                            )
                            1 -> StoryboardTabContent(
                                project = project,
                                scenes = scenes,
                                storyboardCreatorState = storyboardCreatorState,
                                geminiImageState = geminiImageState,
                                busySceneIds = busySceneIds,
                                sceneErrors = sceneErrors,
                                onSyncFullScriptVoiceover = onSyncFullScriptVoiceover,
                                onBuildStoryboardFromScript = onBuildStoryboardFromScript,
                                onGenerateMissingFrames = onGenerateMissingFrames,
                                onCancelStoryboardCreator = onCancelStoryboardCreator,
                                onDismissStoryboardError = onDismissStoryboardError,
                                onUpdateTransitionMotionEffect = onUpdateTransitionMotionEffect,
                                onGenerateGeminiChapterShortcut = { chapterTitle ->
                                    onGenerateGeminiChapterShortcut(
                                        chapterTitle,
                                        GeminiAccountPrefs.getPreferredImageModel(context),
                                        project.outputFormatEnum()
                                    )
                                },
                                onGenerateGeminiAllChaptersShortcut = {
                                    onGenerateGeminiAllChaptersShortcut(
                                        GeminiAccountPrefs.getPreferredImageModel(context),
                                        project.outputFormatEnum()
                                    )
                                },
                                onOpenGeminiStudioForScene = { sceneIdx ->
                                    geminiTargetSceneIndex = sceneIdx
                                    selectedTab = 2
                                },
                                onCancelGeminiTask = onCancelGeminiTask,
                                onMoveScene = onMoveScene,
                                onDeleteScene = onDeleteScene,
                                onRegenerateVisual = onRegenerateVisual,
                                onSaveCustomSceneImage = onSaveCustomSceneImage,
                                onReviseWithAi = onReviseWithAi,
                                onSaveManualEdit = onSaveManualEdit
                            )
                            2 -> GeminiImageStudioTab(
                                project = project,
                                scenes = scenes,
                                userEmail = userEmail,
                                geminiState = geminiImageState,
                                initialSceneIndex = geminiTargetSceneIndex,
                                onSwitchGoogleAccount = onSwitchGoogleAccount,
                                onDraftPromptFromScript = onDraftGeminiPrompt,
                                onGenerateGeminiImage = onGenerateGeminiImage,
                                onApplyImageToScene = onApplyGeminiImageToScene,
                                onBatchGenerateMissingWithGemini = onBatchGenerateMissingWithGemini,
                                onGenerateGeminiChapterShortcut = onGenerateGeminiChapterShortcut,
                                onGenerateGeminiAllChaptersShortcut = onGenerateGeminiAllChaptersShortcut,
                                onCancelGeminiTask = onCancelGeminiTask,
                                onDismissGeminiError = onDismissGeminiError
                            )
                            3 -> ResearchSourcesTabContent(project = project)
                            4 -> QualityControlTabContent(
                                project = project,
                                qcRunning = qcRunning,
                                onRerunAudit = onRerunQcAudit
                            )
                            5 -> FinalVideoAssemblyTab(
                                project = project,
                                scenes = scenes,
                                exportState = exportState,
                                onMoveScene = onMoveScene,
                                onUpdateSceneDuration = onUpdateSceneDuration,
                                onUpdateTransitionAndMotion = onUpdateTransitionAndMotion,
                                onApplyTransitionToAll = onApplyTransitionToAll,
                                onApplyEditingEffectToAll = onApplyEditingEffectToAll,
                                onStitchFinalVideo = onStitchFinalVideo
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAiEngineDialog) {
        AiEngineConnectionDialog(
            userEmail = userEmail,
            onDismiss = { showAiEngineDialog = false },
            onKeyUpdated = { connected -> hasPersonalKey = connected },
            onSwitchGoogleAccount = onSwitchGoogleAccount
        )
    }
}

@Composable
private fun CinemaAndExportTab(
    project: DocumentaryProject,
    scenes: List<DocumentaryScene>,
    exportState: ExportUiState,
    onUpdateSettings: (ColorGradePreset?, SoundscapePreset?, NarrationPreset?) -> Unit,
    onApplyEditingEffectToAll: (EditingEffect) -> Unit,
    onOpenGeminiStudioTab: () -> Unit,
    onGenerateGeminiAllChaptersShortcut: () -> Unit,
    onExportDocumentary: () -> Unit,
    onOpenFinalVideoTab: () -> Unit
) {
    val context = LocalContext.current
    val voiceAudition = remember(context) { DocumentaryAudioEngine(context) }
    DisposableEffect(voiceAudition) {
        onDispose { voiceAudition.release() }
    }

    val uniformEditingEffect = remember(scenes) {
        val first = scenes.firstOrNull()?.editingEffect()
        if (first != null && scenes.all { it.editingEffect() == first }) first else null
    }
    val chapterCount = remember(scenes) {
        scenes.map { it.chapterTitle.ifBlank { "Chapter 1" } }.distinct().size
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            CinemaPreviewPlayer(project = project, scenes = scenes)
        }

        // QUICK SHORTCUT: GEMINI CHAPTER VISUALS
        if (scenes.isNotEmpty()) {
            item {
                FuturisticGlassCard(accentCyan = true, cornerRadius = 18.dp, contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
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
                                text = "Generate & apply script-matched Gemini images across all $chapterCount chapters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenGeminiStudioTab,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Chapter Studio", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = onGenerateGeminiAllChaptersShortcut,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .testTag("cinema_tab_gemini_all_chapters_shortcut")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Apply All Chapters", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // LIVE POST-PRODUCTION SUITE CONTROLS (LUT, EDITING EFFECTS, VOICE & SCORE)
        item {
            FuturisticGlassCard(cornerRadius = 18.dp, contentPadding = 15.dp) {
                Text(
                    text = "LIVE POST-PRODUCTION GRADING, EFFECTS & AUDIO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))

                Row(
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
                        text = "Cinematic Editing Effects (Live & Export)",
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
                    EditingEffect.entries.forEach { fx ->
                        FilterChip(
                            selected = uniformEditingEffect == fx,
                            onClick = { onApplyEditingEffectToAll(fx) },
                            label = { Text(fx.displayName) },
                            modifier = Modifier.testTag("cinema_fx_${fx.name.lowercase()}")
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("Color Grading LUT", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorGradePreset.entries.forEach { grade ->
                        FilterChip(
                            selected = project.colorGradeEnum() == grade,
                            onClick = { onUpdateSettings(grade, null, null) },
                            label = { Text(grade.displayName) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Narration Voice Preset (Free Urdu Jaleel, Hindi & English Male)", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = { voiceAudition.auditionVoice(project.narrationEnum()) },
                        modifier = Modifier.testTag("workspace_audition_voice_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Test Voice", maxLines = 1, softWrap = false)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NarrationPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = project.narrationEnum() == preset,
                            onClick = { onUpdateSettings(null, null, preset) },
                            label = { Text(preset.displayName) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("Ambient Score & Sound Design", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SoundscapePreset.entries.forEach { sc ->
                        FilterChip(
                            selected = project.soundscapeEnum() == sc,
                            onClick = { onUpdateSettings(null, sc, null) },
                            label = { Text(sc.displayName) }
                        )
                    }
                }
            }
        }

        // RENDER & EXPORT FINAL DOCUMENTARY PACKAGE
        item {
            FuturisticGlassCard(cornerRadius = 18.dp, contentPadding = 16.dp) {
                Text(
                    text = "FINAL VIDEO RENDER & EXPORT PACKAGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Renders an edited H.264 MP4 with opening title slate, Ken Burns motion, color grade LUT, cinematic editing effects, reconstruction badges, burned-in subtitles, and closing sources roll, plus .SRT & Screenplay files.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                    if (exportState.exporting) {
                        LinearProgressIndicator(
                            progress = { exportState.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = exportState.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Button(
                            onClick = onOpenFinalVideoTab,
                            enabled = scenes.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("open_final_video_tab_button")
                        ) {
                            Icon(Icons.Filled.MovieCreation, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "OPEN FINAL VIDEO CONNECTOR (${scenes.size} SCENES)",
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onExportDocumentary,
                            enabled = scenes.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("render_export_mp4_button")
                        ) {
                            Text("Quick Stitch All Scenes (${project.outputFormatEnum().ratioLabel})")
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

                    val readyArtifacts = exportState.artifacts
                    val existingVideo = remember(project.exportedVideoPath, readyArtifacts) {
                        readyArtifacts?.videoFile ?: project.exportedVideoPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                    }

                    if (readyArtifacts != null || existingVideo != null) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (existingVideo != null) {
                                OutlinedButton(
                                    onClick = { shareFile(context, existingVideo, "video/mp4", "Share Documentary MP4") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("share_mp4_button")
                                ) {
                                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share MP4")
                                }
                            }
                            if (readyArtifacts != null) {
                                OutlinedButton(
                                    onClick = { shareFile(context, readyArtifacts.subtitleFile, "text/plain", "Share SRT Subtitles") },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Subtitles, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("SRT")
                                }
                                OutlinedButton(
                                    onClick = { shareFile(context, readyArtifacts.screenplayFile, "text/plain", "Share Script & Sources") },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Script")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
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
