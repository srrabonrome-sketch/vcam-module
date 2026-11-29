package com.vcam.module.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.vcam.module.VCamConfig
import com.vcam.module.VCamSettings
import de.robv.android.xposed.XposedBridge
import java.util.concurrent.atomic.AtomicBoolean

class VirtualFrameFeeder(
    private val context: Context,
    private val targetSurface: Surface,
    private val settings: VCamSettings
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        workerThread = Thread({
            try {
                if (settings.mediaType == VCamConfig.MEDIA_TYPE_IMAGE) {
                    runImageLoop()
                } else {
                    runVideoLoop()
                }
            } catch (t: Throwable) {
                XposedBridge.log("VCam VirtualFrameFeeder error: ${t.message}")
            }
        }, "VCam-Feeder").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        workerThread?.interrupt()
        workerThread = null
    }

    private fun runImageLoop() {
        val pfd: ParcelFileDescriptor = VCamConfig.openMediaFd(context) ?: return
        val bitmap: Bitmap? = pfd.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor)
        }
        if (bitmap == null) return

        try {
            while (running.get() && targetSurface.isValid) {
                val canvas: Canvas = try {
                    targetSurface.lockCanvas(null)
                } catch (_: Throwable) {
                    break
                }
                try {
                    val dest = Rect(0, 0, canvas.width, canvas.height)
                    canvas.drawBitmap(bitmap, null, dest, null)
                } finally {
                    try {
                        targetSurface.unlockCanvasAndPost(canvas)
                    } catch (_: Throwable) {
                    }
                }
                Thread.sleep(33)
            }
        } catch (_: InterruptedException) {
        } finally {
            bitmap.recycle()
        }
    }

    private fun runVideoLoop() {
        val pfd = VCamConfig.openMediaFd(context) ?: return
        pfd.use { fdWrapper ->
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(fdWrapper.fileDescriptor)
                val trackIndex = selectVideoTrack(extractor)
                if (trackIndex < 0) return

                extractor.selectTrack(trackIndex)
                val format = extractor.getTrackFormat(trackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, targetSurface, null, 0)
                    start()
                }

                val bufferInfo = MediaCodec.BufferInfo()
                var startMs = System.currentTimeMillis()
                var sawInputEos = false

                while (running.get() && targetSurface.isValid) {
                    if (!sawInputEos) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inIndex) ?: continue
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                if (settings.loop) {
                                    extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                    startMs = System.currentTimeMillis()
                                    codec.queueInputBuffer(inIndex, 0, 0, 0, 0)
                                } else {
                                    codec.queueInputBuffer(
                                        inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    sawInputEos = true
                                }
                            } else {
                                codec.queueInputBuffer(
                                    inIndex, 0, sampleSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    if (outIndex >= 0) {
                        val ptsMs = bufferInfo.presentationTimeUs / 1000L
                        val elapsedMs = System.currentTimeMillis() - startMs
                        val sleepMs = ptsMs - elapsedMs
                        if (sleepMs in 1..1000) {
                            Thread.sleep(sleepMs)
                        }
                        codec.releaseOutputBuffer(outIndex, true)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            } catch (_: InterruptedException) {
            } finally {
                try {
                    codec?.stop()
                    codec?.release()
                } catch (_: Throwable) {
                }
                try {
                    extractor.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun selectVideoTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) return i
        }
        return -1
    }
}
