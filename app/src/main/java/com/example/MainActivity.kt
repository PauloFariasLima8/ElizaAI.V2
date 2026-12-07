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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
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
import com.example.service.ElizaBackgroundService
import com.example.ui.ElizaUiEvent
import com.example.ui.ElizaViewModel
import com.example.ui.screens.AssistantScreen
import com.example.ui.screens.ControlCenterDialog
import com.example.ui.screens.DevicePermissionAudit
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.OverlayAssistantScreen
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
    var pendingEnableBackground by rememberSaveable { mutableStateOf(false) }
    var pendingAutoListenAfterMic by rememberSaveable { mutableStateOf(false) }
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
        if (results.containsKey(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            val locationGranted = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            viewModel.onLocationPermissionResult(locationGranted)
        }
        if (results.containsKey(Manifest.permission.POST_NOTIFICATIONS)) {
            if (pendingEnableBackground) {
                pendingEnableBackground = false
                viewModel.enableBackgroundListening()
            }
        }

        if (micGranted) {
            if (pendingEnableBackground) {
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
            if (pendingEnableBackground || pendingAutoListenAfterMic) {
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
            if (event == Lifecycle.Event.ON_RESUME) {
                val micNow = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                hasMicPermission = micNow
                permissionRefreshTick++
                viewModel.ensureBackgroundServiceIfEnabled(micNow)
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
                    permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
                }

                is ElizaUiEvent.OpenCreateFileEditor -> {
                    isExpandedMode = true
                }

                is ElizaUiEvent.OpenControlCenterDialog -> {
                    isExpandedMode = true
                    showControlCenterDialog = true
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
                    onOpenUrl = { url ->
                        openExternalUrl(context, url) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    onRetryAi = viewModel::retryLastFailedQuery,
                    backgroundWakeStatus = backgroundWakeStatus,
                    backgroundStatusText = backgroundStatusText
                )

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 64.dp)
                )
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                NavigationBarItem(
                                    selected = currentTab == ElizaTab.ASSISTANT,
                                    onClick = { currentTab = ElizaTab.ASSISTANT },
                                    modifier = Modifier.testTag("nav_assistant_tab"),
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == ElizaTab.ASSISTANT) {
                                                Icons.Filled.GraphicEq
                                            } else {
                                                Icons.Outlined.GraphicEq
                                            },
                                            contentDescription = stringResource(R.string.tab_assistant)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_assistant)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                                NavigationBarItem(
                                    selected = currentTab == ElizaTab.HISTORY,
                                    onClick = { currentTab = ElizaTab.HISTORY },
                                    modifier = Modifier.testTag("nav_history_tab"),
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == ElizaTab.HISTORY) {
                                                Icons.Filled.History
                                            } else {
                                                Icons.Outlined.History
                                            },
                                            contentDescription = stringResource(R.string.tab_history)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_history)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ) {
                                NavigationRailItem(
                                    selected = currentTab == ElizaTab.ASSISTANT,
                                    onClick = { currentTab = ElizaTab.ASSISTANT },
                                    modifier = Modifier.testTag("rail_assistant_tab"),
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == ElizaTab.ASSISTANT) {
                                                Icons.Filled.GraphicEq
                                            } else {
                                                Icons.Outlined.GraphicEq
                                            },
                                            contentDescription = stringResource(R.string.tab_assistant)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_assistant)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                                NavigationRailItem(
                                    selected = currentTab == ElizaTab.HISTORY,
                                    onClick = { currentTab = ElizaTab.HISTORY },
                                    modifier = Modifier.testTag("rail_history_tab"),
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == ElizaTab.HISTORY) {
                                                Icons.Filled.History
                                            } else {
                                                Icons.Outlined.History
                                            },
                                            contentDescription = stringResource(R.string.tab_history)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_history)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                )
                            }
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
                                onOpenControlCenter = { showControlCenterDialog = true },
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
                                onOpenUrl = { url ->
                                    openExternalUrl(context, url) { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
                                onRetryAi = viewModel::retryLastFailedQuery,
                                onDismissError = viewModel::dismissError,
                                onCollapseOverlay = { isExpandedMode = false },
                                modifier = Modifier.weight(1f)
                            )

                            ElizaTab.HISTORY -> HistoryScreen(
                                items = historyItems,
                                filterQuery = historyFilter,
                                onFilterChanged = viewModel::onHistoryFilterChanged,
                                onSpeakResponse = viewModel::speakMessage,
                                onOpenUrl = { url ->
                                    openExternalUrl(context, url) { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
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
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            DevicePermissionAudit(
                micGranted = hasMicPermission,
                notificationsGranted = notificationsGranted,
                contactsGranted = contactsGranted,
                locationGranted = locationGranted,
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
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            },
            onRequestContactsPermission = {
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            },
            onRequestLocationPermission = {
                permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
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
            onAddTask = viewModel::addTask,
            onToggleTask = viewModel::toggleTaskCompleted,
            onDeleteTask = viewModel::deleteTask,
            onLogHealth = { summary, type, value -> viewModel.logHealth(type, summary, value) },
            onDeleteHealthLog = viewModel::deleteHealthLog,
            onDismiss = { showControlCenterDialog = false }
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
