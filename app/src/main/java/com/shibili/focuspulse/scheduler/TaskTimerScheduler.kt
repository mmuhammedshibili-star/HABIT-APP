package com.shibili.focuspulse.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.model.TimingMode
import com.shibili.focuspulse.receiver.TaskTimerReceiver

object TaskTimerScheduler {
    private const val REQUEST_CODE = 2107

    fun schedule(context: Context) {
        val store = TaskStore(context)
        store.syncActiveTiming()
        val top = store.getTasks().firstOrNull()
        val endAt = if (top != null && (top.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER) {
            top.timerEndAtMillis
        } else null

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = pendingIntent(context)
        if (endAt == null) {
            alarmManager.cancel(pending)
            return
        }

        val trigger = endAt.coerceAtLeast(System.currentTimeMillis() + 250L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, TaskTimerReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
