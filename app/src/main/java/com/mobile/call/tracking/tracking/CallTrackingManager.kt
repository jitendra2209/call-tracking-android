package com.mobile.call.tracking.tracking

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.mobile.call.tracking.core.di.ApplicationScope
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.worker.CallLogWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class TrackingStatus(
    val hasCallLogPermission: Boolean = false,
    val hasPhoneStatePermission: Boolean = false,
    val isAutoTrackingEnabled: Boolean = true,
    val isObserverRegistered: Boolean = false,
    val isReconciling: Boolean = false,
    val lastSuccessfulSyncMillis: Long? = null,
    val lastStatusMessage: String? = null
)

/**
 * Application-scoped coordinator for call-log observation, foreground/startup
 * reconciliation, and periodic WorkManager scheduling.
 */
@Singleton
class CallTrackingManager @Inject constructor(
    private val permissionManager: CallLogPermissionManager,
    private val appSettingsRepository: AppSettingsRepository,
    private val simInfoProvider: SimInfoProvider,
    private val callLogImporter: CallLogImporter,
    private val observerRegistrar: CallLogObserverRegistrar,
    private val workScheduler: CallLogWorkScheduler,
    private val syncStatusStore: SyncStatusStore,
    @param:ApplicationScope private val applicationScope: CoroutineScope
) : DefaultLifecycleObserver {

    private val initialized = AtomicBoolean(false)
    private val observerLock = Any()
    private val reconcileMutex = Mutex()

    private val _trackingStatus = MutableStateFlow(
        TrackingStatus(
            hasCallLogPermission = permissionManager.hasCallLogPermission(),
            hasPhoneStatePermission = permissionManager.hasPhoneStatePermission(),
            lastSuccessfulSyncMillis = syncStatusStore.lastSyncTimeMillis.value
        )
    )
    val trackingStatus: StateFlow<TrackingStatus> = _trackingStatus.asStateFlow()

    /**
     * Attaches to [ProcessLifecycleOwner] and observes permission + settings changes.
     * Safe to invoke multiple times; executes initialization only once.
     */
    fun initialize() {
        if (!initialized.compareAndSet(false, true)) return

        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        observeTrackingPreconditions()
        observeSyncTimestamp()
    }

    internal fun startObservingPreconditionsForTest() {
        observeTrackingPreconditions()
        observeSyncTimestamp()
    }

    override fun onStart(owner: LifecycleOwner) {
        val granted = permissionManager.refreshPermissionStatus()
        if (granted && _trackingStatus.value.isAutoTrackingEnabled) {
            applicationScope.launch {
                if (isSimSelectionPending()) return@launch
                startTrackingIfPermitted()
                reconcileNow(reason = "app_foreground")
            }
        }
    }

    fun onPermissionChanged() {
        val granted = permissionManager.refreshPermissionStatus()
        if (granted && _trackingStatus.value.isAutoTrackingEnabled) {
            applicationScope.launch {
                if (isSimSelectionPending()) return@launch
                startTrackingIfPermitted()
                reconcileNow(reason = "permission_granted")
            }
        } else if (!granted) {
            stopTracking()
        }
    }

    suspend fun isSimSelectionPending(): Boolean {
        if (!permissionManager.hasPhoneStatePermission()) return false
        val activeSims = simInfoProvider.getActiveSims()
        if (activeSims.size < 2) return false
        return !appSettingsRepository.getSettings().simSelectionPrompted
    }

    suspend fun setAutoTrackingEnabled(enabled: Boolean) {
        appSettingsRepository.updateAutoTrackingEnabled(enabled)
        if (enabled && permissionManager.refreshPermissionStatus()) {
            startTrackingIfPermitted()
            reconcileNow(reason = "tracking_enabled")
        } else if (!enabled) {
            stopTracking()
            _trackingStatus.update {
                it.copy(lastStatusMessage = "Background call tracking paused.")
            }
        }
    }

    fun startTrackingIfPermitted() {
        val hasPermission = permissionManager.hasCallLogPermission()
        if (!hasPermission) {
            stopTracking()
            return
        }

        synchronized(observerLock) {
            if (!_trackingStatus.value.isObserverRegistered) {
                val registered = observerRegistrar.register()
                _trackingStatus.update {
                    it.copy(
                        hasCallLogPermission = true,
                        isObserverRegistered = registered
                    )
                }
            }
        }
        workScheduler.schedulePeriodicReconciliation()
    }

    fun stopTracking() {
        synchronized(observerLock) {
            if (_trackingStatus.value.isObserverRegistered) {
                observerRegistrar.unregister()
                _trackingStatus.update { it.copy(isObserverRegistered = false) }
            }
        }
        workScheduler.cancelReconciliation()
    }

    suspend fun reconcileNow(reason: String): CallLogImportResult = reconcileMutex.withLock {
        if (!permissionManager.refreshPermissionStatus()) {
            stopTracking()
            val message = "Call log permission is required to sync call history."
            _trackingStatus.update { it.copy(lastStatusMessage = message) }
            return@withLock CallLogImportResult.PermissionDenied
        }

        _trackingStatus.update { it.copy(isReconciling = true) }
        try {
            val result = callLogImporter.importRecentCalls()
            when (result) {
                is CallLogImportResult.Success -> {
                    syncStatusStore.recordSuccessfulSync(result.syncedAtMillis)
                    val message = buildSyncMessage(result, reason)
                    _trackingStatus.update {
                        it.copy(
                            lastSuccessfulSyncMillis = result.syncedAtMillis,
                            lastStatusMessage = message
                        )
                    }
                }

                CallLogImportResult.PermissionDenied -> {
                    stopTracking()
                    _trackingStatus.update {
                        it.copy(lastStatusMessage = "Call log permission denied.")
                    }
                }

                is CallLogImportResult.Error -> {
                    _trackingStatus.update {
                        it.copy(lastStatusMessage = result.message)
                    }
                }
            }
            result
        } finally {
            _trackingStatus.update { it.copy(isReconciling = false) }
        }
    }

    private fun observeTrackingPreconditions() {
        applicationScope.launch {
            combine(
                permissionManager.isCallLogPermissionGranted,
                permissionManager.isPhoneStatePermissionGranted,
                appSettingsRepository.observeSettings()
            ) { hasPermission, hasPhoneState, settings ->
                Triple(hasPermission, hasPhoneState, settings)
            }.collect { (hasPermission, hasPhoneState, settings) ->
                _trackingStatus.update {
                    it.copy(
                        hasCallLogPermission = hasPermission,
                        hasPhoneStatePermission = hasPhoneState,
                        isAutoTrackingEnabled = settings.autoTrackingEnabled
                    )
                }

                val waitingSimChoice = hasPhoneState &&
                    simInfoProvider.getActiveSims().size >= 2 &&
                    !settings.simSelectionPrompted

                if (hasPermission && settings.autoTrackingEnabled && !waitingSimChoice) {
                    startTrackingIfPermitted()
                } else if (!hasPermission || !settings.autoTrackingEnabled) {
                    stopTracking()
                }
            }
        }
    }

    private fun observeSyncTimestamp() {
        applicationScope.launch {
            syncStatusStore.lastSyncTimeMillis.collect { timestamp ->
                _trackingStatus.update { it.copy(lastSuccessfulSyncMillis = timestamp) }
            }
        }
    }

    private fun buildSyncMessage(result: CallLogImportResult.Success, reason: String): String {
        val prefix = if (reason == "manual_refresh") "Refreshed: " else "Synced: "
        return when {
            result.importedCount > 0 && result.updatedCount > 0 ->
                "${prefix}${result.importedCount} added, ${result.updatedCount} updated."
            result.importedCount > 0 ->
                "${prefix}${result.importedCount} new call(s) saved."
            result.updatedCount > 0 ->
                "${prefix}${result.updatedCount} existing call(s) updated."
            else ->
                "${prefix}Up to date (${result.totalReadCount} checked)."
        }
    }
}
