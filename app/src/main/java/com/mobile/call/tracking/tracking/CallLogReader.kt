package com.mobile.call.tracking.tracking

import android.content.Context
import android.provider.CallLog as AndroidCallLog
import android.util.Log
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.recording.CountryCodeResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * Result of reading call metadata from Android's system call log provider.
 */
sealed interface CallLogReadResult {
    data class Success(val calls: List<CallLog>) : CallLogReadResult
    data object PermissionDenied : CallLogReadResult
    data class Error(val message: String, val throwable: Throwable? = null) : CallLogReadResult
}

/**
 * Contract for reading cellular call metadata from Android's call log.
 */
interface CallLogReader {
    suspend fun readRecentCalls(limit: Int = DEFAULT_READ_LIMIT): CallLogReadResult

    suspend fun readCallsSince(
        sinceTimestampMillis: Long,
        limit: Int = DEFAULT_READ_LIMIT
    ): CallLogReadResult

    companion object {
        const val DEFAULT_READ_LIMIT = 100
    }
}

/**
 * Production [CallLogReader] querying [AndroidCallLog.Calls.CONTENT_URI] on [ioDispatcher]
 * with explicit permission verification and [SecurityException] handling.
 */
class AndroidCallLogReader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val permissionManager: CallLogPermissionManager,
    private val simInfoProvider: SimInfoProvider,
    private val appSettingsRepository: AppSettingsRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CallLogReader {

    override suspend fun readRecentCalls(limit: Int): CallLogReadResult =
        queryCallLog(sinceTimestampMillis = null, limit = limit)

    override suspend fun readCallsSince(
        sinceTimestampMillis: Long,
        limit: Int
    ): CallLogReadResult =
        queryCallLog(sinceTimestampMillis = sinceTimestampMillis, limit = limit)

    private suspend fun queryCallLog(
        sinceTimestampMillis: Long?,
        limit: Int
    ): CallLogReadResult {
        require(limit > 0) { "limit must be positive, was $limit" }

        return withContext(ioDispatcher) {
            if (!permissionManager.refreshPermissionStatus()) {
                return@withContext CallLogReadResult.PermissionDenied
            }

            val selection = if (sinceTimestampMillis != null) {
                "${AndroidCallLog.Calls.DATE} >= ?"
            } else {
                null
            }
            val selectionArgs = if (sinceTimestampMillis != null) {
                arrayOf(sinceTimestampMillis.toString())
            } else {
                null
            }

            try {
                val activeSims = simInfoProvider.getActiveSims()
                val phoneAccountMap = simInfoProvider.getPhoneAccountToSubscriptionMap()
                val settings = appSettingsRepository.getSettings()
                val defaultIso = simInfoProvider.defaultCountryIso(activeSims)

                val results = mutableListOf<CallLog>()
                val nowMillis = System.currentTimeMillis()
                context.contentResolver.query(
                    AndroidCallLog.Calls.CONTENT_URI,
                    PROJECTION,
                    selection,
                    selectionArgs,
                    "${AndroidCallLog.Calls.DATE} DESC"
                )?.use { cursor ->
                    val idIndex = cursor.getColumnIndex(AndroidCallLog.Calls._ID)
                    val numberIndex = cursor.getColumnIndex(AndroidCallLog.Calls.NUMBER)
                    val nameIndex = cursor.getColumnIndex(AndroidCallLog.Calls.CACHED_NAME)
                    val typeIndex = cursor.getColumnIndex(AndroidCallLog.Calls.TYPE)
                    val dateIndex = cursor.getColumnIndex(AndroidCallLog.Calls.DATE)
                    val durationIndex = cursor.getColumnIndex(AndroidCallLog.Calls.DURATION)
                    val accountIdIndex = cursor.getColumnIndex(AndroidCallLog.Calls.PHONE_ACCOUNT_ID)
                    val countryIsoIndex = cursor.getColumnIndex(AndroidCallLog.Calls.COUNTRY_ISO)

                    while (cursor.moveToNext() && results.size < limit) {
                        val systemId = if (idIndex >= 0) cursor.getString(idIndex) else null
                        val number = if (numberIndex >= 0) cursor.getString(numberIndex) else null
                        val cachedName = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                        val systemType = if (typeIndex >= 0) cursor.getInt(typeIndex) else -1
                        val timestamp = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                        val duration = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L
                        val phoneAccountId = if (accountIdIndex >= 0) cursor.getString(accountIdIndex) else null
                        val rawCountryIso = if (countryIsoIndex >= 0) cursor.getString(countryIsoIndex) else null

                        val matchedSim = simInfoProvider.resolveSimForCall(
                            phoneAccountId = phoneAccountId,
                            activeSims = activeSims,
                            phoneAccountToSubMap = phoneAccountMap
                        )
                        val simSlot = matchedSim?.slotNumber
                            ?: if (activeSims.size == 1) activeSims.first().slotNumber else null
                        val userNumber = simInfoProvider.resolveUserNumber(simSlot, activeSims, settings)
                        val isoHint = rawCountryIso?.trim()?.takeIf { it.isNotEmpty() }
                            ?: matchedSim?.countryIso
                            ?: defaultIso
                        val countryCode = CountryCodeResolver.resolve(number, isoHint)?.countryCode
                            ?: CountryCodeResolver.resolveDefaultCountryCode(isoHint)

                        results.add(
                            CallLogCursorMapper.toDomain(
                                systemCallLogId = systemId,
                                rawPhoneNumber = number,
                                rawContactName = cachedName,
                                systemCallType = systemType,
                                callTimestamp = timestamp,
                                durationSeconds = duration,
                                createdAt = nowMillis,
                                countryCode = countryCode,
                                userNumber = userNumber,
                                simSlot = simSlot
                            )
                        )
                    }
                }
                CallLogReadResult.Success(results)
            } catch (e: SecurityException) {
                Log.w(TAG, "READ_CALL_LOG permission denied while querying call log", e)
                permissionManager.refreshPermissionStatus()
                CallLogReadResult.PermissionDenied
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read system call log", e)
                CallLogReadResult.Error(
                    message = e.message ?: "Unable to read system call log.",
                    throwable = e
                )
            }
        }
    }

    private companion object {
        const val TAG = "AndroidCallLogReader"

        val PROJECTION = arrayOf(
            AndroidCallLog.Calls._ID,
            AndroidCallLog.Calls.NUMBER,
            AndroidCallLog.Calls.CACHED_NAME,
            AndroidCallLog.Calls.TYPE,
            AndroidCallLog.Calls.DATE,
            AndroidCallLog.Calls.DURATION,
            AndroidCallLog.Calls.PHONE_ACCOUNT_ID,
            AndroidCallLog.Calls.COUNTRY_ISO
        )
    }
}

