package com.lograre.app.ui.main

import com.lograre.app.data.apps.InstalledAppInfo
import com.lograre.app.data.apps.InstalledAppsProvider
import com.lograre.app.data.repository.AppLimitRepository
import com.lograre.app.data.repository.OpenAttemptRepository
import com.lograre.app.data.security.PinOperationResult
import com.lograre.app.data.security.PinRepository
import com.lograre.app.data.security.PinValidationResult
import com.lograre.app.data.security.PinValidator
import com.lograre.app.domain.clock.DailyResetCoordinator
import com.lograre.app.domain.clock.DailyResetResult
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.domain.model.TrackedApp
import com.lograre.app.domain.policy.AuthorizationPolicy
import com.lograre.app.service.AppPermissionsStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MainDestination {
    INITIAL_PIN_SETUP,
    HOME,
    APP_PICKER,
    MODE_SELECTOR,
    SETTINGS,
    PERMISSIONS_GUIDE,
    CHANGE_PIN
}

enum class PinSetupStep {
    ENTER_NEW_PIN,
    CONFIRM_NEW_PIN
}

enum class ChangePinStep {
    VERIFY_CURRENT_PIN,
    ENTER_NEW_PIN,
    CONFIRM_NEW_PIN
}

data class PendingAppSave(
    val packageName: String,
    val appLabel: String,
    val mode: AppLimitMode,
    val dailyLimitMinutes: Int,
    val isNewApp: Boolean
)

sealed interface PendingProtectedAction {
    val title: String
    val description: String

    data class UpdateApp(
        val save: PendingAppSave
    ) : PendingProtectedAction {
        override val title: String = "Confirmar cambio"
        override val description: String =
            "Introduce el PIN para actualizar ${save.appLabel}."
    }

    data class RemoveApp(
        val packageName: String,
        val appLabel: String
    ) : PendingProtectedAction {
        override val title: String = "Confirmar eliminación"
        override val description: String =
            "Introduce el PIN para quitar $appLabel de la lista supervisada."
    }
}

data class ModeSelectorState(
    val packageName: String,
    val appLabel: String,
    val isNewApp: Boolean,
    val currentApp: TrackedApp? = null,
    val selectedMode: AppLimitMode? = null
)

data class LimitEditorDialogState(
    val packageName: String,
    val appLabel: String,
    val mode: AppLimitMode,
    val isNewApp: Boolean,
    val currentApp: TrackedApp? = null,
    val selectedPresetMinutes: Int? = null,
    val isCustomSelected: Boolean = false,
    val minutesInput: String = "",
    val error: String? = null
) {
    val resolvedMinutes: Int?
        get() = when {
            selectedPresetMinutes != null -> selectedPresetMinutes
            isCustomSelected -> minutesInput.toIntOrNull()?.takeIf { it >= 0 }
            else -> null
        }

    val canConfirm: Boolean
        get() = resolvedMinutes != null

    val requiresPinOnConfirm: Boolean
        get() {
            val minutes = resolvedMinutes ?: return false
            val existing = currentApp ?: return false
            return AuthorizationPolicy.requiresPinToSaveChanges(
                currentApp = existing,
                newMode = mode,
                newLimitMinutes = minutes
            )
        }
}

