package com.sysadmindoc.nimbus.ui.screen.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sysadmindoc.nimbus.R
import com.sysadmindoc.nimbus.data.model.IconPack
import com.sysadmindoc.nimbus.data.model.SavedLocationEntity
import com.sysadmindoc.nimbus.data.repository.*
import com.sysadmindoc.nimbus.data.repository.DeliverySurface
import com.sysadmindoc.nimbus.util.AlertCheckWorker
import com.sysadmindoc.nimbus.util.AlertNotificationHelper
import com.sysadmindoc.nimbus.util.BackgroundWorkSync
import com.sysadmindoc.nimbus.util.CrashLog
import com.sysadmindoc.nimbus.util.DailyBriefingWorker
import com.sysadmindoc.nimbus.util.HealthAlertWorker
import com.sysadmindoc.nimbus.util.NowcastAlertWorker
import com.sysadmindoc.nimbus.util.WeatherNotificationHelper
import com.sysadmindoc.nimbus.util.IconPackManager
import com.sysadmindoc.nimbus.widget.WidgetRefreshWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val TAG = "SettingsViewModel"

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val prefs: UserPreferences,
    private val iconPackManager: IconPackManager,
    private val settingsTransferManager: SettingsTransferManager,
    private val providerHealthRepository: ProviderHealthRepository,
    private val deliveryHealthRepository: DeliveryHealthRepository,
    private val deliveryScheduleReader: DeliveryScheduleReader,
    locationRepository: LocationRepository,
) : ViewModel() {

    val settings = prefs.settings
    val providerHealth = providerHealthRepository.snapshot
    val deliveryHealth = deliveryHealthRepository.snapshot
    val activityThresholds = prefs.activityThresholds

    fun setActivityThresholds(thresholds: com.sysadmindoc.nimbus.util.ActivityThresholds) =
        viewModelScope.launch { prefs.setActivityThresholds(thresholds) }

    private val _deliveryNextRuns = MutableStateFlow<Map<DeliverySurface, Long>>(emptyMap())

    /**
     * Next scheduled run per surface, read from WorkManager.
     *
     * Kept out of the persisted snapshot because it is not a fact about
     * what happened; it changes with every reschedule and backoff.
     */
    val deliveryNextRuns: StateFlow<Map<DeliverySurface, Long>> = _deliveryNextRuns

    fun refreshDeliverySchedule() = viewModelScope.launch {
        _deliveryNextRuns.value = deliveryScheduleReader.nextScheduledRuns()
    }

    fun runDeliveryNow(surface: DeliverySurface) = viewModelScope.launch {
        deliveryScheduleReader.runNow(surface)
        // The enqueue is immediate but the run is not, so re-read the
        // schedule rather than leaving a stale next-run time on screen.
        _deliveryNextRuns.value = deliveryScheduleReader.nextScheduledRuns()
    }

    private val _crashLog = MutableStateFlow<CrashLog.Summary?>(null)

    /** Saved crashes on this phone, or null when there are none. */
    val crashLog: StateFlow<CrashLog.Summary?> = _crashLog.asStateFlow()

    private val _crashLogEvents = MutableSharedFlow<CrashLogEvent>(extraBufferCapacity = 1)

    /** One-shot results of the crash log buttons, shown as a toast. */
    val crashLogEvents: SharedFlow<CrashLogEvent> = _crashLogEvents.asSharedFlow()

    fun refreshCrashLog() = viewModelScope.launch {
        _crashLog.value = withContext(Dispatchers.IO) { CrashLog.summary(appContext) }
    }

    fun saveCrashLog(uri: Uri) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                val text = CrashLog.readAll(appContext)
                appContext.contentResolver.openOutputStream(uri, "wt")
                    ?.bufferedWriter()?.use { writer -> writer.write(text) }
                    ?: error("Could not open crash log file.")
            }
        }.fold(
            onSuccess = { _crashLogEvents.emit(CrashLogEvent.SAVED) },
            onFailure = {
                Log.w(TAG, "Failed to save the crash log", it)
                _crashLogEvents.emit(CrashLogEvent.SAVE_FAILED)
            },
        )
    }

    fun copyCrashLog() = viewModelScope.launch {
        val text = withContext(Dispatchers.IO) { CrashLog.readAll(appContext) }
        if (text.isEmpty()) return@launch
        val clipboard = appContext.getSystemService(ClipboardManager::class.java) ?: return@launch
        clipboard.setPrimaryClip(
            ClipData.newPlainText(appContext.getString(R.string.settings_crash_log_clip_label), text),
        )
        _crashLogEvents.emit(CrashLogEvent.COPIED)
    }

    fun deleteCrashLog() = viewModelScope.launch {
        withContext(Dispatchers.IO) { CrashLog.clear(appContext) }
        _crashLog.value = withContext(Dispatchers.IO) { CrashLog.summary(appContext) }
        _crashLogEvents.emit(CrashLogEvent.DELETED)
    }

    fun exportDeliveryDiagnostics(uri: Uri) = viewModelScope.launch {
        if (!beginTransfer()) return@launch
        clearPendingImport()
        try {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    deliveryHealthRepository.diagnosticsText(
                        nextScheduledRuns = deliveryScheduleReader.nextScheduledRuns(),
                    )
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")
                        ?.bufferedWriter()?.use { writer -> writer.write(text) }
                        ?: error("Could not open diagnostics file.")
                }
            }.fold(
                onSuccess = { _transferStatus.value = SettingsTransferStatus.DiagnosticsExportSuccess },
                onFailure = {
                    Log.w(TAG, "Failed to export delivery diagnostics", it)
                    _transferStatus.value = SettingsTransferStatus.DiagnosticsExportError
                },
            )
        } finally {
            _transferInProgress.value = false
        }
    }

    /** Saved keys a keystore reset destroyed, for the notice by the key fields. */
    val apiKeysNeedingReentry: Flow<Set<ApiKeyName>> = prefs.apiKeysNeedingReentry

    /**
     * Providers referenced only by saved locations' per-location source
     * overrides. The API-key fields must also account for these — a keyed
     * provider selected solely as a location override still needs its key.
     */
    val locationOverrideProviders: Flow<Set<WeatherSourceProvider>> =
        locationRepository.savedLocations
            .map { locations -> savedLocationOverrideProviders(locations) }
            .distinctUntilChanged()

    /**
     * Discovered icon packs (bundled + external APKs). Exposed as a StateFlow
     * because `IconPackManager.getAvailablePacks()` reaches into external APKs
     * via `PackageManager.getResourcesForApplication()` + `AssetManager.open()`,
     * which is blocking disk I/O. Opening Settings used to run that on the main
     * thread during ViewModel construction; now it kicks off on `Dispatchers.IO`
     * and the UI observes the result.
     */
    private val _availableIconPacks = MutableStateFlow<List<IconPack>>(emptyList())
    val availableIconPacks: StateFlow<List<IconPack>> = _availableIconPacks.asStateFlow()

    private val _transferStatus = MutableStateFlow<SettingsTransferStatus?>(null)
    val transferStatus: StateFlow<SettingsTransferStatus?> = _transferStatus.asStateFlow()

    private val _transferInProgress = MutableStateFlow(false)
    val transferInProgress: StateFlow<Boolean> = _transferInProgress.asStateFlow()

    private val _pendingImportPreview = MutableStateFlow<SettingsImportPreview?>(null)
    val pendingImportPreview: StateFlow<SettingsImportPreview?> = _pendingImportPreview.asStateFlow()
    private var pendingImportRaw: String? = null

    init {
        viewModelScope.launch {
            val packs = withContext(Dispatchers.IO) {
                runCatching { iconPackManager.getAvailablePacks() }.getOrDefault(emptyList())
            }
            _availableIconPacks.value = packs
        }
    }

    fun setTempUnit(unit: TempUnit) = viewModelScope.launch { prefs.setTempUnit(unit) }
    fun setWindUnit(unit: WindUnit) = viewModelScope.launch { prefs.setWindUnit(unit) }
    fun setPressureUnit(unit: PressureUnit) = viewModelScope.launch { prefs.setPressureUnit(unit) }
    fun setPrecipUnit(unit: PrecipUnit) = viewModelScope.launch { prefs.setPrecipUnit(unit) }
    fun setTimeFormat(format: TimeFormat) = viewModelScope.launch { prefs.setTimeFormat(format) }
    fun setVisibilityUnit(unit: VisibilityUnit) = viewModelScope.launch { prefs.setVisibilityUnit(unit) }
    fun setParticlesEnabled(enabled: Boolean) = viewModelScope.launch { prefs.setParticlesEnabled(enabled) }
    fun setAlertNotificationsEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setAlertNotificationsEnabled(enabled)
        if (enabled) {
            AlertCheckWorker.schedule(appContext)
        } else {
            AlertCheckWorker.cancel(appContext)
            deliveryHealthRepository.forget(DeliverySurface.WEATHER_ALERTS)
            // Severe-scope only: nowcast/health/custom notifications live in the
            // ambient group and are governed by their own toggles.
            AlertNotificationHelper.dismissSevere(appContext)
        }
    }
    fun setAlertMinSeverity(severity: AlertMinSeverity) = viewModelScope.launch { prefs.setAlertMinSeverity(severity) }
    fun setAlertCheckAllLocations(enabled: Boolean) = viewModelScope.launch { prefs.setAlertCheckAllLocations(enabled) }
    fun setAlertSourcePref(pref: AlertSourcePreference) = viewModelScope.launch { prefs.setAlertSourcePref(pref) }

    // Display
    fun setRadarProvider(provider: RadarProvider) = viewModelScope.launch { prefs.setRadarProvider(provider) }
    fun setIconStyle(style: IconStyle) = viewModelScope.launch { prefs.setIconStyle(style) }
    fun setCustomIconPackId(id: String) = viewModelScope.launch { prefs.setCustomIconPackId(id) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefs.setThemeMode(mode) }
    fun setSummaryStyle(style: SummaryStyle) = viewModelScope.launch { prefs.setSummaryStyle(style) }
    fun setCustomSummaryTemplate(template: String) = viewModelScope.launch { prefs.setCustomSummaryTemplate(template) }

    // Card config
    /** Atomic single-step card move — see [UserPreferences.moveCardInOrder]. */
    fun moveCard(card: CardType, delta: Int) = viewModelScope.launch { prefs.moveCardInOrder(card, delta) }
    fun setCardEnabled(card: CardType, enabled: Boolean) = viewModelScope.launch { prefs.setCardEnabled(card, enabled) }
    fun resetCardPreferences() = viewModelScope.launch { prefs.resetCardPreferences() }

    // Notifications
    fun setPersistentWeatherNotif(enabled: Boolean) = viewModelScope.launch {
        prefs.setPersistentWeatherNotif(enabled)
        syncWidgetRefreshWorker()
        if (!enabled) {
            WeatherNotificationHelper.dismiss(appContext)
        }
    }
    fun setStatusBarTemperature(enabled: Boolean) = viewModelScope.launch {
        prefs.setStatusBarTemperature(enabled)
        // Re-render the persistent notification now — otherwise the status-bar
        // temperature change waits up to 15 min for the next periodic refresh.
        if (prefs.settings.first().persistentWeatherNotif) {
            WidgetRefreshWorker.enqueueImmediate(appContext)
        }
    }
    fun setNowcastingAlerts(enabled: Boolean) = viewModelScope.launch {
        prefs.setNowcastingAlerts(enabled)
        if (enabled) {
            NowcastAlertWorker.schedule(appContext)
        } else {
            NowcastAlertWorker.cancel(appContext)
            deliveryHealthRepository.forget(DeliverySurface.NOWCAST_ALERTS)
            AlertNotificationHelper.dismissNowcast(appContext)
        }
    }
    fun setDailyBriefingEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setDailyBriefingEnabled(enabled)
        val settings = prefs.settings.first()
        if (enabled) {
            DailyBriefingWorker.schedule(appContext, settings.dailyBriefingMinutes, pinNextRun = true)
        } else {
            DailyBriefingWorker.cancel(appContext)
            deliveryHealthRepository.forget(DeliverySurface.DAILY_BRIEFING)
            WeatherNotificationHelper.dismissDailyBriefing(appContext)
        }
    }
    fun setDailyBriefingMinutes(minutes: Int) = viewModelScope.launch {
        prefs.setDailyBriefingMinutes(minutes)
        val settings = prefs.settings.first()
        if (settings.dailyBriefingEnabled) {
            // Pinned: once the briefing has run, UPDATE keeps the old next-run
            // time and the new initial delay alone would change nothing.
            DailyBriefingWorker.schedule(appContext, settings.dailyBriefingMinutes, pinNextRun = true)
        }
    }
    fun setDrivingAlerts(enabled: Boolean) = viewModelScope.launch { prefs.setDrivingAlerts(enabled) }
    fun setHealthAlertsEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setHealthAlertsEnabled(enabled)
        if (enabled) {
            HealthAlertWorker.schedule(appContext)
        } else {
            HealthAlertWorker.cancel(appContext)
            deliveryHealthRepository.forget(DeliverySurface.HEALTH_ALERTS)
            AlertNotificationHelper.dismissHealth(appContext)
        }
    }
    fun setMigraineAlerts(enabled: Boolean) = viewModelScope.launch { prefs.setMigraineAlerts(enabled) }

    // Data display
    fun setShowBeaufortColors(enabled: Boolean) = viewModelScope.launch { prefs.setShowBeaufortColors(enabled) }
    fun setShowYesterdayComparison(enabled: Boolean) = viewModelScope.launch { prefs.setShowYesterdayComparison(enabled) }
    fun setShowForecastAccuracy(enabled: Boolean) = viewModelScope.launch { prefs.setShowForecastAccuracy(enabled) }
    fun setShowConfidenceBands(enabled: Boolean) = viewModelScope.launch { prefs.setShowConfidenceBands(enabled) }
    fun setEnsembleModel(model: EnsembleModel) = viewModelScope.launch { prefs.setEnsembleModel(model) }
    fun setSkinType(skinType: SkinType) = viewModelScope.launch { prefs.setSkinType(skinType) }

    // Forecast range
    fun setHourlyForecastHours(hours: Int) = viewModelScope.launch { prefs.setHourlyForecastHours(hours) }

    // Health
    fun setMigrainePressureThreshold(threshold: Double) = viewModelScope.launch { prefs.setMigrainePressureThreshold(threshold) }

    // Haptics
    fun setHapticFeedbackForAlerts(enabled: Boolean) = viewModelScope.launch { prefs.setHapticFeedbackForAlerts(enabled) }
    fun setAccessibilityLayout(enabled: Boolean) = viewModelScope.launch { prefs.setAccessibilityLayout(enabled) }

    // Cache
    fun setCacheTtlMinutes(minutes: Int) = viewModelScope.launch { prefs.setCacheTtlMinutes(minutes) }

    // Data sources
    fun setSourceForecast(provider: WeatherSourceProvider) = viewModelScope.launch { prefs.setSourceForecast(provider) }
    fun setSourceForecastFallback(provider: WeatherSourceProvider?) = viewModelScope.launch { prefs.setSourceForecastFallback(provider) }
    fun setSourceAlerts(provider: WeatherSourceProvider) = viewModelScope.launch { prefs.setSourceAlerts(provider) }
    fun setSourceAlertsFallback(provider: WeatherSourceProvider?) = viewModelScope.launch { prefs.setSourceAlertsFallback(provider) }
    fun setSourceAirQuality(provider: WeatherSourceProvider) = viewModelScope.launch { prefs.setSourceAirQuality(provider) }
    fun setSourceMinutely(provider: WeatherSourceProvider) = viewModelScope.launch { prefs.setSourceMinutely(provider) }
    fun setOpenMeteoFlatBuffersEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setOpenMeteoFlatBuffersEnabled(enabled)
    }
    fun setGadgetbridgeBroadcastEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setGadgetbridgeBroadcastEnabled(enabled)
        // Sync on BOTH transitions: enabling must start the periodic worker,
        // and disabling must stop it when nothing else needs the refresh.
        syncWidgetRefreshWorker()
    }
    // Read by each worker when it runs, so nothing needs rescheduling.
    fun setBackgroundUnmeteredOnly(enabled: Boolean) = viewModelScope.launch {
        prefs.setBackgroundUnmeteredOnly(enabled)
    }
    fun setWeatherContentProviderEnabled(enabled: Boolean) = viewModelScope.launch {
        prefs.setWeatherContentProviderEnabled(enabled)
    }
    fun setWeatherContentProviderCoarseLocation(enabled: Boolean) = viewModelScope.launch {
        prefs.setWeatherContentProviderCoarseLocation(enabled)
    }

    // API keys
    fun setOwmApiKey(key: String) = viewModelScope.launch { prefs.setOwmApiKey(key) }
    fun setPirateWeatherApiKey(key: String) = viewModelScope.launch { prefs.setPirateWeatherApiKey(key) }
    fun setTempestAccessToken(token: String) = viewModelScope.launch { prefs.setTempestAccessToken(token) }
    fun setTempestDeviceId(deviceId: String) = viewModelScope.launch { prefs.setTempestDeviceId(deviceId) }
    fun dismissApiKeysReset() = prefs.dismissApiKeysReset()

    fun exportSettings(uri: Uri) = viewModelScope.launch {
        if (!beginTransfer()) return@launch
        clearPendingImport()
        try {
            runCatching {
                val json = withContext(Dispatchers.IO) { settingsTransferManager.exportJson() }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { writer ->
                        writer.write(json)
                    } ?: error("Could not open export file.")
                }
            }.fold(
                onSuccess = { _transferStatus.value = SettingsTransferStatus.ExportSuccess },
                onFailure = {
                    Log.w(TAG, "Failed to export settings", it)
                    _transferStatus.value = SettingsTransferStatus.ExportError
                },
            )
        } finally {
            _transferInProgress.value = false
        }
    }

    fun exportProviderDiagnostics(uri: Uri) = viewModelScope.launch {
        if (!beginTransfer()) return@launch
        clearPendingImport()
        try {
            runCatching {
                val text = withContext(Dispatchers.IO) { providerHealthRepository.diagnosticsText() }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { writer ->
                        writer.write(text)
                    } ?: error("Could not open diagnostics file.")
                }
            }.fold(
                onSuccess = { _transferStatus.value = SettingsTransferStatus.DiagnosticsExportSuccess },
                onFailure = {
                    Log.w(TAG, "Failed to export provider diagnostics", it)
                    _transferStatus.value = SettingsTransferStatus.DiagnosticsExportError
                },
            )
        } finally {
            _transferInProgress.value = false
        }
    }

    fun importSettings(uri: Uri) = viewModelScope.launch {
        if (!beginTransfer()) return@launch
        clearPendingImport()
        try {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        readSettingsBackupText(stream)
                    } ?: error("Could not open import file.")
                }
                val preview = withContext(Dispatchers.IO) {
                    settingsTransferManager.previewImportJson(raw)
                }
                pendingImportRaw = raw
                _pendingImportPreview.value = preview
            }.fold(
                onSuccess = {},
                onFailure = {
                    Log.w(TAG, "Failed to preview settings import", it)
                    pendingImportRaw = null
                    _pendingImportPreview.value = null
                    _transferStatus.value = SettingsTransferStatus.ImportError
                },
            )
        } finally {
            _transferInProgress.value = false
        }
    }

    fun confirmPendingImport() = viewModelScope.launch {
        val raw = pendingImportRaw ?: return@launch
        if (!beginTransfer()) return@launch
        try {
            runCatching {
                withContext(Dispatchers.IO) { settingsTransferManager.importJson(raw) }
            }.fold(
                onSuccess = { result ->
                    pendingImportRaw = null
                    _pendingImportPreview.value = null
                    // Imported alert/nowcast/health/briefing/custom-rule toggles
                    // must (re)schedule their workers now, not on the next cold
                    // start. Same sync block NimbusApplication.onCreate runs.
                    runCatching { BackgroundWorkSync.syncAll(appContext, prefs) }
                        .onFailure { Log.w(TAG, "Worker re-sync after import failed", it) }
                    _transferStatus.value = SettingsTransferStatus.ImportSuccess(
                        savedLocationCount = result.savedLocationCount,
                        customAlertCount = result.customAlertCount,
                    )
                },
                onFailure = {
                    Log.w(TAG, "Failed to import settings", it)
                    _transferStatus.value = SettingsTransferStatus.ImportError
                },
            )
        } finally {
            _transferInProgress.value = false
        }
    }

    fun cancelPendingImport() {
        clearPendingImport()
    }

    fun clearTransferStatus() {
        _transferStatus.value = null
    }

    private fun beginTransfer(): Boolean {
        if (_transferInProgress.value) return false
        _transferInProgress.value = true
        _transferStatus.value = null
        return true
    }

    private fun clearPendingImport() {
        pendingImportRaw = null
        _pendingImportPreview.value = null
    }

    /**
     * Re-evaluates whether the periodic widget-refresh worker should run from
     * the full persisted settings (persistent notification, widgets, AND the
     * Gadgetbridge broadcast — deciding from a single toggle cancelled the
     * worker for Gadgetbridge-only users).
     */
    private suspend fun syncWidgetRefreshWorker() {
        val settings = prefs.settings.first()
        WidgetRefreshWorker.sync(
            appContext,
            persistentWeatherNotif = settings.persistentWeatherNotif,
            gadgetbridgeBroadcastEnabled = settings.gadgetbridgeBroadcastEnabled,
        )
    }
}

