package com.sleepguardian.tv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings as SecureSettings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Standby via [GLOBAL_ACTION_LOCK_SCREEN], and remote-activity detection for snooze reset.
 * Must be enabled once in Android TV accessibility settings.
 */
class StandbyAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastActivityAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        Log.i(TAG, "Accessibility service destroyed")
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            onUserActivity()
        }
        // Never consume — let the foreground app keep the key.
        return false
    }

    fun requestSleep(): Boolean {
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        }
        Log.i(TAG, "requestSleep result=$ok (sdk=${Build.VERSION.SDK_INT})")
        return ok
    }

    private fun onUserActivity() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActivityAt < ACTIVITY_DEBOUNCE_MS) {
            return
        }
        lastActivityAt = now

        val settings = Settings.load(this)
        if (!settings.isInWindow()) {
            return
        }

        val next = System.currentTimeMillis() + settings.snoozeMinutes * 60_000L
        settings.copy(nextCheckAtMillis = next).save(this)
        Log.i(TAG, "Remote activity detected — next check in ${settings.snoozeMinutes} min")
    }

    companion object {
        private const val TAG = "StandbyA11y"
        private const val ACTIVITY_DEBOUNCE_MS = 2000L

        @Volatile
        var instance: StandbyAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val enabled = SecureSettings.Secure.getString(
                context.contentResolver,
                SecureSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = "${context.packageName}/${StandbyAccessibilityService::class.java.name}"
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
