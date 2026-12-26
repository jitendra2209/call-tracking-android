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
        assertTrue(RecordingFileRules.isSupportedAudioType("video/3gpp", "Call recording.3ga"))
        assertTrue(RecordingFileRules.isSupportedAudioType("video/3gpp", null))
        assertTrue(RecordingFileRules.isSupportedAudioType("application/ogg; codecs=opus", "voice.ogg"))
        assertTrue(RecordingFileRules.isSupportedAudioType(null, "samsung_call.3ga"))
    }

    @Test
    fun rejectsNonAudioDocuments() {
        assertFalse(RecordingFileRules.isSupportedAudioType("application/pdf", "invoice.pdf"))
        assertFalse(RecordingFileRules.isSupportedAudioType("image/png", "photo.png"))
        assertFalse(RecordingFileRules.isSupportedAudioType("video/mp4", "movie.mp4"))
        assertFalse(RecordingFileRules.isSupportedAudioType(null, "notes.txt"))
        assertFalse(RecordingFileRules.isSupportedAudioType(null, null))
    }

    @Test
    fun resolvesMimeTypeAndBuildsSanitizedSafeFilename() {
        assertEquals("audio/mp4", RecordingFileRules.resolveMimeType(null, "call.m4a"))
        assertEquals("audio/mpeg", RecordingFileRules.resolveMimeType("audio/mpeg", "call.unknown"))
        assertEquals("audio/3gpp", RecordingFileRules.resolveMimeType("video/3gpp", "samsung.3ga"))
        assertEquals("audio/3gpp", RecordingFileRules.resolveMimeType(null, "samsung.3ga"))
        assertEquals("audio/ogg", RecordingFileRules.resolveMimeType("application/ogg; codecs=opus", "call.ogg"))

        val fileName = RecordingFileRules.buildSafeFileName(
            callEventId = "../evt/123",
            recordingId = "rec:456",
            mimeType = "audio/mp4"
        )
        assertFalse(fileName.contains("/"))
        assertFalse(fileName.contains("\\"))
        assertTrue(fileName.startsWith("rec_"))
        assertTrue(fileName.endsWith(".m4a"))

        val samsung3gpName = RecordingFileRules.buildSafeFileName(
            callEventId = "evt-2",
            recordingId = "rec-2",
            mimeType = "video/3gpp"
        )
        assertTrue(samsung3gpName.endsWith(".3gp"))
    }
}
