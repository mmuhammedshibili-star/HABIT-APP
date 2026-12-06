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
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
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
import com.shibili.focuspulse.model.TimingMode
import com.shibili.focuspulse.scheduler.ReminderScheduler
import com.shibili.focuspulse.scheduler.TaskTimerScheduler

class OverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var alarmPlayer: MediaPlayer? = null

    companion object {
        private const val CHANNEL_ID = "focuspulse_reminder_channel"
        private const val TIMER_CHANNEL_ID = "focuspulse_timer_alarm_channel_v2"
        private const val NOTIF_ID = 2001
        private const val FALLBACK_NOTIF_ID = 2002
        const val ACTION_TIMER_EXPIRED = "com.shibili.focuspulse.TIMER_EXPIRED"
        const val EXTRA_TIMER_TASK_ID = "timer_task_id"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val timerExpired = intent?.action == ACTION_TIMER_EXPIRED
        ensureNotificationChannel(timerExpired)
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
            showOverlayPopup(timerExpired, if (timerExpired) intent?.getStringExtra(EXTRA_TIMER_TASK_ID) else null)
        } else {
            showFallbackNotification(store, timerExpired, intent?.getStringExtra(EXTRA_TIMER_TASK_ID))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun showOverlayPopup(timerExpired: Boolean = false, requestedTimerTaskId: String? = null) {
        removeOverlay()

        val store = TaskStore(this)
        val tasks = store.getTasks()
        val timerTask = if (timerExpired) tasks.firstOrNull { it.id == requestedTimerTaskId } else null
        if (timerExpired) {
            val target = timerTask
            if (target == null || target.startedAtMillis == null ||
                (target.timerEndAtMillis ?: Long.MAX_VALUE) > System.currentTimeMillis()) {
                TaskTimerScheduler.schedule(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }
        val undoneHabits = store.getHabits().filter { !it.doneToday }
        val settings = store.getSettings()

        if (tasks.isEmpty() && (!settings.habitFallback || undoneHabits.isEmpty())) {
            stopForeground(STOP_FOREGROUND_REMOVE)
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
        val timeOptions = view.findViewById<View>(R.id.llOverlayTimeOptions)

        val isTaskMode = tasks.isNotEmpty()
        val displayedTask = timerTask ?: tasks.firstOrNull()
        if (isTaskMode && displayedTask != null) {
            val top = displayedTask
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
            if (timerExpired) {
                tvPriority.text = if (settings.malayalamUi) "സമയം കഴിഞ്ഞു" else "TIME IS UP"
                tvPriority.setBackgroundColor(ContextCompat.getColor(this, R.color.amber_600))
                tvPrompt.text = if (settings.malayalamUi) "ടാസ്കിനായി അനുവദിച്ച സമയം കഴിഞ്ഞു" else "YOUR ALLOCATED TASK TIME HAS ENDED"
                tvMeta.text = if (settings.malayalamUi) "ഇനി തുടരണമോ, പൂർത്തിയാക്കണോ?" else "Would you like to continue or mark it completed?"
                btnDone.text = if (settings.malayalamUi) "ടാസ്ക് പൂർത്തിയായി" else "Task Completed"
                btnSnooze.text = if (settings.malayalamUi) "തുടരുക" else "Continue (+ same time)"
                btnNext.visibility = View.GONE
                btnDismiss.visibility = View.GONE
                timeOptions.visibility = View.GONE
                btnSnooze.text = if (settings.malayalamUi) "സമയം കൂട്ടുക" else "Add Time"
                btnDone.text = if (settings.malayalamUi) "ചെയ്തു കഴിഞ്ഞു" else "Task Completed"
            }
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
            if (timerExpired) {
                requestedTimerTaskId?.let { store.completeTaskById(it) }
                TaskTimerScheduler.schedule(this)
                sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
                closeAndStop()
                return@setOnClickListener
            }
            val completedTitle = if (isTaskMode) {
                (if (timerExpired) requestedTimerTaskId?.let { store.completeTaskById(it) }
                    else store.completeTopTask())?.title ?: tvTitle.text.toString()
            } else {
                val habit = undoneHabits.first()
                store.toggleHabit(habit.id)
                habit.title
            }
            sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
            ReminderScheduler.scheduleNext(this)
            TaskTimerScheduler.schedule(this)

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
            if (timerExpired) {
                // Keep the alarm and blocking overlay active until the user chooses an extension.
                btnDone.visibility = View.GONE
                btnSnooze.visibility = View.GONE
                timeOptions.visibility = View.VISIBLE
                tvPrompt.text = if (settings.malayalamUi) "എത്ര സമയം കൂടി വേണം?" else "HOW MUCH MORE TIME DO YOU NEED?"
                tvMeta.text = if (settings.malayalamUi) "ഒരു സമയം തിരഞ്ഞെടുക്കുക" else "Select an extension to continue"
            } else {
                ReminderScheduler.scheduleNext(this, overrideMinutes = 15)
                closeAndStop()
            }
        }

        fun addFocusTime(minutes: Int) {
            if (!timerExpired) return
            val id = requestedTimerTaskId ?: return
            val task = store.getTasks().firstOrNull { it.id == id } ?: return
            store.startTaskTiming(id, TimingMode.TIMER, minutes)
            TaskTimerScheduler.schedule(this)
            sendBroadcast(Intent(TaskStore.ACTION_DATA_UPDATED).setPackage(packageName))
            closeAndStop()
        }

        view.findViewById<Button>(R.id.btnAddTime5).setOnClickListener { addFocusTime(5) }
        view.findViewById<Button>(R.id.btnAddTime10).setOnClickListener { addFocusTime(10) }
        view.findViewById<Button>(R.id.btnAddTime15).setOnClickListener { addFocusTime(15) }
        view.findViewById<Button>(R.id.btnAddTime25).setOnClickListener { addFocusTime(25) }

        btnNext.setOnClickListener {
            if (isTaskMode && tasks.size > 1) {
                store.skipTopTask()
                TaskTimerScheduler.schedule(this)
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
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.72f
        }

        try {
            if (timerExpired) {
                view.isFocusable = true
                view.isFocusableInTouchMode = true
                view.setOnKeyListener { _, keyCode, _ ->
                    // Timer-expiry prompt is intentionally non-dismissible until a choice is made.
                    keyCode == android.view.KeyEvent.KEYCODE_BACK
                }
            }
            wm.addView(view, params)
            if (timerExpired) {
                view.requestFocus()
                startAlarmSound()
            }
        } catch (_: Exception) {
            showFallbackNotification(store, timerExpired, requestedTimerTaskId)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun closeAndStop() {
        stopAlarmSound()
        removeOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun timerSoundUri(): Uri? {
        return if (TaskStore(this).getSettings().timerSound == "device") {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        } else {
            Uri.parse("android.resource://$packageName/${R.raw.timer_notification}")
        }
    }

    private fun startAlarmSound() {
        stopAlarmSound()
        try {
            val soundUri = timerSoundUri() ?: return
            alarmPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@OverlayService, soundUri)
                isLooping = false
                setOnCompletionListener { stopAlarmSound() }
                prepare()
                start()
            }
        } catch (_: Exception) {
            stopAlarmSound()
        }
    }

    private fun stopAlarmSound() {
        try {
            alarmPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            alarmPlayer?.release()
        } catch (_: Exception) {
        }
        alarmPlayer = null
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
        stopAlarmSound()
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

    private fun ensureNotificationChannel(timerAlarm: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val reminderChannel = NotificationChannel(
                CHANNEL_ID,
                "FocusPulse Hourly Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Displays your #1 priority task reminder"
            }
            nm.createNotificationChannel(reminderChannel)

            if (timerAlarm) {
                val alarmUri = timerSoundUri()
                val alarmAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val timerChannel = NotificationChannel(
                    TIMER_CHANNEL_ID,
                    "FocusPulse Timer Alarm",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a focus countdown reaches zero"
                    enableVibration(true)
                    if (alarmUri != null) setSound(alarmUri, alarmAttributes)
                }
                nm.createNotificationChannel(timerChannel)
            }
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

    private fun showFallbackNotification(
        store: TaskStore,
        timerExpired: Boolean = false,
        requestedTaskId: String? = null
    ) {
        val taskTitle = if (timerExpired) {
            store.getTasks().firstOrNull { it.id == requestedTaskId }?.title
        } else null
        val topTitle = taskTitle
            ?: store.getTasks().firstOrNull()?.title
            ?: store.getHabits().firstOrNull { !it.doneToday }?.title
            ?: return
        val openIntent = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val channel = if (timerExpired) TIMER_CHANNEL_ID else CHANNEL_ID
        val notif = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(if (timerExpired) "FocusPulse: Time is up" else "FocusPulse: #1 Priority")
            .setContentText(if (timerExpired) "$topTitle — choose Continue or Completed" else topTitle)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(if (timerExpired) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FALLBACK_NOTIF_ID, notif)
    }
}
