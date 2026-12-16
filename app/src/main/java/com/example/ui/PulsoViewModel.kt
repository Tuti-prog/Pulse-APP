package com.example.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.SmartCaptureRepository
import com.example.data.calendar.CalendarAuthorizationOutcome
import com.example.data.calendar.ConsentExtractionResult
import com.example.data.calendar.DeviceCalendarRepository
import com.example.data.calendar.GoogleCalendarRepository
import com.example.data.calendar.GoogleWorkspaceScopes
import com.example.data.google.GoogleApiHttpException
import com.example.data.google.defaultApiLibraryUrl
import com.example.data.integrations.DailyContextRepository
import com.example.data.integrations.ExchangeRateSnapshot
import com.example.data.integrations.WeatherSnapshot
import com.example.data.pc.GoogleSheetsRepository
import com.example.data.pc.GoogleTasksRepository
import com.example.data.pc.PcServerBridge
import com.example.data.pc.PcSnapshotPayload
import com.example.data.pc.PcWebServerState
import com.example.data.pc.PulsoLocalPcServer
import com.example.data.repository.PulsoRepository
import com.example.model.CalendarEventItem
import com.example.model.CreatedBatchRecord
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.UserPreferences
import com.example.model.formatAmount
import com.example.notifications.ReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "PulsoVM"
private const val STOP_TIMEOUT_MS = 5000L

enum class PulsoTab(val route: String, val label: String) {
    HOY("hoy", "Hoy"),
    AGENDA("agenda", "Agenda"),
    GASTOS("gastos", "Gastos"),
    TAREAS("tareas", "Tareas"),
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface CalendarAuthState {
    data object Disconnected : CalendarAuthState
    data object Authorizing : CalendarAuthState
    data class NeedsConsent(val pendingIntent: PendingIntent) : CalendarAuthState
    data object Connected : CalendarAuthState
    data object ConnectedViaDevice : CalendarAuthState
    data class ApiDisabled(val message: String, val activationUrl: String) : CalendarAuthState
    data class Error(val message: String) : CalendarAuthState
}

sealed interface SmartCaptureUiState {
    data object Idle : SmartCaptureUiState
    data object Processing : SmartCaptureUiState
    data class Error(val message: String) : SmartCaptureUiState
}

private enum class PendingWorkspaceAction {
    NONE,
    SYNC_TASKS,
    SYNC_SHEETS,
}

private const val TOKEN_SOFT_TTL_MS = 45 * 60_000L

class PulsoViewModel(
    private val appContext: Context,
    private val repository: PulsoRepository,
    private val calendarRepository: GoogleCalendarRepository,
    private val deviceCalendarRepository: DeviceCalendarRepository,
    private val smartCaptureRepository: SmartCaptureRepository,
    private val dailyContextRepository: DailyContextRepository,
    private val googleTasksRepository: GoogleTasksRepository,
    private val googleSheetsRepository: GoogleSheetsRepository,
    val currentUserId: String,
    val userDisplayName: String,
    val userEmail: String,
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(PulsoTab.HOY)
    val selectedTab: StateFlow<PulsoTab> = _selectedTab.asStateFlow()

    private val _selectedDateMillis = MutableStateFlow(startOfDayMillis(System.currentTimeMillis()))
    val selectedDateMillis: StateFlow<Long> = _selectedDateMillis.asStateFlow()

    private var calendarAccessToken: String? = null
    private var tokenIssuedAtMillis: Long = 0L
    private var grantedWorkspaceScopes: Set<String> = emptySet()
    private var pendingWorkspaceAction: PendingWorkspaceAction = PendingWorkspaceAction.NONE

    private val _calendarAuthState = MutableStateFlow<CalendarAuthState>(CalendarAuthState.Disconnected)
    val calendarAuthState: StateFlow<CalendarAuthState> = _calendarAuthState.asStateFlow()

    private val _disabledGoogleApis = MutableStateFlow<Map<String, String>>(emptyMap())
    val disabledGoogleApis: StateFlow<Map<String, String>> = _disabledGoogleApis.asStateFlow()

    private val _hasTasksScope = MutableStateFlow(false)
    val hasTasksScope: StateFlow<Boolean> = _hasTasksScope.asStateFlow()

    private val _hasSheetsScope = MutableStateFlow(false)
    val hasSheetsScope: StateFlow<Boolean> = _hasSheetsScope.asStateFlow()

    private val _hasWorkspacePcScopes = MutableStateFlow(false)
    val hasWorkspacePcScopes: StateFlow<Boolean> = _hasWorkspacePcScopes.asStateFlow()

    private val _calendarEvents = MutableStateFlow<List<CalendarEventItem>>(emptyList())
    val calendarEvents: StateFlow<List<CalendarEventItem>> = _calendarEvents.asStateFlow()

    private val _isCalendarLoading = MutableStateFlow(false)
    val isCalendarLoading: StateFlow<Boolean> = _isCalendarLoading.asStateFlow()

    private val _isPcSyncing = MutableStateFlow(false)
    val isPcSyncing: StateFlow<Boolean> = _isPcSyncing.asStateFlow()

    private val _pcSheetUrl = MutableStateFlow<String?>(null)
    val pcSheetUrl: StateFlow<String?> = _pcSheetUrl.asStateFlow()

    private val _pcServerState = MutableStateFlow(PcWebServerState())
    val pcServerState: StateFlow<PcWebServerState> = _pcServerState.asStateFlow()

    private val _captureState = MutableStateFlow<SmartCaptureUiState>(SmartCaptureUiState.Idle)
    val captureState: StateFlow<SmartCaptureUiState> = _captureState.asStateFlow()

    private val _lastBatch = MutableStateFlow<CreatedBatchRecord?>(null)
    val lastBatch: StateFlow<CreatedBatchRecord?> = _lastBatch.asStateFlow()

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _weatherState = MutableStateFlow<WeatherSnapshot?>(null)
    val weatherState: StateFlow<WeatherSnapshot?> = _weatherState.asStateFlow()

    private val _exchangeRateState = MutableStateFlow<ExchangeRateSnapshot?>(null)
    val exchangeRateState: StateFlow<ExchangeRateSnapshot?> = _exchangeRateState.asStateFlow()

    private val _hasLocationPermission = MutableStateFlow(dailyContextRepository.hasCoarseLocationPermission())
    val hasLocationPermission: StateFlow<Boolean> = _hasLocationPermission.asStateFlow()

    val expensesState: StateFlow<UiState<List<Expense>>> = repository.observeExpenses(currentUserId)
        .map<List<Expense>, UiState<List<Expense>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "observeExpenses failed", root)
            emit(UiState.Error(root.localizedMessage ?: "No se pudieron cargar los gastos."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val tasksState: StateFlow<UiState<List<TaskItem>>> = repository.observeTasks(currentUserId)
        .map<List<TaskItem>, UiState<List<TaskItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "observeTasks failed", root)
            emit(UiState.Error(root.localizedMessage ?: "No se pudieron cargar las tareas."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val materialsState: StateFlow<UiState<List<DailyMaterial>>> = repository.observeMaterials(currentUserId)
        .map<List<DailyMaterial>, UiState<List<DailyMaterial>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "observeMaterials failed", root)
            emit(UiState.Error(root.localizedMessage ?: "No se pudieron cargar los materiales."))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val preferencesState: StateFlow<UserPreferences> = repository.observePreferences(currentUserId)
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "observePreferences failed", error)
            emit(UserPreferences(id = "settings", userId = currentUserId))
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            UserPreferences(id = "settings", userId = currentUserId),
        )

