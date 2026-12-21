package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingFileNamingAndPayloadEncoderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val encoder = RecordingPayloadEncoder(UnconfinedTestDispatcher())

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
        assertEquals("9876543210_20261219_103025.m4a", m4aName)

        val wavName = RecordingFileNaming.generateFileName(
            phoneNumber = "9876543210",
            timestampMillis = timestampMillis,
            mimeType = "audio/wav",
            zoneId = ZoneOffset.UTC
        )
        assertEquals("9876543210_20261219_103025.wav", wavName)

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
    fun encodesGenuineM4aFileToExactBase64() = runTest {
        val file = tempFolder.newFile("sample.m4a")
        val rawBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
            0x01, 0x02, 0x03, 0x04
        )
        file.writeBytes(rawBytes)

        val result = encoder.validateAndEncode(sampleRecording(file, mimeType = "audio/mp4"))
        assertTrue(result is RecordingEncodeResult.Success)
        val success = result as RecordingEncodeResult.Success
        assertEquals("audio/mp4", success.canonicalMimeType)
        assertEquals(rawBytes.size.toLong(), success.fileSizeBytes)
        assertArrayEquals(rawBytes, Base64.getDecoder().decode(success.base64Data))
    }

    @Test
    fun encodesGenuineWavFileToExactBase64() = runTest {
        val file = tempFolder.newFile("sample.wav")
        val rawBytes = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
            0x66, 0x6D, 0x74, 0x20
        )
        file.writeBytes(rawBytes)

        val result = encoder.validateAndEncode(sampleRecording(file, mimeType = "audio/x-wav"))
        assertTrue(result is RecordingEncodeResult.Success)
        val success = result as RecordingEncodeResult.Success
        assertEquals("audio/wav", success.canonicalMimeType)
        assertArrayEquals(rawBytes, Base64.getDecoder().decode(success.base64Data))
    }

    @Test
    fun rejectsSpoofedOrUnsupportedRecordingBytes() = runTest {
        val fakeM4a = tempFolder.newFile("spoofed.m4a")
        fakeM4a.writeText("NOT_REALLY_AN_AUDIO_FILE")

        val spoofResult = encoder.validateAndEncode(sampleRecording(fakeM4a, mimeType = "audio/mp4"))
        assertTrue(spoofResult is RecordingEncodeResult.UnsupportedFormat)

        val mp3File = tempFolder.newFile("sample.mp3")
        mp3File.writeBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0, 0, 0))
        val mp3Result = encoder.validateAndEncode(sampleRecording(mp3File, mimeType = "audio/mpeg"))
        assertTrue(mp3Result is RecordingEncodeResult.UnsupportedFormat)
    }

    @Test
    fun rejectsMissingEmptyContentUriAndOversizedFiles() = runTest {
        val missing = File(tempFolder.root, "does_not_exist.m4a")
        assertTrue(
            encoder.validateAndEncode(sampleRecording(missing, "audio/mp4"))
                is RecordingEncodeResult.MissingOrInaccessible
        )

        val empty = tempFolder.newFile("empty.wav")
        assertTrue(
            encoder.validateAndEncode(sampleRecording(empty, "audio/wav"))
                is RecordingEncodeResult.MissingOrInaccessible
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
        assertTrue(encoder.validateAndEncode(contentUriRec) is RecordingEncodeResult.MissingOrInaccessible)

        val large = tempFolder.newFile("large.wav")
        val wavHeaderAndData = ByteArray(256)
        wavHeaderAndData[0] = 'R'.code.toByte()
        wavHeaderAndData[1] = 'I'.code.toByte()
        wavHeaderAndData[2] = 'F'.code.toByte()
        wavHeaderAndData[3] = 'F'.code.toByte()
        wavHeaderAndData[8] = 'W'.code.toByte()
        wavHeaderAndData[9] = 'A'.code.toByte()
        wavHeaderAndData[10] = 'V'.code.toByte()
        wavHeaderAndData[11] = 'E'.code.toByte()
        large.writeBytes(wavHeaderAndData)

        assertTrue(
            encoder.validateAndEncode(sampleRecording(large, "audio/wav"), maxAudioBytes = 100L)
                is RecordingEncodeResult.Oversized
        )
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
