package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingFileNamingAndUploadValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validator = RecordingUploadValidator(UnconfinedTestDispatcher())

    @Test
    fun generatesExpectedRecordingFileNameForFormattedPhoneNumbers() {
        val timestampMillis = LocalDateTime.of(2026, 12, 19, 10, 30, 25)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()

        val m4aName = RecordingFileNaming.generateFileName(
            phoneNumber = "+91 98765-43210",
            timestampMillis = timestampMillis,
            mimeType = "audio/mp4",
            zoneId = ZoneOffset.UTC
        )
        assertEquals("919876543210_20261219_103025.m4a", m4aName)

        val localWithCountryCode = RecordingFileNaming.generateFileName(
            phoneNumber = "9876543210",
            timestampMillis = timestampMillis,
            mimeType = "audio/wav",
            zoneId = ZoneOffset.UTC,
            countryCode = "91"
        )
        assertEquals("919876543210_20261219_103025.wav", localWithCountryCode)

        val unknownWithSuffix = RecordingFileNaming.generateFileName(
            phoneNumber = null,
            timestampMillis = timestampMillis,
            mimeType = "audio/m4a",
            uniqueSuffix = "rec1",
            zoneId = ZoneOffset.UTC
        )
        assertEquals("unknown_20261219_103025_rec1.m4a", unknownWithSuffix)
    }

    @Test
    fun countryCodeResolverHandlesInternationalTrunkAndLocalFormats() {
        val plus91 = CountryCodeResolver.resolve("+91 98765-43210", "IN")!!
        assertEquals("91", plus91.countryCode)
        assertEquals("919876543210", plus91.internationalDigits)

        val localIndia = CountryCodeResolver.resolve("9876543210", "IN")!!
        assertEquals("91", localIndia.countryCode)
        assertEquals("919876543210", localIndia.internationalDigits)

        val trunkZero = CountryCodeResolver.resolve("09876543210", "IN")!!
        assertEquals("91", trunkZero.countryCode)
        assertEquals("919876543210", trunkZero.internationalDigits)

        val alreadyPrefixed = CountryCodeResolver.resolve("919876543210", "IN")!!
        assertEquals("91", alreadyPrefixed.countryCode)
        assertEquals("919876543210", alreadyPrefixed.internationalDigits)

        val usNumber = CountryCodeResolver.resolve("+1 (415) 555-1234", "IN")!!
        assertEquals("1", usNumber.countryCode)
        assertEquals("14155551234", usNumber.internationalDigits)
    }

    @Test
    fun validatesSupportedAudioFilesAndNormalizesMimeTypes() = runTest {
        val m4aFile = tempFolder.newFile("sample.m4a").apply {
            writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 1, 2, 3, 4))
        }
        val m4aResult = validator.validate(sampleRecording(m4aFile, mimeType = "audio/x-m4a"))
        assertTrue(m4aResult is RecordingUploadValidationResult.Valid)
        val validM4a = m4aResult as RecordingUploadValidationResult.Valid
        assertEquals("audio/mp4", validM4a.canonicalMimeType)
        assertEquals(m4aFile.length(), validM4a.fileSizeBytes)

        val mp3File = tempFolder.newFile("sample.mp3").apply {
            writeBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
        }
        val mp3Result = validator.validate(sampleRecording(mp3File, mimeType = "audio/mp3"))
        assertTrue(mp3Result is RecordingUploadValidationResult.Valid)
        assertEquals("audio/mpeg", (mp3Result as RecordingUploadValidationResult.Valid).canonicalMimeType)

        val samsung3gaFile = tempFolder.newFile("samsung_call.3ga").apply {
            writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()))
        }
        val samsungResult = validator.validate(sampleRecording(samsung3gaFile, mimeType = "video/3gpp"))
        assertTrue(samsungResult is RecordingUploadValidationResult.Valid)
        assertEquals("audio/3gpp", (samsungResult as RecordingUploadValidationResult.Valid).canonicalMimeType)

        val oggFile = tempFolder.newFile("voice.ogg").apply {
            writeBytes(byteArrayOf('O'.code.toByte(), 'g'.code.toByte(), 'g'.code.toByte(), 'S'.code.toByte()))
        }
        val oggResult = validator.validate(sampleRecording(oggFile, mimeType = "application/ogg; codecs=opus"))
        assertTrue(oggResult is RecordingUploadValidationResult.Valid)
        assertEquals("audio/ogg", (oggResult as RecordingUploadValidationResult.Valid).canonicalMimeType)
    }

    @Test
    fun rejectsUnsupportedNonAudioFiles() = runTest {
        val txtFile = tempFolder.newFile("notes.txt").apply {
            writeText("NOT_AN_AUDIO_FILE")
        }
        val result = validator.validate(sampleRecording(txtFile, mimeType = "text/plain"))
        assertTrue(result is RecordingUploadValidationResult.UnsupportedFormat)
    }

    @Test
    fun rejectsMissingEmptyContentUriAndOversizedFiles() = runTest {
        val missing = File(tempFolder.root, "does_not_exist.m4a")
        assertTrue(
            validator.validate(sampleRecording(missing, "audio/mp4"))
                is RecordingUploadValidationResult.MissingOrInaccessible
        )

        val empty = tempFolder.newFile("empty.wav")
        assertTrue(
            validator.validate(sampleRecording(empty, "audio/wav"))
                is RecordingUploadValidationResult.MissingOrInaccessible
        )

        val contentUriRec = Recording(
            recordingId = "rec-uri",
            callEventId = "evt-1",
            filePath = "content://media/external/audio/media/99",
            fileSize = 100L,
            mimeType = "audio/mp4",
            durationSeconds = 5L,
            recordingSource = RecordingSource.USER_IMPORT,
            createdAt = 1_000L
        )
        assertTrue(validator.validate(contentUriRec) is RecordingUploadValidationResult.MissingOrInaccessible)

        val large = tempFolder.newFile("large.wav").apply {
            writeBytes(ByteArray(256) { 1 })
        }
        assertTrue(
            validator.validate(sampleRecording(large, "audio/wav"), maxAudioBytes = 100L)
                is RecordingUploadValidationResult.Oversized
        )
    }

    @Test
    fun containerInspectorDistinguishesStandardM4aFromSamsung3gpAndOtherFormats() {
        val standardM4a = tempFolder.newFile("standard.m4a").apply {
            writeBytes(
                byteArrayOf(
                    0x00, 0x00, 0x00, 0x18,
                    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                    'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte()
                )
            )
        }
        assertTrue(AudioContainerInspector.isStandardM4aContainer(standardM4a))

        val mp42M4a = tempFolder.newFile("mp42.m4a").apply {
            writeBytes(
                byteArrayOf(
                    0x00, 0x00, 0x00, 0x18,
                    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                    'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte()
                )
            )
        }
        assertTrue(AudioContainerInspector.isStandardM4aContainer(mp42M4a))

        val samsung3gpInsideM4a = tempFolder.newFile("samsung.m4a").apply {
            writeBytes(
                byteArrayOf(
                    0x00, 0x00, 0x00, 0x18,
                    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                    '3'.code.toByte(), 'g'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte()
                )
            )
        }
        assertFalse(AudioContainerInspector.isStandardM4aContainer(samsung3gpInsideM4a))

        val wavFile = tempFolder.newFile("sample_wav.wav").apply {
            writeBytes("RIFF\u0024\u0000\u0000\u0000WAVE".toByteArray(Charsets.US_ASCII))
        }
        assertFalse(AudioContainerInspector.isStandardM4aContainer(wavFile))
    }

    private fun sampleRecording(file: File, mimeType: String) = Recording(
        recordingId = "rec-test",
        callEventId = "evt-1",
        filePath = file.absolutePath,
        fileSize = if (file.exists()) file.length() else 0L,
        mimeType = mimeType,
        durationSeconds = 12L,
        recordingSource = RecordingSource.USER_IMPORT,
        createdAt = 1_000L
    )
}
