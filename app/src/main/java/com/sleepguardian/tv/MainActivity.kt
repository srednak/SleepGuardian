package com.sleepguardian.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * Leanback launcher with DPAD-friendly steppers for schedule settings.
 */
class MainActivity : Activity() {

    private lateinit var setupPanel: LinearLayout
    private lateinit var settingsPanel: LinearLayout
    private lateinit var setupHelpText: TextView
    private lateinit var overlayHelpText: TextView
    private lateinit var statusText: TextView
    private lateinit var daysHintText: TextView
    private lateinit var startTimeButton: Button
    private lateinit var endTimeButton: Button
    private lateinit var snoozeButton: Button
    private lateinit var countdownButton: Button
    private lateinit var enableAccessibilityButton: Button
    private lateinit var dayButtons: Array<Button>

    private var draftStartMinutes = Settings.DEFAULT_START_MINUTES
    private var draftEndMinutes = Settings.DEFAULT_END_MINUTES
    private var draftSnoozeMinutes = Settings.DEFAULT_SNOOZE_MINUTES
    private var draftCountdownSeconds = Settings.DEFAULT_COUNTDOWN_SECONDS
    private var draftActiveDaysMask = Settings.DEFAULT_ACTIVE_DAYS_MASK

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupPanel = findViewById(R.id.setupPanel)
        settingsPanel = findViewById(R.id.settingsPanel)
        setupHelpText = findViewById(R.id.setupHelpText)
        overlayHelpText = findViewById(R.id.overlayHelpText)
        statusText = findViewById(R.id.statusText)
        daysHintText = findViewById(R.id.daysHintText)
        startTimeButton = findViewById(R.id.startTimeButton)
        endTimeButton = findViewById(R.id.endTimeButton)
        snoozeButton = findViewById(R.id.snoozeButton)
        countdownButton = findViewById(R.id.countdownButton)
        enableAccessibilityButton = findViewById(R.id.enableAccessibilityButton)
        dayButtons = arrayOf(
            findViewById(R.id.day0),
            findViewById(R.id.day1),
            findViewById(R.id.day2),
            findViewById(R.id.day3),
            findViewById(R.id.day4),
            findViewById(R.id.day5),
            findViewById(R.id.day6)
        )

        loadSettingsIntoUi()
        startGuardianService()

        val versionText = findViewById<TextView>(R.id.versionText)
        versionText.text = getString(R.string.version_label, appVersionName())
        versionText.setOnClickListener { showDebugMenu() }

        dayButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                draftActiveDaysMask = draftActiveDaysMask xor (1 shl index)
                refreshDayButtons()
                persistDraft()
            }
        }

        startTimeButton.setOnClickListener {
            showTimeStepper(R.string.label_start, draftStartMinutes) { minutes ->
                draftStartMinutes = minutes
                refreshValueButtons()
                persistDraft()
            }
        }
        endTimeButton.setOnClickListener {
            showTimeStepper(R.string.label_end, draftEndMinutes) { minutes ->
                draftEndMinutes = minutes
                refreshValueButtons()
                persistDraft()
            }
        }
        snoozeButton.setOnClickListener {
            showChoiceStepper(
                titleRes = R.string.label_snooze,
                choices = SNOOZE_CHOICES,
                current = draftSnoozeMinutes,
                format = { getString(R.string.minutes_value, it) }
            ) { minutes ->
                draftSnoozeMinutes = minutes
                refreshValueButtons()
                persistDraft()
            }
        }
        countdownButton.setOnClickListener {
            showChoiceStepper(
                titleRes = R.string.label_countdown,
                choices = COUNTDOWN_CHOICES,
                current = draftCountdownSeconds,
                format = { getString(R.string.seconds_value, it) }
            ) { seconds ->
                draftCountdownSeconds = seconds
                refreshValueButtons()
                persistDraft()
            }
        }

        enableAccessibilityButton.setOnClickListener {
            val opened = StandbyAction.openAccessibilitySettings(this)
            Toast.makeText(
                this,
                if (opened) R.string.accessibility_settings_hint
                else R.string.accessibility_settings_manual,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateGateUi()
    }

    private fun updateGateUi() {
        val overlayOk = canDrawOverlays()
        val a11yConnected = StandbyAccessibilityService.instance != null
        val a11yListed = StandbyAccessibilityService.isEnabled(this)
        val ready = overlayOk && a11yConnected

        if (ready) {
            setupPanel.visibility = View.GONE
            settingsPanel.visibility = View.VISIBLE
            refreshDayButtons()
            dayButtons[0].post { dayButtons[0].requestFocus() }
            return
        }

        settingsPanel.visibility = View.GONE
        setupPanel.visibility = View.VISIBLE

        when {
            !a11yConnected && a11yListed -> {
                setupHelpText.setText(R.string.standby_accessibility_listed_not_connected)
                setupHelpText.visibility = View.VISIBLE
                enableAccessibilityButton.visibility = View.GONE
            }
            !a11yConnected -> {
                setupHelpText.setText(R.string.standby_setup_help)
                setupHelpText.visibility = View.VISIBLE
                enableAccessibilityButton.visibility = View.VISIBLE
                enableAccessibilityButton.post { enableAccessibilityButton.requestFocus() }
            }
            else -> {
                setupHelpText.visibility = View.GONE
                enableAccessibilityButton.visibility = View.GONE
            }
        }

        overlayHelpText.visibility = if (!overlayOk) View.VISIBLE else View.GONE
    }

    private fun loadSettingsIntoUi() {
        val settings = Settings.load(this)
        draftStartMinutes = snapToStep(settings.startMinutes, TIME_MINUTE_STEP)
        draftEndMinutes = snapToStep(settings.endMinutes, TIME_MINUTE_STEP)
        draftSnoozeMinutes = nearestChoice(settings.snoozeMinutes, SNOOZE_CHOICES)
        draftCountdownSeconds = nearestChoice(settings.countdownSeconds, COUNTDOWN_CHOICES)
        draftActiveDaysMask = settings.activeDaysMask
        refreshValueButtons()
        refreshDayButtons()
    }

    private fun refreshValueButtons() {
        startTimeButton.text = Settings.formatMinutes(draftStartMinutes)
        endTimeButton.text = Settings.formatMinutes(draftEndMinutes)
        snoozeButton.text = getString(R.string.minutes_value, draftSnoozeMinutes)
        countdownButton.text = getString(R.string.seconds_value, draftCountdownSeconds)
    }

    private fun refreshDayButtons() {
        dayButtons.forEachIndexed { index, button ->
            button.isSelected = (draftActiveDaysMask and (1 shl index)) != 0
        }
        val disabled = draftActiveDaysMask == 0
        daysHintText.visibility = if (disabled) View.VISIBLE else View.GONE
        if (settingsPanel.visibility == View.VISIBLE) {
            statusText.setText(if (disabled) R.string.status_disabled else R.string.status_ready)
            statusText.setTextColor(
                if (disabled) Color.parseColor("#FF9800") else Color.parseColor("#8BC34A")
            )
        }
    }

    private fun persistDraft() {
        val snoozeUntil = System.currentTimeMillis() + draftSnoozeMinutes * 60_000L
        val updated = Settings.load(this).copy(
            startMinutes = draftStartMinutes,
            endMinutes = draftEndMinutes,
            snoozeMinutes = draftSnoozeMinutes,
            countdownSeconds = draftCountdownSeconds,
            activeDaysMask = draftActiveDaysMask,
            nextCheckAtMillis = snoozeUntil
        )
        updated.save(this)
        statusText.setText(R.string.settings_saved)
        statusText.setTextColor(Color.parseColor("#8BC34A"))
        startGuardianService(
            Intent(this, GuardianService::class.java).apply {
                action = GuardianService.ACTION_EVALUATE_SCHEDULE
            }
        )
    }

    private fun showDebugMenu() {
        AlertDialog.Builder(this)
            .setTitle(R.string.debug_menu_title)
            .setItems(
                arrayOf(
                    getString(R.string.test_dialog_button),
                    getString(R.string.test_standby_button)
                )
            ) { _, which ->
                when (which) {
                    0 -> runTestDialog()
                    1 -> runTestStandby()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun appVersionName(): String {
        return try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
    }

    private fun runTestDialog() {
        if (!canDrawOverlays()) {
            Toast.makeText(this, R.string.step3_status_missing, Toast.LENGTH_LONG).show()
            return
        }
        startGuardianService(
            Intent(this, GuardianService::class.java).apply {
                action = GuardianService.ACTION_SHOW_WAKE_CHECK
            }
        )
    }

    private fun runTestStandby() {
        if (StandbyAccessibilityService.instance == null) {
            Toast.makeText(this, R.string.standby_need_accessibility, Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, R.string.test_standby_toast, Toast.LENGTH_SHORT).show()
        StandbyAction.tryStandby(this)
    }

    private fun showTimeStepper(
        titleRes: Int,
        currentMinutes: Int,
        onPicked: (Int) -> Unit
    ) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_time_stepper, null)
        val hourValue = view.findViewById<TextView>(R.id.hourValue)
        val minuteValue = view.findViewById<TextView>(R.id.minuteValue)
        var hour = ((currentMinutes / 60) % 24 + 24) % 24
        var minute = snapToStep(currentMinutes % 60, TIME_MINUTE_STEP).coerceIn(0, 55)

        fun refresh() {
            hourValue.text = String.format(Locale.US, "%02d", hour)
            minuteValue.text = String.format(Locale.US, "%02d", minute)
        }
        refresh()

        view.findViewById<Button>(R.id.hourMinus).setOnClickListener {
            hour = (hour + 23) % 24
            refresh()
        }
        view.findViewById<Button>(R.id.hourPlus).setOnClickListener {
            hour = (hour + 1) % 24
            refresh()
        }
        view.findViewById<Button>(R.id.minuteMinus).setOnClickListener {
            minute = (minute - TIME_MINUTE_STEP + 60) % 60
            refresh()
        }
        view.findViewById<Button>(R.id.minutePlus).setOnClickListener {
            minute = (minute + TIME_MINUTE_STEP) % 60
            refresh()
        }

        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setView(view)
            .setPositiveButton(R.string.dialog_ok) { _, _ -> onPicked(hour * 60 + minute) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
            .also { dialog ->
                view.findViewById<Button>(R.id.hourPlus).requestFocus()
                styleDialogButtons(dialog)
            }
    }

    private fun showChoiceStepper(
        titleRes: Int,
        choices: IntArray,
        current: Int,
        format: (Int) -> String,
        onPicked: (Int) -> Unit
    ) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_stepper, null)
        val valueText = view.findViewById<TextView>(R.id.stepperValue)
        var index = choices.indexOf(nearestChoice(current, choices)).coerceAtLeast(0)

        fun refresh() {
            valueText.text = format(choices[index])
        }
        refresh()

        view.findViewById<Button>(R.id.stepperMinus).setOnClickListener {
            if (index > 0) {
                index--
                refresh()
            }
        }
        view.findViewById<Button>(R.id.stepperPlus).setOnClickListener {
            if (index < choices.lastIndex) {
                index++
                refresh()
            }
        }

        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setView(view)
            .setPositiveButton(R.string.dialog_ok) { _, _ -> onPicked(choices[index]) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
            .also { dialog ->
                view.findViewById<Button>(R.id.stepperPlus).requestFocus()
                styleDialogButtons(dialog)
            }
    }

    private fun styleDialogButtons(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            isFocusable = true
            setTextColor(Color.WHITE)
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            isFocusable = true
            setTextColor(Color.LTGRAY)
        }
    }

    private fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            android.provider.Settings.canDrawOverlays(this)

    private fun startGuardianService(intent: Intent = Intent(this, GuardianService::class.java)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    companion object {
        private const val TIME_MINUTE_STEP = 5
        private val SNOOZE_CHOICES = intArrayOf(5, 10, 15, 20, 25, 30, 45, 60)
        private val COUNTDOWN_CHOICES = intArrayOf(5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60)

        private fun snapToStep(value: Int, step: Int): Int {
            if (step <= 1) return value
            return ((value + step / 2) / step) * step
        }

        private fun nearestChoice(value: Int, choices: IntArray): Int {
            return choices.minByOrNull { kotlin.math.abs(it - value) } ?: choices.first()
        }
    }
}
