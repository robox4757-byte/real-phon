package com.example.data.video

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Concatenates multiple MP4 clip files sequentially into a single MP4 output using Android's
 * native [MediaExtractor] and [MediaMuxer].
 */
class Mp4ClipStitcher {
    fun stitchClips(clipFiles: List<File>, outputFile: File): File {
        require(clipFiles.isNotEmpty()) { "No clip files provided for stitching." }
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        if (clipFiles.size == 1) {
            clipFiles.first().copyTo(outputFile, overwrite = true)
            return outputFile
        }

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var videoTrackIndex = -1
        var audioTrackIndex = -1
        var muxerStarted = false

        try {
            val firstExtractor = MediaExtractor()
            try {
                firstExtractor.setDataSource(clipFiles.first().absolutePath)
                for (i in 0 until firstExtractor.trackCount) {
                    val format = firstExtractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && videoTrackIndex == -1) {
                        videoTrackIndex = muxer.addTrack(format)
                    } else if (mime.startsWith("audio/") && audioTrackIndex == -1) {
                        audioTrackIndex = muxer.addTrack(format)
                    }
                }
            } finally {
                firstExtractor.release()
            }

            if (videoTrackIndex == -1 && audioTrackIndex == -1) {
                throw IllegalStateException("No supported video or audio tracks found in clips.")
            }

            muxer.start()
            muxerStarted = true

            var videoTimeOffsetUs = 0L
            var audioTimeOffsetUs = 0L
            val bufferSize = 1024 * 1024
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            for (clipFile in clipFiles) {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(clipFile.absolutePath)
                    val sourceVideoTrack = findTrackIndex(extractor, "video/")
                    val sourceAudioTrack = findTrackIndex(extractor, "audio/")

                    var maxVideoPtsInClip = 0L
                    if (sourceVideoTrack != -1 && videoTrackIndex != -1) {
                        extractor.selectTrack(sourceVideoTrack)
                        maxVideoPtsInClip = copyTrackSamples(
                            extractor = extractor,
                            muxer = muxer,
                            outputTrackIndex = videoTrackIndex,
                            timeOffsetUs = videoTimeOffsetUs,
                            buffer = buffer,
                            bufferInfo = bufferInfo
                        )
                        extractor.unselectTrack(sourceVideoTrack)
                    }

                    var maxAudioPtsInClip = 0L
                    if (sourceAudioTrack != -1 && audioTrackIndex != -1) {
                        extractor.selectTrack(sourceAudioTrack)
                        maxAudioPtsInClip = copyTrackSamples(
                            extractor = extractor,
                            muxer = muxer,
                            outputTrackIndex = audioTrackIndex,
                            timeOffsetUs = audioTimeOffsetUs,
                            buffer = buffer,
                            bufferInfo = bufferInfo
                        )
                        extractor.unselectTrack(sourceAudioTrack)
                    }

                    val clipEndOffset = maxOf(maxVideoPtsInClip, maxAudioPtsInClip) + 33_333L
                    videoTimeOffsetUs += clipEndOffset
                    audioTimeOffsetUs += clipEndOffset
                } finally {
                    extractor.release()
                }
            }
        } finally {
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }

        return outputFile
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copyTrackSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outputTrackIndex: Int,
        timeOffsetUs: Long,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ): Long {
        var maxSampleTimeUs = 0L
        while (true) {
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            val sampleTime = extractor.sampleTime
            if (sampleTime > maxSampleTimeUs) {
                maxSampleTimeUs = sampleTime
            }
            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = sampleTime + timeOffsetUs
            bufferInfo.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
        return maxSampleTimeUs
    }
}
