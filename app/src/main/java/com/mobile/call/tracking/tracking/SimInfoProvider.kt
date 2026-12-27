package com.mobile.call.tracking.tracking

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.SimSelection
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class SimSlotInfo(
    val slotNumber: Int,
    val subscriptionId: Int,
    val iccId: String? = null,
    val displayName: String,
    val carrierName: String? = null,
    val phoneNumber: String? = null,
    val countryIso: String? = null
)

interface SimInfoProvider {
    fun getActiveSims(): List<SimSlotInfo>

    fun getPhoneAccountToSubscriptionMap(): Map<String, Int>

    fun resolveSimForCall(
        phoneAccountId: String?,
        activeSims: List<SimSlotInfo>,
        phoneAccountToSubMap: Map<String, Int>
    ): SimSlotInfo?

    fun resolveUserNumber(
        simSlot: Int?,
        activeSims: List<SimSlotInfo>,
        settings: AppSettings
    ): String?

    fun defaultCountryIso(activeSims: List<SimSlotInfo>): String
}

/**
 * Pure SIM matching and user-number resolution helper for unit testing and production use.
 */
object SimMatcher {

    fun resolveSimForCall(
        phoneAccountId: String?,
        activeSims: List<SimSlotInfo>,
        phoneAccountToSubMap: Map<String, Int>
    ): SimSlotInfo? {
        if (activeSims.isEmpty()) return null
        val trimmedId = phoneAccountId?.trim()?.takeIf { it.isNotEmpty() }

        if (trimmedId != null) {
            val mappedSubId = phoneAccountToSubMap[trimmedId]
            if (mappedSubId != null) {
                activeSims.firstOrNull { it.subscriptionId == mappedSubId }?.let { return it }
            }

            activeSims.firstOrNull { it.subscriptionId.toString() == trimmedId }?.let { return it }

            activeSims.firstOrNull { sim ->
                val icc = sim.iccId?.trim()?.takeIf { it.length >= 10 } ?: return@firstOrNull false
                trimmedId.equals(icc, ignoreCase = true) ||
                    trimmedId.startsWith(icc, ignoreCase = true) ||
                    icc.startsWith(trimmedId, ignoreCase = true)
            }?.let { return it }

            // Fallback when OEM stores 0-based SIM slot index directly in PHONE_ACCOUNT_ID.
            when (trimmedId) {
                "0" -> activeSims.firstOrNull { it.slotNumber == 1 }?.let { return it }
                "1" -> activeSims.firstOrNull { it.slotNumber == 2 }?.let { return it }
            }
        }

        return if (activeSims.size == 1) activeSims.first() else null
    }

    fun resolveUserNumber(
        simSlot: Int?,
        activeSims: List<SimSlotInfo>,
        settings: AppSettings
    ): String? {
        val sim1Num = settings.sim1CustomNumber?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeSims.firstOrNull { it.slotNumber == 1 }?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() }
        val sim2Num = settings.sim2CustomNumber?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeSims.firstOrNull { it.slotNumber == 2 }?.phoneNumber?.trim()?.takeIf { it.isNotEmpty() }

        return when (simSlot) {
            1 -> sim1Num
            2 -> sim2Num
            else -> when (settings.selectedSim) {
                SimSelection.SIM_1 -> sim1Num ?: sim2Num
                SimSelection.SIM_2 -> sim2Num ?: sim1Num
                SimSelection.BOTH -> sim1Num ?: sim2Num
            }
        }
    }
}

