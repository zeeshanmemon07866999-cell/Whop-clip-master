package com.whopclips.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/** Keeps the work going with the screen off or while another app is open. */
class WorkService : Service() {
    private val h = Handler(Looper.getMainLooper()); private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null
    private fun show(text: String, done: Boolean = false): Notification = Notification.Builder(this, "work").setSmallIcon(R.drawable.ic_fg).setContentTitle(if (done) "Whop Clip Master has finished" else "Making your clips").setContentText(text).setOngoing(!done).setOnlyAlertOnce(true).setAutoCancel(done)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        Engine.start(this); val nm = getSystemService(NotificationManager::class.java); nm.createNotificationChannel(NotificationChannel("work", "Progress", NotificationManager.IMPORTANCE_LOW))
        val n = show(Engine.note); if (Build.VERSION.SDK_INT >= 35) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING) else if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, n)
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "whopclips:work").apply { acquire(6 * 3600_000L) }
        h.removeCallbacksAndMessages(null); h.postDelayed(object : Runnable { override fun run() { if (Engine.idle()) { nm.notify(2, show("Open the app to see your clips.", true)); stopSelf() } else { nm.notify(1, show(Engine.note)); h.postDelayed(this, 2000) } } }, 2000)
        return START_NOT_STICKY
    }
    /** Android allows six hours of background work a day; finished parts are kept and the user can continue. */
    override fun onTimeout(startId: Int, type: Int) { Engine.active?.let { Engine.stop(it) }; stopSelf() }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); lock?.let { if (it.isHeld) it.release() }; super.onDestroy() }
}
