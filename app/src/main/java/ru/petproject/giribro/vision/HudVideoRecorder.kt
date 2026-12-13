package ru.petproject.giribro.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import ru.petproject.giribro.logging.AppLog
import java.util.ArrayDeque
import kotlin.math.max

/**
 * Пишет MP4 из кадров анализа (камера + HUD), без скелета.
 * Видео получается зеркальным, со счётом и временем — как видит пользователь.
 *
 * Создание кодека откладывается до первого кадра, чтобы знать реальный размер.
 */
class HudVideoRecorder(
    private val pfd: ParcelFileDescriptor
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var inputSurface: android.view.Surface? = null
    private var muxerStarted = false
    private var trackIndex = -1
    private var frameIndex = 0L
    private var width = 0
    private var height = 0
    private val bufferInfo = MediaCodec.BufferInfo()
    private val lock = Any()
    /** Время сдачи кадров на вход кодека: PTS отражает реальный темп камеры. */
    private val pendingPtsUs = ArrayDeque<Long>()
    private var firstFrameUs = 0L
    private var lastSubmittedUs = 0L
    private var lastWrittenUs = 0L

    @Volatile
    private var stopped = false
    @Volatile
    var lastError: String? = null
        private set

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 0, 0, 0) }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
    }
    private val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun writeFrame(source: Bitmap, hud: HudState) {
        synchronized(lock) {
            if (stopped) return
            try {
                if (codec == null) init(source.width, source.height)
                val c = codec ?: return
                val surface = inputSurface ?: return
                drain(c, endOfStream = false)
                val canvas = surface.lockCanvas(null)
                try {
                    drawFrame(canvas, source, hud)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                val nowUs = SystemClock.elapsedRealtimeNanos() / 1000L
                if (firstFrameUs == 0L) firstFrameUs = nowUs
                val ptsUs = max(nowUs - firstFrameUs, lastSubmittedUs + MIN_FRAME_STEP_US)
                lastSubmittedUs = ptsUs
                pendingPtsUs.addLast(ptsUs)
                frameIndex++
                drain(c, endOfStream = false)
            } catch (t: Throwable) {
                lastError = t.message
                AppLog.e(TAG, "Ошибка записи кадра", t)
                stopInternal()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (stopped) return
            stopInternal()
        }
    }

    private fun init(w: Int, h: Int) {
        // Кодек любит чётные размеры.
        width = w and 1.inv()
        height = h and 1.inv()
        if (width < 2 || height < 2) throw IllegalArgumentException("Некорректный размер кадра")
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, calcBitRate(width, height, FPS))
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = c.createInputSurface()
        c.start()
        val m = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        codec = c
        inputSurface = surface
        muxer = m
    }

    private fun stopInternal() {
        val c = codec
        try {
            if (c != null && frameIndex > 0) {
                runCatching { c.signalEndOfInputStream() }
                runCatching { drain(c, endOfStream = true) }
            }
        } catch (e: Throwable) {
            AppLog.e(TAG, "Ошибка завершения записи видео", e)
        } finally {
            runCatching { c?.stop() }
            runCatching { c?.release() }
            val m = muxer
            runCatching { if (muxerStarted) m?.stop() }
            runCatching { m?.release() }
            runCatching { pfd.close() }
            stopped = true
            codec = null
            muxer = null
            inputSurface = null
        }
    }

    private fun drain(c: MediaCodec, endOfStream: Boolean) {
        val timeoutUs = if (endOfStream) 50_000L else 0L
        while (true) {
            val index = c.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val m = muxer ?: return
                    if (muxerStarted) return
                    trackIndex = m.addTrack(c.outputFormat)
                    m.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = c.getOutputBuffer(index)
                    val m = muxer
                    if (buffer != null && bufferInfo.size > 0 && muxerStarted && m != null) {
                        buffer.position(bufferInfo.offset)
                        buffer.limit(bufferInfo.offset + bufferInfo.size)
                        // Timestamp поверхности может быть нулевым: берём реальное
                        // время сдачи кадра, чтобы видео не ускорялось.
                        val queued = pendingPtsUs.pollFirst()
                        bufferInfo.presentationTimeUs = if (queued != null) {
                            max(queued, lastWrittenUs + 1L)
                        } else {
                            lastWrittenUs + MIN_FRAME_STEP_US
                        }
                        lastWrittenUs = bufferInfo.presentationTimeUs
                        m.writeSampleData(trackIndex, buffer, bufferInfo)
                    }
                    c.releaseOutputBuffer(index, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
            }
        }
    }

    private fun drawFrame(canvas: Canvas, source: Bitmap, hud: HudState) {
        canvas.drawColor(Color.BLACK)
        val scale = max(canvas.width.toFloat() / source.width, canvas.height.toFloat() / source.height)
        val dw = source.width * scale
        val dh = source.height * scale
        val dx = (canvas.width - dw) / 2f
        val dy = (canvas.height - dh) / 2f
        val matrix = Matrix().apply {
            // Зеркалим как фронтальную камеру.
            postScale(-scale, scale, source.width / 2f, source.height / 2f)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(source, matrix, null)
        drawHud(canvas, hud)
    }

    private fun drawHud(canvas: Canvas, hud: HudState) {
        val pad = (canvas.width * 0.035f).coerceAtLeast(18f)
        val badgeW = canvas.width * 0.44f
        val badgeH = canvas.height * 0.17f
        val badge = RectF(pad, pad, pad + badgeW, pad + badgeH)
        canvas.drawRoundRect(badge, 28f, 28f, bgPaint)

        titlePaint.textSize = badgeH * 0.42f
        labelPaint.textSize = badgeH * 0.16f
        canvas.drawText(hud.total.toString(), badge.left + pad, badge.top + badgeH * 0.48f, titlePaint)
        canvas.drawText("повторов", badge.left + pad, badge.top + badgeH * 0.66f, labelPaint)
        canvas.drawText("${formatTime(hud.elapsedSec)} · ${hud.rpm} rpm", badge.left + pad, badge.top + badgeH * 0.86f, labelPaint)

        val status = hud.status
        statusPaint.textSize = badgeH * 0.16f
        val textW = statusPaint.measureText(status)
        val sh = badgeH * 0.24f
        val sw = textW + pad * 1.2f
        val statusRect = RectF(canvas.width - pad - sw, pad, canvas.width - pad, pad + sh)
        val statusBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hud.statusColor }
        canvas.drawRoundRect(statusRect, sh / 2f, sh / 2f, statusBg)
        canvas.drawText(status, statusRect.left + pad * 0.6f, statusRect.top + sh * 0.68f, statusPaint)

        if (hud.showFixation && hud.fixationProgress > 0f) {
            val barH = (canvas.height * 0.012f).coerceAtLeast(8f)
            val track = RectF(0f, canvas.height - barH, canvas.width.toFloat(), canvas.height.toFloat())
            canvas.drawRect(track, Paint().apply { color = Color.argb(70, 255, 255, 255) })
            val fill = RectF(0f, canvas.height - barH, canvas.width * hud.fixationProgress.coerceIn(0f, 1f), canvas.height.toFloat())
            canvas.drawRect(fill, Paint().apply { color = Color.rgb(201, 242, 74) })
        }
    }

    data class HudState(
        val total: Int,
        val elapsedSec: Int,
        val rpm: Int,
        val status: String,
        val statusColor: Int,
        val fixationProgress: Float = 0f,
        val showFixation: Boolean = false
    )

    companion object {
        private const val TAG = "GiriBroREC"
        private const val FPS = 20
        /** Минимальный шаг между кадрами, чтобы PTS строго рос. */
        private const val MIN_FRAME_STEP_US = 1_000L

        private fun calcBitRate(width: Int, height: Int, fps: Int): Int {
            val pixelsPerSec = width.toLong() * height.toLong() * fps.toLong()
            return (pixelsPerSec / 8L).coerceIn(1_500_000L, 6_000_000L).toInt()
        }

        private fun formatTime(totalSec: Int): String {
            val m = totalSec / 60
            val s = totalSec % 60
            return "%d:%02d".format(m, s)
        }
    }
}