@Singleton
class AndroidSimInfoProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val permissionManager: CallLogPermissionManager
) : SimInfoProvider {

    @SuppressLint("MissingPermission")
    override fun getActiveSims(): List<SimSlotInfo> {
        if (!permissionManager.hasPhoneStatePermission()) return emptyList()

        return try {
            val subManager = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
            val telManager = context.getSystemService(TelephonyManager::class.java)
            val subs = subManager.activeSubscriptionInfoList.orEmpty()
                .sortedBy { it.simSlotIndex }

            subs.map { sub ->
                val slotNumber = (sub.simSlotIndex + 1).coerceAtLeast(1)
                val number = readSimPhoneNumber(subManager, telManager, sub)
                val iso = sub.countryIso?.trim()?.takeIf { it.isNotEmpty() }
                    ?: telManager?.simCountryIso?.trim()?.takeIf { it.isNotEmpty() }
                val carrier = sub.carrierName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                val label = sub.displayName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: carrier
                    ?: "SIM $slotNumber"

                SimSlotInfo(
                    slotNumber = slotNumber,
                    subscriptionId = sub.subscriptionId,
                    iccId = sub.iccId?.trim()?.takeIf { it.isNotEmpty() },
                    displayName = label,
                    carrierName = carrier,
                    phoneNumber = number,
                    countryIso = iso
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing permission to query active SIMs", e)
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed querying active SIM subscriptions", e)
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    override fun getPhoneAccountToSubscriptionMap(): Map<String, Int> {
        if (!permissionManager.hasPhoneStatePermission()) return emptyMap()

        return try {
            val telecomManager = context.getSystemService(TelecomManager::class.java) ?: return emptyMap()
            val telManager = context.getSystemService(TelephonyManager::class.java)
            val result = mutableMapOf<String, Int>()
            for (handle in telecomManager.callCapablePhoneAccounts) {
                val id = handle.id?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && telManager != null) {
                    val subId = telManager.getSubscriptionId(handle)
                    if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                        result[id] = subId
                    }
                }
            }
            result
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing permission to inspect Telecom PhoneAccounts", e)
            emptyMap()
        } catch (e: Exception) {
            Log.w(TAG, "Failed mapping Telecom PhoneAccounts", e)
            emptyMap()
        }
    }

    override fun resolveSimForCall(
        phoneAccountId: String?,
        activeSims: List<SimSlotInfo>,
        phoneAccountToSubMap: Map<String, Int>
    ): SimSlotInfo? = SimMatcher.resolveSimForCall(phoneAccountId, activeSims, phoneAccountToSubMap)

    override fun resolveUserNumber(
        simSlot: Int?,
        activeSims: List<SimSlotInfo>,
        settings: AppSettings
    ): String? = SimMatcher.resolveUserNumber(simSlot, activeSims, settings)

    override fun defaultCountryIso(activeSims: List<SimSlotInfo>): String {
        val simIso = activeSims.firstNotNullOfOrNull { it.countryIso?.takeIf(String::isNotBlank) }
        if (simIso != null) return simIso.uppercase(Locale.US)

        val networkIso = try {
            context.getSystemService(TelephonyManager::class.java)
                ?.networkCountryIso
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
        return (networkIso ?: Locale.getDefault().country).ifBlank { "IN" }.uppercase(Locale.US)
    }

    @SuppressLint("MissingPermission")
    private fun readSimPhoneNumber(
        subManager: SubscriptionManager,
        telManager: TelephonyManager?,
        sub: SubscriptionInfo
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val api33Number = subManager.getPhoneNumber(sub.subscriptionId)
                    .trim()
                    .takeIf { it.isNotEmpty() }
                if (api33Number != null) return api33Number
            } catch (_: SecurityException) {
                // Fall back to SubscriptionInfo.number / TelephonyManager
            } catch (_: Exception) {
                // Ignore OEM exceptions
            }
        }

        try {
            @Suppress("DEPRECATION")
            val subNumber = sub.number?.trim()?.takeIf { it.isNotEmpty() }
            if (subNumber != null) return subNumber
        } catch (_: SecurityException) {
            // Ignore
        }

        if (permissionManager.hasPhoneNumbersPermission() || permissionManager.hasPhoneStatePermission()) {
            try {
                val slotTel = telManager?.createForSubscriptionId(sub.subscriptionId)
                @Suppress("DEPRECATION")
                val line1 = slotTel?.line1Number?.trim()?.takeIf { it.isNotEmpty() }
                if (line1 != null) return line1
            } catch (_: SecurityException) {
                // Ignore
            } catch (_: Exception) {
                // Ignore
            }
        }
        return null
    }

    private companion object {
        const val TAG = "AndroidSimInfoProvider"
    }
}
