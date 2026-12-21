package com.mobile.call.tracking.recording.providers

import android.content.Context
import android.os.Build
import android.telecom.TelecomManager
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.recording.CallRecordingProvider
import com.mobile.call.tracking.recording.RecordingActionResult
import com.mobile.call.tracking.recording.RecordingCapability
import com.mobile.call.tracking.recording.RecordingLookupResult
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface DialerInfoProvider {
    fun getDefaultDialerPackage(): String?
}

@Singleton
class AndroidDialerInfoProvider @Inject constructor(
    @param:ApplicationContext private val context: Context
) : DialerInfoProvider {
    override fun getDefaultDialerPackage(): String? =
        try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (_: Exception) {
            null
        }
}

/**
 * Default [CallRecordingProvider] reporting honest capability detection.
 * Public Android APIs do not expose a verifiable indication of whether the
 * default dialer supports automatic native call recording, so automatic
 * recording is reported as unavailable/unverified while manual discovery and
 * user-authorized import remain supported.
 */
@Singleton
class UnsupportedRecordingProvider @Inject constructor(
    private val dialerInfoProvider: DialerInfoProvider
) : CallRecordingProvider {

    override val providerName: String = "Device Recording Discovery (No Verified Auto API)"

    override suspend fun getCapability(): RecordingCapability {
        val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" }
        val model = Build.MODEL.orEmpty().ifBlank { "Unknown" }
        val release = Build.VERSION.RELEASE.orEmpty().ifBlank { "Unknown" }
        val apiLevel = Build.VERSION.SDK_INT
        val defaultDialer = dialerInfoProvider.getDefaultDialerPackage()

        return RecordingCapability(
            isCellularRecordingSupported = false,
            isAutomaticRecordingSupported = false,
            isManualRecordingSupported = false,
            isImportSupported = true,
            supportedCallDirections = emptySet(),
            defaultDialerPackage = defaultDialer,
            deviceManufacturer = manufacturer,
            deviceModel = model,
            androidVersion = release,
            apiLevel = apiLevel,
            automaticSupportSummary =
                "Unavailable / Cannot be verified via public Android APIs",
            limitationExplanation =
                "On $manufacturer $model (Android $release, API $apiLevel), public Android APIs " +
                    "do not verify whether the default dialer (${defaultDialer ?: "unknown"}) supports " +
                    "automatic native call recording, and third-party apps cannot access cellular voice streams. " +
                    "Record calls with your phone's dialer if available, then use Manual Scan or Folder/File Import " +
                    "to bring saved recordings into Call Tracking."
        )
    }

    override suspend fun startRecording(
        callEventId: String,
        direction: CallType
    ): RecordingActionResult =
        RecordingActionResult.Unsupported(UNSUPPORTED_REASON)

    override suspend fun stopRecording(callEventId: String): RecordingActionResult =
        RecordingActionResult.Unsupported(UNSUPPORTED_REASON)

    override suspend fun getRecordingInfo(callEventId: String): RecordingLookupResult =
        RecordingLookupResult.Unsupported(UNSUPPORTED_REASON)

    private companion object {
        const val UNSUPPORTED_REASON =
            "Call Tracking discovers dialer-saved recordings and does not record cellular audio directly."
    }
}
