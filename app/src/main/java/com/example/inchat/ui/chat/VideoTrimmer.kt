package com.example.inchat.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

internal suspend fun extractVideoThumbnails(
    context: Context,
    uri: Uri,
    count: Int = 8,
): List<ImageBitmap> = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()
            ?.coerceAtLeast(0L)
            ?: 0L
        if (durationMs <= 0L) return@withContext emptyList()

        List(count) { index ->
            val timeUs = ((index + 0.5) / count * durationMs * 1000.0).toLong()
            val frame = retriever.getFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
            if (frame != null) {
                val targetW = 96
                val targetH = ((frame.height.toFloat() / frame.width.coerceAtLeast(1)) * targetW)
                    .toInt()
                    .coerceIn(48, 180)
                val scaled = Bitmap.createScaledBitmap(frame, targetW, targetH, true)
                if (scaled !== frame) frame.recycle()
                scaled.asImageBitmap()
            } else {
                null
            }
        }.filterNotNull()
    } catch (_: Exception) {
        emptyList()
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * Losslessly trims [sourceUri] to [[startMs], [endMs]] using MediaExtractor + MediaMuxer
 * (no re-encoding, fast on-device remuxing).
 */
internal suspend fun trimVideoToCache(
    context: Context,
    sourceUri: Uri,
    startMs: Long,
    endMs: Long,
): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
        val outDir = File(context.cacheDir, "camera_snaps").apply { mkdirs() }
        val outFile = File(outDir, "trim_${System.currentTimeMillis()}.mp4")

        val rotation = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, sourceUri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull()
                    ?: 0
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrDefault(0)

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(rotation)
            }

            val trackIndexMap = mutableMapOf<Int, Int>()
            val audioTrackIndices = mutableSetOf<Int>()
            var maxBufferSize = 512 * 1024
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstIndex = muxer.addTrack(format)
                    trackIndexMap[i] = dstIndex
                    if (mime.startsWith("audio/")) {
                        audioTrackIndices.add(i)
                    }
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(
                            maxBufferSize,
                            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE),
                        )
                    }
                }
            }
            check(trackIndexMap.isNotEmpty()) { "No audio or video tracks found." }

            muxer.start()
            val startUs = (startMs.coerceAtLeast(0L)) * 1000L
            val endUs = (endMs.coerceAtLeast(startMs + 500L)) * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize.coerceAtLeast(1024 * 1024))
            val bufferInfo = MediaCodec.BufferInfo()
            var basePtsUs = -1L
            var wroteSample = false

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                val srcTrack = extractor.sampleTrackIndex
                if (sampleTimeUs < startUs && srcTrack in audioTrackIndices) {
                    extractor.advance()
                    continue
                }
                val dstTrack = trackIndexMap[srcTrack]
                if (dstTrack != null) {
                    if (basePtsUs < 0L) basePtsUs = sampleTimeUs
                    bufferInfo.presentationTimeUs = (sampleTimeUs - basePtsUs).coerceAtLeast(0L)
                    bufferInfo.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else {
                        0
                    }
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                    wroteSample = true
                }
                extractor.advance()
            }

            check(wroteSample) { "No video frames found in selected range." }
            muxer.stop()
            check(outFile.exists() && outFile.length() > 0L) { "Trimmed video file is empty." }
            outFile
        } catch (t: Throwable) {
            outFile.delete()
            throw t
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
