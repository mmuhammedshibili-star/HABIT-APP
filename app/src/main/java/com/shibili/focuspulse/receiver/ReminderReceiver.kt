package com.shibili.focuspulse.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.scheduler.ReminderScheduler
import com.shibili.focuspulse.service.OverlayService
import java.util.Calendar

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val store = TaskStore(context)
        val settings = store.getSettings()

        // Always schedule the next hourly cycle
        ReminderScheduler.scheduleNext(context)

        if (settings.paused) return
        if (settings.quietHours && isQuietHourNow()) return

        // Do not interrupt an active full-screen focus session with an hourly reminder.
        if (store.getTasks().any { it.startedAtMillis != null }) return

        val hasTask = store.getTasks().isNotEmpty()
        val hasHabit = settings.habitFallback && store.getHabits().any { !it.doneToday }
        if (!hasTask && !hasHabit) return

        val serviceIntent = Intent(context, OverlayService::class.java)
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    private fun isQuietHourNow(): Boolean {
        val cal = Calendar.getInstance()
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // 10:30 PM (1350) to 6:30 AM (390)
        return minutes >= 1350 || minutes < 390
    }
}