    private val localPcServer = PulsoLocalPcServer(
        scope = viewModelScope,
        bridge = object : PcServerBridge {
            override fun getSnapshot(): PcSnapshotPayload = PcSnapshotPayload(
                userDisplayName = userDisplayName,
                primaryCurrency = preferencesState.value.primaryCurrencyEnum,
                usdToArsRate = _exchangeRateState.value?.preferredUsdToArs ?: 0.0,
                expenses = (expensesState.value as? UiState.Success)?.data.orEmpty(),
                tasks = (tasksState.value as? UiState.Success)?.data.orEmpty(),
                materials = (materialsState.value as? UiState.Success)?.data.orEmpty(),
                events = _calendarEvents.value,
            )

            override fun onCapture(text: String) {
                submitNaturalInput(text)
            }

            override fun onAddExpense(
                title: String,
                amount: Double,
                currency: CurrencyCode,
                category: ExpenseCategory,
                note: String,
            ) {
                addExpense(title, amount, currency, category, System.currentTimeMillis(), note)
            }

            override fun onDeleteExpense(expenseId: String) {
                deleteExpense(expenseId)
            }

            override fun onAddTask(title: String, notes: String, priority: TaskPriority) {
                addTask(title, notes, priority, 0L, 0L)
            }

            override fun onToggleTask(task: TaskItem) {
                toggleTaskCompleted(task)
            }

            override fun onDeleteTask(taskId: String) {
                deleteTask(taskId)
            }

            override fun onAddMaterial(name: String, category: String, routineGroup: RoutineGroup) {
                addMaterial(name, category, routineGroup, true)
            }

            override fun onToggleMaterial(material: DailyMaterial) {
                toggleMaterialPacked(material)
            }
        },
    )

    init {
        viewModelScope.launch {
            _pcSheetUrl.value = withContext(Dispatchers.IO) {
                googleSheetsRepository.getSavedSpreadsheetUrl(currentUserId)
            }
            delay(150)
            connectGoogleCalendar(interactiveFallback = false, silentOnApiDisabled = true)
            refreshDailyContext()
        }
    }

    override fun onCleared() {
        localPcServer.stop()
        super.onCleared()
    }

    fun toggleLocalPcServer(enable: Boolean) {
        if (enable) {
            localPcServer.start { state ->
                _pcServerState.value = state
            }
        } else {
            localPcServer.stop()
            _pcServerState.value = PcWebServerState(running = false)
        }
    }

    fun refreshDailyContext() {
        _hasLocationPermission.value = dailyContextRepository.hasCoarseLocationPermission()
        viewModelScope.launch {
            dailyContextRepository.fetchWeather().onSuccess { _weatherState.value = it }
        }
        viewModelScope.launch {
            dailyContextRepository.fetchExchangeRates().onSuccess { _exchangeRateState.value = it }
        }
    }

    fun refreshExchangeRates() {
        viewModelScope.launch {
            dailyContextRepository.fetchExchangeRates()
                .onSuccess {
                    _exchangeRateState.value = it
                    _feedbackMessage.value = "Cotización ARS/USD actualizada."
                }
                .onFailure {
                    _feedbackMessage.value = "No se pudo actualizar la cotización."
                }
        }
    }

    fun selectTab(tab: PulsoTab) {
        _selectedTab.value = tab
    }

