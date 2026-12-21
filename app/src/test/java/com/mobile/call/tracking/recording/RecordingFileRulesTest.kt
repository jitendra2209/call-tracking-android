package com.mobile.call.tracking.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingFileRulesTest {

    @Test
    fun acceptsAudioMimeTypesAndKnownAudioExtensions() {
        assertTrue(RecordingFileRules.isSupportedAudioType("audio/mp4", "call.bin"))
        assertTrue(RecordingFileRules.isSupportedAudioType("audio/mpeg", null))
        assertTrue(RecordingFileRules.isSupportedAudioType("application/octet-stream", "voice_note.m4a"))
        assertTrue(RecordingFileRules.isSupportedAudioType(null, "recording.amr"))
    }

    @Test
    fun rejectsNonAudioDocuments() {
        assertFalse(RecordingFileRules.isSupportedAudioType("application/pdf", "invoice.pdf"))
        assertFalse(RecordingFileRules.isSupportedAudioType("image/png", "photo.png"))
        assertFalse(RecordingFileRules.isSupportedAudioType(null, "notes.txt"))
        assertFalse(RecordingFileRules.isSupportedAudioType(null, null))
    }

    @Test
    fun resolvesMimeTypeAndBuildsSanitizedSafeFilename() {
        assertEquals("audio/mp4", RecordingFileRules.resolveMimeType(null, "call.m4a"))
        assertEquals("audio/mpeg", RecordingFileRules.resolveMimeType("audio/mpeg", "call.unknown"))

        val fileName = RecordingFileRules.buildSafeFileName(
            callEventId = "../evt/123",
            recordingId = "rec:456",
            mimeType = "audio/mp4"
        )
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains("\\"))
        assertTrue(fileName.startsWith("rec_"))
        assertTrue(fileName.endsWith(".m4a"))
    }
}
