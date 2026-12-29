package com.mobile.call.tracking.data.local.mapper

import com.mobile.call.tracking.data.local.entity.AppSettingsEntity
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.CallLogWithRecordings
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.CallWithRecordings
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.model.SyncStatus

fun CallLogEntity.toDomain(): CallLog = CallLog(
    id = id,
    eventId = eventId,
    systemCallLogId = systemCallLogId,
    phoneNumber = phoneNumber,
    contactName = contactName,
    callType = CallType.fromStorageValue(callType),
    callStatus = CallStatus.fromStorageValue(callStatus),
    callTimestamp = callTimestamp,
    durationSeconds = durationSeconds,
    recordingStatus = RecordingStatus.fromStorageValue(recordingStatus),
    createdAt = createdAt,
    synced = synced,
    syncStatus = SyncStatus.fromStorageValue(syncStatus),
    lastSyncAttempt = lastSyncAttempt,
    syncError = syncError,
    latitude = latitude,
    longitude = longitude,
    locationName = locationName,
    locationCapturedAt = locationCapturedAt,
    recordingAvailable = recordingAvailable,
    recordingReference = recordingReference,
    countryCode = countryCode,
    userNumber = userNumber,
    simSlot = simSlot
)

fun CallLog.toEntity(): CallLogEntity = CallLogEntity(
    id = id,
    eventId = eventId,
    systemCallLogId = systemCallLogId,
    phoneNumber = phoneNumber,
    contactName = contactName,
    callType = callType.name,
    callStatus = callStatus.name,
    callTimestamp = callTimestamp,
    durationSeconds = durationSeconds,
    recordingStatus = recordingStatus.name,
    createdAt = createdAt,
    synced = synced,
    syncStatus = syncStatus.name,
    lastSyncAttempt = lastSyncAttempt,
    syncError = syncError,
    latitude = latitude,
    longitude = longitude,
    locationName = locationName,
    locationCapturedAt = locationCapturedAt,
    recordingAvailable = recordingAvailable,
    recordingReference = recordingReference,
    countryCode = countryCode,
    userNumber = userNumber,
    simSlot = simSlot
)

fun RecordingEntity.toDomain(): Recording = Recording(
    id = id,
    recordingId = recordingId,
    callEventId = callEventId,
    filePath = filePath,
    fileSize = fileSize,
    mimeType = mimeType,
    durationSeconds = durationSeconds,
    recordingSource = RecordingSource.fromStorageValue(recordingSource),
    displayName = displayName,
    sourceIdentifier = sourceIdentifier,
    createdAt = createdAt,
    recordingSynced = recordingSynced,
    recordingSyncStatus = SyncStatus.fromStorageValue(recordingSyncStatus),
    recordingSyncError = recordingSyncError,
    recordingFileName = recordingFileName
)

fun Recording.toEntity(): RecordingEntity = RecordingEntity(
    id = id,
    recordingId = recordingId,
    callEventId = callEventId,
    filePath = filePath,
    fileSize = fileSize,
    mimeType = mimeType,
    durationSeconds = durationSeconds,
    recordingSource = recordingSource.name,
    displayName = displayName,
    sourceIdentifier = sourceIdentifier,
    createdAt = createdAt,
    recordingSynced = recordingSynced,
    recordingSyncStatus = recordingSyncStatus.name,
    recordingSyncError = recordingSyncError,
    recordingFileName = recordingFileName
)

fun CallLogWithRecordings.toDomain(): CallWithRecordings = CallWithRecordings(
    callLog = callLog.toDomain(),
    recordings = recordings.map { it.toDomain() }
)

fun AppSettingsEntity.toDomain(): AppSettings = AppSettings(
    id = id,
    recordingMode = RecordingMode.fromStorageValue(recordingMode),
    recordingUploadEnabled = recordingUploadEnabled,
    autoTrackingEnabled = autoTrackingEnabled,
    locationTrackingEnabled = locationTrackingEnabled,
    selectedSim = SimSelection.fromStorageValue(selectedSim),
    simSelectionPrompted = simSelectionPrompted,
    sim1CustomNumber = sim1CustomNumber,
    sim2CustomNumber = sim2CustomNumber,
    apiBaseUrl = apiBaseUrl,
    apiEndpoint = apiEndpoint,
    audioUploadEndpoint = audioUploadEndpoint
)

fun AppSettings.toEntity(): AppSettingsEntity = AppSettingsEntity(
    id = AppSettingsEntity.SINGLETON_ID,
    recordingMode = recordingMode.name,
    recordingUploadEnabled = recordingUploadEnabled,
    autoTrackingEnabled = autoTrackingEnabled,
    locationTrackingEnabled = locationTrackingEnabled,
    selectedSim = selectedSim.name,
    simSelectionPrompted = simSelectionPrompted,
    sim1CustomNumber = sim1CustomNumber,
    sim2CustomNumber = sim2CustomNumber,
    apiBaseUrl = apiBaseUrl,
    apiEndpoint = apiEndpoint,
    audioUploadEndpoint = audioUploadEndpoint
)
