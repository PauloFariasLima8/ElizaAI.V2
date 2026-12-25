package com.example

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.ElizaAction
import com.example.firebase.configureAppCheck
import com.example.security.BiometricAuthHelper
import com.example.service.BackgroundWakeStatus
import com.example.service.ElizaAccessibilityService
import com.example.service.ElizaBackgroundService
import com.example.service.ElizaNotificationHub
import com.example.ui.AiRequestState
import com.example.ui.CameraVisionRequest
import com.example.ui.ElizaUiEvent
import com.example.ui.ElizaViewModel
import com.example.ui.components.DockNavItem
import com.example.ui.components.ExpressiveFloatingDock
import com.example.ui.components.GlassNavigationRail
import com.example.ui.components.SpatialMeshBackground
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.CameraVisionDialog
import com.example.ui.screens.ControlCenterDialog
import com.example.ui.screens.DevicePermissionAudit
import com.example.ui.screens.ElizaBrowserDialog
import com.example.ui.screens.ElizaCapabilitiesDialog
import com.example.ui.screens.HardwareVisionReportDialog
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.NavigationGuideDialog
import com.example.ui.screens.OverlayAssistantScreen
import com.example.ui.screens.ProjectStudioDialog
import com.example.ui.screens.VoiceEnrollmentDialog
import com.example.ui.theme.ElizaAITheme
import kotlinx.coroutines.launch

private enum class ElizaTab {
    ASSISTANT,
    HISTORY
}

class MainActivity : FragmentActivity() {

    private var launchIntentState by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI or ViewModel creation.
        configureAppCheck(this, intent)
        launchIntentState = intent