    fun selectDate(dayStartMillis: Long) {
        _selectedDateMillis.value = startOfDayMillis(dayStartMillis)
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun dismissLastBatch() {
        _lastBatch.value = null
    }

    fun clearCaptureError() {
        if (_captureState.value is SmartCaptureUiState.Error) {
            _captureState.value = SmartCaptureUiState.Idle
        }
    }

    private fun recordDisabledApi(serviceKey: String, err: GoogleApiHttpException) {
        val label = when (serviceKey) {
            "Calendar" -> "Google Calendar"
            "Tasks" -> "Google Tasks"
            "Sheets" -> "Google Sheets"
            else -> serviceKey
        }
        val url = err.activationUrl ?: defaultApiLibraryUrl(label)
        _disabledGoogleApis.value = _disabledGoogleApis.value + (serviceKey to url)
    }

    private fun clearDisabledApi(serviceKey: String) {
        if (serviceKey in _disabledGoogleApis.value) {
            _disabledGoogleApis.value = _disabledGoogleApis.value - serviceKey
        }
    }

    private fun applyAuthorizedState(
        accessToken: String,
        grantedScopes: Set<String>,
        hasCalendar: Boolean,
        hasTasks: Boolean,
        hasSheets: Boolean,
    ) {
        calendarAccessToken = accessToken
        tokenIssuedAtMillis = System.currentTimeMillis()
        grantedWorkspaceScopes = grantedScopes
        _hasTasksScope.value = hasTasks
        _hasSheetsScope.value = hasSheets
        _hasWorkspacePcScopes.value = hasTasks && hasSheets
        if (hasCalendar && _calendarAuthState.value !is CalendarAuthState.ConnectedViaDevice) {
            _calendarAuthState.value = CalendarAuthState.Connected
        }
    }

    private suspend fun resolveAccessToken(
        requiredScopes: List<String>,
        interactiveIfNeeded: Boolean,
        forceRefresh: Boolean = false,
        pendingAction: PendingWorkspaceAction = PendingWorkspaceAction.NONE,
    ): String? {
        val currentToken = calendarAccessToken
        val isTokenFresh = !currentToken.isNullOrBlank() &&
            (System.currentTimeMillis() - tokenIssuedAtMillis) < TOKEN_SOFT_TTL_MS &&
            requiredScopes.all { it in grantedWorkspaceScopes }
        if (!forceRefresh && isTokenFresh) {
            return currentToken
        }

        val scopesToRequest = if (interactiveIfNeeded) GoogleWorkspaceScopes.ALL_PC else requiredScopes
        val outcome = calendarRepository.authorizeWorkspace(
            userEmail = userEmail,
            interactiveFallback = interactiveIfNeeded,
            requiredScopes = scopesToRequest,
        )
        return when (outcome) {
            is CalendarAuthorizationOutcome.Authorized -> {
                applyAuthorizedState(
                    accessToken = outcome.accessToken,
                    grantedScopes = outcome.grantedScopes,
                    hasCalendar = outcome.hasCalendar,
                    hasTasks = outcome.hasTasks,
                    hasSheets = outcome.hasSheets,
                )
                if (requiredScopes.all { it in outcome.grantedScopes }) {
                    outcome.accessToken
                } else {
                    if (interactiveIfNeeded) {
                        _feedbackMessage.value = "Falta autorizar el permiso requerido de Google Workspace."
                    }
                    null
                }
            }
            is CalendarAuthorizationOutcome.NeedsConsent -> {
                if (interactiveIfNeeded) {
                    pendingWorkspaceAction = pendingAction
                    _calendarAuthState.value = CalendarAuthState.NeedsConsent(outcome.pendingIntent)
                } else if (_calendarAuthState.value !is CalendarAuthState.Connected &&
                    _calendarAuthState.value !is CalendarAuthState.ConnectedViaDevice
                ) {
                    _calendarAuthState.value = CalendarAuthState.Disconnected
                }
                null
            }
            is CalendarAuthorizationOutcome.Failed -> {
                if (interactiveIfNeeded) {
                    if (_calendarAuthState.value !is CalendarAuthState.Connected &&
                        _calendarAuthState.value !is CalendarAuthState.ConnectedViaDevice
                    ) {
                        _calendarAuthState.value = CalendarAuthState.Error(outcome.message)
                    }
                    _feedbackMessage.value = outcome.message
                } else if (_calendarAuthState.value !is CalendarAuthState.Connected &&
                    _calendarAuthState.value !is CalendarAuthState.ConnectedViaDevice
                ) {
                    _calendarAuthState.value = CalendarAuthState.Disconnected
                }
                null
            }
        }
    }

    private suspend fun <T> executeWithTokenRetry(
        requiredScopes: List<String>,
        interactiveIfNeeded: Boolean,
        pendingAction: PendingWorkspaceAction = PendingWorkspaceAction.NONE,
        call: suspend (accessToken: String) -> Result<T>,
    ): Result<T>? {
        val token = resolveAccessToken(
            requiredScopes = requiredScopes,
            interactiveIfNeeded = interactiveIfNeeded,
            forceRefresh = false,
            pendingAction = pendingAction,
        ) ?: return null

        val firstAttempt = call(token)
        val err = firstAttempt.exceptionOrNull() as? GoogleApiHttpException ?: return firstAttempt
        if (err.isAuthExpired()) {
            calendarAccessToken = null
            tokenIssuedAtMillis = 0L
            val refreshed = resolveAccessToken(
                requiredScopes = requiredScopes,
                interactiveIfNeeded = interactiveIfNeeded,
                forceRefresh = true,
                pendingAction = pendingAction,
            ) ?: return firstAttempt
            return call(refreshed)
        }
        if (err.isInsufficientScope()) {
            grantedWorkspaceScopes = grantedWorkspaceScopes - requiredScopes.toSet()
            _hasTasksScope.value = GoogleWorkspaceScopes.TASKS in grantedWorkspaceScopes
            _hasSheetsScope.value = GoogleWorkspaceScopes.SHEETS in grantedWorkspaceScopes
            _hasWorkspacePcScopes.value = _hasTasksScope.value && _hasSheetsScope.value
            if (interactiveIfNeeded) {
                resolveAccessToken(
                    requiredScopes = GoogleWorkspaceScopes.ALL_PC,
                    interactiveIfNeeded = true,
                    forceRefresh = true,
                    pendingAction = pendingAction,
                )
                return null
            }
        }
        return firstAttempt
    }

    fun hasDeviceCalendarPermission(): Boolean = deviceCalendarRepository.hasCalendarPermissions()

    fun onDeviceCalendarPermissionResult(granted: Boolean) {
        if (granted) {
            _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
            refreshCalendarEvents(silentOnApiDisabled = true)
            _feedbackMessage.value = "Calendario del teléfono conectado."
        } else {
            _feedbackMessage.value = "Permiso de calendario del teléfono denegado."
        }
    }

    fun retryWorkspaceAfterEnablingApis() {
        _disabledGoogleApis.value = emptyMap()
        if (_calendarAuthState.value is CalendarAuthState.ConnectedViaDevice ||
            _calendarAuthState.value is CalendarAuthState.ApiDisabled
        ) {
            _calendarAuthState.value = CalendarAuthState.Disconnected
        }
        connectGoogleCalendar(interactiveFallback = true, silentOnApiDisabled = false)
    }

    fun connectGoogleCalendar(
        interactiveFallback: Boolean = true,
        silentOnApiDisabled: Boolean = !interactiveFallback,
    ) {
        viewModelScope.launch {
            _calendarAuthState.value = CalendarAuthState.Authorizing
            val token = resolveAccessToken(
                requiredScopes = GoogleWorkspaceScopes.ALL_PC,
                interactiveIfNeeded = interactiveFallback,
                forceRefresh = interactiveFallback,
                pendingAction = PendingWorkspaceAction.NONE,
            )
            if (token != null) {
                refreshCalendarEvents(silentOnApiDisabled = silentOnApiDisabled)
            } else if (!interactiveFallback && _calendarAuthState.value is CalendarAuthState.Authorizing) {
                if (deviceCalendarRepository.hasCalendarPermissions()) {
                    _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                    refreshCalendarEvents(silentOnApiDisabled = true)
                } else {
                    _calendarAuthState.value = CalendarAuthState.Disconnected
                }
            }
        }
    }

    fun onCalendarConsentResult(resultCode: Int, data: Intent?) {
        val actionToResume = pendingWorkspaceAction
        pendingWorkspaceAction = PendingWorkspaceAction.NONE
        when (val extracted = calendarRepository.extractConsentResult(resultCode, data, GoogleWorkspaceScopes.ALL_PC)) {
            is ConsentExtractionResult.Authorized -> {
                applyAuthorizedState(
                    accessToken = extracted.accessToken,
                    grantedScopes = extracted.grantedScopes,
                    hasCalendar = extracted.hasCalendar,
                    hasTasks = extracted.hasTasks,
                    hasSheets = extracted.hasSheets,
                )
                if (extracted.hasCalendar) {
                    refreshCalendarEvents(silentOnApiDisabled = false)
                } else if (deviceCalendarRepository.hasCalendarPermissions()) {
                    _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                    refreshCalendarEvents(silentOnApiDisabled = true)
                } else {
                    _calendarAuthState.value = CalendarAuthState.Disconnected
                }
                when (actionToResume) {
                    PendingWorkspaceAction.SYNC_TASKS -> {
                        if (extracted.hasTasks) {
                            syncGoogleTasksWithPc()
                        } else {
                            _feedbackMessage.value = "Permiso de Google Tasks no otorgado."
                        }
                    }
                    PendingWorkspaceAction.SYNC_SHEETS -> {
                        if (extracted.hasSheets) {
                            syncGoogleSheetsForPc()
                        } else {
                            _feedbackMessage.value = "Permiso de Google Sheets no otorgado."
                        }
                    }
                    PendingWorkspaceAction.NONE -> {
                        val missing = buildList {
                            if (!extracted.hasCalendar) add("Calendar")
                            if (!extracted.hasTasks) add("Tasks")
                            if (!extracted.hasSheets) add("Sheets")
                        }
                        if (missing.isEmpty()) {
                            _feedbackMessage.value = "Google Workspace conectado (Calendar, Tasks y Sheets)."
                        } else {
                            _feedbackMessage.value = "Conectado. Faltó permiso para: ${missing.joinToString(", ")}."
                        }
                    }
                }
            }
            is ConsentExtractionResult.Cancelled -> {
                _calendarAuthState.value = if (
                    !calendarAccessToken.isNullOrBlank() &&
                    GoogleWorkspaceScopes.CALENDAR in grantedWorkspaceScopes
                ) {
                    CalendarAuthState.Connected
                } else {
                    CalendarAuthState.Disconnected
                }
                _feedbackMessage.value = "Permiso de Google Workspace cancelado."
            }
            is ConsentExtractionResult.Failed -> {
                _calendarAuthState.value = if (
                    !calendarAccessToken.isNullOrBlank() &&
                    GoogleWorkspaceScopes.CALENDAR in grantedWorkspaceScopes
                ) {
                    CalendarAuthState.Connected
                } else {
                    CalendarAuthState.Error(extracted.message)
                }
                _feedbackMessage.value = extracted.message
            }
        }
    }

    fun syncGoogleTasksWithPc() {
        if (_isPcSyncing.value) return
        viewModelScope.launch {
            _isPcSyncing.value = true
            try {
                val remoteResult = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                    interactiveIfNeeded = true,
                    pendingAction = PendingWorkspaceAction.SYNC_TASKS,
                ) { token ->
                    googleTasksRepository.fetchRemoteTasks(token)
                } ?: return@launch

                remoteResult
                    .onSuccess { remoteTasks ->
                        val activeToken = calendarAccessToken ?: return@onSuccess
                        val localTasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
                        var imported = 0
                        var pushed = 0
                        var updated = 0

                        val localByGoogleId = localTasks.mapNotNull { local ->
                            googleTasksRepository.getMappedGoogleTaskId(currentUserId, local.id)?.let { it to local }
                        }.toMap()
                        val localByTitle = localTasks.associateBy { it.title.trim().lowercase(Locale.getDefault()) }

                        for (remote in remoteTasks) {
                            val existing = localByGoogleId[remote.id]
                                ?: localByTitle[remote.title.trim().lowercase(Locale.getDefault())]
                            if (existing == null) {
                                repository.addTask(
                                    userId = currentUserId,
                                    title = remote.title,
                                    notes = remote.notes,
                                    priority = TaskPriority.MEDIUM,
                                    dueAtMillis = remote.dueMillis,
                                    reminderAtMillis = 0L,
                                ).onSuccess { newId ->
                                    googleTasksRepository.saveTaskMapping(currentUserId, newId, remote.id)
                                    if (remote.completed) {
                                        repository.toggleTaskCompleted(currentUserId, newId, true)
                                    }
                                    imported++
                                }
                            } else {
                                if (googleTasksRepository.getMappedGoogleTaskId(currentUserId, existing.id) == null) {
                                    googleTasksRepository.saveTaskMapping(currentUserId, existing.id, remote.id)
                                }
                                if (existing.completed != remote.completed) {
                                    repository.toggleTaskCompleted(currentUserId, existing.id, remote.completed)
                                    updated++
                                }
                            }
                        }

                        val remoteIds = remoteTasks.map { it.id }.toSet()
                        val remoteTitles = remoteTasks.map { it.title.trim().lowercase(Locale.getDefault()) }.toSet()
                        for (local in localTasks) {
                            val mappedId = googleTasksRepository.getMappedGoogleTaskId(currentUserId, local.id)
                            val alreadyOnRemote = (mappedId != null && mappedId in remoteIds) ||
                                (local.title.trim().lowercase(Locale.getDefault()) in remoteTitles)
                            if (!alreadyOnRemote) {
                                googleTasksRepository.createRemoteTask(
                                    accessToken = activeToken,
                                    userId = currentUserId,
                                    localTaskId = local.id,
                                    title = local.title,
                                    notes = local.notes,
                                    dueAtMillis = local.dueAtMillis,
                                    completed = local.completed,
                                ).onSuccess { pushed++ }
                            }
                        }

                        clearDisabledApi("Tasks")
                        _feedbackMessage.value =
                            "Google Tasks sincronizado: $imported de PC, $pushed enviadas, $updated actualizadas."
                    }
                    .onFailure { err ->
                        if (err is GoogleApiHttpException && err.isApiDisabled()) {
                            recordDisabledApi("Tasks", err)
                            _feedbackMessage.value =
                                "Falta activar Google Tasks API en Google Cloud. Toca 'Activar API' en PC."
                        } else {
                            _feedbackMessage.value = err.localizedMessage ?: "No se pudo sincronizar Google Tasks."
                        }
                    }
            } finally {
                _isPcSyncing.value = false
            }
        }
    }

