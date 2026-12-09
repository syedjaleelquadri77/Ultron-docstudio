package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.DocumentaryAiService
import com.example.ai.GeminiAccountPrefs
import com.example.ai.GeminiImageModelOption
import com.example.ai.ScriptAutoSuggestEngine
import com.example.ai.ScriptProductionSuggestion
import com.example.ai.ScriptVoiceoverAutomationEngine
import com.example.data.DocumentaryRepository
import com.example.media.DocumentaryExportEngine
import com.example.media.ExportArtifacts
import com.example.media.SceneImageEditSpec
import com.example.media.SceneImageEditorEngine
import com.example.media.VideoStitchOptions
import com.example.model.CameraMotion
import com.example.model.ColorGradePreset
import com.example.model.DEFAULT_DOCUMENTARY_CHAPTERS
import com.example.model.DocumentaryCategory
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.example.model.EditingEffect
import com.example.model.HistoricalVisualStyle
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.ProductionProgress
import com.example.model.ProductionStage
import com.example.model.ReferenceAttachment
import com.example.model.SoundscapePreset
import com.example.model.TransitionMode
import com.example.service.BackgroundProductionManager
import com.example.service.GeminiImageStudioUiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val TAG = "DocStudioViewModel"

sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState
    data class Success(val projects: List<DocumentaryProject>) : ProjectsUiState
    data class Error(val message: String) : ProjectsUiState
}

data class CreationDraft(
    val topic: String = "",
    val transcript: String = "",
    val category: DocumentaryCategory = DocumentaryCategory.HISTORICAL,
    val narrationPreset: NarrationPreset = NarrationPreset.CALM_MALE_ENGLISH,
    val durationMinutes: Int = 10,
    val customDurationMode: Boolean = false,
    val outputFormat: OutputFormat = OutputFormat.YOUTUBE_16_9,
    val ultraHdEnabled: Boolean = true,
    val colorGrade: ColorGradePreset = ColorGradePreset.ARCHIVAL_AMBER,
    val soundscape: SoundscapePreset = SoundscapePreset.HISTORICAL_ORCHESTRAL,
    val chapters: List<String> = DEFAULT_DOCUMENTARY_CHAPTERS,
    val userSources: List<String> = emptyList(),
    val attachments: List<ReferenceAttachment> = emptyList()
)

