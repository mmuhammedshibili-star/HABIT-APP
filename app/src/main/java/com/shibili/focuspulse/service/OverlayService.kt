package com.shibili.focuspulse.service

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
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shibili.focuspulse.MainActivity
import com.shibili.focuspulse.R
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.model.Priority
import com.shibili.focuspulse.scheduler.ReminderScheduler

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    companion object {
        private const val CHANNEL_ID = "focuspulse_reminder_channel"
        private const val NOTIF_ID = 2001
        private const val FALLBACK_NOTIF_ID = 2002
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, buildForegroundNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildForegroundNotification())
        }

        val store = TaskStore(this)
        val settings = store.getSettings()
        if (settings.vibrate) {
            vibrateBriefly()
        }

        if (Settings.canDrawOverlays(this)) {
            showOverlayPopup()
        } else {
            showFallbackNotification(store)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun showOverlayPopup() {
        removeOverlay()

        val store = TaskStore(this)
        val tasks = store.getTasks()
        val undoneHabits = store.getHabits().filter { !it.doneToday }
        val settings = store.getSettings()

        if (tasks.isEmpty() && (!settings.habitFallback || undoneHabits.isEmpty())) {
            stopSelf()
            return
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val themedContext = android.view.ContextThemeWrapper(this, R.style.Theme_FocusPulse)
        val inflater = LayoutInflater.from(themedContext)
        val view = inflater.inflate(R.layout.overlay_popup, null)
        overlayView = view

        val tvPriority = view.findViewById<TextView>(R.id.tvOverlayPriority)
        val tvPrompt = view.findViewById<TextView>(R.id.tvOverlayPrompt)
        val tvTitle = view.findViewById<TextView>(R.id.tvOverlayTaskTitle)
        val tvMeta = view.findViewById<TextView>(R.id.tvOverlayQueueMeta)
        val btnDone = view.findViewById<Button>(R.id.btnOverlayDone)
        val btnSnooze = view.findViewById<Button>(R.id.btnOverlaySnooze)
        val btnNext = view.findViewById<Button>(R.id.btnOverlayNext)
        val btnDismiss = view.findViewById<Button>(R.id.btnOverlayDismiss)

        val isTaskMode = tasks.isNotEmpty()
        if (isTaskMode) {
            val top = tasks.first()
            tvTitle.text = top.title
            tvPrompt.text = if (settings.malayalamUi) "ഇപ്പോൾ ചെയ്യേണ്ട പ്രധാന ടാസ്ക്" else "YOUR #1 PRIORITY TASK RIGHT NOW"
            tvPriority.text = top.priority.name
            val prioColor = when (top.priority) {
                Priority.URGENT -> R.color.rose_600
                Priority.HIGH -> R.color.amber_600
                Priority.NORMAL -> R.color.sky_600
            }
            tvPriority.setBackgroundColor(ContextCompat.getColor(this, prioColor))
            val rem = (tasks.size - 1).coerceAtLeast(0)
            tvMeta.text = if (rem > 0) "$rem more task(s) waiting after this" else "Last pending task!"
            btnDone.text = if (settings.malayalamUi) "ചെയ്തു തീർത്തു! അടുത്തതിലേക്ക്" else "Done! Move to Next Task"
        } else {
            val habit = undoneHabits.first()
            tvTitle.text = habit.title
            tvPrompt.text = if (settings.malayalamUi) "ഇന്നത്തെ ദൈനംദിന ശീലം" else "TODAY'S DAILY HABIT"
            tvPriority.text = "HABIT"
            tvPriority.setBackgroundColor(ContextCompat.getColor(this, R.color.emerald_600))
            tvMeta.text = "${habit.streak} day streak"
            btnDone.text = if (settings.malayalamUi) "ഇന്ന് പൂർത്തിയാക്കി!" else "Check Off Habit"
        }

        btnDone.setOnClickListener {
            val completedTitle = if (isTaskMode) {
                store.completeTopTask()?.title ?: tvTitle.text.toString()
            } else {
                val habit = undoneHabits.first()
                store.toggleHabit(habit.id)
                habit.title
            }
            sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
            ReminderScheduler.scheduleNext(this)

            val quote = listOf(
                "Small steps every day lead to big changes.",
                "Consistency is more powerful than perfection.",
                "You did what you said you would do. Keep going."
            ).random()
            tvPrompt.text = if (settings.malayalamUi) "അഭിനന്ദനങ്ങൾ!" else "CONGRATULATIONS!"
            tvPriority.text = if (settings.malayalamUi) "പൂർത്തിയായി" else "COMPLETED"
            tvTitle.text = completedTitle
            tvMeta.text = quote
            btnDone.text = if (settings.malayalamUi) "തുടരുക" else "Continue"
            btnSnooze.visibility = View.GONE
            btnNext.visibility = View.GONE
            btnDismiss.visibility = View.GONE
            btnDone.setOnClickListener { closeAndStop() }
        }

        btnSnooze.setOnClickListener {
            ReminderScheduler.scheduleNext(this, overrideMinutes = 15)
            closeAndStop()
        }

        btnNext.setOnClickListener {
            if (isTaskMode && tasks.size > 1) {
                store.skipTopTask()
                sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
                showOverlayPopup()
            } else {
                closeAndStop()
            }
        }

        btnDismiss.setOnClickListener {
            closeAndStop()
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        try {
            wm.addView(view, params)
        } catch (_: Exception) {
            showFallbackNotification(store)
            stopSelf()
        }
    }

    private fun closeAndStop() {
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun removeOverlay() {
        overlayView?.let { v ->
            try {
                windowManager?.removeView(v)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private fun vibrateBriefly() {
        try {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(140, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(140)
            }
        } catch (_: Exception) {
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FocusPulse Hourly Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Displays your #1 priority task reminder"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("FocusPulse")
            .setContentText("Showing your top priority reminder")
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun showFallbackNotification(store: TaskStore) {
        val topTitle = store.getTasks().firstOrNull()?.title
            ?: store.getHabits().firstOrNull { !it.doneToday }?.title
            ?: return
        val openIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("FocusPulse: #1 Priority")
            .setContentText(topTitle)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FALLBACK_NOTIF_ID, notif)
    }
}