    fun syncGoogleSheetsForPc() {
        if (_isPcSyncing.value) return
        viewModelScope.launch {
            _isPcSyncing.value = true
            try {
                val sheetRes = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.SHEETS),
                    interactiveIfNeeded = true,
                    pendingAction = PendingWorkspaceAction.SYNC_SHEETS,
                ) { token ->
                    googleSheetsRepository.ensureSpreadsheet(token, currentUserId, userEmail)
                } ?: return@launch

                sheetRes.onFailure { err ->
                    if (err is GoogleApiHttpException && err.isApiDisabled()) {
                        recordDisabledApi("Sheets", err)
                        _feedbackMessage.value =
                            "Falta activar Google Sheets API en Google Cloud. Toca 'Activar API' en PC."
                    } else {
                        _feedbackMessage.value = err.localizedMessage ?: "No se pudo abrir Google Sheets."
                    }
                }.onSuccess { (sheetId, sheetUrl) ->
                    clearDisabledApi("Sheets")
                    _pcSheetUrl.value = sheetUrl
                    val currentExpenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
                    val currentTasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
                    val currentMaterials = (materialsState.value as? UiState.Success)?.data.orEmpty()

                    val importRes = executeWithTokenRetry(
                        requiredScopes = listOf(GoogleWorkspaceScopes.SHEETS),
                        interactiveIfNeeded = true,
                        pendingAction = PendingWorkspaceAction.SYNC_SHEETS,
                    ) { token ->
                        googleSheetsRepository.readNewRowsFromPc(
                            accessToken = token,
                            spreadsheetId = sheetId,
                            existingExpenseIds = currentExpenses.map { it.id }.toSet(),
                            existingTaskIds = currentTasks.map { it.id }.toSet(),
                            existingMaterialIds = currentMaterials.map { it.id }.toSet(),
                        )
                    } ?: return@launch

                    importRes.onFailure { err ->
                        if (err is GoogleApiHttpException && err.isApiDisabled()) {
                            recordDisabledApi("Sheets", err)
                        }
                        _feedbackMessage.value = err.localizedMessage ?: "Error leyendo filas desde Google Sheets."
                        return@launch
                    }.onSuccess { bundle ->
                        val addedExpenses = mutableListOf<Expense>()
                        for (exp in bundle.newExpenses) {
                            val nowMs = System.currentTimeMillis()
                            repository.addExpense(
                                userId = currentUserId,
                                title = exp.title,
                                amount = exp.amount,
                                currency = exp.currency,
                                category = exp.category,
                                occurredAtMillis = nowMs,
                                note = exp.note,
                            ).onSuccess { newId ->
                                addedExpenses.add(
                                    Expense(
                                        id = newId,
                                        userId = currentUserId,
                                        title = exp.title,
                                        amount = exp.amount,
                                        currency = exp.currency.code,
                                        category = exp.category.name,
                                        occurredAtMillis = nowMs,
                                        note = exp.note,
                                    ),
                                )
                            }
                        }

                        val addedTasks = mutableListOf<TaskItem>()
                        for (t in bundle.newTasks) {
                            repository.addTask(
                                userId = currentUserId,
                                title = t.title,
                                notes = t.notes,
                                priority = t.priority,
                                dueAtMillis = 0L,
                                reminderAtMillis = 0L,
                            ).onSuccess { newId ->
                                if (t.completed) {
                                    repository.toggleTaskCompleted(currentUserId, newId, true)
                                }
                                addedTasks.add(
                                    TaskItem(
                                        id = newId,
                                        userId = currentUserId,
                                        title = t.title,
                                        notes = t.notes,
                                        priority = t.priority.name,
                                        completed = t.completed,
                                    ),
                                )
                            }
                        }

                        val addedMaterials = mutableListOf<DailyMaterial>()
                        for (mat in bundle.newMaterials) {
                            repository.addMaterial(
                                userId = currentUserId,
                                name = mat.name,
                                category = mat.category,
                                routineGroup = mat.routineGroup,
                                essential = true,
                            ).onSuccess { newId ->
                                addedMaterials.add(
                                    DailyMaterial(
                                        id = newId,
                                        userId = currentUserId,
                                        name = mat.name,
                                        category = mat.category,
                                        routineGroup = mat.routineGroup.name,
                                        packed = false,
                                        essential = true,
                                    ),
                                )
                            }
                        }

                        val mergedExpenses = addedExpenses + currentExpenses
                        val mergedTasks = addedTasks + currentTasks
                        val mergedMaterials = currentMaterials + addedMaterials

                        val writeRes = executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.SHEETS),
                            interactiveIfNeeded = true,
                            pendingAction = PendingWorkspaceAction.SYNC_SHEETS,
                        ) { token ->
                            googleSheetsRepository.writeSnapshotToSheet(
                                accessToken = token,
                                spreadsheetId = sheetId,
                                expenses = mergedExpenses,
                                tasks = mergedTasks,
                                materials = mergedMaterials,
                            )
                        } ?: return@launch

                        writeRes.onSuccess { totalRows ->
                            clearDisabledApi("Sheets")
                            val importedTotal = addedExpenses.size + addedTasks.size + addedMaterials.size
                            val impText = if (importedTotal > 0) " ($importedTotal importados de PC)" else ""
                            _feedbackMessage.value = "Google Sheets actualizado ($totalRows filas)$impText."
                        }.onFailure { err ->
                            if (err is GoogleApiHttpException && err.isApiDisabled()) {
                                recordDisabledApi("Sheets", err)
                            }
                            _feedbackMessage.value = err.localizedMessage ?: "Error escribiendo en Google Sheets."
                        }
                    }
                }
            } finally {
                _isPcSyncing.value = false
            }
        }
    }

    fun linkExistingGoogleSheet(rawUrlOrId: String): Boolean {
        val linked = googleSheetsRepository.linkExistingSheet(currentUserId, rawUrlOrId)
        return if (linked != null) {
            _pcSheetUrl.value = linked
            _feedbackMessage.value = "Hoja de Google Sheets vinculada."
            true
        } else {
            _feedbackMessage.value = "Enlace o ID de Google Sheets inválido."
            false
        }
    }

    fun refreshCalendarEvents(silentOnApiDisabled: Boolean = false) {
        viewModelScope.launch {
            _isCalendarLoading.value = true
            try {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = _selectedDateMillis.value
                    add(Calendar.DAY_OF_YEAR, -14)
                }
                val startMs = cal.timeInMillis
                cal.add(Calendar.DAY_OF_YEAR, 60)
                val endMs = cal.timeInMillis

                if (_calendarAuthState.value is CalendarAuthState.ConnectedViaDevice) {
                    deviceCalendarRepository.fetchEvents(startMs, endMs)
                        .onSuccess { _calendarEvents.value = it }
                        .onFailure { err ->
                            if (!silentOnApiDisabled) {
                                _feedbackMessage.value = err.localizedMessage ?: "No se pudo leer el calendario del teléfono."
                            }
                        }
                    return@launch
                }

                val result = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                    interactiveIfNeeded = false,
                ) { token ->
                    calendarRepository.fetchEvents(token, startMs, endMs)
                }

                result?.onSuccess { events ->
                    clearDisabledApi("Calendar")
                    _calendarEvents.value = events
                    if (_calendarAuthState.value !is CalendarAuthState.Connected) {
                        _calendarAuthState.value = CalendarAuthState.Connected
                    }
                }?.onFailure { err ->
                    if (err is GoogleApiHttpException && err.isApiDisabled()) {
                        recordDisabledApi("Calendar", err)
                        val activationUrl = err.activationUrl ?: defaultApiLibraryUrl("Google Calendar")
                        if (deviceCalendarRepository.hasCalendarPermissions()) {
                            _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                            deviceCalendarRepository.fetchEvents(startMs, endMs)
                                .onSuccess { _calendarEvents.value = it }
                            if (!silentOnApiDisabled) {
                                _feedbackMessage.value = "Google Calendar Cloud requiere activación; usando calendario del teléfono."
                            }
                        } else {
                            _calendarAuthState.value = CalendarAuthState.ApiDisabled(
                                message = err.localizedMessage ?: "Falta habilitar la API de Google Calendar en Google Cloud.",
                                activationUrl = activationUrl,
                            )
                            if (!silentOnApiDisabled) {
                                _feedbackMessage.value = err.localizedMessage ?: "Falta habilitar Google Calendar API (403)."
                            }
                        }
                    } else if (!silentOnApiDisabled) {
                        _feedbackMessage.value = err.localizedMessage ?: "No se pudo sincronizar Google Calendar."
                    }
                }
            } finally {
                _isCalendarLoading.value = false
            }
        }
    }

    fun submitNaturalInput(rawInput: String) {
        val clean = rawInput.trim()
        if (clean.isEmpty()) return
        if (_captureState.value is SmartCaptureUiState.Processing) return

        viewModelScope.launch {
            _captureState.value = SmartCaptureUiState.Processing
            val defaultCurrency = preferencesState.value.primaryCurrencyEnum
            val parsedResult = smartCaptureRepository.parseNaturalNote(clean, defaultCurrency)

            parsedResult.onFailure { err ->
                _captureState.value = SmartCaptureUiState.Error(
                    err.localizedMessage ?: "No pude interpretar la nota.",
                )
            }.onSuccess { plan ->
                val createdExpenseIds = mutableListOf<String>()
                val createdTaskIds = mutableListOf<String>()
                val createdMaterialIds = mutableListOf<String>()
                val createdEventIds = mutableListOf<String>()
                val scheduledNotifIds = mutableListOf<Int>()
                var pendingEventSavedAsTask = false

                for (exp in plan.expenses) {
                    repository.addExpense(
                        userId = currentUserId,
                        title = exp.title,
                        amount = exp.amount,
                        currency = exp.currency,
                        category = exp.category,
                        occurredAtMillis = System.currentTimeMillis(),
                        note = exp.note,
                    ).onSuccess { id -> createdExpenseIds.add(id) }
                }

                for (task in plan.tasks) {
                    repository.addTask(
                        userId = currentUserId,
                        title = task.title,
                        notes = task.notes,
                        priority = task.priority,
                        dueAtMillis = task.dueAtMillis,
                        reminderAtMillis = task.reminderAtMillis,
                    ).onSuccess { id ->
                        createdTaskIds.add(id)
                        if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                            val tRes = executeWithTokenRetry(
                                requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                                interactiveIfNeeded = false,
                            ) { wsToken ->
                                googleTasksRepository.createRemoteTask(
                                    accessToken = wsToken,
                                    userId = currentUserId,
                                    localTaskId = id,
                                    title = task.title,
                                    notes = task.notes,
                                    dueAtMillis = task.dueAtMillis,
                                    completed = false,
                                )
                            }
                            (tRes?.exceptionOrNull() as? GoogleApiHttpException)?.takeIf { it.isApiDisabled() }?.let {
                                recordDisabledApi("Tasks", it)
                            }
                        }
                        if (task.reminderAtMillis > System.currentTimeMillis()) {
                            val notifId = ReminderScheduler.scheduleNotification(
                                context = appContext,
                                key = "task_$id",
                                title = "Recordatorio: ${task.title}",
                                body = task.notes.ifBlank { "Pendiente programado en Pulso" },
                                triggerAtMillis = task.reminderAtMillis,
                            )
                            scheduledNotifIds.add(notifId)
                        }
                    }
                }

                for (mat in plan.materials) {
                    repository.addMaterial(
                        userId = currentUserId,
                        name = mat.name,
                        category = mat.category,
                        routineGroup = mat.routineGroup,
                        essential = mat.essential,
                    ).onSuccess { id -> createdMaterialIds.add(id) }
                }

                for (ev in plan.events) {
                    var created: CalendarEventItem? = null
                    if (_calendarAuthState.value is CalendarAuthState.ConnectedViaDevice) {
                        created = deviceCalendarRepository.createEvent(
                            userEmail = userEmail,
                            summary = ev.summary,
                            description = ev.description,
                            location = ev.location,
                            startMillis = ev.startEpochMillis,
                            endMillis = ev.endEpochMillis,
                        ).getOrNull()
                    } else if ("Calendar" !in _disabledGoogleApis.value) {
                        val calRes = executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                            interactiveIfNeeded = false,
                        ) { token ->
                            calendarRepository.createEvent(
                                accessToken = token,
                                summary = ev.summary,
                                description = ev.description,
                                location = ev.location,
                                startMillis = ev.startEpochMillis,
                                endMillis = ev.endEpochMillis,
                            )
                        }
                        created = calRes?.getOrNull()
                        val calErr = calRes?.exceptionOrNull() as? GoogleApiHttpException
                        if (calErr != null && calErr.isApiDisabled()) {
                            recordDisabledApi("Calendar", calErr)
                            if (deviceCalendarRepository.hasCalendarPermissions()) {
                                _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                                created = deviceCalendarRepository.createEvent(
                                    userEmail = userEmail,
                                    summary = ev.summary,
                                    description = ev.description,
                                    location = ev.location,
                                    startMillis = ev.startEpochMillis,
                                    endMillis = ev.endEpochMillis,
                                ).getOrNull()
                            } else {
                                _calendarAuthState.value = CalendarAuthState.ApiDisabled(
                                    message = calErr.localizedMessage ?: "Falta habilitar Google Calendar API.",
                                    activationUrl = calErr.activationUrl ?: defaultApiLibraryUrl("Google Calendar"),
                                )
                            }
                        }
                    } else if (deviceCalendarRepository.hasCalendarPermissions()) {
                        _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                        created = deviceCalendarRepository.createEvent(
                            userEmail = userEmail,
                            summary = ev.summary,
                            description = ev.description,
                            location = ev.location,
                            startMillis = ev.startEpochMillis,
                            endMillis = ev.endEpochMillis,
                        ).getOrNull()
                    }

                    if (created != null) {
                        createdEventIds.add(created.id)
                        val triggerMs = ev.startEpochMillis - ev.reminderMinutesBefore * 60_000L
                        if (triggerMs > System.currentTimeMillis()) {
                            val notifId = ReminderScheduler.scheduleNotification(
                                context = appContext,
                                key = "cal_${created.id}",
                                title = "Próximo evento: ${ev.summary}",
                                body = if (ev.location.isNotBlank()) "Lugar: ${ev.location}" else "Agenda de Google Calendar",
                                triggerAtMillis = triggerMs,
                            )
                            scheduledNotifIds.add(notifId)
                        }
                    } else {
                        pendingEventSavedAsTask = true
                        val triggerMs = ev.startEpochMillis - ev.reminderMinutesBefore * 60_000L
                        repository.addTask(
                            userId = currentUserId,
                            title = ev.summary,
                            notes = "Evento agenda${if (ev.location.isNotBlank()) " · ${ev.location}" else ""}",
                            priority = TaskPriority.HIGH,
                            dueAtMillis = ev.startEpochMillis,
                            reminderAtMillis = triggerMs.coerceAtLeast(0L),
                        ).onSuccess { id ->
                            createdTaskIds.add(id)
                            if (triggerMs > System.currentTimeMillis()) {
                                val notifId = ReminderScheduler.scheduleNotification(
                                    context = appContext,
                                    key = "task_$id",
                                    title = "Evento: ${ev.summary}",
                                    body = "Activa el calendario en Agenda para sincronizar eventos.",
                                    triggerAtMillis = triggerMs,
                                )
                                scheduledNotifIds.add(notifId)
                            }
                        }
                    }
                }

                if (createdEventIds.isNotEmpty()) {
                    refreshCalendarEvents(silentOnApiDisabled = true)
                }

                val parts = buildList {
                    if (createdExpenseIds.isNotEmpty()) add("${createdExpenseIds.size} gasto(s)")
                    if (createdTaskIds.isNotEmpty()) add("${createdTaskIds.size} tarea(s)")
                    if (createdMaterialIds.isNotEmpty()) add("${createdMaterialIds.size} material(es)")
                    if (createdEventIds.isNotEmpty()) add("${createdEventIds.size} evento(s) en Calendar")
                }

                if (parts.isEmpty()) {
                    repository.addTask(
                        userId = currentUserId,
                        title = clean.take(160),
                        priority = TaskPriority.MEDIUM,
                    ).onSuccess { id -> createdTaskIds.add(id) }
                    _lastBatch.value = CreatedBatchRecord(
                        originalPrompt = clean,
                        taskIds = createdTaskIds,
                        summaryLabel = "Guardado como tarea rápida",
                    )
                } else {
                    val baseLabel = plan.summaryMessage.ifBlank { "Anotado: ${parts.joinToString(", ")}" }
                    val finalLabel = if (pendingEventSavedAsTask) {
                        "$baseLabel (guardado como tarea; habilita Calendario en Agenda)"
                    } else {
                        baseLabel
                    }
                    _lastBatch.value = CreatedBatchRecord(
                        originalPrompt = clean,
                        expenseIds = createdExpenseIds,
                        taskIds = createdTaskIds,
                        materialIds = createdMaterialIds,
                        calendarEventIds = createdEventIds,
                        scheduledNotificationIds = scheduledNotifIds,
                        summaryLabel = finalLabel,
                    )
                }
                _captureState.value = SmartCaptureUiState.Idle
            }
        }
    }

    fun undoLastCapture() {
        val batch = _lastBatch.value ?: return
        _lastBatch.value = null
        viewModelScope.launch {
            batch.expenseIds.forEach { repository.deleteExpense(currentUserId, it) }
            batch.taskIds.forEach { taskId ->
                repository.deleteTask(currentUserId, taskId)
                if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                    executeWithTokenRetry(
                        requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                        interactiveIfNeeded = false,
                    ) { token ->
                        googleTasksRepository.deleteRemoteTask(token, currentUserId, taskId)
                    }
                }
            }
            batch.materialIds.forEach { repository.deleteMaterial(currentUserId, it) }
            if (batch.calendarEventIds.isNotEmpty()) {
                batch.calendarEventIds.forEach { eventId ->
                    if (deviceCalendarRepository.isDeviceEventId(eventId)) {
                        deviceCalendarRepository.deleteEvent(eventId)
                    } else {
                        executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                            interactiveIfNeeded = false,
                        ) { token ->
                            calendarRepository.deleteEvent(token, eventId)
                        }
                    }
                }
                refreshCalendarEvents(silentOnApiDisabled = true)
            }
            batch.scheduledNotificationIds.forEach { ReminderScheduler.cancelNotification(appContext, it) }
            _feedbackMessage.value = "Se deshizo el último registro."
        }
    }

    fun addExpense(
        title: String,
        amount: Double,
        currency: CurrencyCode,
        category: ExpenseCategory,
        occurredAtMillis: Long,
        note: String,
    ) {
        viewModelScope.launch {
            repository.addExpense(currentUserId, title, amount, currency, category, occurredAtMillis, note)
                .onSuccess { _feedbackMessage.value = "Gasto guardado (${formatAmount(amount, currency)})." }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al guardar gasto." }
        }
    }

    fun updateExpense(
        expenseId: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        category: ExpenseCategory,
        occurredAtMillis: Long,
        note: String,
    ) {
        viewModelScope.launch {
            repository.updateExpense(currentUserId, expenseId, title, amount, currency, category, occurredAtMillis, note)
                .onSuccess { _feedbackMessage.value = "Gasto actualizado." }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al actualizar gasto." }
        }
    }

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            repository.deleteExpense(currentUserId, expenseId)
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "No se pudo eliminar el gasto." }
        }
    }

    fun addTask(
        title: String,
        notes: String,
        priority: TaskPriority,
        dueAtMillis: Long,
        reminderAtMillis: Long,
    ) {
        viewModelScope.launch {
            repository.addTask(currentUserId, title, notes, priority, dueAtMillis, reminderAtMillis)
                .onSuccess { id ->
                    if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                        val tRes = executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                            interactiveIfNeeded = false,
                        ) { wsToken ->
                            googleTasksRepository.createRemoteTask(
                                accessToken = wsToken,
                                userId = currentUserId,
                                localTaskId = id,
                                title = title,
                                notes = notes,
                                dueAtMillis = dueAtMillis,
                                completed = false,
                            )
                        }
                        (tRes?.exceptionOrNull() as? GoogleApiHttpException)?.takeIf { it.isApiDisabled() }?.let {
                            recordDisabledApi("Tasks", it)
                        }
                    }
                    if (reminderAtMillis > System.currentTimeMillis()) {
                        ReminderScheduler.scheduleNotification(
                            context = appContext,
                            key = "task_$id",
                            title = "Recordatorio: $title",
                            body = notes.ifBlank { "Tarea pendiente en Pulso" },
                            triggerAtMillis = reminderAtMillis,
                        )
                    }
                    _feedbackMessage.value = "Tarea agregada."
                }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "No se pudo agregar la tarea." }
        }
    }

    fun updateTask(
        task: TaskItem,
        title: String,
        notes: String,
        priority: TaskPriority,
        dueAtMillis: Long,
        reminderAtMillis: Long,
    ) {
        viewModelScope.launch {
            repository.updateTask(
                userId = currentUserId,
                taskId = task.id,
                title = title,
                notes = notes,
                priority = priority,
                dueAtMillis = dueAtMillis,
                reminderAtMillis = reminderAtMillis,
                completed = task.completed,
            ).onSuccess {
                if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                    val tRes = executeWithTokenRetry(
                        requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                        interactiveIfNeeded = false,
                    ) { wsToken ->
                        googleTasksRepository.updateRemoteTask(
                            accessToken = wsToken,
                            userId = currentUserId,
                            localTask = task.copy(title = title, notes = notes, dueAtMillis = dueAtMillis),
                        )
                    }
                    (tRes?.exceptionOrNull() as? GoogleApiHttpException)?.takeIf { it.isApiDisabled() }?.let {
                        recordDisabledApi("Tasks", it)
                    }
                }
                if (reminderAtMillis > System.currentTimeMillis() && !task.completed) {
                    ReminderScheduler.scheduleNotification(
                        context = appContext,
                        key = "task_${task.id}",
                        title = "Recordatorio: $title",
                        body = notes.ifBlank { "Tarea pendiente en Pulso" },
                        triggerAtMillis = reminderAtMillis,
                    )
                }
                _feedbackMessage.value = "Tarea actualizada."
            }.onFailure {
                _feedbackMessage.value = it.localizedMessage ?: "Error al actualizar tarea."
            }
        }
    }

    fun toggleTaskCompleted(task: TaskItem) {
        val nextCompleted = !task.completed
        viewModelScope.launch {
            repository.toggleTaskCompleted(currentUserId, task.id, nextCompleted)
                .onSuccess {
                    if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                        val tRes = executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                            interactiveIfNeeded = false,
                        ) { wsToken ->
                            googleTasksRepository.updateRemoteTask(
                                accessToken = wsToken,
                                userId = currentUserId,
                                localTask = task.copy(completed = nextCompleted),
                            )
                        }
                        (tRes?.exceptionOrNull() as? GoogleApiHttpException)?.takeIf { it.isApiDisabled() }?.let {
                            recordDisabledApi("Tasks", it)
                        }
                    }
                }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al actualizar tarea." }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(currentUserId, taskId)
                .onSuccess {
                    if (_hasTasksScope.value && "Tasks" !in _disabledGoogleApis.value) {
                        val tRes = executeWithTokenRetry(
                            requiredScopes = listOf(GoogleWorkspaceScopes.TASKS),
                            interactiveIfNeeded = false,
                        ) { wsToken ->
                            googleTasksRepository.deleteRemoteTask(wsToken, currentUserId, taskId)
                        }
                        (tRes?.exceptionOrNull() as? GoogleApiHttpException)?.takeIf { it.isApiDisabled() }?.let {
                            recordDisabledApi("Tasks", it)
                        }
                    }
                }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "No se pudo eliminar." }
        }
    }

    fun addMaterial(name: String, category: String, routineGroup: RoutineGroup, essential: Boolean) {
        viewModelScope.launch {
            repository.addMaterial(currentUserId, name, category, routineGroup, essential)
                .onSuccess { _feedbackMessage.value = "Material agregado." }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al agregar material." }
        }
    }

    fun updateMaterial(
        material: DailyMaterial,
        name: String,
        category: String,
        routineGroup: RoutineGroup,
        essential: Boolean,
    ) {
        viewModelScope.launch {
            repository.updateMaterial(currentUserId, material.id, name, category, routineGroup, essential)
                .onSuccess { _feedbackMessage.value = "Material actualizado." }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al actualizar." }
        }
    }

    fun toggleMaterialPacked(material: DailyMaterial) {
        viewModelScope.launch {
            repository.toggleMaterialPacked(currentUserId, material.id, !material.packed)
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al marcar material." }
        }
    }

    fun deleteMaterial(materialId: String) {
        viewModelScope.launch {
            repository.deleteMaterial(currentUserId, materialId)
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al eliminar." }
        }
    }

    fun resetDailyMaterials(materials: List<DailyMaterial>) {
        val packedIds = materials.filter { it.packed }.map { it.id }
        if (packedIds.isEmpty()) return
        viewModelScope.launch {
            repository.resetDailyMaterials(currentUserId, packedIds)
                .onSuccess { _feedbackMessage.value = "Checklist diario reiniciado." }
                .onFailure { _feedbackMessage.value = it.localizedMessage ?: "Error al reiniciar." }
        }
    }

    fun seedStarterMaterials() {
        viewModelScope.launch {
            val defaults = listOf(
                Triple("Llaves y billetera", "Esenciales", RoutineGroup.DIARIO),
                Triple("Cargador USB-C y auriculares", "Tecnología", RoutineGroup.DIARIO),
                Triple("Botella de agua", "Salud", RoutineGroup.DIARIO),
                Triple("Notebook y credencial", "Trabajo", RoutineGroup.TRABAJO),
            )
            defaults.forEach { (name, cat, group) ->
                repository.addMaterial(currentUserId, name, cat, group, essential = true)
            }
            _feedbackMessage.value = "Kit básico diario agregado."
        }
    }

    fun createCalendarEvent(
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ) {
        viewModelScope.launch {
            _isCalendarLoading.value = true
            try {
                if (_calendarAuthState.value is CalendarAuthState.ConnectedViaDevice) {
                    deviceCalendarRepository.createEvent(
                        userEmail = userEmail,
                        summary = summary,
                        description = description,
                        location = location,
                        startMillis = startMillis,
                        endMillis = endMillis,
                    ).onSuccess { created ->
                        scheduleEventReminder(created.id, summary, location, startMillis)
                        refreshCalendarEvents(silentOnApiDisabled = true)
                        _feedbackMessage.value = "Evento guardado en el calendario del dispositivo."
                    }.onFailure {
                        _feedbackMessage.value = it.localizedMessage ?: "No se pudo crear el evento."
                    }
                    return@launch
                }

                val res = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                    interactiveIfNeeded = true,
                ) { token ->
                    calendarRepository.createEvent(token, summary, description, location, startMillis, endMillis)
                } ?: return@launch

                res.onSuccess { created ->
                    clearDisabledApi("Calendar")
                    scheduleEventReminder(created.id, summary, location, startMillis)
                    refreshCalendarEvents(silentOnApiDisabled = true)
                    _feedbackMessage.value = "Evento guardado en Google Calendar."
                }.onFailure { err ->
                    if (err is GoogleApiHttpException && err.isApiDisabled()) {
                        recordDisabledApi("Calendar", err)
                        if (deviceCalendarRepository.hasCalendarPermissions()) {
                            _calendarAuthState.value = CalendarAuthState.ConnectedViaDevice
                            deviceCalendarRepository.createEvent(
                                userEmail = userEmail,
                                summary = summary,
                                description = description,
                                location = location,
                                startMillis = startMillis,
                                endMillis = endMillis,
                            ).onSuccess { created ->
                                scheduleEventReminder(created.id, summary, location, startMillis)
                                refreshCalendarEvents(silentOnApiDisabled = true)
                                _feedbackMessage.value = "Evento guardado en el calendario del dispositivo."
                            }.onFailure { localErr ->
                                _feedbackMessage.value = localErr.localizedMessage ?: "No se pudo crear el evento."
                            }
                        } else {
                            _calendarAuthState.value = CalendarAuthState.ApiDisabled(
                                message = err.localizedMessage ?: "Falta habilitar Google Calendar API.",
                                activationUrl = err.activationUrl ?: defaultApiLibraryUrl("Google Calendar"),
                            )
                            _feedbackMessage.value = "Activa Google Calendar API en Cloud o usa el Calendario del teléfono."
                        }
                    } else {
                        _feedbackMessage.value = err.localizedMessage ?: "No se pudo crear el evento."
                    }
                }
            } finally {
                _isCalendarLoading.value = false
            }
        }
    }

    private fun scheduleEventReminder(eventId: String, summary: String, location: String, startMillis: Long) {
        val triggerMs = startMillis - 15 * 60_000L
        if (triggerMs > System.currentTimeMillis()) {
            ReminderScheduler.scheduleNotification(
                context = appContext,
                key = "cal_$eventId",
                title = "Evento: $summary",
                body = if (location.isNotBlank()) "Lugar: $location" else "En 15 minutos",
                triggerAtMillis = triggerMs,
            )
        }
    }

    fun updateCalendarEvent(
        eventId: String,
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ) {
        viewModelScope.launch {
            _isCalendarLoading.value = true
            try {
                if (deviceCalendarRepository.isDeviceEventId(eventId) ||
                    _calendarAuthState.value is CalendarAuthState.ConnectedViaDevice
                ) {
                    deviceCalendarRepository.updateEvent(eventId, summary, description, location, startMillis, endMillis)
                        .onSuccess {
                            refreshCalendarEvents(silentOnApiDisabled = true)
                            _feedbackMessage.value = "Evento modificado en el calendario del dispositivo."
                        }
                        .onFailure {
                            _feedbackMessage.value = it.localizedMessage ?: "Error al modificar el evento."
                        }
                    return@launch
                }

                val res = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                    interactiveIfNeeded = true,
                ) { token ->
                    calendarRepository.updateEvent(token, eventId, summary, description, location, startMillis, endMillis)
                } ?: return@launch

                res.onSuccess {
                    clearDisabledApi("Calendar")
                    refreshCalendarEvents(silentOnApiDisabled = true)
                    _feedbackMessage.value = "Evento modificado en Google Calendar."
                }.onFailure { err ->
                    if (err is GoogleApiHttpException && err.isApiDisabled()) {
                        recordDisabledApi("Calendar", err)
                        _calendarAuthState.value = CalendarAuthState.ApiDisabled(
                            message = err.localizedMessage ?: "Falta habilitar Google Calendar API.",
                            activationUrl = err.activationUrl ?: defaultApiLibraryUrl("Google Calendar"),
                        )
                    }
                    _feedbackMessage.value = err.localizedMessage ?: "Error al modificar el evento."
                }
            } finally {
                _isCalendarLoading.value = false
            }
        }
    }

    fun deleteCalendarEvent(eventId: String) {
        viewModelScope.launch {
            _isCalendarLoading.value = true
            try {
                if (deviceCalendarRepository.isDeviceEventId(eventId) ||
                    _calendarAuthState.value is CalendarAuthState.ConnectedViaDevice
                ) {
                    deviceCalendarRepository.deleteEvent(eventId)
                        .onSuccess {
                            refreshCalendarEvents(silentOnApiDisabled = true)
                            _feedbackMessage.value = "Evento eliminado del calendario del dispositivo."
                        }
                        .onFailure {
                            _feedbackMessage.value = it.localizedMessage ?: "No se pudo eliminar el evento."
                        }
                    return@launch
                }

                val res = executeWithTokenRetry(
                    requiredScopes = listOf(GoogleWorkspaceScopes.CALENDAR),
                    interactiveIfNeeded = true,
                ) { token ->
                    calendarRepository.deleteEvent(token, eventId)
                } ?: return@launch

                res.onSuccess {
                    clearDisabledApi("Calendar")
                    refreshCalendarEvents(silentOnApiDisabled = true)
                    _feedbackMessage.value = "Evento eliminado de Google Calendar."
                }.onFailure { err ->
                    if (err is GoogleApiHttpException && err.isApiDisabled()) {
                        recordDisabledApi("Calendar", err)
                        _calendarAuthState.value = CalendarAuthState.ApiDisabled(
                            message = err.localizedMessage ?: "Falta habilitar Google Calendar API.",
                            activationUrl = err.activationUrl ?: defaultApiLibraryUrl("Google Calendar"),
                        )
                    }
                    _feedbackMessage.value = err.localizedMessage ?: "No se pudo eliminar el evento."
                }
            } finally {
                _isCalendarLoading.value = false
            }
        }
    }

    fun savePreferences(
        primaryCurrency: CurrencyCode,
        morningBriefEnabled: Boolean,
        morningBriefHour: Int,
        morningBriefMinute: Int,
    ) {
        viewModelScope.launch {
            repository.savePreferences(
                userId = currentUserId,
                primaryCurrency = primaryCurrency,
                morningBriefEnabled = morningBriefEnabled,
                morningBriefHour = morningBriefHour,
                morningBriefMinute = morningBriefMinute,
            ).onSuccess {
                val materials = (materialsState.value as? UiState.Success)?.data.orEmpty()
                val unpacked = materials.count { !it.packed }
                ReminderScheduler.scheduleDailyMorningBrief(
                    context = appContext,
                    enabled = morningBriefEnabled,
                    hour = morningBriefHour,
                    minute = morningBriefMinute,
                    pendingMaterialsCount = unpacked,
                )
                _feedbackMessage.value = "Preferencias guardadas."
            }.onFailure {
                _feedbackMessage.value = it.localizedMessage ?: "No se pudieron guardar las preferencias."
            }
        }
    }

    fun sendTestNotification() {
        val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
        val materials = (materialsState.value as? UiState.Success)?.data.orEmpty()
        ReminderScheduler.postInstantTestNotification(
            context = appContext,
            pendingMaterials = materials.count { !it.packed },
            pendingTasks = tasks.count { !it.completed },
        )
        _feedbackMessage.value = "Notificación de prueba enviada."
    }

    fun buildSpokenDailyBrief(): String {
        val now = System.currentTimeMillis()
        val startToday = startOfDayMillis(now)
        val endToday = startToday + 86_400_000L
        val todayEvents = _calendarEvents.value
            .filter { it.endEpochMillis > startToday && it.startEpochMillis < endToday }
            .sortedBy { it.startEpochMillis }
        val pendingTasks = (tasksState.value as? UiState.Success)?.data.orEmpty().filter { !it.completed }
        val missingMaterials = (materialsState.value as? UiState.Success)?.data.orEmpty().filter { !it.packed }
        val weather = _weatherState.value
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        return buildString {
            append("Hola ${userDisplayName.substringBefore(" ")}. ")
            if (weather != null) {
                append("El clima está ${weather.conditionLabel.lowercase()} con ${weather.temperatureC} grados. ")
                if (weather.materialAdvice != null) append("${weather.materialAdvice} ")
            }
            if (todayEvents.isEmpty()) {
                append("No tienes eventos registrados hoy en Google Calendar. ")
            } else {
                append("Tienes ${todayEvents.size} eventos hoy: ")
                todayEvents.take(3).forEach { ev ->
                    append("${ev.summary} a las ${timeFmt.format(Date(ev.startEpochMillis))}. ")
                }
            }
            append("Tienes ${pendingTasks.size} tareas pendientes y ${missingMaterials.size} materiales por preparar.")
        }
    }

    fun buildDailyShareText(): String {
        val now = System.currentTimeMillis()
        val startToday = startOfDayMillis(now)
        val endToday = startToday + 86_400_000L
        val todayEvents = _calendarEvents.value
            .filter { it.endEpochMillis > startToday && it.startEpochMillis < endToday }
            .sortedBy { it.startEpochMillis }
        val pendingTasks = (tasksState.value as? UiState.Success)?.data.orEmpty().filter { !it.completed }
        val missingMaterials = (materialsState.value as? UiState.Success)?.data.orEmpty().filter { !it.packed }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        return buildString {
            appendLine("📋 Resumen de hoy · Pulso")
            _weatherState.value?.let {
                appendLine("☁️ Clima: ${it.temperatureC}°C (${it.conditionLabel}, lluvia ${it.rainChancePercent}%)")
            }
            appendLine()
            appendLine("📅 Agenda de hoy:")
            if (todayEvents.isEmpty()) appendLine("- Sin eventos")
            else todayEvents.forEach { appendLine("- ${timeFmt.format(Date(it.startEpochMillis))} ${it.summary}") }
            appendLine()
            appendLine("✅ Tareas pendientes (${pendingTasks.size}):")
            pendingTasks.take(6).forEach { appendLine("- ${it.title}") }
            appendLine()
            appendLine("🎒 Materiales por llevar (${missingMaterials.size}):")
            missingMaterials.forEach { appendLine("- ${it.name}") }
        }
    }

    fun buildExportSummaryText(): String {
        val expenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
        val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
        val materials = (materialsState.value as? UiState.Success)?.data.orEmpty()
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return buildString {
            appendLine("=== PULSO EXPORTACIÓN (${df.format(Date())}) ===")
            appendLine()
            appendLine("GASTOS (fecha,titulo,monto,moneda,categoria)")
            expenses.forEach { e ->
                appendLine("${df.format(Date(e.occurredAtMillis))},\"${e.title}\",${e.amount},${e.currency},${e.category}")
            }
            appendLine()
            appendLine("TAREAS (estado,prioridad,titulo)")
            tasks.forEach { t ->
                val state = if (t.completed) "HECHA" else "PENDIENTE"
                appendLine("$state,${t.priority},\"${t.title}\"")
            }
            appendLine()
            appendLine("MATERIALES (listo,grupo,nombre)")
            materials.forEach { m ->
                val state = if (m.packed) "LISTO" else "FALTA"
                appendLine("$state,${m.routineGroup},\"${m.name}\"")
            }
        }
    }

    companion object {
        fun startOfDayMillis(epochMillis: Long): Long {
            val cal = Calendar.getInstance().apply {
                timeInMillis = epochMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }
    }
}
