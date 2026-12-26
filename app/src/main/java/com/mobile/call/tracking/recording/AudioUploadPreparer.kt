package com.mobile.call.tracking.recording

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.mobile.call.tracking.core.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.inject.Inject
import javax.inject.Singleton

data class PreparedUploadAudio(
    val file: File,
    val mimeType: String,
    val isTemporary: Boolean
)

/**
 * Prepares local audio recordings for upload as a compact, universally supported
 * `.m4a` (`audio/mp4`) file without modifying the user's stored copy.
 */
fun interface AudioUploadPreparer {
    suspend fun prepareForUpload(
        sourceFile: File,
        canonicalMimeType: String
    ): PreparedUploadAudio
}

/**
 * Inspects audio container magic bytes to distinguish standard MP4/M4A containers
 * from 3GPP (`ftyp3gp...`) or other audio formats that need remuxing/transcoding.
 */
object AudioContainerInspector {

    private val STANDARD_M4A_BRANDS = setOf(
        "M4A ",
        "M4B ",
        "mp42",
        "mp41",
        "isom",
        "iso2"
    )

    fun isStandardM4aContainer(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 12L) return false
        return try {
            val header = ByteArray(12)
            RandomAccessFile(file, "r").use { raf ->
                val read = raf.read(header)
                if (read < 12) return false
            }
            val boxType = String(header, 4, 4, Charsets.US_ASCII)
            val brand = String(header, 8, 4, Charsets.US_ASCII)
            boxType == "ftyp" && brand in STANDARD_M4A_BRANDS
        } catch (_: Exception) {
            false
        }
    }
}

@Singleton
class AndroidAudioUploadPreparer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : AudioUploadPreparer {

    override suspend fun prepareForUpload(
        sourceFile: File,
        canonicalMimeType: String
    ): PreparedUploadAudio = withContext(ioDispatcher) {
        if (AudioContainerInspector.isStandardM4aContainer(sourceFile)) {
            return@withContext PreparedUploadAudio(
                file = sourceFile,
                mimeType = "audio/mp4",
                isTemporary = false
            )
        }

        val tempDir = File(context.cacheDir, UPLOAD_TEMP_DIR).apply {
            if (!exists()) mkdirs()
        }
        val tempOutput = File.createTempFile("upload_", ".m4a", tempDir)

        try {
            if (tryRemuxAacToM4a(sourceFile, tempOutput)) {
                return@withContext PreparedUploadAudio(
                    file = tempOutput,
                    mimeType = "audio/mp4",
                    isTemporary = true
                )
            }

            tempOutput.delete()
            if (tryTranscodeToM4a(sourceFile, tempOutput)) {
                return@withContext PreparedUploadAudio(
                    file = tempOutput,
                    mimeType = "audio/mp4",
                    isTemporary = true
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to normalize ${sourceFile.name} to M4A; using original file", e)
        }

        tempOutput.delete()
        PreparedUploadAudio(
            file = sourceFile,
            mimeType = canonicalMimeType,
            isTemporary = false
        )
    }

    /**
     * Fast path for AAC-encoded 3GP/3GA/ADTS files (including Samsung `.m4a` files
     * whose container header is `ftyp3gp`): copies compressed AAC frames into a clean
     * MP4/M4A container without re-encoding.
     */
    private fun tryRemuxAacToM4a(sourceFile: File, outputFile: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            val trackIndex = findAudioTrackIndex(extractor) ?: return false
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
            if (mime != MediaFormat.MIMETYPE_AUDIO_AAC) return false

            extractor.selectTrack(trackIndex)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxerTrack = muxer.addTrack(format)
            muxer.start()

            val maxInput = format.getIntOrDefault(MediaFormat.KEY_MAX_INPUT_SIZE, DEFAULT_BUFFER_BYTES)
                .coerceAtLeast(DEFAULT_BUFFER_BYTES)
            val buffer = ByteBuffer.allocate(maxInput)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastPtsUs = -1L

            while (true) {
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTime = extractor.sampleTime.coerceAtLeast(0L)
                val safePts = if (sampleTime <= lastPtsUs) lastPtsUs + 1L else sampleTime
                lastPtsUs = safePts

                bufferInfo.set(0, sampleSize, safePts, extractor.sampleFlags)
                muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                extractor.advance()
            }

            muxer.stop()
            muxer.release()
            muxer = null
            outputFile.exists() && outputFile.length() > 0L
        } catch (e: Exception) {
            Log.w(TAG, "Fast M4A remux failed for ${sourceFile.name}", e)
            false
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
            try {
                extractor.release()
            } catch (_: Exception) {
                // Ignore cleanup errors
            }
        }
    }

    /**
     * Decodes any Android-supported audio track (AMR, AMR-WB, MP3, WAV, OGG, Opus,
     * FLAC, etc.) to PCM and encodes it as compact AAC-LC inside a `.m4a` container.
     */
    private fun tryTranscodeToM4a(sourceFile: File, outputFile: File): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            val trackIndex = findAudioTrackIndex(extractor) ?: return false
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val fallbackSampleRate = inputFormat.getIntOrDefault(MediaFormat.KEY_SAMPLE_RATE, 16_000)
            val fallbackChannels = inputFormat.getIntOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)

