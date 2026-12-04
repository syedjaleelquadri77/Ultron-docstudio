package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.DocumentaryAiService
import com.example.data.DocumentaryRepository
import com.example.media.DocumentaryExportEngine
import com.example.media.ExportArtifacts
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
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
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
    val narrationPreset: NarrationPreset = NarrationPreset.DEEP_MALE,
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

    private var productionJob: Job? = null

    fun openProject(docId: String) {
        _selectedProjectId.value = docId
        _exportState.value = ExportUiState()
        _sceneErrors.value = emptyMap()
    }

    fun closeProject() {
        _selectedProjectId.value = null
        _exportState.value = ExportUiState()
    }

    fun clearBannerMessage() {
        _userBannerMessage.value = null
    }

    // --- CREATION DRAFT MUTATIONS ---

    fun updateTopic(value: String) = _draft.update { it.copy(topic = value.take(500)) }
    fun updateTranscript(value: String) = _draft.update { it.copy(transcript = value.take(20000)) }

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
                _draft.update {
                    it.copy(attachments = (it.attachments + added).take(8))
                }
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
            fun report(stage: ProductionStage, detail: String, progress: Float) {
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

                // Stage 2 & 3 & 4: Script, Storyboard & Multilingual Narration
                report(ProductionStage.SCRIPT, "Writing structured documentary script across ${currentDraft.chapters.size} chapters...", 0.22f)
                val generatedScenes = aiService.generateStoryboard(
                    topic = effectiveTopic,
                    research = research,
                    category = currentDraft.category,
                    narrationPreset = currentDraft.narrationPreset,
                    chapters = currentDraft.chapters,
                    durationMinutes = currentDraft.durationMinutes,
                    outputFormat = currentDraft.outputFormat,
                    userTranscript = currentDraft.transcript
                )
                completed.add(ProductionStage.SCRIPT)
                report(ProductionStage.STORYBOARD, "Assembling ${generatedScenes.size} storyboard scenes with visual cues...", 0.34f)
                completed.add(ProductionStage.STORYBOARD)

                report(
                    ProductionStage.NARRATION,
                    "Preparing ${currentDraft.narrationPreset.displayName} narration & pronunciation glossary...",
                    0.42f
                )
                completed.add(ProductionStage.NARRATION)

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
                    userTranscript = currentDraft.transcript,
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

                // Stage 5: Historical Visual Generation via Nano Banana 2.1
                val scenesWithVisuals = mutableListOf<DocumentaryScene>()
                val visualErrors = mutableMapOf<String, String>()
                val totalScenes = generatedScenes.size.coerceAtLeast(1)

                generatedScenes.forEachIndexed { idx, scene ->
                    report(
                        ProductionStage.VISUAL_GENERATION,
                        "Generating period visual ${idx + 1}/$totalScenes: ${scene.sceneTitle}...",
                        0.45f + 0.30f * (idx.toFloat() / totalScenes.toFloat())
                    )
                    val imagePath = try {
                        aiService.generateHistoricalVisual(
                            context = context,
                            docId = docId,
                            sceneIndex = idx,
                            scene = scene,
                            historicalPeriod = research.historicalPeriod,
                            outputFormat = currentDraft.outputFormat
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Historical visual generation failed for scene $idx", e)
                        visualErrors["idx_$idx"] = e.localizedMessage ?: "Visual generation failed"
                        ""
                    }
                    scenesWithVisuals.add(scene.copy(docId = docId, localImagePath = imagePath))
                }
                completed.add(ProductionStage.VISUAL_GENERATION)

                // Stage 6, 7, 8: Automatic Editing, Sound Design, Subtitles
                report(ProductionStage.EDITING, "Matching scene transitions, color grading & historical overlays...", 0.78f)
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

                // Map visual generation errors to actual Firestore scene IDs so user can retry per scene transparently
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
                openProject(docId)
                onReadyToOpen(docId)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Documentary production timed out", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                _productionProgress.update {
                    it.copy(active = false, errorMessage = "AI production timed out. Please try again.")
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
                Log.e(TAG, "Documentary production failed", e)
                createdDocId?.let { id ->
                    withContext(NonCancellable) {
                        repository.updateProject(id, mapOf("status" to "FAILED"))
                    }
                }
                _productionProgress.update {
                    it.copy(
                        active = false,
                        errorMessage = e.localizedMessage ?: "Documentary production failed."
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
                    imagePath = aiService.generateHistoricalVisual(
                        context = context,
                        docId = project.id,
                        sceneIndex = scene.orderIndex,
                        scene = revised,
                        historicalPeriod = project.historicalPeriod,
                        outputFormat = project.outputFormatEnum()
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
                        "transitionStyle" to revised.transitionStyle.ifBlank { "CROSSFADE" }.take(60),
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
                    it + (scene.id to (e.localizedMessage ?: "AI scene revision failed."))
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
                val path = aiService.generateHistoricalVisual(
                    context = context,
                    docId = project.id,
                    sceneIndex = scene.orderIndex,
                    scene = scene,
                    historicalPeriod = project.historicalPeriod,
                    outputFormat = project.outputFormatEnum()
                )
                repository.updateScene(
                    docId = project.id,
                    sceneId = scene.id,
                    updates = mapOf("localImagePath" to path)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Visual regeneration failed for scene ${scene.id}", e)
                _sceneErrors.update {
                    it + (scene.id to (e.localizedMessage ?: "Historical visual generation failed."))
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
                _userBannerMessage.value = e.localizedMessage ?: "Quality control audit failed."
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

    fun exportDocumentary(context: Context) {
        val project = activeProject.value ?: return
        val scenes = activeScenes.value
        if (scenes.isEmpty()) {
            _userBannerMessage.value = "No scenes available to render."
            return
        }
        viewModelScope.launch {
            _exportState.value = ExportUiState(exporting = true, progress = 0.04f, statusText = "Initializing H.264 cinema encoder...")
            try {
                val artifacts = DocumentaryExportEngine.exportFullDocumentaryPackage(
                    context = context,
                    project = project,
                    scenes = scenes,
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
                    statusText = "Export complete: MP4 video, SRT subtitles, and screenplay ready.",
                    artifacts = artifacts
                )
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