/** Collects every provider referenced by any saved location's source overrides. */
internal fun savedLocationOverrideProviders(
    locations: List<SavedLocationEntity>,
): Set<WeatherSourceProvider> = locations
    .flatMap { location ->
        val overrides = location.sourceOverrides()
        listOfNotNull(overrides.forecast, overrides.alerts)
    }
    .toSet()

enum class CrashLogEvent(@StringRes val messageRes: Int) {
    SAVED(R.string.settings_crash_log_saved),
    SAVE_FAILED(R.string.settings_crash_log_save_error),
    COPIED(R.string.settings_crash_log_copied),
    DELETED(R.string.settings_crash_log_deleted),
}

enum class SettingsTransferStatusTone {
    SUCCESS,
    ERROR,
}

sealed interface SettingsTransferStatus {
    @get:StringRes val messageRes: Int
    val tone: SettingsTransferStatusTone

    data object ExportSuccess : SettingsTransferStatus {
        override val messageRes: Int = R.string.settings_transfer_export_success
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.SUCCESS
    }

    data object ExportError : SettingsTransferStatus {
        override val messageRes: Int = R.string.settings_transfer_export_error
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.ERROR
    }

    data object DiagnosticsExportSuccess : SettingsTransferStatus {
        override val messageRes: Int = R.string.settings_provider_health_export_success
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.SUCCESS
    }

    data object DiagnosticsExportError : SettingsTransferStatus {
        override val messageRes: Int = R.string.settings_provider_health_export_error
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.ERROR
    }

    data class ImportSuccess(
        val savedLocationCount: Int,
        val customAlertCount: Int,
    ) : SettingsTransferStatus {
        // Rendered specially in SettingsScreenContent (plural-composed);
        // this template is only the interface's fallback shape.
        override val messageRes: Int = R.string.settings_transfer_import_success_composed
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.SUCCESS
    }

    data object ImportError : SettingsTransferStatus {
        override val messageRes: Int = R.string.settings_transfer_import_error
        override val tone: SettingsTransferStatusTone = SettingsTransferStatusTone.ERROR
    }
}
