package com.expressive.voicerecorder.audio

import android.app.Notification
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
import com.expressive.voicerecorder.MainActivity
import com.expressive.voicerecorder.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Shared holder so the Foreground Service and ViewModel observe the exact same
 * AudioRecorderController instance while keeping background recording alive.
 */
object RecorderEngineHolder {
    @Volatile
    private var instance: AudioRecorderController? = null

    fun get(context: Context): AudioRecorderController {
        return instance ?: synchronized(this) {
            instance ?: AudioRecorderController(context.applicationContext).also { instance = it }
        }
    }
}

class RecordingForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = RecorderEngineHolder.get(this)

        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> controller.togglePauseResume()
            ACTION_BOOKMARK -> controller.addBookmark()
            ACTION_STOP -> {
                // Stop foreground notification; ViewModel or user finalizes when returning,
                // or if triggered from notification while recording is active we pause safely.
                controller.pauseRecording()
            }
        }

        val initialNotification = buildNotification(controller.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        observerJob?.cancel()
        observerJob = serviceScope.launch {
            var lastNotificationSec = -1L
            var lastPaused: Boolean? = null
            controller.state.collectLatest { state ->
                if (!state.isRecording) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }
                val sec = state.elapsedMs / 1000L
                if (sec != lastNotificationSec || lastPaused != state.isPaused) {
                    lastNotificationSec = sec
                    lastPaused = state.isPaused
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(state: RecorderState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val togglePauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingForegroundService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bookmarkIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingForegroundService::class.java).setAction(ACTION_BOOKMARK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusTitle = if (state.isPaused) "Запись на паузе" else "RecordYou · Идёт запись"
        val elapsedText = WaveformUtils.formatDurationMs(state.elapsedMs)
        val pauseLabel = if (state.isPaused) "Продолжить" else "Пауза"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_mic)
            .setContentTitle(statusTitle)
            .setContentText("Длительность: $elapsedText · Меток: ${state.bookmarks.size}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseLabel, togglePauseIntent)
            .addAction(0, "+ Метка", bookmarkIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Фоновая запись голоса",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Показывает статус активной записи и быстрые действия"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "recordyou_recording_channel"
        private const val NOTIFICATION_ID = 1042
        const val ACTION_START = "com.expressive.voicerecorder.action.START"
        const val ACTION_TOGGLE_PAUSE = "com.expressive.voicerecorder.action.TOGGLE_PAUSE"
        const val ACTION_BOOKMARK = "com.expressive.voicerecorder.action.BOOKMARK"
        const val ACTION_STOP = "com.expressive.voicerecorder.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, RecordingForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecordingForegroundService::class.java))
        }
    }
}
