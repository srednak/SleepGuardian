package com.sleepguardian.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Sticky foreground service: schedule loop + wake-check overlay.
 */
class GuardianService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayRoot: FrameLayout? = null
    private var wakeCheckView: WakeCheckView? = null

    private val scheduleRunnable = object : Runnable {
        override fun run() {
            try {
                tickSchedule()
            } catch (ex: Throwable) {
                Log.e(TAG, "Schedule tick failed: ${ex.message}")
            } finally {
                mainHandler.postDelayed(this, SCHEDULE_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startAsForeground()
        val settings = Settings.load(this)
        Log.i(
            TAG,
            "GuardianService started (window ${settings.startLabel()}-${settings.endLabel()}, inWindow=${settings.isInWindow()})"
        )
        mainHandler.post(scheduleRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_WAKE_CHECK -> mainHandler.post { showWakeCheck() }
            ACTION_EVALUATE_SCHEDULE -> mainHandler.post { tickSchedule() }
            ACTION_TEST_STANDBY -> StandbyAction.tryStandby(this)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        hideWakeCheck()
        Log.i(TAG, "GuardianService destroyed")
        super.onDestroy()
    }

    private fun tickSchedule() {
        val settings = Settings.load(this)
        if (!settings.isScheduleEnabled) {
            return
        }

        if (!settings.isInWindow()) {
            if (settings.nextCheckAtMillis != 0L) {
                settings.copy(nextCheckAtMillis = 0L).save(this)
                Log.i(TAG, "Outside window — cleared nextCheckAt")
            }
            return
        }

        if (wakeCheckView != null) {
            return
        }

        val now = System.currentTimeMillis()
        if (settings.nextCheckAtMillis == 0L || now >= settings.nextCheckAtMillis) {
            Log.i(TAG, "Schedule due — showing wake check")
            showWakeCheck()
        }
    }

    private fun showWakeCheck() {
        if (wakeCheckView != null) {
            Log.i(TAG, "Wake check already visible")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !android.provider.Settings.canDrawOverlays(this)
        ) {
            Log.e(TAG, "SYSTEM_ALERT_WINDOW not granted — cannot show overlay")
            // Avoid spamming every tick while permission is missing.
            postponeNextCheck(minutes = 5)
            return
        }

        val settings = Settings.load(this)
        Log.i(
            TAG,
            "Showing wake check (countdown=${settings.countdownSeconds}s, inWindow=${settings.isInWindow()})"
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    onContinueWatching("back")
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }

        val dialog = WakeCheckView(this).apply {
            onContinue = { onContinueWatching("button") }
            onTimeout = {
                Log.i(TAG, "Wake check timed out")
                hideWakeCheck()
                StandbyAction.tryStandby(this@GuardianService)
                // Prevent immediate re-show while standby is still a stub.
                postponeNextCheck()
            }
        }

        root.addView(
            dialog,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        try {
            wm.addView(root, params)
            overlayRoot = root
            wakeCheckView = dialog
            dialog.start(settings.countdownSeconds)
            Log.i(TAG, "Wake check overlay shown")
        } catch (ex: Throwable) {
            Log.e(TAG, "Failed to show overlay (grant SYSTEM_ALERT_WINDOW?): ${ex.message}")
            wakeCheckView = null
            overlayRoot = null
            postponeNextCheck(minutes = 5)
        }
    }

    private fun onContinueWatching(source: String) {
        Log.i(TAG, "Continue watching ($source)")
        hideWakeCheck()
        postponeNextCheck()
    }

    private fun postponeNextCheck(minutes: Int? = null) {
        val settings = Settings.load(this)
        val delayMinutes = minutes ?: settings.snoozeMinutes
        val next = System.currentTimeMillis() + delayMinutes * 60_000L
        settings.copy(nextCheckAtMillis = next).save(this)
        Log.i(TAG, "Next check in $delayMinutes min (at $next)")
    }

    private fun hideWakeCheck() {
        wakeCheckView?.stop()
        wakeCheckView = null

        val root = overlayRoot ?: return
        overlayRoot = null
        try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeViewImmediate(root)
        } catch (ex: IllegalArgumentException) {
            // Already detached.
        } catch (ex: Throwable) {
            Log.e(TAG, "Failed to remove overlay: ${ex.message}")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.service_channel_description)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun startAsForeground() {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_notification_text))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "GuardianService"
        private const val CHANNEL_ID = "guardian_service"
        private const val NOTIFICATION_ID = 1
        private const val SCHEDULE_INTERVAL_MS = 30_000L

        const val ACTION_SHOW_WAKE_CHECK = "com.sleepguardian.tv.SHOW_WAKE_CHECK"
        const val ACTION_EVALUATE_SCHEDULE = "com.sleepguardian.tv.EVALUATE_SCHEDULE"
        const val ACTION_TEST_STANDBY = "com.sleepguardian.tv.TEST_STANDBY"
    }
}
