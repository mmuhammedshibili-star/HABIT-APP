package com.shibili.focuspulse.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.model.TimingMode
import com.shibili.focuspulse.scheduler.TaskTimerScheduler
import com.shibili.focuspulse.service.OverlayService

class TaskTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = TaskStore(context)
        val active = store.getTasks().filter {
            it.startedAtMillis != null && (it.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER
        }.minByOrNull { it.timerEndAtMillis ?: Long.MAX_VALUE } ?: return

        val endAt = active.timerEndAtMillis ?: return
        if (endAt > System.currentTimeMillis()) {
            TaskTimerScheduler.schedule(context)
            return
        }

        val serviceIntent = Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_TIMER_EXPIRED
            putExtra(OverlayService.EXTRA_TIMER_TASK_ID, active.id)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (_: Exception) {
            // If Android blocks background service launch, the due timer remains visible
            // as an exact-alarm notification on the next app resume.
        }
    }
}