typealias StoryboardCreatorUiState = com.example.service.StoryboardCreatorUiState
typealias ExportUiState = com.example.service.ExportUiState

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DocumentaryStudioViewModel(
    private val repository: DocumentaryRepository,
    private val aiService: DocumentaryAiService,
    private val currentUserId: String
) : ViewModel() {

    val projectsState: StateFlow<ProjectsUiState> = repository.observeProjects(currentUserId)
        .map<List<DocumentaryProject>, ProjectsUiState> { ProjectsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.e(TAG, "Failed observing documentaries", root)
            emit(ProjectsUiState.Error(root.localizedMessage ?: "Failed to load saved documentaries."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ProjectsUiState.Loading
        )

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    val activeProject: StateFlow<DocumentaryProject?> = _selectedProjectId
        .flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(null)
            else repository.observeProject(currentUserId, id)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.e(TAG, "Error observing project $id", firestoreError ?: error)
                    emit(null)
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    val activeScenes: StateFlow<List<DocumentaryScene>> = _selectedProjectId
        .flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(emptyList())
            else repository.observeScenes(currentUserId, id)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.e(TAG, "Error observing scenes for $id", firestoreError ?: error)
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private val _draft = MutableStateFlow(CreationDraft())
    val draft: StateFlow<CreationDraft> = _draft.asStateFlow()

    val productionProgress: StateFlow<ProductionProgress> = BackgroundProductionManager.productionProgress
    val storyboardCreatorState: StateFlow<StoryboardCreatorUiState> = BackgroundProductionManager.storyboardCreatorState
    val exportState: StateFlow<ExportUiState> = BackgroundProductionManager.exportState
    val geminiImageState: StateFlow<GeminiImageStudioUiState> = BackgroundProductionManager.geminiImageState
    val userBannerMessage: StateFlow<String?> = BackgroundProductionManager.bannerMessage

    private val _sceneErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val sceneErrors: StateFlow<Map<String, String>> = _sceneErrors.asStateFlow()

    private val _busySceneIds = MutableStateFlow<Set<String>>(emptySet())
    val busySceneIds: StateFlow<Set<String>> = _busySceneIds.asStateFlow()

    private val _qcRunning = MutableStateFlow(false)
    val qcRunning: StateFlow<Boolean> = _qcRunning.asStateFlow()

    private val _scriptSuggestion = MutableStateFlow<ScriptProductionSuggestion?>(null)
    val scriptSuggestion: StateFlow<ScriptProductionSuggestion?> = _scriptSuggestion.asStateFlow()

    private val _autoSuggestEnabled = MutableStateFlow(true)
    val autoSuggestEnabled: StateFlow<Boolean> = _autoSuggestEnabled.asStateFlow()

    private val _aiSuggesting = MutableStateFlow(false)
    val aiSuggesting: StateFlow<Boolean> = _aiSuggesting.asStateFlow()

    private var aiSuggestJob: Job? = null

    init {
        viewModelScope.launch {
            BackgroundProductionManager.lastCompletedDocId.collect { completedId ->
                if (!completedId.isNullOrBlank()) {
                    BackgroundProductionManager.consumeLastCompletedDocId()
                    openProject(completedId, preserveSceneErrors = _sceneErrors.value.isNotEmpty())
                }
            }
        }
    }

    fun openProject(docId: String, preserveSceneErrors: Boolean = false) {
        _selectedProjectId.value = docId
        if (!BackgroundProductionManager.exportState.value.exporting) {
            BackgroundProductionManager.setExportState(ExportUiState())
        }
        if (!BackgroundProductionManager.storyboardCreatorState.value.running) {
            BackgroundProductionManager.setStoryboardState(StoryboardCreatorUiState())
        }
        if (!BackgroundProductionManager.geminiImageState.value.generating &&
            !BackgroundProductionManager.geminiImageState.value.batchRunning
        ) {
            BackgroundProductionManager.setGeminiImageState(GeminiImageStudioUiState())
        }
        if (!preserveSceneErrors) {
            _sceneErrors.value = emptyMap()
        }
    }

    fun closeProject() {
        // Keep active background jobs running safely via Foreground Service even when navigating back!
        _selectedProjectId.value = null
    }

    fun clearBannerMessage() {
        BackgroundProductionManager.postBanner(null)
    }

    // --- CREATION DRAFT MUTATIONS ---

    fun updateTopic(value: String) {
        _draft.update { it.copy(topic = value.take(500)) }
        recomputeInstantSuggestion()
    }

    fun updateTranscript(value: String) {
        _draft.update { it.copy(transcript = value.take(20000)) }
        recomputeInstantSuggestion()
    }

    fun setAutoSuggestEnabled(enabled: Boolean) {
        _autoSuggestEnabled.value = enabled
        if (enabled) {
            val current = _scriptSuggestion.value ?: ScriptAutoSuggestEngine.analyzeInstant(
                _draft.value.topic,
                _draft.value.transcript
            )
            if (current != null) {
                _scriptSuggestion.value = current
                applySuggestionToDraft(current, fillEmptyTopic = false)
            }
        }
    }

    fun applyScriptSuggestion(suggestion: ScriptProductionSuggestion, notifyUser: Boolean = true) {
        _scriptSuggestion.value = suggestion
        applySuggestionToDraft(suggestion, fillEmptyTopic = true)
        if (notifyUser) {
            BackgroundProductionManager.postBanner("Applied script settings: ${suggestion.category.shortName} • ${suggestion.narrationPreset.displayName.substringBefore(" —")} • ${suggestion.durationMinutes}m")
        }
    }

    fun runAiScriptAutoSuggest() {
        val current = _draft.value
        val combinedLen = current.topic.trim().length + current.transcript.trim().length
        if (combinedLen < 12) {
            BackgroundProductionManager.postBanner("Enter a topic or paste your script first so AI can suggest matching settings.")
            return
        }
        aiSuggestJob?.cancel()
        aiSuggestJob = viewModelScope.launch {
            _aiSuggesting.value = true
            try {
                val aiSuggestion = aiService.suggestProductionSettingsFromScript(
                    topic = current.topic,
                    script = current.transcript
                )
                _scriptSuggestion.value = aiSuggestion
                applySuggestionToDraft(aiSuggestion, fillEmptyTopic = true)
                BackgroundProductionManager.postBanner("AI matched category, voice, runtime, LUT & chapters to your script.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI script auto-suggest failed", e)
                BackgroundProductionManager.postBanner(aiService.formatDetailedAiError(e, "AI Script Auto-Suggest"))
            } finally {
                _aiSuggesting.value = false
            }
        }
    }

    private fun recomputeInstantSuggestion() {
        val current = _draft.value
        val suggestion = ScriptAutoSuggestEngine.analyzeInstant(current.topic, current.transcript)
        _scriptSuggestion.value = suggestion
        if (suggestion != null && _autoSuggestEnabled.value) {
            applySuggestionToDraft(suggestion, fillEmptyTopic = false)
        }
    }

    private fun applySuggestionToDraft(suggestion: ScriptProductionSuggestion, fillEmptyTopic: Boolean) {
        val standardDurations = setOf(5, 10, 15, 30, 60)
        _draft.update { state ->
            state.copy(
                topic = if (fillEmptyTopic && state.topic.isBlank() && suggestion.suggestedTopic.isNotBlank()) {
                    suggestion.suggestedTopic.take(500)
                } else {
                    state.topic
                },
                category = suggestion.category,
                narrationPreset = suggestion.narrationPreset,
                durationMinutes = suggestion.durationMinutes.coerceIn(1, 120),
                customDurationMode = suggestion.durationMinutes !in standardDurations,
                outputFormat = suggestion.outputFormat,
                colorGrade = suggestion.colorGrade,
                soundscape = suggestion.soundscape,
                chapters = if (suggestion.suggestedChapters.size >= 2) suggestion.suggestedChapters else state.chapters
            )
        }
    }

    fun selectCategory(category: DocumentaryCategory) = _draft.update {
        it.copy(
            category = category,
            colorGrade = category.defaultColorGrade,
            soundscape = category.defaultSoundscape
        )
    }

    fun selectNarrationPreset(preset: NarrationPreset) = _draft.update { it.copy(narrationPreset = preset) }

    fun selectDuration(minutes: Int, custom: Boolean = false) = _draft.update {
        it.copy(durationMinutes = minutes.coerceIn(1, 120), customDurationMode = custom)
    }

    fun selectOutputFormat(format: OutputFormat) = _draft.update { it.copy(outputFormat = format) }
    fun setUltraHd(enabled: Boolean) = _draft.update { it.copy(ultraHdEnabled = enabled) }
    fun selectColorGrade(grade: ColorGradePreset) = _draft.update { it.copy(colorGrade = grade) }
    fun selectSoundscape(soundscape: SoundscapePreset) = _draft.update { it.copy(soundscape = soundscape) }

    fun addUserSource(citation: String) {
        val trimmed = citation.trim()
        if (trimmed.isBlank()) return
        _draft.update {
            if (it.userSources.size >= 20) it else it.copy(userSources = it.userSources + trimmed.take(300))
        }
    }

    fun removeUserSource(index: Int) = _draft.update {
        it.copy(userSources = it.userSources.filterIndexed { idx, _ -> idx != index })
    }

    fun addChapter(title: String) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        _draft.update {
            if (it.chapters.size >= 14) it else it.copy(chapters = it.chapters + trimmed.take(120))
        }
    }

    fun removeChapter(index: Int) = _draft.update {
        if (it.chapters.size <= 2) it else it.copy(chapters = it.chapters.filterIndexed { i, _ -> i != index })
    }

    fun moveChapter(index: Int, delta: Int) = _draft.update { state ->
        val target = index + delta
        if (target !in state.chapters.indices) return@update state
        val mutable = state.chapters.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        state.copy(chapters = mutable)
    }

    fun resetDefaultChapters() = _draft.update { it.copy(chapters = DEFAULT_DOCUMENTARY_CHAPTERS) }

    fun addAttachmentsFromUris(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = context.contentResolver
            val added = uris.mapNotNull { uri ->
                try {
                    val mime = resolver.getType(uri) ?: "application/octet-stream"
                    var name = "Reference File"
                    var size = 0L
                    resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                        }
                    }
                    val extractedText = if (mime.startsWith("text/") || name.endsWith(".md") || name.endsWith(".txt")) {
                        resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(8000) }
                    } else null
                    ReferenceAttachment(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        mimeType = mime,
                        uriString = uri.toString(),
                        extractedText = extractedText,
                        sizeBytes = size
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to inspect selected attachment $uri", e)
                    null
                }
            }
            if (added.isNotEmpty()) {
                val firstTextScript = added.firstNotNullOfOrNull { it.extractedText }
                _draft.update { state ->
                    state.copy(
                        attachments = (state.attachments + added).take(8),
                        transcript = if (state.transcript.isBlank() && !firstTextScript.isNullOrBlank()) {
                            firstTextScript.take(20000)
                        } else {
                            state.transcript
                        }
                    )
                }
                recomputeInstantSuggestion()
            }
        }
    }

    fun removeAttachment(id: String) = _draft.update {
        it.copy(attachments = it.attachments.filterNot { att -> att.id == id })
    }

    // --- ONE-CLICK AUTONOMOUS DOCUMENTARY PRODUCTION PIPELINE ---

    fun createMyDocumentary(context: Context, onReadyToOpen: (String) -> Unit) {
        val currentDraft = _draft.value
        val topicInput = currentDraft.topic.trim()
        if (topicInput.isBlank() && currentDraft.transcript.isBlank()) {
            BackgroundProductionManager.postBanner("Enter a documentary topic or paste a transcript to begin production.")
            return
        }
        val effectiveTopic = topicInput.ifBlank {
            currentDraft.transcript.trim().lineSequence().firstOrNull()?.take(180) ?: "Custom Transcript Documentary"
        }
        val appContext = context.applicationContext

        BackgroundProductionManager.launchProduction(
            context = appContext,
            title = "Producing: ${effectiveTopic.take(40)}"
        ) {
            val completed = mutableSetOf<ProductionStage>()
            var createdDocId: String? = null
            var activeStageLabel = "Research"
            fun report(stage: ProductionStage, detail: String, progress: Float) {
                activeStageLabel = stage.label
                BackgroundProductionManager.setProductionProgress(
                    ProductionProgress(
                        active = true,
                        currentStage = stage,
                        detailMessage = detail,
                        progressFraction = progress,
                        completedStages = completed.toSet()
                    )
                )
                BackgroundProductionManager.updateNotification(
                    context = appContext,
                    title = "Producing: ${effectiveTopic.take(36)}",
                    detail = detail,
                    progressFraction = progress
                )
            }

            try {
                // Stage 1: Research & Fact-Checking
                report(ProductionStage.RESEARCH, "Researching verified scholarship & cross-checking chronology...", 0.08f)
                val research = aiService.conductResearch(
                    context = appContext,
                    topic = effectiveTopic,
                    category = currentDraft.category,
                    narrationPreset = currentDraft.narrationPreset,
                    userTranscript = currentDraft.transcript,
                    userSources = currentDraft.userSources,
                    attachments = currentDraft.attachments
                )
                completed.add(ProductionStage.RESEARCH)

                // Stage 2, 3 & 4: Full-Length Automated Chapter-Preserving Storyboard & Voiceover
                report(ProductionStage.SCRIPT, "Automating full ${currentDraft.durationMinutes}-minute chapter voiceovers & storyboard...", 0.16f)
                val generatedScenes = aiService.generateStoryboard(
                    topic = effectiveTopic,
                    research = research,
                    category = currentDraft.category,
                    narrationPreset = currentDraft.narrationPreset,
                    chapters = currentDraft.chapters,
                    durationMinutes = currentDraft.durationMinutes,
                    outputFormat = currentDraft.outputFormat,
                    userTranscript = currentDraft.transcript,
                    onBatchProgress = { doneBatches, totalBatches, msg ->
                        val frac = 0.16f + 0.18f * (doneBatches.toFloat() / totalBatches.coerceAtLeast(1).toFloat())
                        report(ProductionStage.SCRIPT, msg, frac)
                    }
                )
                completed.add(ProductionStage.SCRIPT)
                val plannedTotalSec = generatedScenes.sumOf { it.durationSeconds }
                report(
                    ProductionStage.STORYBOARD,
                    "Assembling ${generatedScenes.size} unique frames (~${plannedTotalSec / 60}m ${plannedTotalSec % 60}s) with smooth transitions...",
                    0.36f
                )
                completed.add(ProductionStage.STORYBOARD)

                report(
                    ProductionStage.NARRATION,
                    "Automated full-length ${currentDraft.narrationPreset.displayName} narration locked across chapters...",
                    0.42f
                )
                completed.add(ProductionStage.NARRATION)

                val assembledScript = currentDraft.transcript.ifBlank {
                    generatedScenes.joinToString("\n\n") { "[${it.chapterTitle}] ${it.narrationText}" }
                }

                val effectiveChapters = generatedScenes
                    .map { it.chapterTitle.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(16)
                    .ifEmpty { currentDraft.chapters.take(16) }

                val initialProject = DocumentaryProject(
                    userId = currentUserId,
                    title = research.title,
                    topic = effectiveTopic,
                    category = currentDraft.category.name,
                    narrationPreset = currentDraft.narrationPreset.name,
                    durationMinutes = (plannedTotalSec / 60).coerceAtLeast(currentDraft.durationMinutes).coerceIn(1, 120),
                    outputFormat = currentDraft.outputFormat.name,
                    ultraHdEnabled = currentDraft.ultraHdEnabled,
                    colorGrade = currentDraft.colorGrade.name,
                    soundscape = currentDraft.soundscape.name,
                    status = "PRODUCING",
                    logline = research.logline,
                    historicalPeriod = research.historicalPeriod,
                    userTranscript = assembledScript.take(20000),
                    chapters = effectiveChapters,
                    researchSummary = research.researchSummary,
                    establishedFacts = research.establishedFacts,
                    disputedAccounts = research.disputedAccounts,
                    pronunciationGuide = research.pronunciationGuide,
                    sources = research.sources.map { it.toMap() },
                    timelineEvents = research.timelineEvents.map { it.toMap() },
                    sceneCount = generatedScenes.size
                )

                val docId = repository.createProject(initialProject).getOrElse { err ->
                    throw IllegalStateException(err.localizedMessage ?: "Failed to save documentary project.")
                }
                createdDocId = docId

                // Stage 5: Unique Historical Visual Generation (Runs safely in background!)
                val scenesWithVisuals = mutableListOf<DocumentaryScene>()
                val visualErrors = mutableMapOf<String, String>()
                val generatedSummaries = mutableListOf<String>()
                val totalScenes = generatedScenes.size.coerceAtLeast(1)

                generatedScenes.forEachIndexed { idx, scene ->
                    if (idx > 0) delay(750L)
                    report(
                        ProductionStage.VISUAL_GENERATION,
                        "Generating unique visual frame ${idx + 1}/$totalScenes: ${scene.sceneTitle}...",
                        0.45f + 0.30f * (idx.toFloat() / totalScenes.toFloat())
                    )
                    val imagePath = try {
                        aiService.generateHistoricalVisual(
                            context = appContext,
                            docId = docId,
                            sceneIndex = idx,
                            scene = scene,
                            historicalPeriod = research.historicalPeriod,
                            outputFormat = currentDraft.outputFormat,
                            previousSceneSummaries = generatedSummaries
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Historical visual generation failed for frame $idx", e)
                        visualErrors["idx_$idx"] = aiService.formatDetailedAiError(e, "Frame ${idx + 1} visual")
                        ""
                    }
                    generatedSummaries.add("${scene.sceneTitle} (${scene.visualStyleEnum().displayName})")
                    scenesWithVisuals.add(scene.copy(docId = docId, localImagePath = imagePath))
                }
                completed.add(ProductionStage.VISUAL_GENERATION)

                // Stage 6, 7, 8: Editing, Sound Design, Subtitles
                report(ProductionStage.EDITING, "Matching smooth transitions, camera motions & color grading...", 0.78f)
                completed.add(ProductionStage.EDITING)

                report(ProductionStage.SOUND_DESIGN, "Configuring ${currentDraft.soundscape.displayName} score & sound cues...", 0.83f)
                completed.add(ProductionStage.SOUND_DESIGN)

                report(ProductionStage.SUBTITLES, "Synchronizing multilingual subtitles & chapter lower-thirds...", 0.87f)
                completed.add(ProductionStage.SUBTITLES)

                // Stage 9: Documentary Quality Control Audit
                report(ProductionStage.QUALITY_CONTROL, "Running 8-point Documentary Quality Control audit...", 0.91f)
                val qc = try {
                    aiService.runQualityControlAudit(initialProject.copy(id = docId), scenesWithVisuals)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "QC audit hit transient error; flagging for manual re-run", e)
                    null
                }
                completed.add(ProductionStage.QUALITY_CONTROL)

                // Stage 10: Final Assembly & Cloud Persistence
                report(ProductionStage.FINAL_ASSEMBLY, "Saving complete documentary studio project to cloud...", 0.96f)
                val savedSceneIds = repository.saveScenesBatch(docId, scenesWithVisuals).getOrElse { err ->
                    throw IllegalStateException(err.localizedMessage ?: "Failed to save storyboard scenes.")
                }

                val mappedErrors = mutableMapOf<String, String>()
                savedSceneIds.forEachIndexed { idx, sceneId ->
                    visualErrors["idx_$idx"]?.let { msg -> mappedErrors[sceneId] = msg }
                }
                _sceneErrors.value = mappedErrors

                repository.updateProject(
                    docId = docId,
                    updates = mapOf(
                        "status" to "READY",
                        "sceneCount" to scenesWithVisuals.size.coerceIn(0, 60),
                        "qcScore" to (qc?.qcScore ?: 0).coerceIn(0, 100),
                        "qcSummary" to (qc?.qcSummary ?: "Tap 'Re-run QC Audit' to complete automated verification.").take(2000),
                        "qcChecks" to (qc?.checks?.take(20)?.map { it.toMap() } ?: emptyList())
                    )
                )
                completed.add(ProductionStage.FINAL_ASSEMBLY)

                BackgroundProductionManager.setProductionProgress(
                    ProductionProgress(active = false, completedStages = completed)
                )
                _draft.update { it.copy(topic = "", transcript = "", userSources = emptyList(), attachments = emptyList()) }
                _scriptSuggestion.value = null
                if (mappedErrors.isNotEmpty()) {
                    BackgroundProductionManager.postBanner(
                        "${scenesWithVisuals.size - mappedErrors.size}/${scenesWithVisuals.size} frames rendered. Open Gemini Images or Storyboard to generate missing frames."
                    )
                } else {
                    BackgroundProductionManager.postBanner("Documentary ready with full automated chapter voiceovers.")
                }
                BackgroundProductionManager.markCompletedDocId(docId)
                withContext(Dispatchers.Main.immediate) {
                    onReadyToOpen(docId)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Documentary production timed out during $activeStageLabel", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                BackgroundProductionManager.updateProductionProgress {
                    it.copy(
                        active = false,
                        errorMessage = "$activeStageLabel timed out. Please check your connection and try again."
                    )
                }
            } catch (e: CancellationException) {
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                BackgroundProductionManager.setProductionProgress(ProductionProgress(active = false))
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Documentary production failed during $activeStageLabel", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                BackgroundProductionManager.updateProductionProgress {
                    it.copy(
                        active = false,
                        errorMessage = aiService.formatDetailedAiError(e, activeStageLabel)
                    )
                }
            }
        }
    }

    fun cancelProduction(context: Context) {
        BackgroundProductionManager.cancelProduction(context)
    }

    fun dismissProductionError() {
        BackgroundProductionManager.updateProductionProgress { it.copy(errorMessage = null) }
    }

    // --- DEDICATED AI SCRIPT-TO-STORYBOARD CREATOR (FULL-LENGTH UNIQUE FRAMES) ---

    fun buildStoryboardFromScript(
        context: Context,
        fullScript: String,
        targetFrameCount: Int,
        preferredTransition: TransitionMode?,
        autoGenerateAllFrames: Boolean
    ) {
        val project = activeProject.value ?: return
        val cleanedScript = fullScript.trim()
        if (cleanedScript.length < 20) {
            BackgroundProductionManager.postBanner("Enter or paste at least a short documentary script to build the storyboard.")
            return
        }
        val appContext = context.applicationContext

        BackgroundProductionManager.launchStoryboard(
            context = appContext,
            title = "Storyboard: ${project.title.take(36)}"
        ) {
            val safeFrameCount = targetFrameCount.coerceIn(4, 36)
            BackgroundProductionManager.setStoryboardState(
                StoryboardCreatorUiState(
                    running = true,
                    progress = 0.04f,
                    statusText = "Analyzing full script & automating chapters across $safeFrameCount frames...",
                    completedFrames = 0,
                    totalFrames = safeFrameCount
                )
            )
            _sceneErrors.value = emptyMap()

            try {
                val sourcesSummary = project.parsedSources()
                    .joinToString("; ") { "${it.title} (${it.authorOrOrigin}, ${it.year})" }
                val disputedSummary = project.disputedAccounts.joinToString("; ")

                // Step 1: Batched AI Script-to-Frame Storyboard Breakdown with Automated Full-Script Chapter Voiceovers
                val plannedFrames = aiService.generateFullScriptStoryboard(
                    title = project.title,
                    topic = project.topic,
                    historicalPeriod = project.historicalPeriod,
                    category = project.categoryEnum(),
                    narrationPreset = project.narrationEnum(),
                    chapters = project.chapters,
                    outputFormat = project.outputFormatEnum(),
                    fullScript = cleanedScript,
                    verifiedSourcesSummary = sourcesSummary,
                    disputedSummary = disputedSummary,
                    targetFrameCount = safeFrameCount,
                    targetDurationMinutes = project.durationMinutes.coerceIn(1, 120),
                    preferredTransition = preferredTransition,
                    preserveUserScriptVerbatim = true,
                    onBatchProgress = { doneBatches, totalBatches, msg ->
                        val frac = 0.06f + 0.24f * (doneBatches.toFloat() / totalBatches.coerceAtLeast(1).toFloat())
                        BackgroundProductionManager.updateStoryboardState {
                            it.copy(progress = frac, statusText = msg)
                        }
                        BackgroundProductionManager.updateNotification(appContext, "Storyboard: ${project.title.take(36)}", msg, frac)
                    }
                )

                // Step 2: Persist the full storyboard structure to Firestore immediately
                BackgroundProductionManager.updateStoryboardState {
                    it.copy(
                        progress = 0.32f,
                        statusText = "Saving ${plannedFrames.size} chapter-synced storyboard beats...",
                        totalFrames = plannedFrames.size
                    )
                }

                withContext(Dispatchers.IO) {
                    val dir = File(appContext.filesDir, "documentaries/${project.id}")
                    dir.listFiles()?.filter { it.name.endsWith(".png") }?.forEach { it.delete() }
                }

                val savedSceneIds = repository.replaceProjectScenes(project.id, plannedFrames).getOrElse { err ->
                    throw IllegalStateException(err.localizedMessage ?: "Failed to save new storyboard.")
                }

                val syncedChapters = plannedFrames.map { it.chapterTitle.trim() }.filter { it.isNotBlank() }.distinct().take(16)
                repository.updateProject(
                    docId = project.id,
                    updates = mapOf(
                        "userTranscript" to cleanedScript.take(20000),
                        "chapters" to syncedChapters.ifEmpty { project.chapters.take(16) },
                        "sceneCount" to plannedFrames.size.coerceIn(0, 60)
                    )
                )

                // Step 3: Render unique AI image for every single frame (runs in background!)
                if (autoGenerateAllFrames) {
                    val priorSummaries = mutableListOf<String>()
                    var failedCount = 0

                    plannedFrames.forEachIndexed { idx, scene ->
                        if (idx > 0) delay(750L)
                        val sceneId = savedSceneIds.getOrNull(idx) ?: return@forEachIndexed
                        _busySceneIds.update { it + sceneId }
                        val frac = 0.34f + 0.64f * (idx.toFloat() / plannedFrames.size.coerceAtLeast(1).toFloat())
                        val msg = "Rendering unique AI frame ${idx + 1}/${plannedFrames.size}: ${scene.sceneTitle}..."
                        BackgroundProductionManager.updateStoryboardState {
                            it.copy(
                                progress = frac,
                                statusText = msg,
                                completedFrames = idx,
                                totalFrames = plannedFrames.size
                            )
                        }
                        BackgroundProductionManager.updateNotification(appContext, "Rendering Frames: ${project.title.take(30)}", msg, frac)
                        try {
                            val imagePath = aiService.generateHistoricalVisual(
                                context = appContext,
                                docId = project.id,
                                sceneIndex = idx,
                                scene = scene,
                                historicalPeriod = project.historicalPeriod,
                                outputFormat = project.outputFormatEnum(),
                                previousSceneSummaries = priorSummaries
                            )
                            repository.updateScene(
                                docId = project.id,
                                sceneId = sceneId,
                                updates = mapOf("localImagePath" to imagePath.take(500))
                            )
                            priorSummaries.add("${scene.sceneTitle} (${scene.visualStyleEnum().displayName})")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failedCount++
                            Log.e(TAG, "Storyboard Creator failed rendering frame ${idx + 1}", e)
                            _sceneErrors.update {
                                it + (sceneId to aiService.formatDetailedAiError(e, "Frame ${idx + 1}"))
                            }
                        } finally {
                            _busySceneIds.update { it - sceneId }
                        }
                    }

                    val summaryMsg = if (failedCount == 0) {
                        "Storyboard complete: ${plannedFrames.size} unique frames & full automated chapter voiceovers ready."
                    } else {
                        "Storyboard built (${plannedFrames.size - failedCount}/${plannedFrames.size} frames rendered). Open Gemini Images or tap 'Generate Missing Frames' for remaining scenes."
                    }
                    BackgroundProductionManager.setStoryboardState(
                        StoryboardCreatorUiState(
                            running = false,
                            progress = 1f,
                            statusText = summaryMsg,
                            completedFrames = plannedFrames.size - failedCount,
                            totalFrames = plannedFrames.size
                        )
                    )
                    BackgroundProductionManager.postBanner(summaryMsg)
                } else {
                    BackgroundProductionManager.setStoryboardState(
                        StoryboardCreatorUiState(
                            running = false,
                            progress = 1f,
                            statusText = "${plannedFrames.size} chapter-synced storyboard beats ready. Use Gemini Images tab or 'Generate Missing Frames' to create visuals.",
                            completedFrames = 0,
                            totalFrames = plannedFrames.size
                        )
                    )
                }
            } catch (e: CancellationException) {
                BackgroundProductionManager.setStoryboardState(StoryboardCreatorUiState(running = false))
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Storyboard Creator failed", e)
                BackgroundProductionManager.setStoryboardState(
                    StoryboardCreatorUiState(
                        running = false,
                        errorMessage = aiService.formatDetailedAiError(e, "AI Storyboard Creator")
                    )
                )
            }
        }
    }

    fun generateAllMissingFrames(context: Context) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        val missing = scenes.filter { s ->
            s.localImagePath.isBlank() || !File(s.localImagePath).exists()
        }
        if (missing.isEmpty()) {
            BackgroundProductionManager.postBanner("All ${scenes.size} storyboard frames already have unique images.")
            return
        }
        val appContext = context.applicationContext

        BackgroundProductionManager.launchStoryboard(
            context = appContext,
            title = "Rendering ${missing.size} Missing Frames"
        ) {
            BackgroundProductionManager.setStoryboardState(
                StoryboardCreatorUiState(
                    running = true,
                    progress = 0.05f,
                    statusText = "Rendering ${missing.size} missing unique video frames in background...",
                    completedFrames = 0,
                    totalFrames = missing.size
                )
            )
            val existingSummaries = scenes
                .filter { it.localImagePath.isNotBlank() && File(it.localImagePath).exists() }
                .map { "${it.sceneTitle} (${it.visualStyleEnum().displayName})" }
                .toMutableList()

            var generatedCount = 0
            try {
                missing.forEachIndexed { i, scene ->
                    if (i > 0) delay(750L)
                    _busySceneIds.update { it + scene.id }
                    _sceneErrors.update { it - scene.id }
                    val frac = (i.toFloat() / missing.size.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.95f)
                    val msg = "Rendering unique frame ${i + 1}/${missing.size}: ${scene.sceneTitle}..."
                    BackgroundProductionManager.updateStoryboardState {
                        it.copy(
                            progress = frac,
                            statusText = msg,
                            completedFrames = generatedCount,
                            totalFrames = missing.size
                        )
                    }
                    BackgroundProductionManager.updateNotification(appContext, "Rendering Frames", msg, frac)
                    try {
                        val path = aiService.generateHistoricalVisual(
                            context = appContext,
                            docId = project.id,
                            sceneIndex = scene.orderIndex,
                            scene = scene,
                            historicalPeriod = project.historicalPeriod,
                            outputFormat = project.outputFormatEnum(),
                            previousSceneSummaries = existingSummaries
                        )
                        repository.updateScene(
                            docId = project.id,
                            sceneId = scene.id,
                            updates = mapOf("localImagePath" to path.take(500))
                        )
                        existingSummaries.add("${scene.sceneTitle} (${scene.visualStyleEnum().displayName})")
                        generatedCount++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed generating missing frame ${scene.orderIndex + 1}", e)
                        _sceneErrors.update {
                            it + (scene.id to aiService.formatDetailedAiError(e, "Frame ${scene.orderIndex + 1}"))
                        }
                    } finally {
                        _busySceneIds.update { it - scene.id }
                    }
                }
                BackgroundProductionManager.setStoryboardState(
                    StoryboardCreatorUiState(
                        running = false,
                        progress = 1f,
                        statusText = "Rendered $generatedCount/${missing.size} missing frames.",
                        completedFrames = generatedCount,
                        totalFrames = missing.size
                    )
                )
            } catch (e: CancellationException) {
                BackgroundProductionManager.setStoryboardState(StoryboardCreatorUiState(running = false))
                throw e
            }
        }
    }

    /**
     * One-tap automated full-length chapter-preserving voiceover sync.
     * Re-aligns 100% of the full script verbatim across chapters and scenes and calibrates
     * every scene's duration to the selected voice preset without any manual voiceover editing.
     */
    fun autoSyncFullScriptVoiceover() {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.isEmpty()) return

        val sourceScript = project.userTranscript.trim().ifBlank {
            scenes.joinToString("\n\n") { "[${it.chapterTitle}] ${it.narrationText}" }
        }
        if (sourceScript.isBlank()) {
            BackgroundProductionManager.postBanner("No script found to sync voiceover.")
            return
        }

        viewModelScope.launch {
            val preset = project.narrationEnum()
            val aligned = ScriptVoiceoverAutomationEngine.alignScenesToFullScript(
                scenes = scenes,
                fullScript = sourceScript,
                fallbackChapters = project.chapters,
                preset = preset
            )
            if (aligned.isEmpty()) return@launch

            val summary = ScriptVoiceoverAutomationEngine.computeVoiceoverSummary(aligned, preset)
            if (aligned.size == scenes.size) {
                aligned.forEachIndexed { idx, updated ->
                    val existing = scenes[idx]
                    repository.updateScene(
                        docId = project.id,
                        sceneId = existing.id,
                        updates = mapOf(
                            "chapterTitle" to updated.chapterTitle.take(160),
                            "narrationText" to updated.narrationText.take(5000),
                            "subtitleCue" to updated.subtitleCue.take(5000),
                            "durationSeconds" to updated.durationSeconds.coerceIn(4, 300)
                        )
                    )
                }
            } else {
                repository.replaceProjectScenes(project.id, aligned)
                repository.updateProject(
                    docId = project.id,
                    updates = mapOf(
                        "sceneCount" to aligned.size.coerceIn(0, 60),
                        "chapters" to summary.chapterNames.take(16).ifEmpty { project.chapters.take(16) }
                    )
                )
            }
            BackgroundProductionManager.postBanner(
                "Automated full voiceover synced: ${summary.totalWords} words • ${summary.chapterCount} chapters • ${summary.formattedRuntime}"
            )
        }
    }

    // --- MANUAL GOOGLE GEMINI IMAGE STUDIO (BACKGROUND-SAFE) ---

    fun draftGeminiPromptFromScript(
        scene: DocumentaryScene?,
        scriptBeat: String,
        style: HistoricalVisualStyle,
        onDrafted: (String) -> Unit
    ) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            BackgroundProductionManager.updateGeminiImageState {
                it.copy(draftingPrompt = true, errorMessage = null)
            }
            try {
                val drafted = aiService.draftVisualPromptFromScriptBeat(
                    scriptBeat = scriptBeat.ifBlank { project.userTranscript.ifBlank { project.topic } },
                    chapterTitle = scene?.chapterTitle ?: project.chapters.firstOrNull().orEmpty(),
                    topic = project.topic.ifBlank { project.title },
                    historicalPeriod = project.historicalPeriod,
                    style = style
                )
                onDrafted(drafted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Draft Gemini visual prompt failed", e)
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(errorMessage = aiService.formatDetailedAiError(e, "Draft Prompt From Script"))
                }
            } finally {
                BackgroundProductionManager.updateGeminiImageState { it.copy(draftingPrompt = false) }
            }
        }
    }

    fun generateManualGeminiImage(
        context: Context,
        prompt: String,
        style: HistoricalVisualStyle,
        outputFormat: OutputFormat,
        modelOption: GeminiImageModelOption
    ) {
        val project = activeProject.value ?: return
        val appContext = context.applicationContext
        val personalKey = GeminiAccountPrefs.getPersonalApiKey(appContext).takeIf { it.isNotBlank() }

        BackgroundProductionManager.launchGeminiImageTask(
            context = appContext,
            title = "Google Gemini Image Studio"
        ) {
            val modeLabel = if (personalKey != null) "Personal Gemini Key" else "Google Account"
            val statusMsg = "Generating with ${modelOption.displayName} ($modeLabel)..."
            BackgroundProductionManager.updateGeminiImageState {
                it.copy(
                    generating = true,
                    statusText = statusMsg,
                    errorMessage = null
                )
            }
            BackgroundProductionManager.updateNotification(appContext, "Google Gemini Image Studio", statusMsg, 0.35f)
            try {
                val path = aiService.generateManualGeminiImage(
                    context = appContext,
                    docId = project.id,
                    prompt = prompt,
                    style = style,
                    outputFormat = outputFormat,
                    modelOption = modelOption,
                    personalApiKey = personalKey
                )
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(
                        generating = false,
                        statusText = "Gemini image generated successfully.",
                        lastGeneratedImagePath = path,
                        lastGeneratedPrompt = prompt,
                        errorMessage = null
                    )
                }
                BackgroundProductionManager.postBanner("Google Gemini image ready! Apply it to a scene or save to Gallery.")
            } catch (e: CancellationException) {
                BackgroundProductionManager.updateGeminiImageState { it.copy(generating = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Manual Gemini image generation failed", e)
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(
                        generating = false,
                        errorMessage = aiService.formatDetailedAiError(e, "Google Gemini Image")
                    )
                }
            }
        }
    }

    fun applyGeminiImageToScene(scene: DocumentaryScene, imagePath: String) {
        val project = activeProject.value ?: return
        if (imagePath.isBlank()) return
        viewModelScope.launch {
            repository.updateScene(
                docId = project.id,
                sceneId = scene.id,
                updates = mapOf(
                    "localImagePath" to imagePath.take(500),
                    "reconstructionLabeled" to true
                )
            ).onSuccess {
                BackgroundProductionManager.postBanner("Applied Gemini image to Scene #${scene.orderIndex + 1} (${scene.sceneTitle}).")
            }.onFailure { err ->
                BackgroundProductionManager.postBanner(err.localizedMessage ?: "Failed to attach image to scene.")
            }
        }
    }

    fun batchGenerateMissingWithGemini(
        context: Context,
        modelOption: GeminiImageModelOption,
        outputFormat: OutputFormat
    ) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        val missing = scenes.filter { it.localImagePath.isBlank() || !File(it.localImagePath).exists() }
        if (missing.isEmpty()) {
            BackgroundProductionManager.postBanner("All ${scenes.size} script scenes already have images.")
            return
        }
        val appContext = context.applicationContext
        val personalKey = GeminiAccountPrefs.getPersonalApiKey(appContext).takeIf { it.isNotBlank() }

        BackgroundProductionManager.launchGeminiImageTask(
            context = appContext,
            title = "Gemini Batch (${missing.size} Scenes)"
        ) {
            BackgroundProductionManager.updateGeminiImageState {
                it.copy(
                    batchRunning = true,
                    batchProgress = 0.05f,
                    statusText = "Starting background Gemini generation for ${missing.size} script scenes...",
                    errorMessage = null
                )
            }
            var completed = 0
            try {
                missing.forEachIndexed { idx, scene ->
                    if (idx > 0) delay(750L)
                    val frac = (idx.toFloat() / missing.size.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.95f)
                    val msg = "Gemini rendering scene ${idx + 1}/${missing.size}: ${scene.sceneTitle}..."
                    BackgroundProductionManager.updateGeminiImageState {
                        it.copy(batchProgress = frac, statusText = msg)
                    }
                    BackgroundProductionManager.updateNotification(appContext, "Gemini Batch Images", msg, frac)
                    try {
                        val prompt = scene.visualPrompt.ifBlank {
                            "Historical documentary frame for ${scene.chapterTitle}: ${scene.sceneTitle}. ${scene.narrationText.take(260)}"
                        }
                        val path = aiService.generateManualGeminiImage(
                            context = appContext,
                            docId = project.id,
                            prompt = prompt,
                            style = scene.visualStyleEnum(),
                            outputFormat = outputFormat,
                            modelOption = modelOption,
                            personalApiKey = personalKey
                        )
                        repository.updateScene(
                            docId = project.id,
                            sceneId = scene.id,
                            updates = mapOf("localImagePath" to path.take(500))
                        )
                        completed++
                        BackgroundProductionManager.updateGeminiImageState {
                            it.copy(lastGeneratedImagePath = path)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Batch Gemini image failed for scene ${scene.orderIndex + 1}", e)
                        BackgroundProductionManager.updateGeminiImageState {
                            it.copy(errorMessage = aiService.formatDetailedAiError(e, "Scene ${scene.orderIndex + 1}"))
                        }
                    }
                }
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(
                        batchRunning = false,
                        batchProgress = 1f,
                        statusText = "Generated $completed/${missing.size} script scenes with Google Gemini."
                    )
                }
                BackgroundProductionManager.postBanner("Gemini generated $completed/${missing.size} script images.")
            } catch (e: CancellationException) {
                BackgroundProductionManager.updateGeminiImageState { it.copy(batchRunning = false) }
                throw e
            }
        }
    }

    /**
     * One-tap Gemini shortcut: generates unique script-grounded Gemini artwork for every scene
     * in a single chapter and automatically applies it to that chapter's scenes in the background.
     */
    fun generateAndApplyGeminiImageForChapter(
        context: Context,
        chapterTitle: String,
        modelOption: GeminiImageModelOption = GeminiAccountPrefs.getPreferredImageModel(context),
        outputFormat: OutputFormat? = null
    ) {
        val project = activeProject.value ?: return
        val targetScenes = activeScenes.value.filter { it.chapterTitle.equals(chapterTitle, ignoreCase = true) }
        if (targetScenes.isEmpty()) {
            BackgroundProductionManager.postBanner("No scenes found for chapter \"$chapterTitle\".")
            return
        }
        val appContext = context.applicationContext
        val effectiveFormat = outputFormat ?: project.outputFormatEnum()
        val personalKey = GeminiAccountPrefs.getPersonalApiKey(appContext).takeIf { it.isNotBlank() }

        BackgroundProductionManager.launchGeminiImageTask(
            context = appContext,
            title = "Gemini Chapter: ${chapterTitle.take(28)}"
        ) {
            BackgroundProductionManager.updateGeminiImageState {
                it.copy(
                    batchRunning = true,
                    batchProgress = 0.06f,
                    statusText = "Creating Gemini visuals for \"$chapterTitle\" (${targetScenes.size} scenes)...",
                    errorMessage = null
                )
            }
            var completed = 0
            try {
                targetScenes.forEachIndexed { idx, scene ->
                    if (idx > 0) delay(700L)
                    _busySceneIds.update { it + scene.id }
                    _sceneErrors.update { it - scene.id }
                    val frac = ((idx + 0.25f) / targetScenes.size.coerceAtLeast(1).toFloat()).coerceIn(0.08f, 0.94f)
                    val msg = "Chapter \"${chapterTitle.take(22)}\" (${idx + 1}/${targetScenes.size}): ${scene.sceneTitle}..."
                    BackgroundProductionManager.updateGeminiImageState {
                        it.copy(batchProgress = frac, statusText = msg)
                    }
                    BackgroundProductionManager.updateNotification(appContext, "Gemini Chapter Art", msg, frac)
                    try {
                        val scriptPrompt = buildScriptGroundedChapterPrompt(project, scene)
                        val path = aiService.generateManualGeminiImage(
                            context = appContext,
                            docId = project.id,
                            prompt = scriptPrompt,
                            style = scene.visualStyleEnum(),
                            outputFormat = effectiveFormat,
                            modelOption = modelOption,
                            personalApiKey = personalKey
                        )
                        repository.updateScene(
                            docId = project.id,
                            sceneId = scene.id,
                            updates = mapOf(
                                "localImagePath" to path.take(500),
                                "reconstructionLabeled" to true
                            )
                        )
                        completed++
                        BackgroundProductionManager.updateGeminiImageState {
                            it.copy(lastGeneratedImagePath = path, lastGeneratedPrompt = scriptPrompt)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Chapter Gemini image failed for ${scene.sceneTitle}", e)
                        val detailed = aiService.formatDetailedAiError(e, "Chapter ${chapterTitle.take(24)}")
                        _sceneErrors.update { it + (scene.id to detailed) }
                        BackgroundProductionManager.updateGeminiImageState { it.copy(errorMessage = detailed) }
                    } finally {
                        _busySceneIds.update { it - scene.id }
                    }
                }
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(
                        batchRunning = false,
                        batchProgress = 1f,
                        statusText = "Applied Gemini images to $completed/${targetScenes.size} scenes in \"$chapterTitle\"."
                    )
                }
                BackgroundProductionManager.postBanner("Applied Gemini visuals to \"$chapterTitle\" ($completed/${targetScenes.size}).")
            } catch (e: CancellationException) {
                BackgroundProductionManager.updateGeminiImageState { it.copy(batchRunning = false) }
                throw e
            }
        }
    }

    /**
     * Master one-tap Gemini shortcut: generates unique script-grounded Gemini visuals for EVERY
     * chapter in the documentary in chronological order and applies them automatically in the background.
     */
    fun generateAndApplyGeminiImagesForAllChapters(
        context: Context,
        modelOption: GeminiImageModelOption = GeminiAccountPrefs.getPreferredImageModel(context),
        outputFormat: OutputFormat? = null,
        onlyMissing: Boolean = false
    ) {
        val project = activeProject.value ?: return
        val allScenes = activeScenes.value
        val targets = if (onlyMissing) {
            allScenes.filter { it.localImagePath.isBlank() || !File(it.localImagePath).exists() }
        } else {
            allScenes
        }
        if (targets.isEmpty()) {
            BackgroundProductionManager.postBanner("All chapters already have Gemini artwork applied.")
            return
        }
        val appContext = context.applicationContext
        val effectiveFormat = outputFormat ?: project.outputFormatEnum()
        val personalKey = GeminiAccountPrefs.getPersonalApiKey(appContext).takeIf { it.isNotBlank() }
        val chapterCount = targets.map { it.chapterTitle }.distinct().size

        BackgroundProductionManager.launchGeminiImageTask(
            context = appContext,
            title = "Gemini All Chapters ($chapterCount)"
        ) {
            BackgroundProductionManager.updateGeminiImageState {
                it.copy(
                    batchRunning = true,
                    batchProgress = 0.04f,
                    statusText = "Generating & applying Gemini images across $chapterCount chapters (${targets.size} scenes)...",
                    errorMessage = null
                )
            }
            var completed = 0
            try {
                targets.forEachIndexed { idx, scene ->
                    if (idx > 0) delay(700L)
                    _busySceneIds.update { it + scene.id }
                    _sceneErrors.update { it - scene.id }
                    val frac = ((idx + 0.2f) / targets.size.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.96f)
                    val msg = "Ch. ${scene.chapterTitle.take(20)} • Frame ${idx + 1}/${targets.size}: ${scene.sceneTitle}..."
                    BackgroundProductionManager.updateGeminiImageState {
                        it.copy(batchProgress = frac, statusText = msg)
                    }
                    BackgroundProductionManager.updateNotification(appContext, "Gemini All Chapters", msg, frac)
                    try {
                        val scriptPrompt = buildScriptGroundedChapterPrompt(project, scene)
                        val path = aiService.generateManualGeminiImage(
                            context = appContext,
                            docId = project.id,
                            prompt = scriptPrompt,
                            style = scene.visualStyleEnum(),
                            outputFormat = effectiveFormat,
                            modelOption = modelOption,
                            personalApiKey = personalKey
                        )
                        repository.updateScene(
                            docId = project.id,
                            sceneId = scene.id,
                            updates = mapOf(
                                "localImagePath" to path.take(500),
                                "reconstructionLabeled" to true
                            )
                        )
                        completed++
                        BackgroundProductionManager.updateGeminiImageState {
                            it.copy(lastGeneratedImagePath = path, lastGeneratedPrompt = scriptPrompt)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "All-chapter Gemini shortcut failed for frame ${scene.orderIndex + 1}", e)
                        val detailed = aiService.formatDetailedAiError(e, "Frame ${scene.orderIndex + 1}")
                        _sceneErrors.update { it + (scene.id to detailed) }
                        BackgroundProductionManager.updateGeminiImageState { it.copy(errorMessage = detailed) }
                    } finally {
                        _busySceneIds.update { it - scene.id }
                    }
                }
                BackgroundProductionManager.updateGeminiImageState {
                    it.copy(
                        batchRunning = false,
                        batchProgress = 1f,
                        statusText = "Gemini created & applied artwork for $completed/${targets.size} chapter scenes."
                    )
                }
                BackgroundProductionManager.postBanner("Applied Gemini images to $completed/${targets.size} scenes across $chapterCount chapters.")
            } catch (e: CancellationException) {
                BackgroundProductionManager.updateGeminiImageState { it.copy(batchRunning = false) }
                throw e
            }
        }
    }

    private fun buildScriptGroundedChapterPrompt(project: DocumentaryProject, scene: DocumentaryScene): String {
        val baseVisual = scene.visualPrompt.trim()
        val scriptBeat = scene.narrationText.trim().take(280)
        val period = project.historicalPeriod.ifBlank { scene.dateLabel }
        val location = scene.locationLabel.ifBlank { project.topic }
        return buildString {
            append("Documentary chapter: ${scene.chapterTitle}. Scene: ${scene.sceneTitle}. ")
            if (baseVisual.isNotBlank()) {
                append(baseVisual)
                append(". ")
            }
            if (scriptBeat.isNotBlank()) {
                append("Grounded strictly in script narration: \"$scriptBeat\". ")
            }
            if (period.isNotBlank()) append("Era: $period. ")
            if (location.isNotBlank()) append("Setting: $location. ")
            append("Distinct cinematic framing, rich authentic lighting, zero embedded text or watermarks.")
        }.take(1200)
    }

    fun cancelGeminiImageTask(context: Context) {
        BackgroundProductionManager.cancelGeminiImageTask(context)
    }

    fun dismissGeminiImageError() {
        BackgroundProductionManager.updateGeminiImageState { it.copy(errorMessage = null) }
    }

    fun cancelStoryboardCreator(context: Context) {
        BackgroundProductionManager.cancelStoryboard(context)
    }

    fun dismissStoryboardCreatorError() {
        BackgroundProductionManager.updateStoryboardState { it.copy(errorMessage = null) }
    }

    fun updateSceneTransitionAndMotion(
        scene: DocumentaryScene,
        transition: TransitionMode,
        motion: CameraMotion
    ) {
        updateSceneTransitionMotionAndEffect(scene, transition, motion, scene.editingEffect())
    }

    fun updateSceneTransitionMotionAndEffect(
        scene: DocumentaryScene,
        transition: TransitionMode,
        motion: CameraMotion,
        effect: EditingEffect
    ) {
        val project = activeProject.value ?: return
        val encoded = DocumentaryScene.encodeTransitionAndMotion(transition, motion, effect)
        viewModelScope.launch {
            repository.updateScene(
                docId = project.id,
                sceneId = scene.id,
                updates = mapOf("transitionStyle" to encoded)
            )
        }
    }

    fun applyEditingEffectToAllScenes(effect: EditingEffect) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.isEmpty()) return
        viewModelScope.launch {
            scenes.forEach { scene ->
                val encoded = DocumentaryScene.encodeTransitionAndMotion(
                    scene.transitionMode(),
                    scene.cameraMotion(),
                    effect
                )
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf("transitionStyle" to encoded)
                )
            }
            BackgroundProductionManager.postBanner("Applied ${effect.displayName} effect across all ${scenes.size} scenes.")
        }
    }

    fun updateSceneDuration(scene: DocumentaryScene, durationSeconds: Int) {
        val project = activeProject.value ?: return
        val clamped = durationSeconds.coerceIn(4, 300)
        viewModelScope.launch {
            repository.updateScene(
                docId = project.id,
                sceneId = scene.id,
                updates = mapOf("durationSeconds" to clamped)
            )
        }
    }

    fun applyTransitionToAllScenes(transition: TransitionMode) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.isEmpty()) return
        viewModelScope.launch {
            scenes.forEach { scene ->
                val encoded = DocumentaryScene.encodeTransitionAndMotion(
                    transition,
                    scene.cameraMotion(),
                    scene.editingEffect()
                )
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf("transitionStyle" to encoded)
                )
            }
            BackgroundProductionManager.postBanner("Applied ${transition.displayName} across all ${scenes.size} connected scenes.")
        }
    }

    fun moveSceneOrder(sceneIndex: Int, delta: Int) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        val target = sceneIndex + delta
        if (sceneIndex !in scenes.indices || target !in scenes.indices) return
        val reordered = scenes.toMutableList()
        val moved = reordered.removeAt(sceneIndex)
        reordered.add(target, moved)
        viewModelScope.launch {
            repository.reorderScenes(project.id, reordered)
        }
    }

    fun deleteSceneFrame(context: Context, scene: DocumentaryScene) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.size <= 1) {
            BackgroundProductionManager.postBanner("A documentary must keep at least one storyboard frame.")
            return
        }
        viewModelScope.launch {
            repository.deleteScene(project.id, scene.id).onSuccess {
                if (scene.localImagePath.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        runCatching { File(scene.localImagePath).delete() }
                    }
                }
                val remaining = scenes.filterNot { it.id == scene.id }
                repository.reorderScenes(project.id, remaining)
                repository.updateProject(project.id, mapOf("sceneCount" to remaining.size.coerceIn(0, 60)))
            }
        }
    }

    // --- SCENE-LEVEL REVISIONS & VISUAL REGENERATION ---

    fun reviseSceneWithAi(
        context: Context,
        scene: DocumentaryScene,
        directorNote: String,
        regenerateVisual: Boolean
    ) {
        val project = activeProject.value ?: return
        if (directorNote.isBlank()) return

        viewModelScope.launch {
            _busySceneIds.update { it + scene.id }
            _sceneErrors.update { it - scene.id }
            try {
                val revised = aiService.reviseScene(project, scene, directorNote)
                var imagePath = revised.localImagePath
                if (regenerateVisual) {
                    val otherSummaries = activeScenes.value
                        .filter { it.id != scene.id }
                        .map { "${it.sceneTitle} (${it.visualStyleEnum().displayName})" }
                    imagePath = aiService.generateHistoricalVisual(
                        context = context,
                        docId = project.id,
                        sceneIndex = scene.orderIndex,
                        scene = revised,
                        historicalPeriod = project.historicalPeriod,
                        outputFormat = project.outputFormatEnum(),
                        previousSceneSummaries = otherSummaries
                    )
                }
                val safeFactStatus = if (revised.factStatus in listOf("ESTABLISHED", "DISPUTED", "RECONSTRUCTION")) {
                    revised.factStatus
                } else {
                    "RECONSTRUCTION"
                }
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf(
                        "sceneTitle" to revised.sceneTitle.ifBlank { scene.sceneTitle }.take(200),
                        "visualStyle" to revised.visualStyle.ifBlank { scene.visualStyle }.take(60),
                        "narrationText" to revised.narrationText.take(5000),
                        "visualPrompt" to revised.visualPrompt.take(2000),
                        "durationSeconds" to revised.durationSeconds.coerceIn(3, 300),
                        "reconstructionLabeled" to revised.reconstructionLabeled,
                        "factStatus" to safeFactStatus,
                        "dateLabel" to revised.dateLabel.take(100),
                        "locationLabel" to revised.locationLabel.take(160),
                        "keyFigures" to revised.keyFigures.take(300),
                        "subtitleCue" to revised.subtitleCue.ifBlank { revised.narrationText }.take(5000),
                        "soundCue" to revised.soundCue.take(300),
                        "transitionStyle" to revised.transitionStyle.ifBlank { "CROSSFADE|ZOOM_IN" }.take(60),
                        "citationRef" to revised.citationRef.take(400),
                        "disputedNote" to revised.disputedNote.take(600),
                        "localImagePath" to imagePath.take(500)
                    )
                ).onFailure { err ->
                    _sceneErrors.update { it + (scene.id to (err.localizedMessage ?: "Failed to save revision")) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scene revision failed", e)
                _sceneErrors.update {
                    it + (scene.id to aiService.formatDetailedAiError(e, "AI Scene Revision"))
                }
            } finally {
                _busySceneIds.update { it - scene.id }
            }
        }
    }

    fun saveManualSceneEdit(
        scene: DocumentaryScene,
        title: String,
        narration: String,
        visualPrompt: String,
        dateLabel: String,
        locationLabel: String,
        reconstructionLabeled: Boolean
    ) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            repository.updateScene(
                docId = project.id,
                sceneId = scene.id,
                updates = mapOf(
                    "sceneTitle" to title.trim().ifBlank { scene.sceneTitle }.take(200),
                    "narrationText" to narration.trim().take(5000),
                    "subtitleCue" to narration.trim().take(5000),
                    "visualPrompt" to visualPrompt.trim().take(2000),
                    "dateLabel" to dateLabel.trim().take(100),
                    "locationLabel" to locationLabel.trim().take(160),
                    "reconstructionLabeled" to reconstructionLabeled
                )
            ).onFailure { err ->
                BackgroundProductionManager.postBanner(err.localizedMessage ?: "Failed to update scene.")
            }
        }
    }

    fun regenerateSceneVisual(context: Context, scene: DocumentaryScene) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            _busySceneIds.update { it + scene.id }
            _sceneErrors.update { it - scene.id }
            try {
                val otherSummaries = activeScenes.value
                    .filter { it.id != scene.id }
                    .map { "${it.sceneTitle} (${it.visualStyleEnum().displayName})" }
                val path = aiService.generateHistoricalVisual(
                    context = context,
                    docId = project.id,
                    sceneIndex = scene.orderIndex,
                    scene = scene,
                    historicalPeriod = project.historicalPeriod,
                    outputFormat = project.outputFormatEnum(),
                    previousSceneSummaries = otherSummaries
                )
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf("localImagePath" to path.take(500))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Visual regeneration failed for scene ${scene.id}", e)
                _sceneErrors.update {
                    it + (scene.id to aiService.formatDetailedAiError(e, "Visual Regeneration"))
                }
            } finally {
                _busySceneIds.update { it - scene.id }
            }
        }
    }

    fun saveCustomSceneImage(
        context: Context,
        scene: DocumentaryScene,
        sourceUri: Uri?,
        sourceFilePath: String?,
        spec: SceneImageEditSpec,
        keepReconstructionLabel: Boolean,
        onComplete: () -> Unit = {}
    ) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            _busySceneIds.update { it + scene.id }
            _sceneErrors.update { it - scene.id }
            try {
                val savedPath = SceneImageEditorEngine.processAndSaveSceneImage(
                    context = context,
                    docId = project.id,
                    sceneIndex = scene.orderIndex,
                    sourceUri = sourceUri,
                    sourceFilePath = sourceFilePath,
                    spec = spec
                )
                val oldPath = scene.localImagePath
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf(
                        "localImagePath" to savedPath.take(500),
                        "reconstructionLabeled" to keepReconstructionLabel
                    )
                ).onSuccess {
                    if (oldPath.isNotBlank() && oldPath != savedPath) {
                        withContext(Dispatchers.IO) {
                            runCatching { File(oldPath).delete() }
                        }
                    }
                    BackgroundProductionManager.postBanner("Saved custom edited image for Frame ${scene.orderIndex + 1}.")
                    onComplete()
                }.onFailure { err ->
                    _sceneErrors.update {
                        it + (scene.id to (err.localizedMessage ?: "Failed to save custom image to Firestore."))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Custom image save failed for scene ${scene.id}", e)
                _sceneErrors.update {
                    it + (scene.id to (e.localizedMessage ?: "Failed to process custom image."))
                }
            } finally {
                _busySceneIds.update { it - scene.id }
            }
        }
    }

    fun rerunQualityControlAudit() {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.isEmpty()) return

        viewModelScope.launch {
            _qcRunning.value = true
            try {
                val qc = aiService.runQualityControlAudit(project, scenes)
                repository.updateProject(
                    docId = project.id,
                    updates = mapOf(
                        "qcScore" to qc.qcScore.coerceIn(0, 100),
                        "qcSummary" to qc.qcSummary.take(2000),
                        "qcChecks" to qc.checks.take(20).map { it.toMap() }
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "QC audit failed", e)
                BackgroundProductionManager.postBanner(aiService.formatDetailedAiError(e, "Quality Control Audit"))
            } finally {
                _qcRunning.value = false
            }
        }
    }

    fun updateActiveProjectSettings(
        colorGrade: ColorGradePreset? = null,
        soundscape: SoundscapePreset? = null,
        narrationPreset: NarrationPreset? = null
    ) {
        val project = activeProject.value ?: return
        val updates = mutableMapOf<String, Any>()
        if (colorGrade != null) updates["colorGrade"] = colorGrade.name
        if (soundscape != null) updates["soundscape"] = soundscape.name
        if (narrationPreset != null) updates["narrationPreset"] = narrationPreset.name
        if (updates.isEmpty()) return
        viewModelScope.launch {
            repository.updateProject(project.id, updates)
        }
    }

    fun exportDocumentary(
        context: Context,
        selectedScenes: List<DocumentaryScene> = activeScenes.value,
        options: VideoStitchOptions = VideoStitchOptions()
    ) {
        val project = activeProject.value ?: return
        val scenesToStitch = selectedScenes.ifEmpty { activeScenes.value }
        if (scenesToStitch.isEmpty()) {
            BackgroundProductionManager.postBanner("Connect at least one scene to make the final video.")
            return
        }
        val appContext = context.applicationContext

        BackgroundProductionManager.launchExport(
            context = appContext,
            title = "Exporting MP4: ${project.title.take(32)}"
        ) {
            BackgroundProductionManager.setExportState(
                ExportUiState(
                    exporting = true,
                    progress = 0.04f,
                    statusText = "Initializing background H.264 stitcher & full-length voiceover for ${scenesToStitch.size} scenes..."
                )
            )
            try {
                val artifacts = DocumentaryExportEngine.exportFullDocumentaryPackage(
                    context = appContext,
                    project = project,
                    scenes = scenesToStitch,
                    options = options,
                    onProgress = { fraction, msg ->
                        BackgroundProductionManager.updateExportState { it.copy(progress = fraction, statusText = msg) }
                        BackgroundProductionManager.updateNotification(
                            context = appContext,
                            title = "Rendering MP4: ${project.title.take(30)}",
                            detail = msg,
                            progressFraction = fraction
                        )
                    }
                )
                repository.updateProject(
                    docId = project.id,
                    updates = mapOf("exportedVideoPath" to artifacts.videoFile.absolutePath.take(500))
                )
                BackgroundProductionManager.setExportState(
                    ExportUiState(
                        exporting = false,
                        progress = 1f,
                        statusText = "Final single MP4 stitched from ${scenesToStitch.size} scenes with full-length voiceover & chapters.",
                        artifacts = artifacts
                    )
                )
                BackgroundProductionManager.postBanner("Final stitched video ready (${scenesToStitch.size} scenes).")
            } catch (e: CancellationException) {
                BackgroundProductionManager.updateExportState { it.copy(exporting = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Documentary export failed", e)
                BackgroundProductionManager.setExportState(
                    ExportUiState(
                        exporting = false,
                        errorMessage = e.localizedMessage ?: "Video export failed on this device."
                    )
                )
            }
        }
    }

    fun deleteProject(context: Context, docId: String) {
        viewModelScope.launch {
            if (_selectedProjectId.value == docId) {
                _selectedProjectId.value = null
            }
            repository.deleteProject(docId)
                .onSuccess {
                    withContext(Dispatchers.IO) {
                        val localDir = File(context.applicationContext.filesDir, "documentaries/$docId")
                        if (localDir.exists()) {
                            localDir.deleteRecursively()
                        }
                    }
                }
                .onFailure { err ->
                    BackgroundProductionManager.postBanner(err.localizedMessage ?: "Failed to delete project.")
                }
        }
    }
}
