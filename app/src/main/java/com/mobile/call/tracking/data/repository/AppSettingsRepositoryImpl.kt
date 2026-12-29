package com.mobile.call.tracking.data.repository

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.data.local.dao.AppSettingsDao
import com.mobile.call.tracking.data.local.mapper.toDomain
import com.mobile.call.tracking.data.local.mapper.toEntity
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Room-backed implementation of [AppSettingsRepository].
 * Falls back to default [AppSettings] values when no row has been persisted yet.
 */
class AppSettingsRepositoryImpl @Inject constructor(
    private val appSettingsDao: AppSettingsDao,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : AppSettingsRepository {

    override fun observeSettings(): Flow<AppSettings> =
        appSettingsDao.observeSettings()
            .map { entity -> entity?.toDomain() ?: AppSettings() }
            .flowOn(ioDispatcher)

    override suspend fun getSettings(): AppSettings = withContext(ioDispatcher) {
        appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
    }

    override suspend fun saveSettings(settings: AppSettings) = withContext(ioDispatcher) {
        appSettingsDao.upsertSettings(settings.toEntity())
    }

    override suspend fun updateAutoTrackingEnabled(enabled: Boolean) = withContext(ioDispatcher) {
        val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
        appSettingsDao.upsertSettings(current.copy(autoTrackingEnabled = enabled).toEntity())
    }

    override suspend fun updateRecordingMode(mode: RecordingMode) = withContext(ioDispatcher) {
        val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
        appSettingsDao.upsertSettings(current.copy(recordingMode = mode).toEntity())
    }

    override suspend fun updateRecordingUploadEnabled(enabled: Boolean) = withContext(ioDispatcher) {
        val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
        appSettingsDao.upsertSettings(current.copy(recordingUploadEnabled = enabled).toEntity())
    }

    override suspend fun updateLocationTrackingEnabled(enabled: Boolean) = withContext(ioDispatcher) {
        val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
        appSettingsDao.upsertSettings(current.copy(locationTrackingEnabled = enabled).toEntity())
    }

    override suspend fun updateSimSelection(selectedSim: SimSelection, prompted: Boolean) =
        withContext(ioDispatcher) {
            val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
            appSettingsDao.upsertSettings(
                current.copy(
                    selectedSim = selectedSim,
                    simSelectionPrompted = prompted
                ).toEntity()
            )
        }

    override suspend fun updateSimCustomNumbers(sim1Number: String?, sim2Number: String?) =
        withContext(ioDispatcher) {
            val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
            appSettingsDao.upsertSettings(
                current.copy(
                    sim1CustomNumber = sim1Number?.trim()?.takeIf { it.isNotEmpty() },
                    sim2CustomNumber = sim2Number?.trim()?.takeIf { it.isNotEmpty() }
                ).toEntity()
            )
        }

    override suspend fun updateApiEndpoint(
        baseUrl: String,
        webhookEndpoint: String,
        audioUploadEndpoint: String
    ) = withContext(ioDispatcher) {
        val current = appSettingsDao.getSettings()?.toDomain() ?: AppSettings()
        appSettingsDao.upsertSettings(
            current.copy(
                apiBaseUrl = WebhookEndpointConfig.normalizeBaseUrl(baseUrl),
                apiEndpoint = WebhookEndpointConfig.normalizeEndpoint(
                    webhookEndpoint,
                    WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT
                ),
                audioUploadEndpoint = WebhookEndpointConfig.normalizeEndpoint(
                    audioUploadEndpoint,
                    WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
                )
            ).toEntity()
        )
    }
}
