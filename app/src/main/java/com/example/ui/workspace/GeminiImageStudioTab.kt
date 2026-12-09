package com.example.ui.workspace

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.ai.GeminiAccountPrefs
import com.example.ai.GeminiImageModelOption
import com.example.ai.PersonalGeminiClient
import com.example.media.DocumentaryExportEngine
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.HistoricalVisualStyle
import com.example.model.OutputFormat
import com.example.service.GeminiImageStudioUiState
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.DisputedAmber
import com.example.ui.theme.DocumentaryCrimson
import com.example.ui.theme.FuturisticGlassCard
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun GeminiImageStudioTab(
    project: DocumentaryProject,
    scenes: List<DocumentaryScene>,
    userEmail: String,
    geminiState: GeminiImageStudioUiState,
    initialSceneIndex: Int = 0,
    onSwitchGoogleAccount: () -> Unit,
    onDraftPromptFromScript: (DocumentaryScene?, String, HistoricalVisualStyle, (String) -> Unit) -> Unit,
    onGenerateGeminiImage: (String, HistoricalVisualStyle, OutputFormat, GeminiImageModelOption) -> Unit,
    onApplyImageToScene: (DocumentaryScene, String) -> Unit,
    onBatchGenerateMissingWithGemini: (GeminiImageModelOption, OutputFormat) -> Unit,
    onGenerateGeminiChapterShortcut: (String, GeminiImageModelOption, OutputFormat) -> Unit,
    onGenerateGeminiAllChaptersShortcut: (GeminiImageModelOption, OutputFormat) -> Unit,
    onCancelGeminiTask: () -> Unit,
    onDismissGeminiError: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPersonalKey by remember(context) { mutableStateOf(GeminiAccountPrefs.hasPersonalApiKey(context)) }
    var showApiKeyPanel by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf("") }
    var selectedModel by remember(context) { mutableStateOf(GeminiAccountPrefs.getPreferredImageModel(context)) }

    var selectedSceneIndex by remember(project.id) { mutableIntStateOf(initialSceneIndex.coerceAtLeast(0)) }
    LaunchedEffect(initialSceneIndex) {
        if (initialSceneIndex in scenes.indices) {
            selectedSceneIndex = initialSceneIndex
        }
    }
    val selectedScene = scenes.getOrNull(selectedSceneIndex.coerceIn(0, (scenes.size - 1).coerceAtLeast(0)))

    var promptInput by remember(project.id) {
        mutableStateOf(
            selectedScene?.visualPrompt?.ifBlank { selectedScene.sceneTitle }
                ?: project.topic
        )
    }
    var selectedStyle by remember(project.id) {
        mutableStateOf(selectedScene?.visualStyleEnum() ?: HistoricalVisualStyle.CINEMATIC_ENVIRONMENTAL_SHOT)
    }
    var selectedFormat by remember(project.id, project.outputFormat) {
        mutableStateOf(project.outputFormatEnum())
    }
    var savingGallery by remember { mutableStateOf(false) }

    // Keep prompt & style synced when switching script scene beats
    LaunchedEffect(selectedScene?.id) {
        if (selectedScene != null) {
            promptInput = selectedScene.visualPrompt.ifBlank {
                "Cinematic documentary scene for ${selectedScene.chapterTitle}: ${selectedScene.sceneTitle}"
            }
            selectedStyle = selectedScene.visualStyleEnum()
        }
    }

    // Request runtime POST_NOTIFICATIONS on Android 13+ when starting background Gemini batch/generation
    var pendingBgAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val action = pendingBgAction
        pendingBgAction = null
        action?.invoke()
    }

    fun runWithBackgroundNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingBgAction = action
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        action()
    }

    val missingScenesCount = remember(scenes) {
        scenes.count { it.localImagePath.isBlank() || !File(it.localImagePath).exists() }
    }

    val previewImagePath = remember(geminiState.lastGeneratedImagePath, selectedScene?.localImagePath) {
        geminiState.lastGeneratedImagePath.takeIf { it.isNotBlank() && File(it).exists() }
            ?: selectedScene?.localImagePath?.takeIf { it.isNotBlank() && File(it).exists() }
            ?: ""
    }

    val chapterGroups = remember(scenes) {
        scenes.groupBy { it.chapterTitle.ifBlank { "Chapter 1" } }
            .entries
            .map { (title, list) ->
                val readyCount = list.count { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
                Triple(title, list, readyCount)
            }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("gemini_image_studio_tab")
    ) {
        // 1. GOOGLE GEMINI ACCOUNT CONNECTION CARD
        item(key = "gemini_account_card") {
            FuturisticGlassCard(cornerRadius = 20.dp, contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GOOGLE GEMINI ACCOUNT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = userEmail.ifBlank { "Google Account Connected" },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = VerifiedEmerald,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (hasPersonalKey) {
                                        "Personal Google AI Studio Gemini Key Connected"
                                    } else {
                                        "Connected via Google Account (Firebase AI Logic)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VerifiedEmerald
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onSwitchGoogleAccount,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("gemini_switch_google_account_button")
                        ) {
                            Icon(Icons.Filled.SwapHoriz, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Switch Account", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { showApiKeyPanel = !showApiKeyPanel },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("gemini_toggle_personal_key_button")
                        ) {
                            Icon(Icons.Filled.Key, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (hasPersonalKey) "Manage Key" else "AI Studio Key",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    AnimatedVisibility(visible = showApiKeyPanel) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            Text(
                                text = "Optional: Connect your personal Google AI Studio Gemini API key to bill/generate directly under your personal Gemini account quota. Stored privately on this device only.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = apiKeyDraft,
                                onValueChange = { apiKeyDraft = it },
                                label = { Text("Google AI Studio Gemini API Key") },
                                placeholder = { Text("Paste key starting with AIza...") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gemini_personal_api_key_input")
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val cleaned = apiKeyDraft.trim()
                                        if (cleaned.length < 16) {
                                            Toast.makeText(context, "Please enter a valid Google AI Studio API key.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            GeminiAccountPrefs.setPersonalApiKey(context, cleaned)
                                            hasPersonalKey = true
                                            apiKeyDraft = ""
                                            showApiKeyPanel = false
                                            Toast.makeText(context, "Connected your personal Google Gemini API key.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("gemini_save_personal_key_button")
                                ) {
                                    Text("Connect Key", maxLines = 1, softWrap = false)
                                }
                                if (hasPersonalKey) {
                                    OutlinedButton(
                                        onClick = {
                                            GeminiAccountPrefs.clearPersonalApiKey(context)
                                            hasPersonalKey = false
                                            Toast.makeText(context, "Switched back to Google Account (Firebase AI Logic).", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Disconnect", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                        )
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Get or manage key at Google AI Studio")
                            }
                        }
                    }
                }
            }

        // 1B. ONE-TAP SHORTCUT: CREATE & APPLY GEMINI IMAGES BY CHAPTER ACCORDING TO SCRIPT
        if (chapterGroups.isNotEmpty()) {
            item(key = "gemini_chapter_shortcut_studio_card") {
                FuturisticGlassCard(
                    accentCyan = true,
                    cornerRadius = 20.dp,
                    contentPadding = 16.dp,
                    modifier = Modifier.testTag("gemini_tab_chapter_shortcuts_card")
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
                                text = "SHORTCUT • CREATE & APPLY BY CHAPTER",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "Generate script-matched Gemini images & auto-apply to every chapter in background.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            runWithBackgroundNotificationPermission {
                                onGenerateGeminiAllChaptersShortcut(selectedModel, selectedFormat)
                            }
                        },
                        enabled = !geminiState.generating && !geminiState.batchRunning,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("gemini_tab_apply_all_chapters_button")
                    ) {
                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "CREATE & APPLY EVERY CHAPTER (${chapterGroups.size} CHAPTERS)",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chapterGroups.forEachIndexed { chIdx, (chapterTitle, chScenes, readyCount) ->
                            val allReady = readyCount >= chScenes.size
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (allReady) VerifiedEmerald.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(12.dp)
                                    )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = chapterTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${chScenes.size} scene(s) • $readyCount/${chScenes.size} applied • Script-synced",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (allReady) VerifiedEmerald else MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runWithBackgroundNotificationPermission {
                                                onGenerateGeminiChapterShortcut(chapterTitle, selectedModel, selectedFormat)
                                            }
                                        },
                                        enabled = !geminiState.generating && !geminiState.batchRunning,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("gemini_tab_chapter_apply_$chIdx")
                                    ) {
                                        Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (allReady) "Refresh" else "Create & Apply",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. SCRIPT CHAPTER & SCENE BEAT SELECTOR
        item(key = "gemini_script_beat_selector") {
            FuturisticGlassCard(cornerRadius = 20.dp, contentPadding = 16.dp) {
                    Text(
                        text = "1. SELECT SCRIPT SCENE & CHAPTER BEAT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Pick any storyboard beat from your script to create custom Gemini artwork manually.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    if (scenes.isEmpty()) {
                        Text(
                            text = "No storyboard scenes yet. Create a storyboard first or type any custom prompt below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DisputedAmber
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scenes.forEachIndexed { idx, scene ->
                                val isSelected = idx == selectedSceneIndex
                                val hasImg = scene.localImagePath.isNotBlank() && File(scene.localImagePath).exists()
                                Surface(
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .width(156.dp)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { selectedSceneIndex = idx }
                                        .testTag("gemini_scene_beat_$idx")
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Scene #${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Icon(
                                                imageVector = if (hasImg) Icons.Filled.CheckCircle else Icons.Filled.Image,
                                                contentDescription = null,
                                                tint = if (hasImg) VerifiedEmerald else DisputedAmber,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = scene.chapterTitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = scene.sceneTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (selectedScene != null) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "SCRIPT VOICEOVER — ${selectedScene.chapterTitle.uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = selectedScene.narrationText,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

        // 3. MANUAL GEMINI PROMPT & MODEL CONTROLS
        item(key = "gemini_prompt_studio") {
            FuturisticGlassCard(cornerRadius = 20.dp, contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "2. GEMINI IMAGE PROMPT & MODEL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(
                            onClick = {
                                val beatText = selectedScene?.narrationText?.ifBlank { project.userTranscript } ?: project.topic
                                onDraftPromptFromScript(selectedScene, beatText, selectedStyle) { drafted ->
                                    promptInput = drafted
                                }
                            },
                            enabled = !geminiState.draftingPrompt && !geminiState.generating,
                            modifier = Modifier.testTag("gemini_ai_draft_prompt_button")
                        ) {
                            if (geminiState.draftingPrompt) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (geminiState.draftingPrompt) "Drafting..." else "AI Draft From Script",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        label = { Text("Image Prompt (Describe exactly what Gemini should paint)") },
                        placeholder = { Text("Describe period setting, camera shot, lighting, clothing, and key visual anchor from your script...") },
                        minLines = 3,
                        maxLines = 7,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gemini_manual_prompt_input")
                    )

                    Spacer(Modifier.height(10.dp))
                    Text("Google Gemini Image Model", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GeminiImageModelOption.entries.forEach { option ->
                            FilterChip(
                                selected = selectedModel == option,
                                onClick = {
                                    selectedModel = option
                                    GeminiAccountPrefs.setPreferredImageModel(context, option)
                                },
                                label = { Text(option.displayName) },
                                modifier = Modifier.testTag("gemini_model_${option.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Historical Visual Style", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HistoricalVisualStyle.entries.forEach { style ->
                            FilterChip(
                                selected = selectedStyle == style,
                                onClick = { selectedStyle = style },
                                label = { Text(style.displayName) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Aspect Ratio", style = MaterialTheme.typography.labelMedium)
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
                                label = { Text("${fmt.ratioLabel} • ${fmt.displayName}") }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    if (geminiState.generating || geminiState.batchRunning) {
                        LinearProgressIndicator(
                            progress = {
                                if (geminiState.batchRunning) geminiState.batchProgress.coerceIn(0.05f, 1f)
                                else 0.55f
                            },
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
                                text = geminiState.statusText.ifBlank { "Generating image with Google Gemini (runs in background)..." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onCancelGeminiTask) {
                                Text("Cancel", color = DocumentaryCrimson)
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                runWithBackgroundNotificationPermission {
                                    onGenerateGeminiImage(promptInput, selectedStyle, selectedFormat, selectedModel)
                                }
                            },
                            enabled = promptInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("gemini_generate_manual_image_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "GENERATE IMAGE WITH GOOGLE GEMINI",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (missingScenesCount > 0) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    runWithBackgroundNotificationPermission {
                                        onBatchGenerateMissingWithGemini(selectedModel, selectedFormat)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gemini_batch_missing_button")
                            ) {
                                Icon(Icons.Filled.BurstMode, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Generate All $missingScenesCount Missing Script Scenes (Background)")
                            }
                        }
                    }

                    if (!geminiState.errorMessage.isNullOrBlank()) {
                        val isQuotaError = PersonalGeminiClient.isQuotaLimitZeroMessage(geminiState.errorMessage) ||
                            geminiState.errorMessage.contains("429", ignoreCase = true) ||
                            geminiState.errorMessage.contains("quota", ignoreCase = true) ||
                            geminiState.errorMessage.contains("Free Tier", ignoreCase = true)
                        val isAppCheckErr = PersonalGeminiClient.isAppCheckMessage(geminiState.errorMessage)
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = CrimsonContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, DocumentaryCrimson.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.ErrorOutline,
                                        null,
                                        tint = DocumentaryCrimson,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(18.dp)
                                    )
                                    Text(
                                        text = geminiState.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onDismissGeminiError) {
                                        Icon(Icons.Filled.Close, contentDescription = "Dismiss error", modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (isQuotaError || isAppCheckErr) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (hasPersonalKey && isQuotaError) {
                                            Button(
                                                onClick = {
                                                    GeminiAccountPrefs.clearPersonalApiKey(context)
                                                    hasPersonalKey = false
                                                    selectedModel = GeminiImageModelOption.NANO_BANANA_2_LITE
                                                    GeminiAccountPrefs.setPreferredImageModel(context, selectedModel)
                                                    onDismissGeminiError()
                                                    if (promptInput.isNotBlank()) {
                                                        runWithBackgroundNotificationPermission {
                                                            onGenerateGeminiImage(promptInput, selectedStyle, selectedFormat, selectedModel)
                                                        }
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("gemini_switch_ai_logic_retry_button")
                                            ) {
                                                Text("Use AI Logic & Retry", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                                        )
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.testTag("gemini_open_billing_button")
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Billing", maxLines = 1, softWrap = false)
                                            }
                                        } else if (isAppCheckErr) {
                                            Button(
                                                onClick = { showApiKeyPanel = true },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("gemini_open_key_recovery_button")
                                            ) {
                                                Icon(Icons.Filled.Key, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Connect Google AI Studio Key")
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://ai.dev/rate-limit"))
                                                        )
                                                    }
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Check Quota & Billing")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

        // 4. GENERATED IMAGE PREVIEW & APPLY TO SCENE / SAVE TO GALLERY
        if (previewImagePath.isNotBlank()) {
            item(key = "gemini_preview_card") {
                val aspect = when (selectedFormat) {
                    OutputFormat.YOUTUBE_16_9 -> 16f / 9f
                    OutputFormat.SHORTS_9_16 -> 9f / 16f
                    OutputFormat.SQUARE_1_1 -> 1f
                }
                val isFreshManualResult = geminiState.lastGeneratedImagePath == previewImagePath
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, VerifiedEmerald.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isFreshManualResult) "NEW GEMINI IMAGE READY" else "CURRENT SCENE #${selectedSceneIndex + 1} IMAGE",
                                style = MaterialTheme.typography.labelSmall,
                                color = VerifiedEmerald
                            )
                            Text(
                                text = selectedModel.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect.coerceIn(0.75f, 1.85f))
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0B0E14))
                        ) {
                            AsyncImage(
                                model = File(previewImagePath),
                                contentDescription = "Generated Gemini documentary image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (selectedScene != null && isFreshManualResult) {
                                Button(
                                    onClick = { onApplyImageToScene(selectedScene, previewImagePath) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("gemini_apply_to_scene_button")
                                ) {
                                    Icon(Icons.Filled.CheckCircle, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Apply to Scene #${selectedSceneIndex + 1}", maxLines = 1, softWrap = false)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    savingGallery = true
                                    scope.launch {
                                        val title = selectedScene?.sceneTitle ?: project.title
                                        val res = DocumentaryExportEngine.saveImageToDeviceGallery(
                                            context = context,
                                            imageFile = File(previewImagePath),
                                            title = title
                                        )
                                        savingGallery = false
                                        res.onSuccess { msg ->
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.localizedMessage ?: "Could not save image.", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                enabled = !savingGallery,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("gemini_save_gallery_button")
                            ) {
                                Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (savingGallery) "Saving..." else "Save to Gallery", maxLines = 1, softWrap = false)
                            }
                        }

                        if (!geminiState.generating && !geminiState.batchRunning) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    runWithBackgroundNotificationPermission {
                                        onGenerateGeminiImage(promptInput, selectedStyle, selectedFormat, selectedModel)
                                    }
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Regenerate Variant")
                            }
                        }
                    }
                }
            }
        }
    }
}
