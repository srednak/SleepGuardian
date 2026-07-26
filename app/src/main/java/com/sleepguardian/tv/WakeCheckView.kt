package com.sleepguardian.tv

import android.content.Context
import android.os.CountDownTimer
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Wake-check dialog UI. Knows nothing about schedules — only callbacks.
 */
class WakeCheckView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onContinue: (() -> Unit)? = null
    var onTimeout: (() -> Unit)? = null

    private val countdownView: TextView
    private val continueButton: Button
    private var timer: CountDownTimer? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.wake_check, this, true)
        orientation = VERTICAL
        setBackgroundColor(0xE6121212.toInt())
        setPadding(dp(40), dp(40), dp(40), dp(40))
        minimumWidth = dp(480)
        gravity = android.view.Gravity.CENTER_HORIZONTAL

        countdownView = findViewById(R.id.wakeCountdown)
        continueButton = findViewById(R.id.wakeContinueButton)
        continueButton.setOnClickListener { onContinue?.invoke() }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    fun start(countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS) {
        timer?.cancel()
        updateCountdown(countdownSeconds)
        timer = object : CountDownTimer(countdownSeconds * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                updateCountdown(((millisUntilFinished + 999) / 1000).toInt())
            }

            override fun onFinish() {
                updateCountdown(0)
                onTimeout?.invoke()
            }
        }.start()

        continueButton.post { continueButton.requestFocus() }
    }

    fun stop() {
        timer?.cancel()
        timer = null
    }

    private fun updateCountdown(seconds: Int) {
        countdownView.text = seconds.toString()
    }

    companion object {
        const val DEFAULT_COUNTDOWN_SECONDS = 60
    }
}
