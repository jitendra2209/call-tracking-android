package com.mobile.call.tracking.tracking.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.abs

data class CapturedLocation(
    val latitude: Double,
    val longitude: Double,
    val locationName: String?,
    val capturedAtMillis: Long
)

interface CallLocationProvider {
    fun hasLocationPermission(): Boolean
    fun hasFineLocationPermission(): Boolean
    fun isLocationEnabled(): Boolean
    suspend fun captureFreshLocation(callEndTimeMillis: Long): CapturedLocation?
}

/**
 * Captures a fresh device location near a recent call event using [FusedLocationProviderClient]
 * and resolves a human-readable location name via [Geocoder] when available.
 * Never fabricates coordinates, never blocks call detection, and ignores stale cached fixes.
 */
@Singleton
class AndroidCallLocationProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appSettingsRepository: AppSettingsRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CallLocationProvider {

    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    override fun hasLocationPermission(): Boolean =
        hasFineLocationPermission() || hasCoarseLocationPermission()

    override fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasCoarseLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    override fun isLocationEnabled(): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    @SuppressLint("MissingPermission")
    override suspend fun captureFreshLocation(callEndTimeMillis: Long): CapturedLocation? =
        withContext(ioDispatcher) {
            val settings = appSettingsRepository.getSettings()
            if (!settings.locationTrackingEnabled) return@withContext null
            if (!hasLocationPermission()) return@withContext null
            if (!isLocationEnabled()) return@withContext null

            val nowMillis = System.currentTimeMillis()
            // Do not attach a later location to an old historical call
            if (abs(nowMillis - callEndTimeMillis) > RECENT_CALL_WINDOW_MS) {
                return@withContext null
            }

            val priority = if (hasFineLocationPermission()) {
                Priority.PRIORITY_HIGH_ACCURACY
            } else {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            }

            val freshLocation = requestCurrentLocation(priority)
                ?: getFreshLastLocation(callEndTimeMillis)
                ?: return@withContext null

            val locationName = reverseGeocodeName(
                latitude = freshLocation.latitude,
                longitude = freshLocation.longitude
            )

            CapturedLocation(
                latitude = freshLocation.latitude,
                longitude = freshLocation.longitude,
                locationName = locationName,
                capturedAtMillis = freshLocation.time.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        }

    @SuppressLint("MissingPermission")
    private suspend fun requestCurrentLocation(priority: Int): Location? =
        withTimeoutOrNull(CURRENT_LOCATION_TIMEOUT_MS) {
            val tokenSource = CancellationTokenSource()
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { tokenSource.cancel() }
                fusedClient.getCurrentLocation(priority, tokenSource.token)
                    .addOnSuccessListener { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                    .addOnFailureListener { error ->
                        Log.w(TAG, "getCurrentLocation failed", error)
                        if (continuation.isActive) continuation.resume(null)
                    }
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun getFreshLastLocation(callEndTimeMillis: Long): Location? =
        withTimeoutOrNull(LAST_LOCATION_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                fusedClient.lastLocation
                    .addOnSuccessListener { location ->
                        val valid = location?.takeIf { isLocationFreshForCall(it, callEndTimeMillis) }
                        if (continuation.isActive) continuation.resume(valid)
                    }
                    .addOnFailureListener { error ->
                        Log.w(TAG, "lastLocation failed", error)
                        if (continuation.isActive) continuation.resume(null)
                    }
            }
        }

    private suspend fun reverseGeocodeName(latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        return withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine<Address?> { cont ->
                        geocoder.getFromLocation(latitude, longitude, 1) { addresses ->
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
                }
                LocationNameFormatter.formatAddress(address)
            } catch (e: Exception) {
                Log.w(TAG, "Geocoder unavailable or failed", e)
                null
            }
        }
    }

    companion object {
        private const val TAG = "CallLocationProvider"
        const val RECENT_CALL_WINDOW_MS = 5 * 60 * 1_000L
        const val FRESH_CACHE_MAX_AGE_MS = 2 * 60 * 1_000L
        private const val CURRENT_LOCATION_TIMEOUT_MS = 4_000L
        private const val LAST_LOCATION_TIMEOUT_MS = 1_500L
        private const val GEOCODER_TIMEOUT_MS = 3_000L

        fun isLocationFreshForCall(
            location: Location,
            callEndTimeMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Boolean = isTimestampFreshForCall(
            locationTimeMillis = location.time,
            callEndTimeMillis = callEndTimeMillis,
            nowMillis = nowMillis
        )

        fun isTimestampFreshForCall(
            locationTimeMillis: Long,
            callEndTimeMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Boolean {
            if (locationTimeMillis <= 0L) return false
            val ageMs = nowMillis - locationTimeMillis
            val deltaFromCallEnd = abs(locationTimeMillis - callEndTimeMillis)
            return ageMs in 0..FRESH_CACHE_MAX_AGE_MS && deltaFromCallEnd <= RECENT_CALL_WINDOW_MS
        }
    }
}

object LocationNameFormatter {
    fun formatAddress(address: Address?): String? {
        if (address == null) return null
        return formatParts(
            locality = address.locality,
            adminArea = address.adminArea,
            countryName = address.countryName
        )
    }

    fun formatParts(
        locality: String?,
        adminArea: String?,
        countryName: String?
    ): String? {
        val parts = listOfNotNull(
            locality?.trim()?.takeIf { it.isNotEmpty() },
            adminArea?.trim()?.takeIf { it.isNotEmpty() },
            countryName?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct()
        return parts.joinToString(", ").takeIf { it.isNotEmpty() }
    }
}
