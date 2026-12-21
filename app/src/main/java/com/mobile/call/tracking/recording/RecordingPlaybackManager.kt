package com.mobile.call.tracking.recording

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mobile.call.tracking.core.di.MainDispatcher
import com.mobile.call.tracking.domain.model.Recording
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class RecordingPlaybackState(
    val activeRecordingId: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
)

/**
 * Media3 ExoPlayer-backed audio playback controller supporting play, pause,
 * seek, duration tracking, and error reporting for local recordings.
 */
class RecordingPlaybackManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val fileValidator: RecordingFileValidator,
    @param:MainDispatcher private val mainDispatcher: CoroutineDispatcher
) {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private var player: ExoPlayer? = null
    private var progressJob: Job? = null

    private val _playbackState = MutableStateFlow(RecordingPlaybackState())
    val playbackState: StateFlow<RecordingPlaybackState> = _playbackState.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playbackState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressPolling()
            } else {
                stopProgressPolling()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val activePlayer = player ?: return
            val duration = activePlayer.duration.takeIf { it > 0L } ?: _playbackState.value.durationMs
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _playbackState.update {
                        it.copy(isBuffering = true, durationMs = duration)
                    }
                }

                Player.STATE_READY -> {
                    _playbackState.update {
                        it.copy(
                            isBuffering = false,
                            durationMs = duration,
                            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
                        )
                    }
                }

                Player.STATE_ENDED -> {
                    stopProgressPolling()
                    activePlayer.seekTo(0L)
                    activePlayer.pause()
                    _playbackState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = 0L,
                            durationMs = duration
                        )
                    }
                }

                Player.STATE_IDLE -> {
                    _playbackState.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e(TAG, "ExoPlayer playback error", error)
            stopProgressPolling()
            _playbackState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = error.localizedMessage ?: "Unable to play this audio file."
                )
            }
        }
    }

    fun togglePlayPause(recording: Recording) {
        val state = _playbackState.value
        val activePlayer = player
        if (state.activeRecordingId == recording.recordingId && activePlayer != null && state.errorMessage == null) {
            if (activePlayer.isPlaying) {
                activePlayer.pause()
            } else {
                activePlayer.play()
            }
            return
        }
        play(recording)
    }

    fun play(recording: Recording) {
        if (!fileValidator.hasValidPlayableFile(recording)) {
            _playbackState.update {
                RecordingPlaybackState(
                    activeRecordingId = recording.recordingId,
                    errorMessage = "Recording file is missing or inaccessible."
                )
            }
            return
        }

        val uri = if (recording.filePath.startsWith("content://", ignoreCase = true)) {
            Uri.parse(recording.filePath)
        } else {
            Uri.fromFile(File(recording.filePath))
        }

        val exoPlayer = ensurePlayer()
        val fallbackDurationMs = (recording.durationSeconds * 1_000L).coerceAtLeast(0L)
        _playbackState.value = RecordingPlaybackState(
            activeRecordingId = recording.recordingId,
            isBuffering = true,
            durationMs = fallbackDurationMs,
            errorMessage = null
        )

        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(positionMs: Long) {
        val activePlayer = player ?: return
        val clamped = positionMs.coerceIn(0L, _playbackState.value.durationMs.coerceAtLeast(0L))
        activePlayer.seekTo(clamped)
        _playbackState.update { it.copy(currentPositionMs = clamped) }
    }

    fun stopIfPlaying(recordingId: String) {
        if (_playbackState.value.activeRecordingId == recordingId) {
            stop()
        }
    }

    fun stop() {
        stopProgressPolling()
        player?.stop()
        player?.clearMediaItems()
        _playbackState.value = RecordingPlaybackState()
    }

    fun release() {
        stopProgressPolling()
        player?.removeListener(playerListener)
        player?.release()
        player = null
        scope.cancel()
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        return ExoPlayer.Builder(context).build().also { created ->
            created.addListener(playerListener)
            player = created
        }
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val activePlayer = player
                if (activePlayer != null) {
                    val duration = activePlayer.duration.takeIf { it > 0L }
                        ?: _playbackState.value.durationMs
                    _playbackState.update {
                        it.copy(
                            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L),
                            durationMs = duration
                        )
                    }
                }
                delay(PROGRESS_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    private companion object {
        const val TAG = "RecordingPlaybackMgr"
        const val PROGRESS_POLL_INTERVAL_MS = 250L
    }
}
