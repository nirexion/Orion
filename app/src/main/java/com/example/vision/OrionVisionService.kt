package com.example.vision

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Explicit User-Approved MediaProjection Foreground Service (Section 8).
 * - Requires explicit MediaProjection consent dialog result
 * - Uses FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
 * - Shows persistent notification with immediate Stop Capture action
 * - Stops immediately when the user stops capture or revokes projection
 */
class OrionVisionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFrameProcessedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_CAPTURE) {
            stopCaptureAndService("Live screen perception stopped by user.")
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultData == null) {
            stopCaptureAndService("MediaProjection consent data missing.")
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildCaptureNotification()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            startMediaProjectionCapture(resultCode, resultData)
        } catch (e: Exception) {
            stopCaptureAndService("Unable to start MediaProjection foreground service: ${e.localizedMessage}")
        }

        return START_NOT_STICKY
    }

    private fun startMediaProjectionCapture(resultCode: Int, resultData: Intent) {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            stopCaptureAndService("MediaProjection session rejected by system.")
            return
        }
        mediaProjection = projection

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopCaptureAndService("MediaProjection session ended.")
            }
        }, mainHandler)

        val metrics = resources.displayMetrics
        val captureWidth = (metrics.widthPixels / 2).coerceAtLeast(360)
        val captureHeight = (metrics.heightPixels / 2).coerceAtLeast(640)
        val density = metrics.densityDpi

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ imgReader ->
            val now = System.currentTimeMillis()
            val image = try {
                imgReader.acquireLatestImage()
            } catch (_: Exception) {
                null
            } ?: return@setOnImageAvailableListener

            OrionVisionStateHolder.enforceRetentionExpiryNow(now)

            if (!OrionVisionStateHolder.shouldProcessIncomingProjectionFrame(now, lastFrameProcessedAt)) {
                image.close()
                return@setOnImageAvailableListener
            }
            lastFrameProcessedAt = now

            try {
                val plane = image.planes.firstOrNull()
                if (plane != null) {
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * captureWidth
                    val bmpWidth = captureWidth + rowPadding / pixelStride
                    val bitmap = Bitmap.createBitmap(bmpWidth, captureHeight, Bitmap.Config.ARGB_8888)
                    bitmap.copyPixelsFromBuffer(buffer)
                    val cropped = if (bmpWidth == captureWidth) {
                        bitmap
                    } else {
                        Bitmap.createBitmap(bitmap, 0, 0, captureWidth, captureHeight).also {
                            bitmap.recycle()
                        }
                    }
                    serviceScope.launch {
                        try {
                            OrionVisionStateHolder.analyzeBitmapWithMlKit(
                                bitmap = cropped,
                                sourceLabel = "MediaProjection Authorized Screen"
                            )
                        } finally {
                            if (!cropped.isRecycled) cropped.recycle()
                        }
                    }
                }
            } catch (_: Exception) {
                // Respect FLAG_SECURE window restrictions gracefully
            } finally {
                image.close()
            }
        }, mainHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "OrionScreenObserver",
            captureWidth,
            captureHeight,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )

        val activeMode = OrionVisionStateHolder.state.value.observationMode.label
        OrionVisionStateHolder.setLiveCaptureStatus(
            active = true,
            notice = "MediaProjection authorized (${captureWidth}x${captureHeight} • Mode: $activeMode)."
        )
    }

    private fun stopCaptureAndService(reason: String) {
        try {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
            mediaProjection?.stop()
            mediaProjection = null
        } catch (_: Exception) {
        }
        OrionVisionStateHolder.setLiveCaptureStatus(active = false, notice = reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopCaptureAndService("Orion Vision Service stopped.")
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Orion Screen Perception (MediaProjection)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Required visible indicator while Orion screen perception is active."
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildCaptureNotification() =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Orion Screen Perception Active")
            .setContentText("Analyzing screen text via ML Kit OCR. Tap Stop to end capture immediately.")
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop Capture",
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, OrionVisionService::class.java).apply {
                        action = ACTION_STOP_CAPTURE
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    companion object {
        const val CHANNEL_ID = "orion_vision_projection_channel"
        const val NOTIFICATION_ID = 4202
        const val ACTION_START_CAPTURE = "com.nirexion.orion.action.START_VISION"
        const val ACTION_STOP_CAPTURE = "com.nirexion.orion.action.STOP_VISION"
        const val EXTRA_RESULT_CODE = "extra_projection_result_code"
        const val EXTRA_RESULT_DATA = "extra_projection_result_data"

        fun startWithConsent(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, OrionVisionService::class.java).apply {
                action = ACTION_START_CAPTURE
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                OrionVisionStateHolder.setLiveCaptureStatus(
                    active = false,
                    notice = "Could not start screen capture: ${err.localizedMessage ?: err.javaClass.simpleName}"
                )
            }
        }

        fun stopCapture(context: Context) {
            val intent = Intent(context, OrionVisionService::class.java).apply {
                action = ACTION_STOP_CAPTURE
            }
            runCatching { context.startService(intent) }
        }
    }
}
