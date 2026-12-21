package com.mobile.call.tracking.recording

import android.content.Context
import android.net.Uri
import android.util.Log
import com.mobile.call.tracking.domain.model.Recording
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks whether a persisted [Recording] references an accessible, non-empty
 * local audio file or content URI before exposing a playback action in UI.
 */
interface RecordingFileValidator {
    fun hasValidPlayableFile(recording: Recording): Boolean
}

@Singleton
class AndroidRecordingFileValidator @Inject constructor(
    @param:ApplicationContext private val context: Context
) : RecordingFileValidator {

    override fun hasValidPlayableFile(recording: Recording): Boolean {
        val path = recording.filePath.trim()
        if (path.isEmpty()) return false

        return if (path.startsWith("content://", ignoreCase = true)) {
            hasAccessibleContentUri(path)
        } else {
            val file = File(path)
            file.exists() && file.isFile && file.canRead() && file.length() > 0L
        }
    }

    private fun hasAccessibleContentUri(uriString: String): Boolean =
        try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                descriptor.length != 0L
            } ?: false
        } catch (e: SecurityException) {
            Log.w(TAG, "No read access for recording URI: $uriString", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open recording URI: $uriString", e)
            false
        }

    private companion object {
        const val TAG = "RecordingValidator"
    }
}
