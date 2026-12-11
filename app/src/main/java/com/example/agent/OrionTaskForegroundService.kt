package com.example.agent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.data.local.OrionDatabase

object OrionEmergencyStopBus {
    @Volatile
    var onEmergencyStopRequested: (() -> Unit)? = null
}

/**
 * Foreground Service for eligible user-visible ongoing agent tasks.
 * Respects Android foreground-service restrictions and provides Emergency Stop controls.
 */
class OrionTaskForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP_SERVICE) {
            OrionEmergencyStopBus.onEmergencyStopRequested?.invoke()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val taskGoal = intent?.getStringExtra(EXTRA_TASK_GOAL) ?: "Active Orion Agent Task"
        val profile = intent?.getStringExtra(EXTRA_TASK_PROFILE) ?: "ORION"
        val progressText = intent?.getStringExtra(EXTRA_PROGRESS_TEXT) ?: "Executing structured plan…"

        ensureChannel()
        val notification = buildNotification(taskGoal, profile, progressText)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Respect Android 12+ background foreground-service start restrictions gracefully
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Orion Agent Runtime",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Displays user-visible status for active Orion Agent tasks."
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(goal: String, profile: String, progressText: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Orion [$profile] • $progressText")
            .setContentText(goal)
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
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop Task",
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, OrionTaskForegroundService::class.java).apply {
                        action = ACTION_STOP_SERVICE
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    companion object {
        const val CHANNEL_ID = "orion_agent_task_channel"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START_OR_UPDATE = "com.nirexion.orion.action.TASK_UPDATE"
        const val ACTION_STOP_SERVICE = "com.nirexion.orion.action.TASK_STOP"
        const val EXTRA_TASK_GOAL = "extra_task_goal"
        const val EXTRA_TASK_PROFILE = "extra_task_profile"
        const val EXTRA_PROGRESS_TEXT = "extra_progress_text"

        fun notifyTaskProgress(context: Context, goal: String, profile: String, progressText: String) {
            try {
                val intent = Intent(context, OrionTaskForegroundService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                    putExtra(EXTRA_TASK_GOAL, goal)
                    putExtra(EXTRA_TASK_PROFILE, profile)
                    putExtra(EXTRA_PROGRESS_TEXT, progressText)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Ignore if app is in background and OS restricts startForegroundService
            }
        }

        fun stopTaskService(context: Context) {
            try {
                context.stopService(Intent(context, OrionTaskForegroundService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}

/**
 * Deferrable background checkpoint synchronization using Android WorkManager (Section 11).
 */
class OrionCheckpointWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong("task_id", -1L)
        if (taskId <= 0L) return Result.success()

        val dao = OrionDatabase.getInstance(applicationContext).orionDao()
        val task = dao.getAgentTaskById(taskId) ?: return Result.success()
        val steps = dao.getStepsForTaskSnapshot(taskId)
        val verifiedCount = steps.count { it.status == "VERIFIED" }

        dao.updateAgentTask(
            task.copy(
                checkpointNote = "WorkManager persisted checkpoint: $verifiedCount/${steps.size} steps verified.",
                updatedAt = System.currentTimeMillis()
            )
        )
        return Result.success()
    }

    companion object {
        fun enqueueCheckpointSync(context: Context, taskId: Long) {
            val request = OneTimeWorkRequestBuilder<OrionCheckpointWorker>()
                .setInputData(workDataOf("task_id" to taskId))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "orion_task_checkpoint_$taskId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