/**
 * Pure mapper converting raw Android CallLog columns into domain [CallLog] instances.
 */
object CallLogCursorMapper {

    fun toDomain(
        systemCallLogId: String?,
        rawPhoneNumber: String?,
        rawContactName: String?,
        systemCallType: Int,
        callTimestamp: Long,
        durationSeconds: Long,
        createdAt: Long,
        eventId: String = UUID.randomUUID().toString(),
        countryCode: String? = null,
        userNumber: String? = null,
        simSlot: Int? = null
    ): CallLog {
        val (callType, callStatus) = mapSystemCallType(systemCallType)
        return CallLog(
            eventId = eventId,
            systemCallLogId = systemCallLogId?.trim()?.takeIf { it.isNotEmpty() },
            phoneNumber = rawPhoneNumber?.trim()?.takeIf { it.isNotEmpty() },
            contactName = rawContactName?.trim()?.takeIf { it.isNotEmpty() },
            callType = callType,
            callStatus = callStatus,
            callTimestamp = callTimestamp.coerceAtLeast(0L),
            durationSeconds = durationSeconds.coerceAtLeast(0L),
            recordingStatus = RecordingStatus.NONE,
            createdAt = createdAt,
            countryCode = countryCode?.trim()?.takeIf { it.isNotEmpty() },
            userNumber = userNumber?.trim()?.takeIf { it.isNotEmpty() },
            simSlot = simSlot
        )
    }

    fun mapSystemCallType(systemCallType: Int): Pair<CallType, CallStatus> =
        when (systemCallType) {
            AndroidCallLog.Calls.INCOMING_TYPE -> CallType.INCOMING to CallStatus.COMPLETED
            AndroidCallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING to CallStatus.COMPLETED
            AndroidCallLog.Calls.MISSED_TYPE -> CallType.MISSED to CallStatus.MISSED
            AndroidCallLog.Calls.REJECTED_TYPE -> CallType.REJECTED to CallStatus.REJECTED
            else -> CallType.UNKNOWN to CallStatus.UNKNOWN
        }
}
