package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.firebase.signOutUser
import com.example.model.CalendarEventItem
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.TaskItem
import com.example.notifications.ReminderScheduler
import com.example.ui.components.CalendarEventEditorDialog
import com.example.ui.components.ExpenseEditorDialog
import com.example.ui.components.MaterialEditorDialog
import com.example.ui.components.PcManagementDialog
import com.example.ui.components.QuickCaptureBar
import com.example.ui.components.SettingsDialog
import com.example.ui.components.TaskEditorDialog
import com.example.ui.components.rememberVoiceBriefController
import com.example.ui.screens.AgendaScreen
import com.example.ui.screens.GastosScreen
import com.example.ui.screens.HoyScreen
import com.example.ui.screens.TareasMaterialesScreen
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import com.example.ui.theme.SkyDeep

@Composable
fun PulsoAppShell(
    viewModel: PulsoViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val selectedDateMillis by viewModel.selectedDateMillis.collectAsStateWithLifecycle()
    val expensesState by viewModel.expensesState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val materialsState by viewModel.materialsState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferencesState.collectAsStateWithLifecycle()
    val calendarAuthState by viewModel.calendarAuthState.collectAsStateWithLifecycle()
    val calendarEvents by viewModel.calendarEvents.collectAsStateWithLifecycle()
    val isCalendarLoading by viewModel.isCalendarLoading.collectAsStateWithLifecycle()
    val captureState by viewModel.captureState.collectAsStateWithLifecycle()
    val lastBatch by viewModel.lastBatch.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val weatherState by viewModel.weatherState.collectAsStateWithLifecycle()
    val exchangeRateState by viewModel.exchangeRateState.collectAsStateWithLifecycle()
    val hasLocationPermission by viewModel.hasLocationPermission.collectAsStateWithLifecycle()
    val hasWorkspacePcScopes by viewModel.hasWorkspacePcScopes.collectAsStateWithLifecycle()
    val hasTasksScope by viewModel.hasTasksScope.collectAsStateWithLifecycle()
    val hasSheetsScope by viewModel.hasSheetsScope.collectAsStateWithLifecycle()
    val isPcSyncing by viewModel.isPcSyncing.collectAsStateWithLifecycle()
    val pcSheetUrl by viewModel.pcSheetUrl.collectAsStateWithLifecycle()
    val pcServerState by viewModel.pcServerState.collectAsStateWithLifecycle()
    val disabledGoogleApis by viewModel.disabledGoogleApis.collectAsStateWithLifecycle()

    val isAnyCalendarConnected = calendarAuthState is CalendarAuthState.Connected ||
        calendarAuthState is CalendarAuthState.ConnectedViaDevice

    val snackbarHostState = remember { SnackbarHostState() }
    val voiceController = rememberVoiceBriefController()

    // Modal state
    var showExpenseDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var showTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskItem?>(null) }
    var showMaterialDialog by remember { mutableStateOf(false) }
    var editingMaterial by remember { mutableStateOf<DailyMaterial?>(null) }
    var showCalendarEventDialog by remember { mutableStateOf(false) }
    var editingCalendarEvent by remember { mutableStateOf<CalendarEventItem?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showPcDialog by remember { mutableStateOf(false) }

    val calendarConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onCalendarConsentResult(result.resultCode, result.data)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.refreshDailyContext()
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants[Manifest.permission.READ_CALENDAR] == true &&
            grants[Manifest.permission.WRITE_CALENDAR] == true
        viewModel.onDeviceCalendarPermissionResult(granted)
    }

    val requestDeviceCalendar: () -> Unit = {
        if (viewModel.hasDeviceCalendarPermission()) {
            viewModel.onDeviceCalendarPermissionResult(true)
        } else {
            calendarPermissionLauncher.launch(
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            )
        }
    }

    val requestNotificationsIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderScheduler.hasNotificationPermission(context)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val openExternalUrl: (String) -> Unit = { targetUrl ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
        } catch (_: Exception) {
            scope.launch {
                snackbarHostState.showSnackbar("No se encontró un navegador para abrir el enlace.")
            }
        }
    }

    val openWebCalendar: () -> Unit = { openExternalUrl("https://calendar.google.com") }

    val copyServerAccess: (String, String) -> Unit = { url, pin ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Pulso PC", "$url (PIN: $pin)"))
        scope.launch {
            snackbarHostState.showSnackbar("Enlace y PIN copiados al portapapeles.")
        }
    }

    val shareToPc: (String, String) -> Unit = { subject, body ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(intent, "Enviar acceso a tu PC"))
    }

    val openMapLocation: (String) -> Unit = { location ->
        try {
            val mapIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:0,0?q=${Uri.encode(location)}"),
            )
            context.startActivity(mapIntent)
        } catch (_: Exception) {
            scope.launch {
                snackbarHostState.showSnackbar("No se encontró una app de mapas instalada.")
            }
        }
    }

    val shareDailySummary: () -> Unit = {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Resumen de hoy · Pulso")
            putExtra(Intent.EXTRA_TEXT, viewModel.buildDailyShareText())
        }
        context.startActivity(Intent.createChooser(shareIntent, "Compartir resumen de hoy"))
    }

    val exportCsvShare: () -> Unit = {
        val csv = viewModel.buildExportSummaryText()
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Pulso - Exportación de gastos y tareas")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Exportar datos de Pulso"))
    }

    LaunchedEffect(calendarAuthState) {
        val state = calendarAuthState
        if (state is CalendarAuthState.NeedsConsent) {
            calendarConsentLauncher.launch(
                IntentSenderRequest.Builder(state.pendingIntent.intentSender).build(),
            )
        }
    }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    BackHandler(enabled = selectedTab != PulsoTab.HOY) {
        viewModel.selectTab(PulsoTab.HOY)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavigationRail) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    Spacer(Modifier.size(16.dp))
                    PulsoTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ObsidianBackground,
                                selectedTextColor = EmeraldPulse,
                                indicatorColor = EmeraldPulse,
                            ),
                        )
                    }
                }
            }

            Scaffold(
                containerColor = ObsidianBackground,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Surface(
                        color = ObsidianBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(EmeraldPulse.copy(alpha = 0.18f))
                                        .border(1.dp, EmeraldPulse.copy(alpha = 0.5f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = viewModel.userDisplayName.firstOrNull()?.uppercase() ?: "P",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = EmeraldPulse,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Pulso",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    Text(
                                        text = when (calendarAuthState) {
                                            is CalendarAuthState.Connected -> "Sync Google + Calendar activo"
                                            is CalendarAuthState.ConnectedViaDevice -> "Calendario local sincronizado"
                                            else -> "Cloud Sync activo"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isAnyCalendarConnected) SkyCalendar else EmeraldPulse,
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (pcServerState.running) {
                                    Surface(
                                        color = EmeraldPulse.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier.padding(end = 4.dp),
                                    ) {
                                        Text(
                                            text = "PC ON",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldPulse,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                } else if (isAnyCalendarConnected) {
                                    Surface(
                                        color = SkyDeep,
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier.padding(end = 4.dp),
                                    ) {
                                        Text(
                                            text = preferences.primaryCurrencyEnum.code,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SkyCalendar,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { showPcDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("pc_hub_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Computer,
                                        contentDescription = "Gestionar desde PC",
                                        tint = if (pcServerState.running || hasWorkspacePcScopes) EmeraldPulse else SkyCalendar,
                                    )
                                }
                                IconButton(
                                    onClick = { showSettingsDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("settings_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Ajustes",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianBackground)
                            .imePadding()
                            .then(if (useNavigationRail) Modifier.navigationBarsPadding() else Modifier),
                    ) {
                        QuickCaptureBar(
                            captureState = captureState,
                            lastBatch = lastBatch,
                            onSubmit = { text ->
                                requestNotificationsIfNeeded()
                                viewModel.submitNaturalInput(text)
                            },
                            onUndo = { viewModel.undoLastCapture() },
                            onDismissUndo = { viewModel.dismissLastBatch() },
                            onDismissError = { viewModel.clearCaptureError() },
                            onVoiceUnavailable = {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Dictado por voz no disponible en este dispositivo.")
                                }
                            },
                        )
                        if (!useNavigationRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp,
                            ) {
                                PulsoTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = selectedTab == tab,
                                        onClick = { viewModel.selectTab(tab) },
                                        icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                        label = { Text(tab.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = ObsidianBackground,
                                            selectedTextColor = EmeraldPulse,
                                            indicatorColor = EmeraldPulse,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        modifier = Modifier.testTag("nav_tab_${tab.route}"),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                        when (selectedTab) {
                            PulsoTab.HOY -> HoyScreen(
                                expensesState = expensesState,
                                tasksState = tasksState,
                                materialsState = materialsState,
                                calendarAuthState = calendarAuthState,
                                calendarEvents = calendarEvents,
                                primaryCurrency = preferences.primaryCurrencyEnum,
                                exchangeRate = exchangeRateState,
                                weather = weatherState,
                                hasLocationPermission = hasLocationPermission,
                                isSpeakingBrief = voiceController.isSpeaking,
                                onRequestLocation = {
                                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                },
                                onToggleSpeakBrief = {
                                    voiceController.speakOrStop(viewModel.buildSpokenDailyBrief())
                                },
                                onShareDailySummary = shareDailySummary,
                                onConnectCalendar = { viewModel.connectGoogleCalendar(true) },
                                onEnableDeviceCalendar = requestDeviceCalendar,
                                onOpenExternalUrl = openExternalUrl,
                                onRetryCalendarConnection = { viewModel.retryWorkspaceAfterEnablingApis() },
                                onNavigateTab = { viewModel.selectTab(it) },
                                onToggleTask = { viewModel.toggleTaskCompleted(it) },
                                onToggleMaterial = { viewModel.toggleMaterialPacked(it) },
                                onOpenAddExpense = {
                                    editingExpense = null
                                    showExpenseDialog = true
                                },
                                onOpenAddTask = {
                                    editingTask = null
                                    showTaskDialog = true
                                },
                            )
                            PulsoTab.AGENDA -> AgendaScreen(
                                selectedDateMillis = selectedDateMillis,
                                calendarAuthState = calendarAuthState,
                                calendarEvents = calendarEvents,
                                isCalendarLoading = isCalendarLoading,
                                tasksState = tasksState,
                                onSelectDate = { viewModel.selectDate(it) },
                                onConnectCalendar = { viewModel.connectGoogleCalendar(true) },
                                onEnableDeviceCalendar = requestDeviceCalendar,
                                onOpenExternalUrl = openExternalUrl,
                                onRetryCalendarConnection = { viewModel.retryWorkspaceAfterEnablingApis() },
                                onRefreshCalendar = { viewModel.refreshCalendarEvents() },
                                onOpenWebCalendar = openWebCalendar,
                                onOpenMapLocation = openMapLocation,
                                onAddEventClick = {
                                    when {
                                        isAnyCalendarConnected -> {
                                            editingCalendarEvent = null
                                            showCalendarEventDialog = true
                                        }
                                        calendarAuthState is CalendarAuthState.ApiDisabled -> {
                                            requestDeviceCalendar()
                                        }
                                        else -> viewModel.connectGoogleCalendar(true)
                                    }
                                },
                                onEditEventClick = { ev ->
                                    editingCalendarEvent = ev
                                    showCalendarEventDialog = true
                                },
                                onDeleteEventClick = { ev ->
                                    viewModel.deleteCalendarEvent(ev.id)
                                },
                            )
                            PulsoTab.GASTOS -> GastosScreen(
                                expensesState = expensesState,
                                primaryCurrency = preferences.primaryCurrencyEnum,
                                exchangeRate = exchangeRateState,
                                onRefreshExchangeRate = { viewModel.refreshExchangeRates() },
                                onAddExpenseClick = {
                                    editingExpense = null
                                    showExpenseDialog = true
                                },
                                onEditExpenseClick = { exp ->
                                    editingExpense = exp
                                    showExpenseDialog = true
                                },
                                onDeleteExpenseClick = { exp ->
                                    viewModel.deleteExpense(exp.id)
                                },
                            )
                            PulsoTab.TAREAS -> TareasMaterialesScreen(
                                tasksState = tasksState,
                                materialsState = materialsState,
                                hasWorkspacePcScopes = hasTasksScope,
                                isPcSyncing = isPcSyncing,
                                onSyncGoogleTasks = { viewModel.syncGoogleTasksWithPc() },
                                onOpenPcHub = { showPcDialog = true },
                                onToggleTask = { viewModel.toggleTaskCompleted(it) },
                                onAddTaskClick = {
                                    editingTask = null
                                    showTaskDialog = true
                                },
                                onEditTaskClick = { t ->
                                    editingTask = t
                                    showTaskDialog = true
                                },
                                onDeleteTaskClick = { t -> viewModel.deleteTask(t.id) },
                                onToggleMaterial = { viewModel.toggleMaterialPacked(it) },
                                onAddMaterialClick = {
                                    editingMaterial = null
                                    showMaterialDialog = true
                                },
                                onEditMaterialClick = { m ->
                                    editingMaterial = m
                                    showMaterialDialog = true
                                },
                                onDeleteMaterialClick = { m -> viewModel.deleteMaterial(m.id) },
                                onResetMaterialsClick = { list -> viewModel.resetDailyMaterials(list) },
                                onSeedStarterMaterials = { viewModel.seedStarterMaterials() },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExpenseDialog) {
        ExpenseEditorDialog(
            initialExpense = editingExpense,
            defaultCurrency = preferences.primaryCurrencyEnum,
            onDismiss = { showExpenseDialog = false },
            onSave = { title, amount, currency, category, occurredAtMillis, note ->
                val current = editingExpense
                if (current == null) {
                    viewModel.addExpense(title, amount, currency, category, occurredAtMillis, note)
                } else {
                    viewModel.updateExpense(current.id, title, amount, currency, category, occurredAtMillis, note)
                }
                showExpenseDialog = false
            },
        )
    }

    if (showTaskDialog) {
        TaskEditorDialog(
            initialTask = editingTask,
            onDismiss = { showTaskDialog = false },
            onRequestNotificationPermission = requestNotificationsIfNeeded,
            onSave = { title, notes, priority, dueAtMillis, reminderAtMillis ->
                val current = editingTask
                if (current == null) {
                    viewModel.addTask(title, notes, priority, dueAtMillis, reminderAtMillis)
                } else {
                    viewModel.updateTask(current, title, notes, priority, dueAtMillis, reminderAtMillis)
                }
                showTaskDialog = false
            },
        )
    }

    if (showMaterialDialog) {
        MaterialEditorDialog(
            initialMaterial = editingMaterial,
            onDismiss = { showMaterialDialog = false },
            onSave = { name, category, routineGroup, essential ->
                val current = editingMaterial
                if (current == null) {
                    viewModel.addMaterial(name, category, routineGroup, essential)
                } else {
                    viewModel.updateMaterial(current, name, category, routineGroup, essential)
                }
                showMaterialDialog = false
            },
        )
    }

    if (showCalendarEventDialog) {
        CalendarEventEditorDialog(
            selectedDateMillis = selectedDateMillis,
            initialEvent = editingCalendarEvent,
            onDismiss = { showCalendarEventDialog = false },
            onSave = { summary, description, location, startMillis, endMillis ->
                val current = editingCalendarEvent
                if (current == null) {
                    viewModel.createCalendarEvent(summary, description, location, startMillis, endMillis)
                } else {
                    viewModel.updateCalendarEvent(current.id, summary, description, location, startMillis, endMillis)
                }
                showCalendarEventDialog = false
            },
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            userEmail = viewModel.userEmail,
            preferences = preferences,
            isCalendarConnected = isAnyCalendarConnected,
            onDismiss = { showSettingsDialog = false },
            onSavePreferences = { currency, briefEnabled, hour, minute ->
                if (briefEnabled) requestNotificationsIfNeeded()
                viewModel.savePreferences(currency, briefEnabled, hour, minute)
            },
            onConnectCalendar = {
                showSettingsDialog = false
                viewModel.connectGoogleCalendar(true)
            },
            onOpenWebCalendar = {
                showSettingsDialog = false
                openWebCalendar()
            },
            onTestNotification = {
                requestNotificationsIfNeeded()
                viewModel.sendTestNotification()
            },
            onExportCsv = exportCsvShare,
            onSignOut = {
                showSettingsDialog = false
                signOutUser(credentialManager, scope)
            },
        )
    }

    if (showPcDialog) {
        PcManagementDialog(
            hasWorkspacePcScopes = hasWorkspacePcScopes,
            hasTasksScope = hasTasksScope,
            hasSheetsScope = hasSheetsScope,
            isPcSyncing = isPcSyncing,
            pcSheetUrl = pcSheetUrl,
            pcServerState = pcServerState,
            disabledGoogleApis = disabledGoogleApis,
            onDismiss = { showPcDialog = false },
            onAuthorizeWorkspace = { viewModel.connectGoogleCalendar(true) },
            onRetryWorkspace = { viewModel.retryWorkspaceAfterEnablingApis() },
            onToggleLocalServer = { enable -> viewModel.toggleLocalPcServer(enable) },
            onCopyServerAccess = copyServerAccess,
            onShareUrlToPc = shareToPc,
            onSyncGoogleTasks = { viewModel.syncGoogleTasksWithPc() },
            onSyncGoogleSheets = { viewModel.syncGoogleSheetsForPc() },
            onLinkExistingSheet = { raw -> viewModel.linkExistingGoogleSheet(raw) },
            onOpenUrl = openExternalUrl,
            onExportCsv = exportCsvShare,
        )
    }
}

private fun tabIcon(tab: PulsoTab): ImageVector = when (tab) {
    PulsoTab.HOY -> Icons.Rounded.Home
    PulsoTab.AGENDA -> Icons.Rounded.CalendarMonth
    PulsoTab.GASTOS -> Icons.Rounded.Payments
    PulsoTab.TAREAS -> Icons.Rounded.TaskAlt
}
