package com.mobile.call.tracking.recording.providers

import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.recording.RecordingActionResult
import com.mobile.call.tracking.recording.RecordingLookupResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnsupportedRecordingProviderTest {

    private val provider = UnsupportedRecordingProvider(
        dialerInfoProvider = object : DialerInfoProvider {
            override fun getDefaultDialerPackage(): String = "com.android.dialer"
        }
    )

    @Test
    fun reportsAutomaticRecordingUnavailableAndImportSupported() = runTest {
        val capability = provider.getCapability()

        assertFalse(capability.isCellularRecordingSupported)
        assertFalse(capability.isAutomaticRecordingSupported)
        assertFalse(capability.isManualRecordingSupported)
        assertTrue(capability.isImportSupported)
        assertTrue(capability.supportedCallDirections.isEmpty())
        assertEquals("com.android.dialer", capability.defaultDialerPackage)
        assertTrue(capability.limitationExplanation.isNotBlank())
    }

    @Test
    fun startStopAndLookupReturnUnsupportedResults() = runTest {
        assertTrue(provider.startRecording("evt-1", CallType.INCOMING) is RecordingActionResult.Unsupported)
        assertTrue(provider.stopRecording("evt-1") is RecordingActionResult.Unsupported)
        assertTrue(provider.getRecordingInfo("evt-1") is RecordingLookupResult.Unsupported)
    }
}