            extractor.selectTrack(trackIndex)
            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var activeEncoder: MediaCodec? = null
            var muxerTrackIndex = -1
            var muxerStarted = false
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var sampleRate = fallbackSampleRate
            var channelCount = fallbackChannels
            var totalSamplesEncoded = 0L
            var pendingPcm: ByteArray? = null
            var pendingPcmOffset = 0
            var pendingDecoderEos = false
            var sentEncoderEos = false
            var lastMuxedPtsUs = -1L

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            while (!encoderDone) {
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                if (!decoderDone && pendingPcm == null) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            sampleRate = outFmt.getIntOrDefault(MediaFormat.KEY_SAMPLE_RATE, fallbackSampleRate)
                            channelCount = outFmt.getIntOrDefault(MediaFormat.KEY_CHANNEL_COUNT, fallbackChannels)
                            if (activeEncoder == null) {
                                activeEncoder = createAndStartAacEncoder(sampleRate, channelCount)
                                encoder = activeEncoder
                            }
                        }

                        outIdx >= 0 -> {
                            if (activeEncoder == null) {
                                activeEncoder = createAndStartAacEncoder(sampleRate, channelCount)
                                encoder = activeEncoder
                            }
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && decInfo.size > 0) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                pendingPcm = ByteArray(decInfo.size).also { outBuf.get(it) }
                                pendingPcmOffset = 0
                            }
                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                pendingDecoderEos = true
                                decoderDone = true
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                        }
                    }
                }

                val enc = activeEncoder ?: continue

                if (pendingPcm != null || (pendingDecoderEos && !sentEncoderEos)) {
                    val encInIdx = enc.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (encInIdx >= 0) {
                        val encInBuf = enc.getInputBuffer(encInIdx)
                        if (encInBuf != null) {
                            encInBuf.clear()
                            val pcm = pendingPcm
                            if (pcm != null) {
                                val remaining = pcm.size - pendingPcmOffset
                                val chunkSize = minOf(remaining, encInBuf.remaining())
                                encInBuf.put(pcm, pendingPcmOffset, chunkSize)
                                val ptsUs = (totalSamplesEncoded * 1_000_000L) / sampleRate.coerceAtLeast(8_000)
                                val bytesPerFrame = (channelCount.coerceAtLeast(1) * 2)
                                totalSamplesEncoded += (chunkSize / bytesPerFrame).toLong()
                                pendingPcmOffset += chunkSize

                                val finishedChunk = pendingPcmOffset >= pcm.size
                                if (finishedChunk) {
                                    pendingPcm = null
                                }
                                val flags = if (finishedChunk && pendingDecoderEos) {
                                    sentEncoderEos = true
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                } else {
                                    0
                                }
                                enc.queueInputBuffer(encInIdx, 0, chunkSize, ptsUs, flags)
                            } else {
                                val ptsUs = (totalSamplesEncoded * 1_000_000L) / sampleRate.coerceAtLeast(8_000)
                                enc.queueInputBuffer(encInIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sentEncoderEos = true
                            }
                        }
                    }
                }

                var drainingEncoder = true
                while (drainingEncoder) {
                    val encOutIdx = enc.dequeueOutputBuffer(encInfo, CODEC_TIMEOUT_US)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrackIndex = muxer.addTrack(enc.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }

                        encOutIdx >= 0 -> {
                            val encOutBuf = enc.getOutputBuffer(encOutIdx)
                            val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isConfig && encInfo.size > 0 && muxerStarted && encOutBuf != null) {
                                encOutBuf.position(encInfo.offset)
                                encOutBuf.limit(encInfo.offset + encInfo.size)
                                if (encInfo.presentationTimeUs <= lastMuxedPtsUs) {
                                    encInfo.presentationTimeUs = lastMuxedPtsUs + 1L
                                }
                                lastMuxedPtsUs = encInfo.presentationTimeUs
                                muxer.writeSampleData(muxerTrackIndex, encOutBuf, encInfo)
                            }
                            enc.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                drainingEncoder = false
                            }
                        }

                        else -> drainingEncoder = false
                    }
                }
            }

            if (muxerStarted) {
                muxer.stop()
            }
            muxerStarted && outputFile.exists() && outputFile.length() > 0L
        } catch (e: Exception) {
            Log.w(TAG, "M4A transcode failed for ${sourceFile.name}", e)
            false
        } finally {
            safeRelease { decoder?.stop() }
            safeRelease { decoder?.release() }
            safeRelease { encoder?.stop() }
            safeRelease { encoder?.release() }
            safeRelease { muxer?.release() }
            safeRelease { extractor.release() }
        }
    }

    private fun createAndStartAacEncoder(sampleRate: Int, channelCount: Int): MediaCodec {
        val safeChannels = channelCount.coerceIn(1, 2)
        val safeSampleRate = sampleRate.coerceIn(8_000, 48_000)
        val bitRate = if (safeChannels == 1 && safeSampleRate <= 16_000) 32_000 else 48_000 * safeChannels
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            safeSampleRate,
            safeChannels
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, DEFAULT_BUFFER_BYTES)
        }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) {
                return i
            }
        }
        return null
    }

    private fun MediaFormat.getIntOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default

    private inline fun safeRelease(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // Ignore cleanup errors
        }
    }

    private companion object {
        const val TAG = "AudioUploadPreparer"
        const val UPLOAD_TEMP_DIR = "upload_tmp"
        const val DEFAULT_BUFFER_BYTES = 64 * 1024
        const val CODEC_TIMEOUT_US = 10_000L
    }
}
