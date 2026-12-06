package com.shibili.focuspulse.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shibili.focuspulse.scheduler.ReminderScheduler
import com.shibili.focuspulse.scheduler.TaskTimerScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            ReminderScheduler.scheduleNext(context)
            TaskTimerScheduler.schedule(context)
        }
    }
}