data class MainUiState(
    val destination: MainDestination,
    val isPinConfigured: Boolean = false,
    val availableModes: List<AppLimitMode> = DEFAULT_ENABLED_MODES,
    val trackedApps: List<TrackedApp> = emptyList(),
    val openAttempts24hByPackage: Map<String, Int> = emptyMap(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val appLabelsByPackage: Map<String, String> = emptyMap(),
    val appSearchQuery: String = "",
    val isLoadingInstalledApps: Boolean = false,
    val pinSetupStep: PinSetupStep = PinSetupStep.ENTER_NEW_PIN,
    val pinSetupFirstEntry: String = "",
    val changePinStep: ChangePinStep = ChangePinStep.VERIFY_CURRENT_PIN,
    val changePinCurrentVerified: String = "",
    val changePinNewEntry: String = "",
    val pinInput: String = "",
    val pinError: String? = null,
    val modeSelector: ModeSelectorState? = null,
    val limitEditor: LimitEditorDialogState? = null,
    val pendingProtectedAction: PendingProtectedAction? = null,
    val pendingPostPinSetupSave: PendingAppSave? = null,
    val permissionsStatus: AppPermissionsStatus = AppPermissionsStatus(),
    val statusMessage: String? = null,
    val isProcessing: Boolean = false
) {
    val availableAppsForPicker: List<InstalledAppInfo>
        get() {
            val trackedPackages = trackedApps.mapTo(HashSet()) { it.packageName }
            val query = appSearchQuery.trim()
            return installedApps.filter { app ->
                app.packageName !in trackedPackages &&
                    (query.isEmpty() ||
                        app.label.contains(query, ignoreCase = true) ||
                        app.packageName.contains(query, ignoreCase = true))
            }
        }

    companion object {
        val DEFAULT_ENABLED_MODES: List<AppLimitMode> = listOf(
            AppLimitMode.PAUSE_ON_OPEN,
            AppLimitMode.PAUSE_ON_EXPIRY,
            AppLimitMode.PIN
        )
    }
}

class MainScreenController(
    private val pinRepository: PinRepository,
    private val appLimitRepository: AppLimitRepository,
    private val dailyResetCoordinator: DailyResetCoordinator,
    private val installedAppsProvider: InstalledAppsProvider,
    private val openAttemptRepository: OpenAttemptRepository? = null,
    private val labelResolver: (String) -> String = { it },
    private val enabledModes: List<AppLimitMode> = MainUiState.DEFAULT_ENABLED_MODES
) {
    private val _uiState = MutableStateFlow(
        MainUiState(
            destination = MainDestination.HOME,
            isPinConfigured = pinRepository.isPinConfigured(),
            availableModes = enabledModes
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var returnToSettingsAfterSubScreen: Boolean = false

    fun updateTrackedApps(apps: List<TrackedApp>) {
        _uiState.update { state ->
            val updatedLabels = state.appLabelsByPackage.toMutableMap()
            apps.forEach { app ->
                if (app.packageName !in updatedLabels) {
                    updatedLabels[app.packageName] = labelResolver(app.packageName)
                }
            }
            state.copy(
                trackedApps = apps,
                appLabelsByPackage = updatedLabels
            )
        }
    }

    fun updateOpenAttempts24h(countsByPackage: Map<String, Int>) {
        _uiState.update { it.copy(openAttempts24hByPackage = countsByPackage) }
    }

    fun updatePermissionsStatus(status: AppPermissionsStatus) {
        _uiState.update { it.copy(permissionsStatus = status) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    suspend fun openAppPicker() {
        _uiState.update {
            it.copy(
                destination = MainDestination.APP_PICKER,
                appSearchQuery = "",
                modeSelector = null,
                limitEditor = null,
                isLoadingInstalledApps = true
            )
        }
        val apps = try {
            installedAppsProvider.getLaunchableApps()
        } catch (_: Exception) {
            emptyList()
        }
        _uiState.update { state ->
            val updatedLabels = state.appLabelsByPackage.toMutableMap()
            apps.forEach { updatedLabels[it.packageName] = it.label }
            state.copy(
                installedApps = apps,
                appLabelsByPackage = updatedLabels,
                isLoadingInstalledApps = false
            )
        }
    }

    fun openSettings() {
        returnToSettingsAfterSubScreen = false
        _uiState.update { it.copy(destination = MainDestination.SETTINGS) }
    }

    fun openPermissionsGuide(fromSettings: Boolean = false) {
        returnToSettingsAfterSubScreen = fromSettings
        _uiState.update { it.copy(destination = MainDestination.PERMISSIONS_GUIDE) }
    }

    fun openChangePin(fromSettings: Boolean = false) {
        if (!pinRepository.isPinConfigured()) return
        returnToSettingsAfterSubScreen = fromSettings
        _uiState.update {
            it.copy(
                destination = MainDestination.CHANGE_PIN,
                changePinStep = ChangePinStep.VERIFY_CURRENT_PIN,
                changePinCurrentVerified = "",
                changePinNewEntry = "",
                pinInput = "",
                pinError = null
            )
        }
    }

    fun navigateBackFromSettingsSubScreen() {
        if (returnToSettingsAfterSubScreen) {
            returnToSettingsAfterSubScreen = false
            _uiState.update {
                it.copy(
                    destination = MainDestination.SETTINGS,
                    pinInput = "",
                    pinError = null,
                    changePinCurrentVerified = "",
                    changePinNewEntry = ""
                )
            }
        } else {
            navigateHome()
        }
    }

    fun navigateHome() {
        returnToSettingsAfterSubScreen = false
        _uiState.update {
            it.copy(
                destination = MainDestination.HOME,
                pinInput = "",
                pinError = null,
                pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                pinSetupFirstEntry = "",
                modeSelector = null,
                limitEditor = null,
                pendingProtectedAction = null,
                pendingPostPinSetupSave = null,
                changePinCurrentVerified = "",
                changePinNewEntry = ""
            )
        }
    }

    fun navigateBackFromModeSelector() {
        val current = _uiState.value.modeSelector
        if (current != null && current.isNewApp) {
            _uiState.update {
                it.copy(
                    destination = MainDestination.APP_PICKER,
                    modeSelector = null,
                    limitEditor = null
                )
            }
        } else {
            navigateHome()
        }
    }

    fun onAppSearchQueryChanged(query: String) {
        _uiState.update { it.copy(appSearchQuery = query) }
    }

    fun onPinDigitPressed(digit: Char) {
        if (digit !in '0'..'9') return
        _uiState.update { state ->
            if (state.isProcessing) return@update state
            state.copy(pinInput = state.pinInput + digit, pinError = null)
        }
    }

    fun onPinBackspacePressed() {
        _uiState.update { state ->
            if (state.isProcessing || state.pinInput.isEmpty()) return@update state
            state.copy(pinInput = state.pinInput.dropLast(1), pinError = null)
        }
    }

    fun onPinClearPressed() {
        _uiState.update { state ->
            if (state.isProcessing) return@update state
            state.copy(pinInput = "", pinError = null)
        }
    }

    fun restartPinSetup() {
        _uiState.update {
            it.copy(
                pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                pinSetupFirstEntry = "",
                pinInput = "",
                pinError = null
            )
        }
    }

    suspend fun submitInitialPinStep(): Boolean {
        val state = _uiState.value
        if (state.destination != MainDestination.INITIAL_PIN_SETUP || state.isProcessing) return false

        return when (state.pinSetupStep) {
            PinSetupStep.ENTER_NEW_PIN -> {
                when (val validation = PinValidator.validate(state.pinInput)) {
                    PinValidationResult.Valid -> {
                        _uiState.update {
                            it.copy(
                                pinSetupFirstEntry = state.pinInput,
                                pinSetupStep = PinSetupStep.CONFIRM_NEW_PIN,
                                pinInput = "",
                                pinError = null
                            )
                        }
                        true
                    }
                    is PinValidationResult.TooShort -> {
                        _uiState.update {
                            it.copy(pinError = "El PIN debe tener al menos ${validation.minLength} dígitos")
                        }
                        false
                    }
                    PinValidationResult.InvalidCharacters -> {
                        _uiState.update { it.copy(pinError = "El PIN solo puede contener números") }
                        false
                    }
                }
            }

            PinSetupStep.CONFIRM_NEW_PIN -> {
                when (val result = pinRepository.setupPin(state.pinSetupFirstEntry, state.pinInput)) {
                    PinOperationResult.Success -> {
                        val pendingSave = state.pendingPostPinSetupSave
                        if (pendingSave != null) {
                            persistAppSave(pendingSave, markPinConfigured = true)
                        } else {
                            _uiState.update {
                                it.copy(
                                    destination = MainDestination.HOME,
                                    isPinConfigured = true,
                                    pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                                    pinSetupFirstEntry = "",
                                    pinInput = "",
                                    pinError = null,
                                    pendingPostPinSetupSave = null,
                                    statusMessage = "PIN configurado correctamente"
                                )
                            }
                            true
                        }
                    }
                    PinOperationResult.ConfirmationMismatch -> {
                        _uiState.update {
                            it.copy(
                                pinInput = "",
                                pinError = "Los PIN no coinciden. Vuelve a confirmarlo o reinicia."
                            )
                        }
                        false
                    }
                    PinOperationResult.PinAlreadyConfigured -> {
                        val pendingSave = state.pendingPostPinSetupSave
                        if (pendingSave != null) {
                            persistAppSave(pendingSave, markPinConfigured = true)
                        } else {
                            _uiState.update {
                                it.copy(
                                    destination = MainDestination.HOME,
                                    isPinConfigured = true,
                                    pinSetupFirstEntry = "",
                                    pinInput = "",
                                    pinError = null
                                )
                            }
                            true
                        }
                    }
                    is PinOperationResult.ValidationError -> {
                        _uiState.update {
                            it.copy(
                                pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                                pinSetupFirstEntry = "",
                                pinInput = "",
                                pinError = validationMessage(result.reason)
                            )
                        }
                        false
                    }
                    else -> false
                }
            }
        }
    }

    fun submitChangePinStep(): Boolean {
        val state = _uiState.value
        if (state.destination != MainDestination.CHANGE_PIN || state.isProcessing) return false

        return when (state.changePinStep) {
            ChangePinStep.VERIFY_CURRENT_PIN -> {
                if (pinRepository.verifyPin(state.pinInput)) {
                    _uiState.update {
                        it.copy(
                            changePinCurrentVerified = state.pinInput,
                            changePinStep = ChangePinStep.ENTER_NEW_PIN,
                            pinInput = "",
                            pinError = null
                        )
                    }
                    true
                } else {
                    _uiState.update {
                        it.copy(pinInput = "", pinError = "PIN actual incorrecto")
                    }
                    false
                }
            }

            ChangePinStep.ENTER_NEW_PIN -> {
                when (val validation = PinValidator.validate(state.pinInput)) {
                    PinValidationResult.Valid -> {
                        _uiState.update {
                            it.copy(
                                changePinNewEntry = state.pinInput,
                                changePinStep = ChangePinStep.CONFIRM_NEW_PIN,
                                pinInput = "",
                                pinError = null
                            )
                        }
                        true
                    }
                    else -> {
                        _uiState.update { it.copy(pinError = validationMessage(validation)) }
                        false
                    }
                }
            }

            ChangePinStep.CONFIRM_NEW_PIN -> {
                val result = pinRepository.changePin(
                    currentPin = state.changePinCurrentVerified,
                    newPin = state.changePinNewEntry,
                    newConfirmation = state.pinInput
                )
                when (result) {
                    PinOperationResult.Success -> {
                        _uiState.update {
                            it.copy(
                                destination = MainDestination.HOME,
                                changePinCurrentVerified = "",
                                changePinNewEntry = "",
                                pinInput = "",
                                pinError = null,
                                statusMessage = "PIN cambiado correctamente"
                            )
                        }
                        true
                    }
                    PinOperationResult.ConfirmationMismatch -> {
                        _uiState.update {
                            it.copy(
                                pinInput = "",
                                pinError = "La confirmación no coincide con el nuevo PIN"
                            )
                        }
                        false
                    }
                    PinOperationResult.InvalidCurrentPin -> {
                        _uiState.update {
                            it.copy(
                                changePinStep = ChangePinStep.VERIFY_CURRENT_PIN,
                                changePinCurrentVerified = "",
                                changePinNewEntry = "",
                                pinInput = "",
                                pinError = "El PIN actual no es válido"
                            )
                        }
                        false
                    }
                    is PinOperationResult.ValidationError -> {
                        _uiState.update {
                            it.copy(
                                changePinStep = ChangePinStep.ENTER_NEW_PIN,
                                changePinNewEntry = "",
                                pinInput = "",
                                pinError = validationMessage(result.reason)
                            )
                        }
                        false
                    }
                    else -> false
                }
            }
        }
    }

    fun openModeSelectorForNewApp(app: InstalledAppInfo) {
        _uiState.update {
            it.copy(
                destination = MainDestination.MODE_SELECTOR,
                modeSelector = ModeSelectorState(
                    packageName = app.packageName,
                    appLabel = app.label,
                    isNewApp = true,
                    currentApp = null,
                    selectedMode = null
                ),
                limitEditor = null
            )
        }
    }

    fun openModeSelectorForExistingApp(app: TrackedApp) {
        val label = _uiState.value.appLabelsByPackage[app.packageName] ?: labelResolver(app.packageName)
        _uiState.update {
            it.copy(
                destination = MainDestination.MODE_SELECTOR,
                modeSelector = ModeSelectorState(
                    packageName = app.packageName,
                    appLabel = label,
                    isNewApp = false,
                    currentApp = app,
                    selectedMode = null
                ),
                limitEditor = null
            )
        }
    }

    fun selectModeOption(mode: AppLimitMode) {
        _uiState.update { state ->
            val selector = state.modeSelector ?: return@update state
            state.copy(modeSelector = selector.copy(selectedMode = mode))
        }
    }

    suspend fun confirmSelectedMode(): Boolean {
        val selector = _uiState.value.modeSelector ?: return false
        val chosenMode = selector.selectedMode ?: return false

        if (chosenMode.hasDailyLimit) {
            val existing = selector.currentApp
            if (!selector.isNewApp && existing != null && existing.mode.hasDailyLimit) {
                val save = PendingAppSave(
                    packageName = existing.packageName,
                    appLabel = selector.appLabel,
                    mode = chosenMode,
                    dailyLimitMinutes = existing.dailyLimitMinutes,
                    isNewApp = false
                )
                return dispatchAppSave(save, existing)
            }

            _uiState.update {
                it.copy(
                    limitEditor = LimitEditorDialogState(
                        packageName = selector.packageName,
                        appLabel = selector.appLabel,
                        mode = chosenMode,
                        isNewApp = selector.isNewApp,
                        currentApp = existing
                    )
                )
            }
            return true
        }

        val save = PendingAppSave(
            packageName = selector.packageName,
            appLabel = selector.appLabel,
            mode = chosenMode,
            dailyLimitMinutes = 0,
            isNewApp = selector.isNewApp
        )
        return dispatchAppSave(save, selector.currentApp)
    }

    fun openEditAppLimitDialog(app: TrackedApp) {
        if (!app.mode.hasDailyLimit) return
        val label = _uiState.value.appLabelsByPackage[app.packageName] ?: labelResolver(app.packageName)
        _uiState.update {
            it.copy(
                limitEditor = LimitEditorDialogState(
                    packageName = app.packageName,
                    appLabel = label,
                    mode = app.mode,
                    isNewApp = false,
                    currentApp = app
                )
            )
        }
    }

    fun selectLimitPreset(minutes: Int) {
        _uiState.update { state ->
            val editor = state.limitEditor ?: return@update state
            state.copy(
                limitEditor = editor.copy(
                    selectedPresetMinutes = minutes,
                    isCustomSelected = false,
                    minutesInput = "",
                    error = null
                )
            )
        }
    }

    fun selectCustomLimitOption() {
        _uiState.update { state ->
            val editor = state.limitEditor ?: return@update state
            state.copy(
                limitEditor = editor.copy(
                    selectedPresetMinutes = null,
                    isCustomSelected = true,
                    error = null
                )
            )
        }
    }

    fun onLimitMinutesInputChanged(input: String) {
        val digitsOnly = input.filter { it in '0'..'9' }.take(4)
        _uiState.update { state ->
            val editor = state.limitEditor ?: return@update state
            state.copy(
                limitEditor = editor.copy(
                    selectedPresetMinutes = null,
                    isCustomSelected = true,
                    minutesInput = digitsOnly,
                    error = null
                )
            )
        }
    }

    fun dismissLimitEditor() {
        _uiState.update { it.copy(limitEditor = null) }
    }

    suspend fun confirmLimitEditor(): Boolean {
        val editor = _uiState.value.limitEditor ?: return false
        val minutes = editor.resolvedMinutes
        if (minutes == null || minutes < 0) {
            _uiState.update {
                it.copy(limitEditor = editor.copy(error = "Elige un tiempo válido (0 o más minutos)"))
            }
            return false
        }

        val save = PendingAppSave(
            packageName = editor.packageName,
            appLabel = editor.appLabel,
            mode = editor.mode,
            dailyLimitMinutes = minutes,
            isNewApp = editor.isNewApp
        )
        return dispatchAppSave(save, editor.currentApp)
    }

    suspend fun requestRemoveApp(app: TrackedApp): Boolean {
        val label = _uiState.value.appLabelsByPackage[app.packageName] ?: labelResolver(app.packageName)
        if (!AuthorizationPolicy.requiresPinToRemoveApp(app) || !pinRepository.isPinConfigured()) {
            appLimitRepository.removeApp(app.packageName)
            openAttemptRepository?.clearForPackage(app.packageName)
            _uiState.update {
                it.copy(statusMessage = "$label eliminada de la lista")
            }
            return true
        }

        _uiState.update {
            it.copy(
                pendingProtectedAction = PendingProtectedAction.RemoveApp(
                    packageName = app.packageName,
                    appLabel = label
                ),
                pinInput = "",
                pinError = null
            )
        }
        return false
    }

    fun cancelProtectedAction() {
        _uiState.update { state ->
            val fallbackDestination = if (
                state.destination == MainDestination.MODE_SELECTOR && state.modeSelector == null
            ) {
                MainDestination.HOME
            } else {
                state.destination
            }
            state.copy(
                destination = fallbackDestination,
                pendingProtectedAction = null,
                pinInput = "",
                pinError = null
            )
        }
    }

    suspend fun submitProtectedActionPin(): Boolean {
        val state = _uiState.value
        val action = state.pendingProtectedAction ?: return false
        if (state.isProcessing) return false

        if (!pinRepository.verifyPin(state.pinInput)) {
            _uiState.update { it.copy(pinInput = "", pinError = "PIN incorrecto") }
            return false
        }

        return when (action) {
            is PendingProtectedAction.UpdateApp -> persistAppSave(action.save)
            is PendingProtectedAction.RemoveApp -> {
                _uiState.update { it.copy(isProcessing = true, pinError = null) }
                try {
                    appLimitRepository.removeApp(action.packageName)
                    openAttemptRepository?.clearForPackage(action.packageName)
                    _uiState.update {
                        it.copy(
                            destination = MainDestination.HOME,
                            pendingProtectedAction = null,
                            pinInput = "",
                            pinError = null,
                            isProcessing = false,
                            statusMessage = "${action.appLabel} eliminada de la lista"
                        )
                    }
                    true
                } catch (_: Exception) {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            pinInput = "",
                            pinError = "No se pudo guardar el cambio"
                        )
                    }
                    false
                }
            }
        }
    }

    private suspend fun dispatchAppSave(
        save: PendingAppSave,
        existingApp: TrackedApp?
    ): Boolean {
        // Deferred PIN creation: require creating a PIN the first time any app uses PIN mode.
        if (save.mode == AppLimitMode.PIN && !pinRepository.isPinConfigured()) {
            _uiState.update {
                it.copy(
                    destination = MainDestination.INITIAL_PIN_SETUP,
                    pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                    pinSetupFirstEntry = "",
                    pinInput = "",
                    pinError = null,
                    limitEditor = null,
                    modeSelector = null,
                    pendingPostPinSetupSave = save
                )
            }
            return true
        }

        val needsPin = existingApp != null && AuthorizationPolicy.requiresPinToSaveChanges(
            currentApp = existingApp,
            newMode = save.mode,
            newLimitMinutes = if (save.mode.hasDailyLimit) save.dailyLimitMinutes else null
        )

        if (needsPin) {
            _uiState.update {
                it.copy(
                    limitEditor = null,
                    pendingProtectedAction = PendingProtectedAction.UpdateApp(save),
                    pinInput = "",
                    pinError = null
                )
            }
            return true
        }

        return persistAppSave(save)
    }

    private suspend fun persistAppSave(
        save: PendingAppSave,
        markPinConfigured: Boolean = false
    ): Boolean {
        _uiState.update { it.copy(isProcessing = true, pinError = null) }
        return try {
            val resetResult = dailyResetCoordinator.checkAndPerformDailyReset()
            val (dayId, nowUtc) = when (resetResult) {
                is DailyResetResult.ResetPerformed -> resetResult.newDayId to resetResult.snapshot.utcMillis
                is DailyResetResult.NoResetNeeded -> resetResult.currentDayId to resetResult.snapshot.utcMillis
            }

            appLimitRepository.addOrUpdateApp(
                packageName = save.packageName,
                dailyLimitMinutes = save.dailyLimitMinutes,
                currentDayId = dayId,
                nowMillis = nowUtc,
                mode = save.mode
            )

            val message = if (save.isNewApp) {
                if (save.mode.hasDailyLimit) {
                    "${save.appLabel} añadida (${DurationFormatter.formatMinutes(save.dailyLimitMinutes)})"
                } else {
                    "${save.appLabel} añadida"
                }
            } else {
                "${save.appLabel} actualizada"
            }

            _uiState.update { state ->
                state.copy(
                    destination = MainDestination.HOME,
                    isPinConfigured = if (markPinConfigured) true else state.isPinConfigured,
                    modeSelector = null,
                    limitEditor = null,
                    pendingProtectedAction = null,
                    pendingPostPinSetupSave = null,
                    pinSetupStep = PinSetupStep.ENTER_NEW_PIN,
                    pinSetupFirstEntry = "",
                    pinInput = "",
                    pinError = null,
                    isProcessing = false,
                    statusMessage = message
                )
            }
            true
        } catch (_: Exception) {
            _uiState.update { state ->
                state.copy(
                    isProcessing = false,
                    limitEditor = state.limitEditor?.copy(error = "No se pudo guardar el cambio")
                )
            }
            false
        }
    }

    private fun validationMessage(result: PinValidationResult): String = when (result) {
        PinValidationResult.Valid -> ""
        is PinValidationResult.TooShort -> "El PIN debe tener al menos ${result.minLength} dígitos"
        PinValidationResult.InvalidCharacters -> "El PIN solo puede contener números"
    }

    companion object {
        val LIMIT_PRESET_MINUTES: List<Int> = listOf(15, 30, 45, 60, 120)
    }
}
