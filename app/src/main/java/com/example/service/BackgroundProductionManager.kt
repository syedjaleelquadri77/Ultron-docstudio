package com.example.service

import android.content.Context
import com.example.media.ExportArtifacts
import com.example.model.ProductionProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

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

data class GeminiImageStudioUiState(
    val generating: Boolean = false,
    val draftingPrompt: Boolean = false,
    val batchRunning: Boolean = false,
    val batchProgress: Float = 0f,
    val statusText: String = "",
    val lastGeneratedImagePath: String = "",
    val lastGeneratedPrompt: String = "",
    val errorMessage: String? = null
)

/**
 * Process-scoped coroutine & foreground-service coordinator.
 * Ensures long-running documentary production, storyboard creation, Gemini image rendering,
 * and final MP4 stitching keep running seamlessly even if the Activity is backgrounded or recreated.
 */
object BackgroundProductionManager {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val activeForegroundTaskCount = AtomicInteger(0)

    private val _productionProgress = MutableStateFlow(ProductionProgress())
    val productionProgress: StateFlow<ProductionProgress> = _productionProgress.asStateFlow()

    private val _storyboardCreatorState = MutableStateFlow(StoryboardCreatorUiState())
    val storyboardCreatorState: StateFlow<StoryboardCreatorUiState> = _storyboardCreatorState.asStateFlow()

    private val _exportState = MutableStateFlow(ExportUiState())
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _geminiImageState = MutableStateFlow(GeminiImageStudioUiState())
    val geminiImageState: StateFlow<GeminiImageStudioUiState> = _geminiImageState.asStateFlow()

    private val _lastCompletedDocId = MutableStateFlow<String?>(null)
    val lastCompletedDocId: StateFlow<String?> = _lastCompletedDocId.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private var productionJob: Job? = null
    private var storyboardJob: Job? = null
    private var exportJob: Job? = null
    private var geminiImageJob: Job? = null

    fun setProductionProgress(value: ProductionProgress) {
        _productionProgress.value = value
    }

    fun updateProductionProgress(transform: (ProductionProgress) -> ProductionProgress) {
        _productionProgress.update(transform)
    }

    fun setStoryboardState(value: StoryboardCreatorUiState) {
        _storyboardCreatorState.value = value
    }

    fun updateStoryboardState(transform: (StoryboardCreatorUiState) -> StoryboardCreatorUiState) {
        _storyboardCreatorState.update(transform)
    }

    fun setExportState(value: ExportUiState) {
        _exportState.value = value
    }

    fun updateExportState(transform: (ExportUiState) -> ExportUiState) {
        _exportState.update(transform)
    }

    fun setGeminiImageState(value: GeminiImageStudioUiState) {
        _geminiImageState.value = value
    }

    fun updateGeminiImageState(transform: (GeminiImageStudioUiState) -> GeminiImageStudioUiState) {
        _geminiImageState.update(transform)
    }

    fun postBanner(message: String?) {
        _bannerMessage.value = message
    }

    fun consumeLastCompletedDocId(): String? {
        val current = _lastCompletedDocId.value
        _lastCompletedDocId.value = null
        return current
    }

    fun markCompletedDocId(docId: String) {
        _lastCompletedDocId.value = docId
    }

    fun updateNotification(context: Context, title: String, detail: String, progressFraction: Float) {
        if (activeForegroundTaskCount.get() > 0) {
            DocumentaryBackgroundService.startOrUpdate(context, title, detail, progressFraction)
        }
    }

    fun launchProduction(
        context: Context,
        title: String,
        block: suspend () -> Unit
    ) {
        val appCtx = context.applicationContext
        productionJob?.cancel()
        productionJob = launchForegroundGuarded(appCtx, title, "Starting documentary pipeline...", block)
    }

    fun cancelProduction(context: Context) {
        productionJob?.cancel()
        productionJob = null
        _productionProgress.value = ProductionProgress(active = false)
        stopServiceIfIdle(context.applicationContext)
    }

    fun launchStoryboard(
        context: Context,
        title: String,
        block: suspend () -> Unit
    ) {
        val appCtx = context.applicationContext
        storyboardJob?.cancel()
        storyboardJob = launchForegroundGuarded(appCtx, title, "Building storyboard frames...", block)
    }

    fun cancelStoryboard(context: Context) {
        storyboardJob?.cancel()
        storyboardJob = null
        _storyboardCreatorState.value = StoryboardCreatorUiState(running = false)
        stopServiceIfIdle(context.applicationContext)
    }

    fun launchExport(
        context: Context,
        title: String,
        block: suspend () -> Unit
    ) {
        val appCtx = context.applicationContext
        exportJob?.cancel()
        exportJob = launchForegroundGuarded(appCtx, title, "Rendering final documentary MP4...", block)
    }

    fun cancelExport(context: Context) {
        exportJob?.cancel()
        exportJob = null
        _exportState.update { it.copy(exporting = false) }
        stopServiceIfIdle(context.applicationContext)
    }

    fun launchGeminiImageTask(
        context: Context,
        title: String,
        block: suspend () -> Unit
    ) {
        val appCtx = context.applicationContext
        geminiImageJob?.cancel()
        geminiImageJob = launchForegroundGuarded(appCtx, title, "Generating Gemini script imagery...", block)
    }

    fun cancelGeminiImageTask(context: Context) {
        geminiImageJob?.cancel()
        geminiImageJob = null
        _geminiImageState.update { it.copy(generating = false, batchRunning = false, draftingPrompt = false) }
        stopServiceIfIdle(context.applicationContext)
    }

    private fun launchForegroundGuarded(
        appContext: Context,
        notificationTitle: String,
        initialDetail: String,
        block: suspend () -> Unit
    ): Job {
        activeForegroundTaskCount.incrementAndGet()
        DocumentaryBackgroundService.startOrUpdate(appContext, notificationTitle, initialDetail, 0.04f)
        return appScope.launch {
            try {
                block()
            } finally {
                val remaining = activeForegroundTaskCount.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0) {
                    activeForegroundTaskCount.set(0)
                    DocumentaryBackgroundService.stop(appContext)
                }
            }
        }
    }

    private fun stopServiceIfIdle(appContext: Context) {
        if (activeForegroundTaskCount.get() <= 0) {
            activeForegroundTaskCount.set(0)
            DocumentaryBackgroundService.stop(appContext)
        }
    }
}