        window.setBackgroundDrawableResource(android.R.color.transparent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            ElizaAITheme {
                ElizaApp(
                    latestIntent = launchIntentState,
                    onIntentConsumed = { launchIntentState = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchIntentState = intent
    }
}

@Composable
private fun ElizaApp(
    latestIntent: Intent?,
    onIntentConsumed: () -> Unit,
    viewModel: ElizaViewModel = viewModel()
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Starts in translucent floating overlay mode so apps behind remain visible.
    var isExpandedMode by rememberSaveable { mutableStateOf(false) }
    var currentTab by rememberSaveable { mutableStateOf(ElizaTab.ASSISTANT) }
    var showControlCenterDialog by rememberSaveable { mutableStateOf(false) }
    var controlCenterInitialTab by rememberSaveable { mutableStateOf(0) }
    var showCapabilitiesDialog by rememberSaveable { mutableStateOf(false) }
    var capabilitiesInitialTab by rememberSaveable { mutableStateOf(0) }
    var pendingEnableBackground by rememberSaveable { mutableStateOf(false) }
    var pendingAutoListenAfterMic by rememberSaveable { mutableStateOf(false) }
    var pendingCameraVisionRequest by remember { mutableStateOf<CameraVisionRequest?>(null) }
    var pendingVoiceEnrollmentAction by rememberSaveable { mutableStateOf<String?>(null) }
    var hasPromptedStartupPermissions by rememberSaveable { mutableStateOf(false) }
    var permissionRefreshTick by remember { mutableStateOf(0) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionRefreshTick++
        val micGranted = results[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED)
        hasMicPermission = micGranted

        if (results.containsKey(Manifest.permission.READ_CONTACTS)) {
            val contactsGranted = results[Manifest.permission.READ_CONTACTS] == true
            viewModel.onContactsPermissionResult(contactsGranted)
        }
        if (results.containsKey(Manifest.permission.ACCESS_COARSE_LOCATION) ||
            results.containsKey(Manifest.permission.ACCESS_FINE_LOCATION)
        ) {
            val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            viewModel.onLocationPermissionResult(locationGranted)
        }
        if (results.containsKey(Manifest.permission.POST_NOTIFICATIONS)) {
            if (pendingEnableBackground) {
                pendingEnableBackground = false
                viewModel.enableBackgroundListening()
            }
        }
        if (results.containsKey(Manifest.permission.CAMERA)) {
            val cameraGranted = results[Manifest.permission.CAMERA] == true
            val pendingCam = pendingCameraVisionRequest
            pendingCameraVisionRequest = null
            if (cameraGranted && pendingCam != null) {
                viewModel.openCameraVision(
                    pendingCam.prompt,
                    pendingCam.useFrontCamera,
                    pendingCam.technicalSchematicMode
                )
            } else if (!cameraGranted && pendingCam != null) {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.camera_permission_needed)
                    )
                }
            }
        }

        if (micGranted) {
            val enrollAction = pendingVoiceEnrollmentAction
            pendingVoiceEnrollmentAction = null
            if (enrollAction == "listen_name") {
                viewModel.listenNameForVoiceEnrollment()
            } else if (enrollAction == "record_sample") {
                viewModel.recordAcousticSampleForEnrollment()
            } else if (pendingEnableBackground) {
                pendingEnableBackground = false
                viewModel.enableBackgroundListening()
            } else if (pendingAutoListenAfterMic) {
                pendingAutoListenAfterMic = false
                viewModel.ensureBackgroundServiceIfEnabled(true)
                viewModel.startVoiceListening()
            } else {
                viewModel.ensureBackgroundServiceIfEnabled(true)
            }
        } else {
            val hadEnrollPending = pendingVoiceEnrollmentAction != null
            pendingVoiceEnrollmentAction = null
            if (pendingEnableBackground || pendingAutoListenAfterMic || hadEnrollPending) {
                pendingEnableBackground = false
                pendingAutoListenAfterMic = false
                scope.launch {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.mic_permission_needed)
                    )
                }
            }
        }
    }

    val startBackgroundWithNotificationCheck: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingEnableBackground = true
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        } else {
            pendingEnableBackground = false
            viewModel.enableBackgroundListening()
        }
    }

    val openCameraVisionWithPermission: (String?, Boolean, Boolean) -> Unit = { prompt, useFront, technicalMode ->
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.openCameraVision(prompt, useFront, technicalMode)
        } else {
            pendingCameraVisionRequest = CameraVisionRequest(prompt, useFront, technicalMode)
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.attachFileFromUri(it, persistPermission = true) }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { viewModel.attachFileFromUri(it, persistPermission = false) }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { viewModel.attachFileFromUri(it, persistPermission = false) }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.loadFolderContents(it) }
    }

    val projectFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.linkLocalProjectFolder(it) }
    }

    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val attachedFile by viewModel.attachedFile.collectAsStateWithLifecycle()
    val folderEntries by viewModel.folderEntries.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.rmsLevel.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isBackgroundListening by viewModel.isBackgroundListening.collectAsStateWithLifecycle()
    val backgroundWakeStatus by viewModel.backgroundWakeStatus.collectAsStateWithLifecycle()
    val backgroundStatusText by viewModel.backgroundStatusText.collectAsStateWithLifecycle()
    val historyItems by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val learnedCommands by viewModel.learnedCommands.collectAsStateWithLifecycle()
    val pendingCreateFileName by viewModel.pendingCreateFileName.collectAsStateWithLifecycle()
    val pendingSensitiveAuth by viewModel.pendingSensitiveAuth.collectAsStateWithLifecycle()
    val longTermMemories by viewModel.longTermMemories.collectAsStateWithLifecycle()
    val smartDevices by viewModel.smartDevices.collectAsStateWithLifecycle()
    val autonomousAgents by viewModel.autonomousAgents.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val healthLogs by viewModel.healthLogs.collectAsStateWithLifecycle()
    val aiProviders by viewModel.aiProviders.collectAsStateWithLifecycle()
    val aiProviderStatusBanner by viewModel.aiProviderStatusBanner.collectAsStateWithLifecycle()
    val voiceProfiles by viewModel.voiceProfiles.collectAsStateWithLifecycle()
    val voiceEnrollmentState by viewModel.voiceEnrollmentState.collectAsStateWithLifecycle()
    val showProjectStudio by viewModel.showProjectStudio.collectAsStateWithLifecycle()
    val projectStudioState by viewModel.projectStudioState.collectAsStateWithLifecycle()
    val projectWorkspaces by viewModel.projectWorkspaces.collectAsStateWithLifecycle()
    val pendingNotificationPrompt by viewModel.pendingNotificationPrompt.collectAsStateWithLifecycle()
    val cameraVisionRequest by viewModel.cameraVisionRequest.collectAsStateWithLifecycle()
    val activeHardwareReport by viewModel.activeHardwareReport.collectAsStateWithLifecycle()
    val browserRequest by viewModel.browserRequest.collectAsStateWithLifecycle()
    val activeNavigationRoute by viewModel.activeNavigationRoute.collectAsStateWithLifecycle()
    val showNavigationGuide by viewModel.showNavigationGuide.collectAsStateWithLifecycle()
    val hasNotificationListenerAccess = remember(permissionRefreshTick) {
        ElizaNotificationHub.isNotificationAccessEnabled(context)
    }

    val openSmartLink: (String) -> Unit = { rawUrl ->
        val trimmed = rawUrl.trim()
        val isExternalNonBrowser = trimmed.startsWith("content://") ||
            trimmed.startsWith("google.navigation:") ||
            trimmed.contains("maps.google.") ||
            trimmed.contains("google.com/maps") ||
            trimmed.contains("play.google.com/store")
        if (!isExternalNonBrowser &&
            (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true))
        ) {
            viewModel.openInBrowser(trimmed)
        } else {
            openExternalUrl(context, trimmed) { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPromptedStartupPermissions) {
            val missing = buildList {
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isNotEmpty()) {
                hasPromptedStartupPermissions = true
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hasMicPermission) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val micNow = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    hasMicPermission = micNow
                    permissionRefreshTick++
                    viewModel.ensureBackgroundServiceIfEnabled(micNow)
                }

                Lifecycle.Event.ON_STOP -> {
                    viewModel.onAppBackgrounded()
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(hasMicPermission, preferences.backgroundListeningEnabled) {
        viewModel.ensureBackgroundServiceIfEnabled(hasMicPermission)
    }

    LaunchedEffect(latestIntent) {
        val incoming = latestIntent ?: return@LaunchedEffect
        val isAssist = incoming.action == Intent.ACTION_ASSIST ||
            incoming.action == Intent.ACTION_VOICE_COMMAND ||
            incoming.getBooleanExtra(ElizaBackgroundService.EXTRA_AUTO_LISTEN, false)
        val isWakeOverlayOnly = incoming.getBooleanExtra(
            ElizaBackgroundService.EXTRA_WAKE_OVERLAY_ONLY,
            false
        )
        val pendingPicker = incoming.getStringExtra(ElizaBackgroundService.EXTRA_PENDING_PICKER)

        if (isWakeOverlayOnly) {
            isExpandedMode = false
        }

        if (isAssist) {
            isExpandedMode = false
            if (hasMicPermission) {
                viewModel.startVoiceListening()
            } else {
                pendingAutoListenAfterMic = true
                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            }
        }

        when (pendingPicker) {
            ElizaBackgroundService.PICKER_DOCUMENT -> {
                isExpandedMode = true
                documentPickerLauncher.launch(arrayOf("*/*"))
            }

            ElizaBackgroundService.PICKER_IMAGE -> {
                isExpandedMode = true
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }

            ElizaBackgroundService.PICKER_VIDEO -> {
                isExpandedMode = true
                videoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            }

            ElizaBackgroundService.PICKER_FOLDER -> {
                isExpandedMode = true
                folderPickerLauncher.launch(null)
            }

            ElizaBackgroundService.OPEN_CONTROL_CENTER -> {
                isExpandedMode = true
                showControlCenterDialog = true
            }

            ElizaBackgroundService.OPEN_NOTIFICATION_ACCESS -> {
                openNotificationListenerSettings(context) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            }

            ElizaBackgroundService.OPEN_ACCESSIBILITY -> {
                openAccessibilitySettings(context) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            }

            ElizaBackgroundService.OPEN_CAMERA_VISION -> {
                isExpandedMode = true
                val prompt = incoming.getStringExtra(ElizaBackgroundService.EXTRA_CAMERA_PROMPT)
                val useFront = incoming.getBooleanExtra(ElizaBackgroundService.EXTRA_CAMERA_FRONT, false)
                val technicalMode = incoming.getBooleanExtra(ElizaBackgroundService.EXTRA_CAMERA_TECHNICAL_MODE, false)
                openCameraVisionWithPermission(prompt, useFront, technicalMode)
            }

            ElizaBackgroundService.OPEN_VOICE_PROFILES -> {
                isExpandedMode = true
                controlCenterInitialTab = 6
                showControlCenterDialog = true
            }

            ElizaBackgroundService.OPEN_VOICE_ENROLL_OWNER -> {
                isExpandedMode = true
                viewModel.openVoiceEnrollment(isOwner = true)
            }

            ElizaBackgroundService.OPEN_VOICE_ENROLL_GUEST -> {
                isExpandedMode = true
                viewModel.openVoiceEnrollment(isOwner = false)
            }

            ElizaBackgroundService.OPEN_PROJECT_STUDIO -> {
                isExpandedMode = true
                viewModel.openProjectStudio()
            }

            ElizaBackgroundService.OPEN_CAPABILITIES_CENTER -> {
                isExpandedMode = true
                capabilitiesInitialTab = incoming.getIntExtra(ElizaBackgroundService.EXTRA_CAPABILITIES_TAB, 0)
                showCapabilitiesDialog = true
            }

            ElizaBackgroundService.OPEN_BROWSER -> {
                isExpandedMode = true
                val url = incoming.getStringExtra(ElizaBackgroundService.EXTRA_BROWSER_URL)
                    ?: "https://duckduckgo.com"
                val autoRead = incoming.getBooleanExtra(ElizaBackgroundService.EXTRA_BROWSER_AUTO_READ, false)
                viewModel.openInBrowser(url, autoReadAfterLoad = autoRead)
            }
        }

        onIntentConsumed()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ElizaUiEvent.LaunchAction -> {
                    when (val action = event.action) {
                        is ElizaAction.PickDocument -> {
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        }

                        is ElizaAction.PickImage -> {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }

                        is ElizaAction.PickVideo -> {
                            videoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }

                        is ElizaAction.PickFolder -> {
                            folderPickerLauncher.launch(null)
                        }

                        else -> {
                            handleElizaAction(context, action) { errorMsg ->
                                scope.launch { snackbarHostState.showSnackbar(errorMsg) }
                            }
                        }
                    }
                }

                is ElizaUiEvent.ShowNotice -> {
                    snackbarHostState.showSnackbar(event.message)
                }

                is ElizaUiEvent.RequestContactsPermission -> {
                    permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
                }

                is ElizaUiEvent.RequestLocationPermission -> {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }

                is ElizaUiEvent.OpenCreateFileEditor -> {
                    isExpandedMode = true
                }

                is ElizaUiEvent.OpenControlCenterDialog -> {
                    isExpandedMode = true
                    controlCenterInitialTab = 0
                    showControlCenterDialog = true
                }

                is ElizaUiEvent.OpenVoiceProfilesTab -> {
                    isExpandedMode = true
                    controlCenterInitialTab = 6
                    showControlCenterDialog = true
                }

                is ElizaUiEvent.OpenProjectStudioModal -> {
                    isExpandedMode = true
                }

                is ElizaUiEvent.OpenCapabilitiesModal -> {
                    isExpandedMode = true
                    capabilitiesInitialTab = event.initialTab
                    showCapabilitiesDialog = true
                }

                is ElizaUiEvent.OpenProjectFolderPicker -> {
                    isExpandedMode = true
                    projectFolderPickerLauncher.launch(null)
                }

                is ElizaUiEvent.RequestCameraVision -> {
                    openCameraVisionWithPermission(
                        event.prompt,
                        event.useFrontCamera,
                        event.technicalSchematicMode
                    )
                }

                is ElizaUiEvent.OpenNotificationAccessSettings -> {
                    openNotificationListenerSettings(context) { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                }

                is ElizaUiEvent.OpenAccessibilitySettings -> {
                    openAccessibilitySettings(context) { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                }

                is ElizaUiEvent.PromptBiometricAuth -> {
                    val fragActivity = context as? FragmentActivity
                    if (fragActivity != null) {
                        BiometricAuthHelper.authenticate(
                            activity = fragActivity,
                            title = "Confirmação ElizaAI",
                            subtitle = event.reason,
                            onSuccess = { viewModel.onBiometricAuthSucceeded() },
                            onError = { errMsg ->
                                scope.launch { snackbarHostState.showSnackbar(errMsg) }
                            }
                        )
                    }
                }
            }
        }
    }

    // Back handling between tabs and expanded vs translucent overlay mode
    if (isExpandedMode && currentTab == ElizaTab.HISTORY) {
        BackHandler {
            currentTab = ElizaTab.ASSISTANT
        }
    } else if (isExpandedMode) {
        BackHandler {
            isExpandedMode = false
        }
    }

    val onOrbOrMicClick: () -> Unit = {
        when {
            isListening -> viewModel.stopVoiceListening()
            isSpeaking -> viewModel.stopSpeaking()
            hasMicPermission -> viewModel.startVoiceListening()
            else -> permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
    }

    Crossfade(
        targetState = isExpandedMode,
        label = "overlay_vs_full_app"
    ) { expanded ->
        if (!expanded) {
            Box(modifier = Modifier.fillMaxSize()) {
                OverlayAssistantScreen(
                    messages = messages,
                    aiState = aiState,
                    isListening = isListening,
                    isSpeaking = isSpeaking,
                    partialTranscript = partialTranscript,
                    rmsLevel = rmsLevel,
                    hasMicPermission = hasMicPermission,
                    onRequestMicPermission = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    },
                    onExpandFullApp = { isExpandedMode = true },
                    onOrbClick = onOrbOrMicClick,
                    onOpenUrl = openSmartLink,
                    onRetryAi = viewModel::retryLastFailedQuery,
                    backgroundWakeStatus = backgroundWakeStatus,
                    backgroundStatusText = backgroundStatusText,
                    pendingNotificationPrompt = pendingNotificationPrompt,
                    onReadPendingNotification = viewModel::readLatestPendingNotification,
                    onAnswerIncomingCall = viewModel::answerIncomingCall,
                    onDeclineIncomingCall = viewModel::declineIncomingCall,
                    onDismissPendingNotification = viewModel::dismissPendingNotification,
                    onOpenCameraVision = { openCameraVisionWithPermission(null, false, false) }
                )

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 64.dp)
                )
            }
        } else {
            val neuralActive = isListening ||
                isSpeaking ||
                aiState is AiRequestState.Loading ||
                aiState is AiRequestState.Streaming ||
                backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND ||
                backgroundWakeStatus == BackgroundWakeStatus.EXECUTING ||
                backgroundWakeStatus == BackgroundWakeStatus.SPEAKING
            val effectiveVoiceEnergy = when {
                isListening || backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND -> rmsLevel
                isSpeaking || backgroundWakeStatus == BackgroundWakeStatus.SPEAKING -> 0.58f
                aiState is AiRequestState.Loading || aiState is AiRequestState.Streaming -> 0.42f
                else -> 0f
            }
            SpatialMeshBackground(
                modifier = Modifier.fillMaxSize(),
                voiceEnergy = effectiveVoiceEnergy,
                isNeuralActive = neuralActive
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavigationRail = maxWidth >= 600.dp
                    val assistantLabel = stringResource(R.string.tab_assistant)
                    val historyLabel = stringResource(R.string.tab_history)

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        contentWindowInsets = WindowInsets.safeDrawing,
                        containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail) {
                            ExpressiveFloatingDock(
                                items = listOf(
                                    DockNavItem(
                                        label = assistantLabel,
                                        selectedIcon = Icons.Filled.GraphicEq,
                                        unselectedIcon = Icons.Outlined.GraphicEq,
                                        selected = currentTab == ElizaTab.ASSISTANT,
                                        testTag = "nav_assistant_tab",
                                        onClick = { currentTab = ElizaTab.ASSISTANT }
                                    ),
                                    DockNavItem(
                                        label = historyLabel,
                                        selectedIcon = Icons.Filled.History,
                                        unselectedIcon = Icons.Outlined.History,
                                        selected = currentTab == ElizaTab.HISTORY,
                                        testTag = "nav_history_tab",
                                        onClick = { currentTab = ElizaTab.HISTORY }
                                    )
                                )
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            GlassNavigationRail(
                                items = listOf(
                                    DockNavItem(
                                        label = assistantLabel,
                                        selectedIcon = Icons.Filled.GraphicEq,
                                        unselectedIcon = Icons.Outlined.GraphicEq,
                                        selected = currentTab == ElizaTab.ASSISTANT,
                                        testTag = "rail_assistant_tab",
                                        onClick = { currentTab = ElizaTab.ASSISTANT }
                                    ),
                                    DockNavItem(
                                        label = historyLabel,
                                        selectedIcon = Icons.Filled.History,
                                        unselectedIcon = Icons.Outlined.History,
                                        selected = currentTab == ElizaTab.HISTORY,
                                        testTag = "rail_history_tab",
                                        onClick = { currentTab = ElizaTab.HISTORY }
                                    )
                                )
                            )
                        }

                        when (currentTab) {
                            ElizaTab.ASSISTANT -> AssistantScreen(
                                messages = messages,
                                aiState = aiState,
                                inputText = inputText,
                                attachedFile = attachedFile,
                                folderEntries = folderEntries,
                                isOnline = isOnline,
                                isListening = isListening,
                                isSpeaking = isSpeaking,
                                partialTranscript = partialTranscript,
                                rmsLevel = rmsLevel,
                                preferences = preferences,
                                hasMicPermission = hasMicPermission,
                                onRequestMicPermission = {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                },
                                onOrbClick = onOrbOrMicClick,
                                onInputChanged = viewModel::onInputTextChanged,
                                onSendText = viewModel::submitTypedInput,
                                onQuickCommand = { cmd -> viewModel.submitUserMessage(cmd) },
                                onPickDocument = { documentPickerLauncher.launch(arrayOf("*/*")) },
                                onPickImage = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onPickVideo = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onOpenCameraVision = { openCameraVisionWithPermission(null, false, false) },
                                onPickFolder = { folderPickerLauncher.launch(null) },
                                onClearAttachment = viewModel::clearAttachedFile,
                                onSelectFolderFile = { entry ->
                                    viewModel.attachFileFromUri(entry.uri, persistPermission = false)
                                },
                                onDismissFolderDialog = viewModel::dismissFolderDialog,
                                onToggleAutoSpeak = viewModel::toggleAutoSpeak,
                                onToggleAiMode = viewModel::toggleAiAssistant,
                                isBackgroundListening = isBackgroundListening,
                                onToggleBackgroundListening = {
                                    if (isBackgroundListening) {
                                        viewModel.disableBackgroundListening()
                                    } else if (hasMicPermission) {
                                        startBackgroundWithNotificationCheck()
                                    } else {
                                        pendingEnableBackground = true
                                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                    }
                                },
                                onOpenAssistantSettings = {
                                    openDefaultAssistantSettings(context) { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
                                onOpenControlCenter = {
                                    controlCenterInitialTab = 1
                                    showControlCenterDialog = true
                                },
                                activeAiProvidersCount = aiProviders.count { it.enabled },
                                onOpenOrchestrator = {
                                    controlCenterInitialTab = 0
                                    showControlCenterDialog = true
                                },
                                voiceProfilesCount = voiceProfiles.size,
                                ownerVoiceName = voiceProfiles.firstOrNull { it.isOwner }?.profileName,
                                voiceSpeakerLockActive = preferences.voiceSpeakerLockEnabled,
                                onOpenVoiceProfiles = {
                                    controlCenterInitialTab = 6
                                    showControlCenterDialog = true
                                },
                                projectsCount = projectWorkspaces.size,
                                onOpenProjectStudio = { viewModel.openProjectStudio() },
                                onOpenCapabilities = {
                                    capabilitiesInitialTab = 0
                                    showCapabilitiesDialog = true
                                },
                                pendingSensitiveAuth = pendingSensitiveAuth,
                                onTriggerBiometricAuth = {
                                    val fragActivity = context as? FragmentActivity
                                    val reason = pendingSensitiveAuth?.actionLabel ?: "Confirmar ação sensível"
                                    if (fragActivity != null) {
                                        BiometricAuthHelper.authenticate(
                                            activity = fragActivity,
                                            title = "Confirmação ElizaAI",
                                            subtitle = reason,
                                            onSuccess = { viewModel.onBiometricAuthSucceeded() },
                                            onError = { errMsg ->
                                                scope.launch { snackbarHostState.showSnackbar(errMsg) }
                                            }
                                        )
                                    }
                                },
                                onCancelSensitiveAuth = viewModel::cancelPendingSensitiveAuth,
                                learnedCommands = learnedCommands,
                                onTeachCustomCommand = viewModel::teachCustomCommand,
                                onDeleteLearnedCommand = viewModel::deleteLearnedCommand,
                                pendingCreateFileName = pendingCreateFileName,
                                onOpenCreateFileDialog = { viewModel.openCreateFileDialog() },
                                onCreateCustomTextFile = viewModel::createCustomTextFile,
                                onDismissCreateFileDialog = viewModel::dismissCreateFileDialog,
                                onSpeakMessage = viewModel::speakMessage,
                                onStopSpeaking = viewModel::stopSpeaking,
                                onOpenUrl = openSmartLink,
                                onOpenHardwareReport = viewModel::openHardwareReportById,
                                onRetryAi = viewModel::retryLastFailedQuery,
                                onDismissError = viewModel::dismissError,
                                hasNotificationListenerAccess = hasNotificationListenerAccess,
                                onRequestNotificationListenerAccess = {
                                    openNotificationListenerSettings(context) { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
                                pendingNotificationPrompt = pendingNotificationPrompt,
                                onReadPendingNotification = viewModel::readLatestPendingNotification,
                                onAnswerIncomingCall = viewModel::answerIncomingCall,
                                onDeclineIncomingCall = viewModel::declineIncomingCall,
                                onDismissPendingNotification = viewModel::dismissPendingNotification,
                                onOpenBrowser = { viewModel.openInBrowser("https://duckduckgo.com") },
                                activeNavigationRoute = activeNavigationRoute,
                                onOpenNavigationGuide = viewModel::openNavigationGuide,
                                onNextNavigationStep = { viewModel.nextNavigationStep() },
                                onSpeakNavigationStep = { viewModel.speakCurrentNavigationStep() },
                                onCollapseOverlay = { isExpandedMode = false },
                                modifier = Modifier.weight(1f)
                            )

                            ElizaTab.HISTORY -> HistoryScreen(
                                items = historyItems,
                                filterQuery = historyFilter,
                                onFilterChanged = viewModel::onHistoryFilterChanged,
                                onSpeakResponse = viewModel::speakMessage,
                                onOpenUrl = openSmartLink,
                                onDeleteItem = viewModel::deleteHistoryItem,
                                onClearAll = viewModel::clearAllHistory,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            }
        }
    }

    if (showControlCenterDialog) {
        val audit = remember(permissionRefreshTick, hasMicPermission) {
            val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val contactsGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
            val locationGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
            val notificationListenerGranted = ElizaNotificationHub.isNotificationAccessEnabled(context)
            val callControlGranted = ElizaNotificationHub.hasCallControlPermission(context)
            val accessibilityEnabled = ElizaAccessibilityService.isEnabled(context)
            val cameraGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            DevicePermissionAudit(
                micGranted = hasMicPermission,
                cameraGranted = cameraGranted,
                notificationsGranted = notificationsGranted,
                notificationListenerGranted = notificationListenerGranted,
                contactsGranted = contactsGranted,
                locationGranted = locationGranted,
                callControlGranted = callControlGranted,
                accessibilityEnabled = accessibilityEnabled,
                biometricStatus = BiometricAuthHelper.getCapabilityStatus(context)
            )
        }

        ControlCenterDialog(
            preferences = preferences,
            permissionAudit = audit,
            memories = longTermMemories,
            smartDevices = smartDevices,
            autonomousAgents = autonomousAgents,
            onToggleLocalPrivacy = viewModel::setLocalPrivacyMode,
            onToggleInternetAccess = viewModel::setInternetAccessAllowed,
            onToggleWeatherSafetyAlerts = viewModel::setWeatherSafetyAlertsEnabled,
            onToggleReadNotificationsAloud = viewModel::setReadNotificationsAloudEnabled,
            onTogglePreserveMusicPlayback = viewModel::setPreserveMusicPlayback,
            onToggleSensitiveAuth = viewModel::setSensitiveAuthEnabled,
            onToggleBiometricAuth = viewModel::setBiometricAuthEnabled,
            onToggleVoiceAuth = viewModel::setVoiceAuthEnabled,
            onSaveVoicePassphrase = viewModel::setVoicePassphrase,
            onTestBiometrics = {
                val fragActivity = context as? FragmentActivity
                if (fragActivity != null) {
                    BiometricAuthHelper.authenticate(
                        activity = fragActivity,
                        title = "Verificação Biométrica / Facial",
                        subtitle = "Autenticação do sistema ElizaAI",
                        onSuccess = {
                            scope.launch {
                                snackbarHostState.showSnackbar("Biometria verificada com sucesso!")
                            }
                        },
                        onError = { errMsg ->
                            scope.launch { snackbarHostState.showSnackbar(errMsg) }
                        }
                    )
                }
            },
            onRequestMicPermission = {
                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            },
            onRequestCameraPermission = {
                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
            },
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            },
            onRequestNotificationListenerAccess = {
                openNotificationListenerSettings(context) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onRequestContactsPermission = {
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            },
            onRequestLocationPermission = {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            onRequestCallPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ANSWER_PHONE_CALLS,
                            Manifest.permission.READ_PHONE_STATE
                        )
                    )
                }
            },
            onRequestAccessibilityPermission = {
                openAccessibilitySettings(context) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onOpenAppSettings = {
                openAppPermissionsSettings(context) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onSaveMemory = viewModel::saveLongTermMemory,
            onDeleteMemory = viewModel::deleteLongTermMemory,
            onAddSmartDevice = viewModel::addSmartDevice,
            onTriggerSmartDevice = viewModel::triggerSmartDevice,
            onDeleteSmartDevice = viewModel::deleteSmartDevice,
            onAddAutonomousAgent = viewModel::addAutonomousAgent,
            onToggleAutonomousAgent = viewModel::toggleAutonomousAgent,
            onRunAutonomousAgentNow = viewModel::runAutonomousAgentNow,
            onDeleteAutonomousAgent = viewModel::deleteAutonomousAgent,
            tasks = tasks,
            healthLogs = healthLogs,
            aiProviders = aiProviders,
            aiProviderStatusBanner = aiProviderStatusBanner,
            onAddTask = viewModel::addTask,
            onToggleTask = viewModel::toggleTaskCompleted,
            onDeleteTask = viewModel::deleteTask,
            onLogHealth = { summary, type, value -> viewModel.logHealth(type, summary, value) },
            onDeleteHealthLog = viewModel::deleteHealthLog,
            onSelectOrchestrationMode = viewModel::setAiOrchestrationMode,
            onAddAiProvider = viewModel::addAiProvider,
            onToggleAiProvider = viewModel::toggleAiProvider,
            onSetDefaultAiProvider = viewModel::setDefaultAiProvider,
            onTestAiProvider = viewModel::testAiProvider,
            onDeleteAiProvider = viewModel::deleteAiProvider,
            voiceProfiles = voiceProfiles,
            onToggleVoiceSpeakerLock = viewModel::setVoiceSpeakerLockEnabled,
            onOpenVoiceEnrollment = { isOwner ->
                showControlCenterDialog = false
                viewModel.openVoiceEnrollment(isOwner)
            },
            onToggleVoiceProfileAllowed = viewModel::setVoiceProfileAllowed,
            onDeleteVoiceProfile = viewModel::deleteVoiceProfile,
            onVerifyCurrentSpeaker = {
                if (hasMicPermission) {
                    showControlCenterDialog = false
                    viewModel.verifyCurrentSpeakerOnce()
                } else {
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
            },
            initialTab = controlCenterInitialTab,
            onDismiss = {
                viewModel.clearAiProviderBanner()
                showControlCenterDialog = false
            }
        )
    }

    voiceEnrollmentState?.let { enrollState ->
        VoiceEnrollmentDialog(
            state = enrollState,
            onChangeRoleIsOwner = viewModel::setEnrollmentRoleIsOwner,
            onChangeGuestAllowed = viewModel::setEnrollmentGuestAllowed,
            onUpdateNameText = viewModel::updateEnrollmentName,
            onListenNameClick = {
                if (hasMicPermission) {
                    viewModel.listenNameForVoiceEnrollment()
                } else {
                    pendingVoiceEnrollmentAction = "listen_name"
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
            },
            onRecordAcousticSampleClick = {
                if (hasMicPermission) {
                    viewModel.recordAcousticSampleForEnrollment()
                } else {
                    pendingVoiceEnrollmentAction = "record_sample"
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
            },
            onCancelRecordingClick = viewModel::cancelActiveVoiceRecording,
            onSaveProfileClick = viewModel::saveVoiceEnrollment,
            onDismiss = viewModel::dismissVoiceEnrollment
        )
    }

    cameraVisionRequest?.let { req ->
        CameraVisionDialog(
            initialPrompt = req.prompt,
            initialUseFrontCamera = req.useFrontCamera,
            initialTechnicalMode = req.technicalSchematicMode,
            onPickFromGallery = {
                viewModel.dismissCameraVision()
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onImageCaptured = viewModel::analyzeCapturedCameraBitmap,
            onDismiss = viewModel::dismissCameraVision
        )
    }

    activeHardwareReport?.let { report ->
        HardwareVisionReportDialog(
            report = report,
            onSpeakText = viewModel::speakMessage,
            onSaveMarkdown = viewModel::saveHardwareReportMarkdown,
            onSendToChat = viewModel::sendHardwareReportToChat,
            onProvisionStarterCode = viewModel::provisionFromHardwareReport,
            onDismiss = viewModel::dismissHardwareReport
        )
    }

    if (showProjectStudio) {
        val canUseCloudAi = isOnline &&
            !preferences.localPrivacyMode &&
            preferences.internetAccessAllowed &&
            preferences.aiAssistantEnabled
        ProjectStudioDialog(
            state = projectStudioState,
            workspaces = projectWorkspaces,
            isOnline = isOnline,
            canUseCloudAi = canUseCloudAi,
            onSelectTab = viewModel::setProjectStudioTab,
            onSelectWorkspace = viewModel::selectProjectWorkspace,
            onDeleteWorkspace = viewModel::deleteProjectWorkspace,
            onLinkLocalFolder = { projectFolderPickerLauncher.launch(null) },
            onImportGithubRepo = viewModel::importGithubProject,
            onRescanWorkspace = viewModel::rescanActiveWorkspace,
            onSelectFile = viewModel::selectProjectFile,
            onRunReview = viewModel::runProjectReview,
            onSendReviewToChat = viewModel::sendProjectReviewToChat,
            onSpeakText = viewModel::speakMessage,
            onPreviewTemplate = viewModel::previewTemplateProvision,
            onPreviewAiProvision = viewModel::previewAiProvision,
            onApplyPendingProvision = viewModel::applyPendingProvision,
            onClearPendingProvision = viewModel::clearPendingProvision,
            onSaveWebhook = viewModel::saveProjectWebhook,
            onTriggerWebhook = viewModel::triggerProjectWebhook,
            onOpenHardwareScanner = {
                viewModel.dismissProjectStudio()
                openCameraVisionWithPermission(
                    "Analise esta placa/objeto em detalhes: identifique cada componente, como funciona, especificações, pinagem e gere o esquemático em blocos.",
                    false,
                    true
                )
            },
            onDismiss = viewModel::dismissProjectStudio
        )
    }

    browserRequest?.let { req ->
        ElizaBrowserDialog(
            initialUrl = req.url,
            autoReadAfterLoad = req.autoReadAfterLoad,
            onReadAndSummarizePage = viewModel::summarizeBrowserPage,
            onOpenExternal = { url ->
                openExternalUrl(context, url) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = viewModel::dismissBrowser
        )
    }

    if (showNavigationGuide) {
        activeNavigationRoute?.let { route ->
            NavigationGuideDialog(
                route = route,
                onSelectStep = viewModel::selectNavigationStep,
                onPreviousStep = { viewModel.previousNavigationStep() },
                onNextStep = { viewModel.nextNavigationStep() },
                onSpeakCurrentStep = { viewModel.speakCurrentNavigationStep() },
                onRecalculateGps = viewModel::recalculateNavigationRoute,
                onOpenExternalMaps = { mapsUrl ->
                    openExternalUrl(context, mapsUrl) { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                },
                onDismiss = viewModel::dismissNavigationGuide
            )
        }
    }

    if (showCapabilitiesDialog) {
        ElizaCapabilitiesDialog(
            initialTab = capabilitiesInitialTab,
            isOnline = isOnline,
            onSpeakText = viewModel::speakMessage,
            onRunCommand = { cmd -> viewModel.submitUserMessage(cmd) },
            onOpenPortfolioUrl = { url -> viewModel.openInBrowser(url) },
            onDismiss = { showCapabilitiesDialog = false }
        )
    }
}

private fun handleElizaAction(
    context: Context,
    action: ElizaAction,
    onError: (String) -> Unit
) {
    when (action) {
        is ElizaAction.OpenUrl -> openExternalUrl(context, action.url, onError)
        is ElizaAction.OpenCalculator -> {
            try {
                val intent = Intent.makeMainSelectorActivity(
                    Intent.ACTION_MAIN,
                    Intent.CATEGORY_APP_CALCULATOR
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                onError("Nenhum aplicativo de calculadora encontrado neste dispositivo.")
            }
        }

        is ElizaAction.MinimizeSelf -> {
            (context as? Activity)?.moveTaskToBack(true)
        }

        else -> Unit
    }
}

private fun openExternalUrl(
    context: Context,
    url: String,
    onError: (String) -> Unit
) {
    try {
        val parsed = Uri.parse(url)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            if (parsed.scheme == "content") {
                val mime = context.contentResolver.getType(parsed) ?: "text/plain"
                setDataAndType(parsed, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                data = parsed
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onError("Nenhum aplicativo disponível para abrir este arquivo ou link.")
    } catch (_: Exception) {
        onError("Não foi possível abrir o arquivo ou link.")
    }
}

private fun openDefaultAssistantSettings(
    context: Context,
    onError: (String) -> Unit
) {
    val primary = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(primary)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        } catch (_: Exception) {
            onError("Não foi possível abrir as configurações do assistente padrão.")
        }
    }
}

private fun openAppPermissionsSettings(
    context: Context,
    onError: (String) -> Unit
) {
    try {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        onError("Não foi possível abrir as permissões do aplicativo.")
    }
}

private fun openNotificationListenerSettings(
    context: Context,
    onError: (String) -> Unit
) {
    try {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        } catch (_: Exception) {
            onError("Não foi possível abrir as configurações de acesso às notificações.")
        }
    }
}

private fun openAccessibilitySettings(
    context: Context,
    onError: (String) -> Unit
) {
    if (!ElizaAccessibilityService.openAccessibilitySettings(context)) {
        try {
            val fallback = Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        } catch (_: Exception) {
            onError("Não foi possível abrir as configurações de Acessibilidade.")
        }
    }
}
