package com.example.ui.studio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HistoryEdu
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.PersonalGeminiClient
import com.example.ai.ScriptProductionSuggestion
import com.example.media.DocumentaryAudioEngine
import com.example.model.ColorGradePreset
import com.example.model.DocumentaryCategory
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.ProductionProgress
import com.example.model.ProductionStage
import com.example.model.SoundscapePreset
import com.example.ui.theme.FuturisticGlassCard
import com.example.ui.theme.FuturisticStatusChip
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.viewmodel.CreationDraft
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateDocumentaryScreen(
    draft: CreationDraft,
    productionProgress: ProductionProgress,
    scriptSuggestion: ScriptProductionSuggestion? = null,
    autoSuggestEnabled: Boolean = true,
    aiSuggesting: Boolean = false,
    hasPersonalGeminiKey: Boolean = false,
    onOpenAiEngineSettings: () -> Unit = {},
    onToggleAutoSuggest: (Boolean) -> Unit = {},
    onApplyScriptSuggestion: (ScriptProductionSuggestion) -> Unit = {},
    onRunAiAutoSuggest: () -> Unit = {},
    onTopicChange: (String) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onSelectCategory: (DocumentaryCategory) -> Unit,
    onSelectNarration: (NarrationPreset) -> Unit,
    onSelectDuration: (Int, Boolean) -> Unit,
    onSelectFormat: (OutputFormat) -> Unit,
    onToggleUltraHd: (Boolean) -> Unit,
    onSelectColorGrade: (ColorGradePreset) -> Unit,
    onSelectSoundscape: (SoundscapePreset) -> Unit,
    onAddSource: (String) -> Unit,
    onRemoveSource: (Int) -> Unit,
    onAddChapter: (String) -> Unit,
    onRemoveChapter: (Int) -> Unit,
    onMoveChapter: (Int, Int) -> Unit,
    onResetChapters: () -> Unit,
    onAttachmentsPicked: (List<android.net.Uri>) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onStartProduction: () -> Unit,
    onCancelProduction: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val auditionEngine = remember(context) { DocumentaryAudioEngine(context) }
    DisposableEffect(auditionEngine) {
        onDispose { auditionEngine.release() }
    }

    var showTranscriptField by remember { mutableStateOf(draft.transcript.isNotBlank()) }
    var showStructureEditor by remember { mutableStateOf(false) }
    var sourceInput by remember { mutableStateOf("") }
    var newChapterInput by remember { mutableStateOf("") }
    var voiceFilterTab by remember {
        mutableIntStateOf(
            when {
                draft.narrationPreset.languageTag.startsWith("ur", ignoreCase = true) -> 2
                draft.narrationPreset.languageTag.startsWith("hi", ignoreCase = true) -> 1
                draft.narrationPreset.languageTag.startsWith("en", ignoreCase = true) && draft.narrationPreset.isMale -> 0
                else -> 3
            }
        )
    }

    // Automatically sync the voice tab whenever script auto-suggestion selects Urdu/Hindi/English/Other voice
    LaunchedEffect(draft.narrationPreset) {
        voiceFilterTab = when {
            draft.narrationPreset.languageTag.startsWith("ur", ignoreCase = true) -> 2
            draft.narrationPreset.languageTag.startsWith("hi", ignoreCase = true) -> 1
            draft.narrationPreset.languageTag.startsWith("en", ignoreCase = true) && draft.narrationPreset.isMale -> 0
            else -> 3
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onStartProduction()
    }

    fun startProductionWithNotificationCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        onStartProduction()
    }

    // Zero-permission Android Photo Picker for reference images & videos (Play Policy compliant)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) onAttachmentsPicked(uris)
    }

    // Zero-permission Storage Access Framework picker for research PDFs / TXT / MD documents
    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAttachmentsPicked(uris)
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            // 1. FUTURISTIC CINEMA HERO HEADER
            item {
                StudioHeroBanner(
                    hasPersonalGeminiKey = hasPersonalGeminiKey,
                    onOpenAiEngineSettings = onOpenAiEngineSettings
                )
            }

            // 2. TOPIC, TRANSCRIPT & REFERENCE MATERIALS
            item {
                StudioSectionCard(
                    title = "1. Documentary Brief & Source Vault",
                    subtitle = "Enter a topic, paste a full transcript, attach research files, or cite primary sources.",
                    icon = Icons.Filled.HistoryEdu
                ) {
                    OutlinedTextField(
                        value = draft.topic,
                        onValueChange = onTopicChange,
                        label = { Text("Documentary Topic or Historical Question") },
                        placeholder = { Text("e.g., The Rise and Fall of the Library of Alexandria, or Bayt al-Hikma in Abbasid Baghdad") },
                        minLines = 2,
                        maxLines = 4,
                        colors = studioTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("topic_input")
                    )

                    Spacer(Modifier.height(12.dp))

                    // Action pills for optional inputs
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showTranscriptField = !showTranscriptField },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("toggle_transcript_button")
                        ) {
                            Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showTranscriptField) "Hide Transcript" else "Add Full Transcript")
                        }
                        OutlinedButton(
                            onClick = {
                                docPickerLauncher.launch(arrayOf("application/pdf", "text/plain", "text/markdown"))
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("upload_research_doc_button")
                        ) {
                            Icon(Icons.Filled.AttachFile, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Research Docs (PDF/TXT)")
                        }
                        OutlinedButton(
                            onClick = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("upload_reference_media_button")
                        ) {
                            Icon(Icons.Filled.PermMedia, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reference Photos/Videos")
                        }
                    }

                    AnimatedVisibility(visible = showTranscriptField) {
                        Column {
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = draft.transcript,
                                onValueChange = onTranscriptChange,
                                label = { Text("Complete Transcript or Script Notes (Optional)") },
                                placeholder = { Text("Paste a complete narration script, interview transcript, or archival notes...") },
                                minLines = 4,
                                maxLines = 8,
                                colors = studioTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("transcript_input")
                            )
                        }
                    }

                    if (draft.attachments.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "ATTACHED RESEARCH & REFERENCE MEDIA (${draft.attachments.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            draft.attachments.forEach { att ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = att.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 170.dp)
                                        )
                                        IconButton(
                                            onClick = { onRemoveAttachment(att.id) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, contentDescription = "Remove attachment", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Historical Sources Collection Input
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = sourceInput,
                            onValueChange = { sourceInput = it },
                            label = { Text("Add Historical Source / Book / Chronicle") },
                            placeholder = { Text("e.g., Ibn Khaldun — Muqaddimah (1377)") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("historical_source_input")
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (sourceInput.isNotBlank()) {
                                    onAddSource(sourceInput)
                                    sourceInput = ""
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .testTag("add_source_button")
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "Add historical source",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (draft.userSources.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            draft.userSources.forEachIndexed { idx, src ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = src,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onRemoveSource(idx) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, "Remove source", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2B. AUTOMATIC SCRIPT-BASED PRODUCTION SUGGESTIONS CARD
            item {
                ScriptAutoSuggestCard(
                    suggestion = scriptSuggestion,
                    hasInput = (draft.topic.trim().length + draft.transcript.trim().length) >= 12,
                    autoSuggestEnabled = autoSuggestEnabled,
                    aiSuggesting = aiSuggesting,
                    onToggleAutoSuggest = onToggleAutoSuggest,
                    onApplyAll = {
                        scriptSuggestion?.let(onApplyScriptSuggestion)
                    },
                    onRunAiAutoSuggest = onRunAiAutoSuggest
                )
            }

            // 3. 13 DOCUMENTARY CATEGORY TEMPLATES
            item {
                StudioSectionCard(
                    title = "2. Documentary Category Template",
                    subtitle = "${draft.category.displayName} — ${draft.category.editorialStyle}",
                    icon = Icons.Filled.Movie
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DocumentaryCategory.entries.forEach { cat ->
                            val selected = draft.category == cat
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCategory(cat) },
                                label = { Text(cat.shortName) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("category_chip_${cat.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 4. CINEMATIC & MULTILINGUAL NARRATION PRESETS (FREE URDU JALEEL, HINDI & ENGLISH MALE VOICES)
            item {
                val visiblePresets = when (voiceFilterTab) {
                    0 -> NarrationPreset.englishMalePresets
                    1 -> NarrationPreset.hindiMalePresets
                    2 -> NarrationPreset.urduMalePresets
                    else -> NarrationPreset.entries
                }
                StudioSectionCard(
                    title = "3. Free Male AI Documentary Voices",
                    subtitle = "${draft.narrationPreset.displayName} (${draft.narrationPreset.languageName}) — ${draft.narrationPreset.voiceDirection}",
                    icon = Icons.Filled.RecordVoiceOver
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("English Male", "Hindi Male (हिन्दी)", "Urdu Male (اردو)", "All Voices").forEachIndexed { idx, label ->
                                FilterChip(
                                    selected = voiceFilterTab == idx,
                                    onClick = { voiceFilterTab = idx },
                                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.testTag("create_voice_filter_$idx")
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { auditionEngine.auditionVoice(draft.narrationPreset) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("create_test_voice_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Test voice", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Test Voice", maxLines = 1, softWrap = false)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        visiblePresets.forEach { preset ->
                            FilterChip(
                                selected = draft.narrationPreset == preset,
                                onClick = { onSelectNarration(preset) },
                                label = { Text(preset.displayName, style = MaterialTheme.typography.labelLarge) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("narration_chip_${preset.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // 5. PRODUCTION CONTROLS: DURATION, OUTPUT FORMAT & 4K
            item {
                StudioSectionCard(
                    title = "4. Production Controls & Output Format",
                    subtitle = "Configure target documentary runtime, broadcast aspect ratio, and 4K UHD master profile.",
                    icon = Icons.Filled.Schedule
                ) {
                    Text(
                        text = "TARGET RUNTIME",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    val presets = listOf(5, 10, 15, 30, 60)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { mins ->
                            FilterChip(
                                selected = !draft.customDurationMode && draft.durationMinutes == mins,
                                onClick = { onSelectDuration(mins, false) },
                                label = { Text("$mins min") }
                            )
                        }
                        FilterChip(
                            selected = draft.customDurationMode,
                            onClick = { onSelectDuration(draft.durationMinutes, true) },
                            label = { Text("Custom (${draft.durationMinutes}m)") }
                        )
                    }

                    AnimatedVisibility(visible = draft.customDurationMode) {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            Text(
                                text = "Custom Duration: ${draft.durationMinutes} minutes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = draft.durationMinutes.toFloat(),
                                onValueChange = { onSelectDuration(it.roundToInt(), true) },
                                valueRange = 1f..120f,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "OUTPUT FORMAT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutputFormat.entries.forEach { fmt ->
                            val selected = draft.outputFormat == fmt
                            Surface(
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectFormat(fmt) }
                                    .testTag("format_${fmt.name.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = fmt.ratioLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = fmt.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "4K Ultra HD Master Profile",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${draft.outputFormat.ultraHdLabel} grading & cinema mastering where supported",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = draft.ultraHdEnabled,
                            onCheckedChange = onToggleUltraHd,
                            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }

            // 6. COLOR GRADING, SOUNDSCAPE & CUSTOMIZABLE 8-CHAPTER STRUCTURE
            item {
                StudioSectionCard(
                    title = "5. Color Grading, Soundscape & Chapter Arc",
                    subtitle = "Fine-tune visual grading LUT, background score, and documentary chapter order.",
                    icon = Icons.Filled.Palette
                ) {
                    Text(
                        text = "COLOR GRADING LUT",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ColorGradePreset.entries.forEach { grade ->
                            FilterChip(
                                selected = draft.colorGrade == grade,
                                onClick = { onSelectColorGrade(grade) },
                                label = { Text(grade.displayName) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "CINEMATIC SOUNDSCAPE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SoundscapePreset.entries.forEach { sc ->
                            FilterChip(
                                selected = draft.soundscape == sc,
                                onClick = { onSelectSoundscape(sc) },
                                leadingIcon = {
                                    Icon(Icons.Filled.GraphicEq, null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text(sc.displayName) }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DOCUMENTARY STRUCTURE (${draft.chapters.size} CHAPTERS)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showStructureEditor = !showStructureEditor }) {
                            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (showStructureEditor) "Collapse" else "Customize",
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    AnimatedVisibility(visible = showStructureEditor) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            draft.chapters.forEachIndexed { idx, chapter ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = chapter,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onMoveChapter(idx, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.ArrowUpward, "Move up", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = { onMoveChapter(idx, 1) },
                                            enabled = idx < draft.chapters.lastIndex,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.ArrowDownward, "Move down", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = { onRemoveChapter(idx) },
                                            enabled = draft.chapters.size > 2,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.Close, "Remove chapter", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newChapterInput,
                                    onValueChange = { newChapterInput = it },
                                    label = { Text("Add custom chapter") },
                                    singleLine = true,
                                    colors = studioTextFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                IconButton(
                                    onClick = {
                                        if (newChapterInput.isNotBlank()) {
                                            onAddChapter(newChapterInput)
                                            newChapterInput = ""
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                ) {
                                    Icon(Icons.Filled.Add, "Add chapter", tint = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = onResetChapters, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Filled.Refresh, "Reset default 8 chapters")
                                }
                            }
                        }
                    }
                }
            }

            // 7. PREMIUM ONE-CLICK CTA BUTTON
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = { startProductionWithNotificationCheck() },
                        enabled = !productionProgress.active,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .testTag("create_my_documentary_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "CREATE MY DOCUMENTARY",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Autonomous 10-stage pipeline: Research → Script → Storyboard → Narration → Period Visuals → Editing → Score → Subtitles → Quality Control → Final Project",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }

        // LIVE 10-STAGE PRODUCTION PROGRESS OVERLAY
        if (productionProgress.active) {
            ProductionPipelineOverlay(
                progress = productionProgress,
                onCancel = onCancelProduction
            )
        }

        // PRODUCTION ERROR DIALOG WITH 1-TAP APP CHECK RECOVERY
        if (!productionProgress.errorMessage.isNullOrBlank()) {
            val errMsg = productionProgress.errorMessage
            val isAppCheck = PersonalGeminiClient.isAppCheckMessage(errMsg)
            AlertDialog(
                onDismissRequest = onDismissError,
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                title = { Text("Production Interrupted") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(errMsg, style = MaterialTheme.typography.bodyMedium)
                        if (isAppCheck) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Quick Fix: Tap \"Connect Gemini Key\" below to link your free Google AI Studio key once. All AI stages will run smoothly on this phone with zero App Check blocks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    if (isAppCheck) {
                        Button(
                            onClick = {
                                onDismissError()
                                onOpenAiEngineSettings()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier.testTag("error_dialog_connect_gemini_key_button")
                        ) {
                            Icon(Icons.Filled.Key, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Connect Gemini Key", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = {
                                onDismissError()
                                startProductionWithNotificationCheck()
                            }
                        ) {
                            Text("Retry")
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissError) {
                        Text("Dismiss")
                    }
                }
            )
        }
    }
}

@Composable
private fun StudioHeroBanner(
    hasPersonalGeminiKey: Boolean,
    onOpenAiEngineSettings: () -> Unit
) {
    val heroBorder = Brush.linearGradient(
        listOf(
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.72f),
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.32f)
        )
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(226.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(24.dp))
            .border(1.2.dp, heroBorder, RoundedCornerShape(24.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_hero_1796332836358),
            contentDescription = "Ultron AI Documentary Studio banner",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xF0060911),
                        0.64f to Color(0xC8091020),
                        1.0f to Color(0x52060911)
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FuturisticStatusChip(
                    label = "QUANTUM STUDIO • v1.6",
                    accentColor = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
                )
                FuturisticStatusChip(
                    label = if (hasPersonalGeminiKey) "Gemini Key Ready" else "Connect AI Key",
                    accentColor = if (hasPersonalGeminiKey) VerifiedEmerald else MaterialTheme.colorScheme.secondary,
                    containerColor = if (hasPersonalGeminiKey) VerifiedContainer.copy(alpha = 0.9f)
                    else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f),
                    onClick = onOpenAiEngineSettings,
                    modifier = Modifier.testTag("hero_ai_engine_chip")
                )
            }
            Column {
                Text(
                    text = "AI Documentary\nCinema Studio",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Verified history, chapter Gemini art shortcuts, Urdu Jaleel & male voiceovers, cinematic editing FX & MP4 mastering.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(0.92f)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScriptAutoSuggestCard(
    suggestion: ScriptProductionSuggestion?,
    hasInput: Boolean,
    autoSuggestEnabled: Boolean,
    aiSuggesting: Boolean,
    onToggleAutoSuggest: (Boolean) -> Unit,
    onApplyAll: () -> Unit,
    onRunAiAutoSuggest: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp)
            .border(
                width = 1.25.dp,
                color = if (suggestion != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .testTag("script_auto_suggest_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (suggestion?.fromAi == true) {
                            "AI Director • Matched to Script"
                        } else {
                            "Auto-Suggest From Script"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (autoSuggestEnabled) {
                            "Category, voice, runtime, LUT, score & chapters update automatically as you write."
                        } else {
                            "Auto-apply paused — review suggestions below and tap Apply All anytime."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoSuggestEnabled,
                    onCheckedChange = onToggleAutoSuggest,
                    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.testTag("auto_suggest_switch")
                )
            }

            if (suggestion != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = suggestion.reasoning,
                    style = MaterialTheme.typography.bodySmall,
                    color = VerifiedEmerald
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SuggestionSummaryBadge("Category", suggestion.category.shortName)
                    SuggestionSummaryBadge(
                        "Voice",
                        "${suggestion.narrationPreset.displayName.substringBefore(" —")} (${suggestion.detectedLanguage})"
                    )
                    SuggestionSummaryBadge(
                        "Length",
                        "${suggestion.durationMinutes}m • ${suggestion.recommendedFrameCount} frames"
                    )
                    SuggestionSummaryBadge("Format", suggestion.outputFormat.ratioLabel)
                    SuggestionSummaryBadge("LUT", suggestion.colorGrade.displayName)
                    SuggestionSummaryBadge("Score", suggestion.soundscape.displayName)
                    SuggestionSummaryBadge("Transition", suggestion.preferredTransition.displayName)
                    SuggestionSummaryBadge("Arc", "${suggestion.suggestedChapters.size} chapters")
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Paste your Hindi or English script (or enter a detailed topic) above to automatically detect language, calm male voice, duration, format, LUT, and chapters.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRunAiAutoSuggest,
                    enabled = hasInput && !aiSuggesting,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_deep_suggest_button")
                ) {
                    if (aiSuggesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Analyzing Script...", maxLines = 1, softWrap = false)
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Deep Suggest", maxLines = 1, softWrap = false)
                    }
                }
                if (suggestion != null) {
                    OutlinedButton(
                        onClick = onApplyAll,
                        enabled = !aiSuggesting,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("apply_script_suggestion_button")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Apply All", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionSummaryBadge(label: String, value: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "$label:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StudioSectionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    FuturisticGlassCard(
        cornerRadius = 20.dp,
        contentPadding = 16.dp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                        RoundedCornerShape(11.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun ProductionPipelineOverlay(
    progress: ProductionProgress,
    onCancel: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "reelSpin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reelAngle"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE6080A0F))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {}
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(28.dp)
                            .rotate(spinAngle)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "PRODUCING DOCUMENTARY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = progress.currentStage.label,
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = progress.detailMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { progress.progressFraction.coerceIn(0.02f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
                Spacer(Modifier.height(16.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ProductionStage.entries.forEach { stage ->
                        val isDone = stage in progress.completedStages
                        val isCurrent = stage == progress.currentStage
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            when {
                                isDone -> Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Complete",
                                    tint = VerifiedEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                isCurrent -> CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                else -> Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .padding(start = 3.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.outline)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${stage.stepNumber}. ${stage.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = when {
                                    isCurrent -> MaterialTheme.colorScheme.primary
                                    isDone -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                },
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("cancel_production_button")
                ) {
                    Text("Cancel Production", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun studioTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedLabelColor = MaterialTheme.colorScheme.primary
)
