package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.DocumentaryAiService
import com.example.data.DocumentaryRepository
import com.example.firebase.configureAppCheck
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.studio.CreateDocumentaryScreen
import com.example.ui.studio.ProjectLibraryScreen
import com.example.ui.theme.UltronDocStudioTheme
import com.example.ui.workspace.DocumentaryWorkspaceScreen
import com.example.viewmodel.DocumentaryStudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            UltronDocStudioTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    UltronStudioRoot()
                }
            }
        }
    }
}

@Composable
private fun UltronStudioRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedStudioShell(
                currentUserId = user.uid,
                userEmail = user.email.orEmpty(),
                onSignedOut = { currentUser = null }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedStudioShell(
    currentUserId: String,
    userEmail: String,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: DocumentaryStudioViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                DocumentaryStudioViewModel(
                    repository = DocumentaryRepository(db),
                    aiService = DocumentaryAiService(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val activeScenes by viewModel.activeScenes.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val productionProgress by viewModel.productionProgress.collectAsStateWithLifecycle()
    val storyboardCreatorState by viewModel.storyboardCreatorState.collectAsStateWithLifecycle()
    val geminiImageState by viewModel.geminiImageState.collectAsStateWithLifecycle()
    val busySceneIds by viewModel.busySceneIds.collectAsStateWithLifecycle()
    val sceneErrors by viewModel.sceneErrors.collectAsStateWithLifecycle()
    val qcRunning by viewModel.qcRunning.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.userBannerMessage.collectAsStateWithLifecycle()
    val scriptSuggestion by viewModel.scriptSuggestion.collectAsStateWithLifecycle()
    val autoSuggestEnabled by viewModel.autoSuggestEnabled.collectAsStateWithLifecycle()
    val aiSuggesting by viewModel.aiSuggesting.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableIntStateOf(0) } // 0 = Studio Create, 1 = Cloud Vault

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBannerMessage()
        }
    }

    if (selectedProjectId != null) {
        DocumentaryWorkspaceScreen(
            project = activeProject,
            scenes = activeScenes,
            userEmail = userEmail,
            snackbarHostState = snackbarHostState,
            storyboardCreatorState = storyboardCreatorState,
            geminiImageState = geminiImageState,
            busySceneIds = busySceneIds,
            sceneErrors = sceneErrors,
            qcRunning = qcRunning,
            exportState = exportState,
            onBack = { viewModel.closeProject() },
            onSwitchGoogleAccount = {
                signOutUser(
                    credentialManager = credentialManager,
                    scope = scope,
                    onSignOutComplete = onSignedOut
                )
            },
            onUpdateSettings = { grade, sound, narration ->
                viewModel.updateActiveProjectSettings(grade, sound, narration)
            },
            onSyncFullScriptVoiceover = { viewModel.autoSyncFullScriptVoiceover() },
            onExportDocumentary = { viewModel.exportDocumentary(context) },
            onStitchFinalVideo = { selectedScenes, options ->
                viewModel.exportDocumentary(context, selectedScenes, options)
            },
            onUpdateSceneDuration = { scene, durationSec ->
                viewModel.updateSceneDuration(scene, durationSec)
            },
            onApplyTransitionToAll = { transition ->
                viewModel.applyTransitionToAllScenes(transition)
            },
            onBuildStoryboardFromScript = { script, frameCount, transition, autoRender ->
                viewModel.buildStoryboardFromScript(context, script, frameCount, transition, autoRender)
            },
            onGenerateMissingFrames = { viewModel.generateAllMissingFrames(context) },
            onCancelStoryboardCreator = { viewModel.cancelStoryboardCreator(context) },
            onDismissStoryboardError = { viewModel.dismissStoryboardCreatorError() },
            onDraftGeminiPrompt = { scene, beat, style, onDrafted ->
                viewModel.draftGeminiPromptFromScript(scene, beat, style, onDrafted)
            },
            onGenerateGeminiImage = { prompt, style, fmt, modelOption ->
                viewModel.generateManualGeminiImage(context, prompt, style, fmt, modelOption)
            },
            onApplyGeminiImageToScene = { scene, imagePath ->
                viewModel.applyGeminiImageToScene(scene, imagePath)
            },
            onBatchGenerateMissingWithGemini = { modelOption, fmt ->
                viewModel.batchGenerateMissingWithGemini(context, modelOption, fmt)
            },
            onCancelGeminiTask = { viewModel.cancelGeminiImageTask(context) },
            onDismissGeminiError = { viewModel.dismissGeminiImageError() },
            onUpdateTransitionAndMotion = { scene, transition, motion ->
                viewModel.updateSceneTransitionAndMotion(scene, transition, motion)
            },
            onMoveScene = { idx, delta -> viewModel.moveSceneOrder(idx, delta) },
            onDeleteScene = { scene -> viewModel.deleteSceneFrame(context, scene) },
            onRegenerateVisual = { scene -> viewModel.regenerateSceneVisual(context, scene) },
            onSaveCustomSceneImage = { scene, uri, filePath, editSpec, keepRecLabel, onDone ->
                viewModel.saveCustomSceneImage(context, scene, uri, filePath, editSpec, keepRecLabel, onDone)
            },
            onReviseWithAi = { scene, note, regen -> viewModel.reviseSceneWithAi(context, scene, note, regen) },
            onSaveManualEdit = { scene, title, narration, prompt, date, loc, rec ->
                viewModel.saveManualSceneEdit(scene, title, narration, prompt, date, loc, rec)
            },
            onRerunQcAudit = { viewModel.rerunQualityControlAudit() }
        )
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (currentTab == 0) "ULTRON DOCSTUDIO" else "DOCUMENTARY VAULT",
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = onSignedOut
                                )
                            },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign out ($userEmail)"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Filled.AutoAwesome, contentDescription = "Production Studio") },
                        label = { Text("Create Studio") },
                        modifier = Modifier.testTag("nav_studio_tab")
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Filled.VideoLibrary, contentDescription = "Saved Documentaries") },
                        label = { Text("Cloud Vault") },
                        modifier = Modifier.testTag("nav_vault_tab")
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (currentTab == 0) {
                    CreateDocumentaryScreen(
                        draft = draft,
                        productionProgress = productionProgress,
                        scriptSuggestion = scriptSuggestion,
                        autoSuggestEnabled = autoSuggestEnabled,
                        aiSuggesting = aiSuggesting,
                        onToggleAutoSuggest = viewModel::setAutoSuggestEnabled,
                        onApplyScriptSuggestion = { viewModel.applyScriptSuggestion(it, notifyUser = true) },
                        onRunAiAutoSuggest = viewModel::runAiScriptAutoSuggest,
                        onTopicChange = viewModel::updateTopic,
                        onTranscriptChange = viewModel::updateTranscript,
                        onSelectCategory = viewModel::selectCategory,
                        onSelectNarration = viewModel::selectNarrationPreset,
                        onSelectDuration = viewModel::selectDuration,
                        onSelectFormat = viewModel::selectOutputFormat,
                        onToggleUltraHd = viewModel::setUltraHd,
                        onSelectColorGrade = viewModel::selectColorGrade,
                        onSelectSoundscape = viewModel::selectSoundscape,
                        onAddSource = viewModel::addUserSource,
                        onRemoveSource = viewModel::removeUserSource,
                        onAddChapter = viewModel::addChapter,
                        onRemoveChapter = viewModel::removeChapter,
                        onMoveChapter = viewModel::moveChapter,
                        onResetChapters = viewModel::resetDefaultChapters,
                        onAttachmentsPicked = { uris -> viewModel.addAttachmentsFromUris(context, uris) },
                        onRemoveAttachment = viewModel::removeAttachment,
                        onStartProduction = {
                            viewModel.createMyDocumentary(context) {
                                // Project opens automatically once assembled
                            }
                        },
                        onCancelProduction = { viewModel.cancelProduction(context) },
                        onDismissError = viewModel::dismissProductionError
                    )
                } else {
                    ProjectLibraryScreen(
                        projectsState = projectsState,
                        onOpenProject = viewModel::openProject,
                        onDeleteProject = { docId -> viewModel.deleteProject(context, docId) },
                        onNavigateToCreate = { currentTab = 0 }
                    )
                }
            }
        }
    }
}
