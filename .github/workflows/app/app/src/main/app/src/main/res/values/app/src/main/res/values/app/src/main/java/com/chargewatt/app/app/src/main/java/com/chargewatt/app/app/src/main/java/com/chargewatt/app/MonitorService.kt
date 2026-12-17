package com.chargewatt.app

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/** خدمة تُبقي القياس شغّالًا والشاشة مطفأة، وتعرض الواط في الإشعار. */
class MonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "قياس الشحن", NotificationManager.IMPORTANCE_LOW)
        )

        val first = buildNotification("جارٍ القياس…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, first)
        }

        ChargeRepository.acquire(this)
        ChargeRepository.startRecording()

        scope.launch {
            ChargeRepository.live.collect { s ->
                if (s != null) {
                    val text = if (s.plugged && s.currentSupported) {
                        val w = ChargeRepository.recent.value.takeLast(3).map { it.powerW }.average()
                        String.format(Locale.US, "%.1f W  ·  %d%%  ·  %.0f°C", w, s.levelPercent, s.tempC)
                    } else {
                        "الهاتف غير موصول بالشاحن"
                    }
                    nm.notify(NOTIF_ID, buildNotification(text))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        ChargeRepository.stopRecording()
        ChargeRepository.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, MonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("اختبار الشحن قيد التشغيل")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "إيقاف", stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "charge_monitor"
        private const val NOTIF_ID = 1
        private const val ACTION_STOP = "com.chargewatt.app.STOP"
    }
}
