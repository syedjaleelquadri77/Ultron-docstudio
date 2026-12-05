package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.DocumentaryAiService
import com.example.ai.ScriptAutoSuggestEngine
import com.example.ai.ScriptProductionSuggestion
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
import com.example.model.NarrationPreset
import com.example.model.OutputFormat
import com.example.model.ProductionProgress
import com.example.model.ProductionStage
import com.example.model.ReferenceAttachment
import com.example.model.SoundscapePreset
import com.example.model.TransitionMode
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

data class StoryboardCreatorUiState(
    val running: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "",
    val completedFrames: Int = 0,
    val totalFrames: Int = 0,
    val errorMessage: String? = null
)

data class ExportUiState(
    val exporting: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "",
    val artifacts: ExportArtifacts? = null,
    val errorMessage: String? = null
)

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

    private val _productionProgress = MutableStateFlow(ProductionProgress())
    val productionProgress: StateFlow<ProductionProgress> = _productionProgress.asStateFlow()

    private val _storyboardCreatorState = MutableStateFlow(StoryboardCreatorUiState())
    val storyboardCreatorState: StateFlow<StoryboardCreatorUiState> = _storyboardCreatorState.asStateFlow()

    private val _sceneErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val sceneErrors: StateFlow<Map<String, String>> = _sceneErrors.asStateFlow()

    private val _busySceneIds = MutableStateFlow<Set<String>>(emptySet())
    val busySceneIds: StateFlow<Set<String>> = _busySceneIds.asStateFlow()

    private val _qcRunning = MutableStateFlow(false)
    val qcRunning: StateFlow<Boolean> = _qcRunning.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _userBannerMessage = MutableStateFlow<String?>(null)
    val userBannerMessage: StateFlow<String?> = _userBannerMessage.asStateFlow()

    private val _scriptSuggestion = MutableStateFlow<ScriptProductionSuggestion?>(null)
    val scriptSuggestion: StateFlow<ScriptProductionSuggestion?> = _scriptSuggestion.asStateFlow()

    private val _autoSuggestEnabled = MutableStateFlow(true)
    val autoSuggestEnabled: StateFlow<Boolean> = _autoSuggestEnabled.asStateFlow()

    private val _aiSuggesting = MutableStateFlow(false)
    val aiSuggesting: StateFlow<Boolean> = _aiSuggesting.asStateFlow()

    private var productionJob: Job? = null
    private var storyboardCreatorJob: Job? = null
    private var aiSuggestJob: Job? = null

    fun openProject(docId: String, preserveSceneErrors: Boolean = false) {
        _selectedProjectId.value = docId
        _exportState.value = ExportUiState()
        _storyboardCreatorState.value = StoryboardCreatorUiState()
        if (!preserveSceneErrors) {
            _sceneErrors.value = emptyMap()
        }
    }

    fun closeProject() {
        storyboardCreatorJob?.cancel()
        storyboardCreatorJob = null
        _selectedProjectId.value = null
        _exportState.value = ExportUiState()
        _storyboardCreatorState.value = StoryboardCreatorUiState()
    }

    fun clearBannerMessage() {
        _userBannerMessage.value = null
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
            _userBannerMessage.value = "Applied script settings: ${suggestion.category.shortName} • ${suggestion.narrationPreset.displayName.substringBefore(" —")} • ${suggestion.durationMinutes}m"
        }
    }

    fun runAiScriptAutoSuggest() {
        val current = _draft.value
        val combinedLen = current.topic.trim().length + current.transcript.trim().length
        if (combinedLen < 12) {
            _userBannerMessage.value = "Enter a topic or paste your script first so AI can suggest matching settings."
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
                _userBannerMessage.value = "AI matched category, voice, runtime, LUT & chapters to your script."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI script auto-suggest failed", e)
                _userBannerMessage.value = aiService.formatDetailedAiError(e, "AI Script Auto-Suggest")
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
            _userBannerMessage.value = "Enter a documentary topic or paste a transcript to begin production."
            return
        }
        val effectiveTopic = topicInput.ifBlank {
            currentDraft.transcript.trim().lineSequence().firstOrNull()?.take(180) ?: "Custom Transcript Documentary"
        }

        productionJob?.cancel()
        productionJob = viewModelScope.launch {
            val completed = mutableSetOf<ProductionStage>()
            var createdDocId: String? = null
            var activeStageLabel = "Research"
            fun report(stage: ProductionStage, detail: String, progress: Float) {
                activeStageLabel = stage.label
                _productionProgress.value = ProductionProgress(
                    active = true,
                    currentStage = stage,
                    detailMessage = detail,
                    progressFraction = progress,
                    completedStages = completed.toSet()
                )
            }

            try {
                // Stage 1: Research & Fact-Checking
                report(ProductionStage.RESEARCH, "Researching verified scholarship & cross-checking chronology...", 0.08f)
                val research = aiService.conductResearch(
                    context = context,
                    topic = effectiveTopic,
                    category = currentDraft.category,
                    narrationPreset = currentDraft.narrationPreset,
                    userTranscript = currentDraft.transcript,
                    userSources = currentDraft.userSources,
                    attachments = currentDraft.attachments
                )
                completed.add(ProductionStage.RESEARCH)

                // Stage 2, 3 & 4: Full-Length Script-Matched Storyboard & Multilingual Narration
                report(ProductionStage.SCRIPT, "Writing full ${currentDraft.durationMinutes}-minute documentary script across ${currentDraft.chapters.size} chapters...", 0.16f)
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
                    "Preparing ${currentDraft.narrationPreset.displayName} narration & pronunciation glossary...",
                    0.42f
                )
                completed.add(ProductionStage.NARRATION)

                val assembledScript = currentDraft.transcript.ifBlank {
                    generatedScenes.joinToString("\n\n") { "[${it.chapterTitle}] ${it.narrationText}" }
                }

                // Persist project shell first so we have a real docId for local visual files & subcollection
                val initialProject = DocumentaryProject(
                    userId = currentUserId,
                    title = research.title,
                    topic = effectiveTopic,
                    category = currentDraft.category.name,
                    narrationPreset = currentDraft.narrationPreset.name,
                    durationMinutes = currentDraft.durationMinutes,
                    outputFormat = currentDraft.outputFormat.name,
                    ultraHdEnabled = currentDraft.ultraHdEnabled,
                    colorGrade = currentDraft.colorGrade.name,
                    soundscape = currentDraft.soundscape.name,
                    status = "PRODUCING",
                    logline = research.logline,
                    historicalPeriod = research.historicalPeriod,
                    userTranscript = assembledScript.take(20000),
                    chapters = currentDraft.chapters,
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

                // Stage 5: Unique Historical Visual Generation via Nano Banana 2.1 (Zero Repeated Frames)
                val scenesWithVisuals = mutableListOf<DocumentaryScene>()
                val visualErrors = mutableMapOf<String, String>()
                val generatedSummaries = mutableListOf<String>()
                val totalScenes = generatedScenes.size.coerceAtLeast(1)

                generatedScenes.forEachIndexed { idx, scene ->
                    if (idx > 0) delay(750L) // Polite pacing avoids 429 burst throttling across long documentaries
                    report(
                        ProductionStage.VISUAL_GENERATION,
                        "Generating unique visual frame ${idx + 1}/$totalScenes: ${scene.sceneTitle}...",
                        0.45f + 0.30f * (idx.toFloat() / totalScenes.toFloat())
                    )
                    val imagePath = try {
                        aiService.generateHistoricalVisual(
                            context = context,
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

                // Stage 6, 7, 8: Automatic Editing, Sound Design, Subtitles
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

                _productionProgress.value = ProductionProgress(active = false, completedStages = completed)
                _draft.update { it.copy(topic = "", transcript = "", userSources = emptyList(), attachments = emptyList()) }
                _scriptSuggestion.value = null
                openProject(docId, preserveSceneErrors = mappedErrors.isNotEmpty())
                if (mappedErrors.isNotEmpty()) {
                    _userBannerMessage.value = "${scenesWithVisuals.size - mappedErrors.size}/${scenesWithVisuals.size} frames rendered. Open Storyboard to retry missing frames or upload custom photos."
                }
                onReadyToOpen(docId)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Documentary production timed out during $activeStageLabel", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                _productionProgress.update {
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
                _productionProgress.value = ProductionProgress(active = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Documentary production failed during $activeStageLabel", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                _productionProgress.update {
                    it.copy(
                        active = false,
                        errorMessage = aiService.formatDetailedAiError(e, activeStageLabel)
                    )
                }
            }
        }
    }

    fun cancelProduction() {
        productionJob?.cancel()
        productionJob = null
        _productionProgress.value = ProductionProgress(active = false)
    }

    fun dismissProductionError() {
        _productionProgress.update { it.copy(errorMessage = null) }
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
            _userBannerMessage.value = "Enter or paste at least a short documentary script to build the storyboard."
            return
        }

        storyboardCreatorJob?.cancel()
        storyboardCreatorJob = viewModelScope.launch {
            val safeFrameCount = targetFrameCount.coerceIn(4, 36)
            _storyboardCreatorState.value = StoryboardCreatorUiState(
                running = true,
                progress = 0.04f,
                statusText = "Analyzing full script & planning $safeFrameCount unique frames (~${project.durationMinutes}m)...",
                completedFrames = 0,
                totalFrames = safeFrameCount
            )
            _sceneErrors.value = emptyMap()

            try {
                val sourcesSummary = project.parsedSources()
                    .joinToString("; ") { "${it.title} (${it.authorOrOrigin}, ${it.year})" }
                val disputedSummary = project.disputedAccounts.joinToString("; ")

                // Step 1: Batched AI Script-to-Frame Storyboard Breakdown with Anti-Repetition Enforcement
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
                    onBatchProgress = { doneBatches, totalBatches, msg ->
                        val frac = 0.06f + 0.24f * (doneBatches.toFloat() / totalBatches.coerceAtLeast(1).toFloat())
                        _storyboardCreatorState.update {
                            it.copy(progress = frac, statusText = msg)
                        }
                    }
                )

                // Step 2: Persist the full storyboard structure to Firestore immediately so user sees every beat
                _storyboardCreatorState.update {
                    it.copy(
                        progress = 0.32f,
                        statusText = "Saving ${plannedFrames.size} storyboard beats to project...",
                        totalFrames = plannedFrames.size
                    )
                }

                // Clean up stale local frame PNGs from previous storyboard to keep device storage tidy
                withContext(Dispatchers.IO) {
                    val dir = File(context.applicationContext.filesDir, "documentaries/${project.id}")
                    dir.listFiles()?.filter { it.name.endsWith(".png") }?.forEach { it.delete() }
                }

                val savedSceneIds = repository.replaceProjectScenes(project.id, plannedFrames).getOrElse { err ->
                    throw IllegalStateException(err.localizedMessage ?: "Failed to save new storyboard.")
                }

                repository.updateProject(
                    docId = project.id,
                    updates = mapOf(
                        "userTranscript" to cleanedScript.take(20000),
                        "sceneCount" to plannedFrames.size.coerceIn(0, 60)
                    )
                )

                // Step 3: Render unique AI image for every single frame (no repeated images!)
                if (autoGenerateAllFrames) {
                    val priorSummaries = mutableListOf<String>()
                    var failedCount = 0

                    plannedFrames.forEachIndexed { idx, scene ->
                        if (idx > 0) delay(750L)
                        val sceneId = savedSceneIds.getOrNull(idx) ?: return@forEachIndexed
                        _busySceneIds.update { it + sceneId }
                        _storyboardCreatorState.update {
                            it.copy(
                                progress = 0.34f + 0.64f * (idx.toFloat() / plannedFrames.size.coerceAtLeast(1).toFloat()),
                                statusText = "Rendering unique AI frame ${idx + 1}/${plannedFrames.size}: ${scene.sceneTitle}...",
                                completedFrames = idx,
                                totalFrames = plannedFrames.size
                            )
                        }
                        try {
                            val imagePath = aiService.generateHistoricalVisual(
                                context = context,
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
                        "Storyboard complete: ${plannedFrames.size} unique video frames ready with smooth transitions."
                    } else {
                        "Storyboard built (${plannedFrames.size - failedCount}/${plannedFrames.size} frames rendered). Tap 'Generate Missing Frames' to retry failed frames."
                    }
                    _storyboardCreatorState.value = StoryboardCreatorUiState(
                        running = false,
                        progress = 1f,
                        statusText = summaryMsg,
                        completedFrames = plannedFrames.size - failedCount,
                        totalFrames = plannedFrames.size
                    )
                    _userBannerMessage.value = summaryMsg
                } else {
                    _storyboardCreatorState.value = StoryboardCreatorUiState(
                        running = false,
                        progress = 1f,
                        statusText = "${plannedFrames.size} unique storyboard beats ready. Tap 'Generate Missing Frames' to render images.",
                        completedFrames = 0,
                        totalFrames = plannedFrames.size
                    )
                }
            } catch (e: CancellationException) {
                _storyboardCreatorState.value = StoryboardCreatorUiState(running = false)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Storyboard Creator failed", e)
                _storyboardCreatorState.value = StoryboardCreatorUiState(
                    running = false,
                    errorMessage = aiService.formatDetailedAiError(e, "AI Storyboard Creator")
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
            _userBannerMessage.value = "All ${scenes.size} storyboard frames already have unique images."
            return
        }

        storyboardCreatorJob?.cancel()
        storyboardCreatorJob = viewModelScope.launch {
            _storyboardCreatorState.value = StoryboardCreatorUiState(
                running = true,
                progress = 0.05f,
                statusText = "Rendering ${missing.size} missing unique video frames...",
                completedFrames = 0,
                totalFrames = missing.size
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
                    _storyboardCreatorState.update {
                        it.copy(
                            progress = (i.toFloat() / missing.size.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 0.95f),
                            statusText = "Rendering unique frame ${i + 1}/${missing.size}: ${scene.sceneTitle}...",
                            completedFrames = generatedCount,
                            totalFrames = missing.size
                        )
                    }
                    try {
                        val path = aiService.generateHistoricalVisual(
                            context = context,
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
                _storyboardCreatorState.value = StoryboardCreatorUiState(
                    running = false,
                    progress = 1f,
                    statusText = "Rendered $generatedCount/${missing.size} missing frames.",
                    completedFrames = generatedCount,
                    totalFrames = missing.size
                )
            } catch (e: CancellationException) {
                _storyboardCreatorState.value = StoryboardCreatorUiState(running = false)
                throw e
            }
        }
    }

    fun cancelStoryboardCreator() {
        storyboardCreatorJob?.cancel()
        storyboardCreatorJob = null
        _storyboardCreatorState.value = StoryboardCreatorUiState(running = false)
    }

    fun dismissStoryboardCreatorError() {
        _storyboardCreatorState.update { it.copy(errorMessage = null) }
    }

    fun updateSceneTransitionAndMotion(
        scene: DocumentaryScene,
        transition: TransitionMode,
        motion: CameraMotion
    ) {
        val project = activeProject.value ?: return
        val encoded = DocumentaryScene.encodeTransitionAndMotion(transition, motion)
        viewModelScope.launch {
            repository.updateScene(
                docId = project.id,
                sceneId = scene.id,
                updates = mapOf("transitionStyle" to encoded)
            )
        }
    }

    fun updateSceneDuration(scene: DocumentaryScene, durationSeconds: Int) {
        val project = activeProject.value ?: return
        val clamped = durationSeconds.coerceIn(4, 240)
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
                val encoded = DocumentaryScene.encodeTransitionAndMotion(transition, scene.cameraMotion())
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf("transitionStyle" to encoded)
                )
            }
            _userBannerMessage.value = "Applied ${transition.displayName} across all ${scenes.size} connected scenes."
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
            _userBannerMessage.value = "A documentary must keep at least one storyboard frame."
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
                _userBannerMessage.value = err.localizedMessage ?: "Failed to update scene."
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
                    _userBannerMessage.value = "Saved custom edited image for Frame ${scene.orderIndex + 1}."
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
                _userBannerMessage.value = aiService.formatDetailedAiError(e, "Quality Control Audit")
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
            _userBannerMessage.value = "Connect at least one scene to make the final video."
            return
        }
        viewModelScope.launch {
            _exportState.value = ExportUiState(
                exporting = true,
                progress = 0.04f,
                statusText = "Initializing 24fps H.264 stitcher for ${scenesToStitch.size} connected scenes..."
            )
            try {
                val artifacts = DocumentaryExportEngine.exportFullDocumentaryPackage(
                    context = context,
                    project = project,
                    scenes = scenesToStitch,
                    options = options,
                    onProgress = { fraction, msg ->
                        _exportState.update { it.copy(progress = fraction, statusText = msg) }
                    }
                )
                repository.updateProject(
                    docId = project.id,
                    updates = mapOf("exportedVideoPath" to artifacts.videoFile.absolutePath.take(500))
                )
                _exportState.value = ExportUiState(
                    exporting = false,
                    progress = 1f,
                    statusText = "Final single MP4 stitched from ${scenesToStitch.size} scenes with smooth transitions & synced voiceover.",
                    artifacts = artifacts
                )
                _userBannerMessage.value = "Final stitched video ready (${scenesToStitch.size} scenes)."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Documentary export failed", e)
                _exportState.value = ExportUiState(
                    exporting = false,
                    errorMessage = e.localizedMessage ?: "Video export failed on this device."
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
                    _userBannerMessage.value = err.localizedMessage ?: "Failed to delete project."
                }
        }
    }
}
