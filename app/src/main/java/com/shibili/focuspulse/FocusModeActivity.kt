package com.shibili.focuspulse

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.model.TimingMode
import com.shibili.focuspulse.scheduler.TaskTimerScheduler
import com.shibili.focuspulse.service.OverlayService
import com.shibili.focuspulse.ui.LiquidFillView
import java.util.Locale

class FocusModeActivity : AppCompatActivity() {
    private lateinit var store: TaskStore
    private lateinit var taskId: String
    private lateinit var fill: LiquidFillView
    private lateinit var timerText: TextView
    private lateinit var modeText: TextView
    private lateinit var stateText: TextView
    private lateinit var pauseButton: Button
    private var expiredShown = false

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateUi()
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_focus_mode)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        store = TaskStore(this)
        taskId = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
        val task = store.getTasks().firstOrNull { it.id == taskId }
        if (task == null) { finish(); return }

        fill = findViewById(R.id.liquidFill)
        timerText = findViewById(R.id.tvFocusTimer)
        modeText = findViewById(R.id.tvFocusMode)
        stateText = findViewById(R.id.tvFocusState)
        pauseButton = findViewById(R.id.btnFocusPause)

        findViewById<TextView>(R.id.tvFocusTask).text = task.title
        modeText.text = if ((task.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER) "COUNTDOWN TIMER" else "STOPWATCH"
        pauseButton.setOnClickListener {
            val current = store.getTasks().firstOrNull { it.id == taskId } ?: return@setOnClickListener
            if (current.startedAtMillis != null) {
                store.pauseTaskTiming(taskId)
                TaskTimerScheduler.schedule(this)
            } else {
                store.resumeTaskTiming(taskId)
                TaskTimerScheduler.schedule(this)
            }
            updateUi()
        }
        findViewById<Button>(R.id.btnFocusStop).setOnClickListener {
            store.stopTaskTiming(taskId)
            TaskTimerScheduler.schedule(this)
            sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
            finish()
        }
        updateUi()
    }

    override fun onResume() {
        super.onResume()
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE_FLOATING_TIMER))
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    // Start the overlay while the user-initiated Home/app switch is still foreground-eligible.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        showFloatingTimerIfNeeded()
    }

    private fun showFloatingTimerIfNeeded() {
        val task = if (::store.isInitialized && ::taskId.isInitialized)
            store.getTasks().firstOrNull { it.id == taskId } else null
        val settings = if (::store.isInitialized) store.getSettings() else null
        val running = task?.startedAtMillis != null
        val mode = task?.timingMode ?: TimingMode.STOPWATCH
        val notExpired = mode != TimingMode.TIMER ||
            (task?.timerEndAtMillis ?: 0L) > System.currentTimeMillis()
        if (running && notExpired && settings?.floatingTimerEnabled != false) {
            try {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_SHOW_FLOATING_TIMER
                        putExtra(OverlayService.EXTRA_TIMER_TASK_ID, taskId)
                    }
                )
            } catch (_: Exception) {}
        } else {
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE_FLOATING_TIMER))
        }
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        if (!isFinishing) showFloatingTimerIfNeeded()
        else startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE_FLOATING_TIMER))
        super.onStop()
    }

    private fun updateUi() {
        val task = store.getTasks().firstOrNull { it.id == taskId } ?: run { finish(); return }
        val mode = task.timingMode ?: TimingMode.STOPWATCH
        val running = task.startedAtMillis != null
        val now = System.currentTimeMillis()
        if (mode == TimingMode.TIMER) {
            val remaining = if (running) ((task.timerEndAtMillis ?: now) - now).coerceAtLeast(0L)
                else (task.remainingMillis ?: task.durationMinutes * 60_000L)
            val total = task.durationMinutes.coerceAtLeast(1) * 60_000L
            timerText.text = formatTime(remaining)
            fill.setProgress(1f - (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            if (remaining > 0L) expiredShown = false
            if (remaining <= 0L && running && !expiredShown) {
                expiredShown = true
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_TIMER_EXPIRED
                    putExtra(OverlayService.EXTRA_TIMER_TASK_ID, taskId)
                })
            }
        } else {
            val elapsed = task.elapsedMillis + if (running) (now - (task.startedAtMillis ?: now)).coerceAtLeast(0L) else 0L
            timerText.text = formatTime(elapsed)
            fill.setProgress((elapsed % 3_600_000L).toFloat() / 3_600_000f)
        }
        stateText.text = if (mode == TimingMode.TIMER && running && (task.timerEndAtMillis ?: now) <= now) "TIME IS UP" else if (running) "FOCUS IN PROGRESS" else "PAUSED"
        pauseButton.text = if (running) "PAUSE" else "RESUME"
    }

    private fun formatTime(millis: Long): String {
        val seconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return if (hours > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, secs)
            else String.format(Locale.getDefault(), "%02d:%02d", minutes, secs)
    }

    companion object {
        const val EXTRA_TASK_ID = "focus_task_id"
    }
}
