package com.sleepguardian.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent

/**
 * Puts the TV box into standby/sleep.
 *
 * On Mi Box 4, `input keyevent` from an app returns exit 0 but does not sleep.
 * The reliable path is AccessibilityService + GLOBAL_ACTION_LOCK_SCREEN (API 28+).
 */
object StandbyAction {
    private const val TAG = "StandbyAction"

    fun tryStandby(context: Context) {
        val appContext = context.applicationContext
        Thread({
            Log.e(TAG, "Attempting standby…")

            val a11y = StandbyAccessibilityService.instance
            if (a11y != null) {
                val ok = a11y.requestSleep()
                Log.e(TAG, "Accessibility sleep requested, result=$ok")
                if (ok) {
                    // Give the system a moment, then check interactive state.
                    Thread.sleep(1500)
                    val stillOn = isInteractive(appContext)
                    Log.e(TAG, "After a11y sleep, interactive=$stillOn")
                    if (!stillOn) return@Thread
                }
            } else {
                Log.e(
                    TAG,
                    "Accessibility service not connected. Enable it in TV settings. " +
                        "enabledListed=${StandbyAccessibilityService.isEnabled(appContext)}"
                )
            }

            // These usually fail for third-party apps; kept as last resorts.
            if (tryInputKeyevent(KeyEvent.KEYCODE_POWER) && !isInteractive(appContext)) {
                Log.e(TAG, "Standby via KEYCODE_POWER succeeded")
                return@Thread
            }
            if (tryGoToSleep(appContext) && !isInteractive(appContext)) {
                Log.e(TAG, "Standby via goToSleep succeeded")
                return@Thread
            }

            Log.e(TAG, "Standby failed — enable Sleep Guardian accessibility service")
        }, "standby").start()
    }

    /**
     * Opens TV settings. ACTION_ACCESSIBILITY_SETTINGS is a stub on many Android TV
     * devices ("No app can handle this action"), so we open MainSettings instead.
     * @return true if an activity was started
     */
    fun openAccessibilitySettings(context: Context): Boolean {
        val candidates = listOf(
            Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.MainSettings"),
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) == null) {
                continue
            }
            // Skip known TV stub that only shows "No app can handle this action".
            val component = intent.resolveActivity(context.packageManager)?.className.orEmpty()
            if (component.contains("SettingsStub", ignoreCase = true) ||
                component.contains("EmptyStub", ignoreCase = true)
            ) {
                Log.w(TAG, "Skipping stub settings activity: $component")
                continue
            }
            try {
                context.startActivity(intent)
                Log.i(TAG, "Opened settings via $intent")
                return true
            } catch (ex: Exception) {
                Log.w(TAG, "Failed to open $intent: ${ex.message}")
            }
        }
        Log.e(TAG, "No usable settings activity found")
        return false
    }

    private fun isInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            pm.isInteractive
        } else {
            @Suppress("DEPRECATION")
            pm.isScreenOn
        }
    }

    private fun tryInputKeyevent(keyCode: Int): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(
                arrayOf("/system/bin/input", "keyevent", keyCode.toString())
            )
            val exit = process.waitFor()
            val err = process.errorStream.bufferedReader().readText().trim()
            if (err.isNotEmpty()) {
                Log.e(TAG, "input keyevent stderr: $err")
            }
            Log.e(TAG, "input keyevent $keyCode exit=$exit")
            // Exit 0 is not proof of sleep on Android TV — caller must check isInteractive.
            exit == 0
        } catch (ex: Exception) {
            Log.e(TAG, "input keyevent failed: ${ex.message}")
            false
        }
    }

    private fun tryGoToSleep(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val method = pm.javaClass.getMethod("goToSleep", Long::class.javaPrimitiveType)
            method.invoke(pm, SystemClock.uptimeMillis())
            Log.e(TAG, "goToSleep invoked")
            true
        } catch (ex: Exception) {
            Log.e(TAG, "goToSleep failed: ${ex.message}")
            false
        }
    }
}
