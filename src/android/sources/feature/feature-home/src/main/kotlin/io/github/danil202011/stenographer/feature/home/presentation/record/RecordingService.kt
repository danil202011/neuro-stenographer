package io.github.danil202011.stenographer.feature.home.presentation.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.android.ServiceKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Inject
@ServiceKey
@ContributesIntoMap(AppScope::class, binding<Service>())
class RecordingService(private val session: RecordingSession) : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var capture: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            session.finish()
            if (capture?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        if (capture?.isActive == true) return START_NOT_STICKY

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            wakeLock = getSystemService<PowerManager>()?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:recording")
                ?.apply { acquire(MAX_WAKE_MS) }
            val job = session.begin()
            capture = job
            if (job == null) stopSelf()
            else scope.launch {
                job.join()
                session.stopped()
                stopSelf()
            }
        } catch (_: RuntimeException) {
            session.startFailed()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (capture?.isActive == true) {
            session.finish()
            capture?.invokeOnCompletion { session.stopped() }
        }
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService<NotificationManager>()?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Запись разговора", NotificationManager.IMPORTANCE_LOW),
        )
        val stop = Intent(this, RecordingService::class.java).setAction(ACTION_STOP)
        val stopIntent = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE)
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Идёт запись разговора")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Закончить", stopIntent).build())
            .apply {
                if (launchIntent != null) {
                    setContentIntent(PendingIntent.getActivity(this@RecordingService, 0, launchIntent, PendingIntent.FLAG_IMMUTABLE))
                }
            }
            .build()
    }

    private companion object {
        const val ACTION_STOP = "io.github.danil202011.stenographer.action.STOP_RECORDING"
        const val CHANNEL_ID = "recording"
        const val NOTIFICATION_ID = 101
        const val MAX_WAKE_MS = 12 * 60 * 60 * 1000L
    }
}
