package app.intervals

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Runs while a gym rest counts to its target, only so that its sound is heard with the screen off: Android 17 silences an app
 * that is neither on screen nor a foreground service started from the screen. Same notification as the rest clock ([RestAlarm]).
 * Without it (start refused) the rest still works, only the sound may be silent.
 */
class RestService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = RestAlarm.notification(this)
        if (n == null) { stopSelf(); return START_NOT_STICKY }
        running = this
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(RestAlarm.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(RestAlarm.ID, n)
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        private var running: RestService? = null

        /** startService, not startForegroundService: a Stop right after it must not crash for a missing startForeground. */
        fun start(context: Context) {
            runCatching { context.startService(Intent(context, RestService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RestService::class.java))
        }

        /** The service ends, its notification stays. */
        fun detach() {
            running?.let {
                it.stopForeground(STOP_FOREGROUND_DETACH)
                it.stopSelf()
            }
        }
    }
}
