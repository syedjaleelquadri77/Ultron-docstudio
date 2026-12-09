package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.DocumentaryAiService
import com.example.ai.GeminiAccountPrefs
import com.example.data.DocumentaryRepository
import com.example.firebase.configureAppCheck
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.studio.CreateDocumentaryScreen
import com.example.ui.studio.ProjectLibraryScreen
import com.example.ui.theme.AiEngineConnectionDialog
import com.example.ui.theme.FuturisticStatusChip
import com.example.ui.theme.FuturisticStudioBackdrop
import com.example.ui.theme.UltronDocStudioTheme
import com.example.ui.theme.VerifiedContainer
import com.example.ui.theme.VerifiedEmerald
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
                    aiService = DocumentaryAiService(app.applicationContext),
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
    var showAiEngineDialog by remember { mutableStateOf(false) }
    var hasPersonalGeminiKey by remember(context) { mutableStateOf(GeminiAccountPrefs.hasPersonalApiKey(context)) }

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
            onApplyEditingEffectToAll = { effect ->
                viewModel.applyEditingEffectToAllScenes(effect)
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
            onGenerateGeminiChapterShortcut = { chapterTitle, modelOption, fmt ->
                viewModel.generateAndApplyGeminiImageForChapter(context, chapterTitle, modelOption, fmt)
            },
            onGenerateGeminiAllChaptersShortcut = { modelOption, fmt ->
                viewModel.generateAndApplyGeminiImagesForAllChapters(context, modelOption, fmt, onlyMissing = false)
            },
            onCancelGeminiTask = { viewModel.cancelGeminiImageTask(context) },
            onDismissGeminiError = { viewModel.dismissGeminiImageError() },
            onUpdateTransitionAndMotion = { scene, transition, motion ->
                viewModel.updateSceneTransitionAndMotion(scene, transition, motion)
            },
            onUpdateTransitionMotionEffect = { scene, transition, motion, effect ->
                viewModel.updateSceneTransitionMotionAndEffect(scene, transition, motion, effect)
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
        FuturisticStudioBackdrop {
            Scaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f),
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                                )
                                            )
                                        )
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                                            RoundedCornerShape(9.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MovieCreation,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = if (currentTab == 0) "ULTRON DOCSTUDIO" else "CLOUD VAULT",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "QUANTUM AI CINEMA • v1.6",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        },
                        actions = {
                            FuturisticStatusChip(
                                label = if (hasPersonalGeminiKey) "Gemini Key" else "AI Engine",
                                accentColor = if (hasPersonalGeminiKey) VerifiedEmerald else MaterialTheme.colorScheme.secondary,
                                containerColor = if (hasPersonalGeminiKey) VerifiedContainer else MaterialTheme.colorScheme.secondaryContainer,
                                onClick = { showAiEngineDialog = true },
                                modifier = Modifier.testTag("top_bar_ai_engine_chip")
                            )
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
                            containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.86f)
                        )
                    )
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                        ) {
                            NavigationBarItem(
                                selected = currentTab == 0,
                                onClick = { currentTab = 0 },
                                icon = { Icon(Icons.Filled.AutoAwesome, contentDescription = "Production Studio") },
                                label = { Text("Create Studio") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.secondary,
                                    selectedTextColor = MaterialTheme.colorScheme.secondary,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                                ),
                                modifier = Modifier.testTag("nav_studio_tab")
                            )
                            NavigationBarItem(
                                selected = currentTab == 1,
                                onClick = { currentTab = 1 },
                                icon = { Icon(Icons.Filled.VideoLibrary, contentDescription = "Saved Documentaries") },
                                label = { Text("Cloud Vault") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_vault_tab")
                            )
                        }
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
                            hasPersonalGeminiKey = hasPersonalGeminiKey,
                            onOpenAiEngineSettings = { showAiEngineDialog = true },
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

    if (showAiEngineDialog) {
        AiEngineConnectionDialog(
            userEmail = userEmail,
            onDismiss = { showAiEngineDialog = false },
            onKeyUpdated = { connected -> hasPersonalGeminiKey = connected },
            onSwitchGoogleAccount = {
                signOutUser(
                    credentialManager = credentialManager,
                    scope = scope,
                    onSignOutComplete = onSignedOut
                )
            }
        )
    }
}
