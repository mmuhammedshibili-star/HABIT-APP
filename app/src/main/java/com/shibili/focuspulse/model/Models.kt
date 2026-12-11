package com.shibili.focuspulse.model

enum class TimingMode { TIMER, STOPWATCH }

enum class Priority(val weight: Int) {
    URGENT(3),
    HIGH(2),
    NORMAL(1)
}

data class TaskItem(
    val id: String,
    val title: String,
    val priority: Priority,
    val createdAt: String,
    val timingMode: TimingMode? = TimingMode.STOPWATCH,
    val durationMinutes: Int = 25,
    val remainingMillis: Long? = null,
    val elapsedMillis: Long = 0L,
    val startedAtMillis: Long? = null,
    val timerEndAtMillis: Long? = null
)

data class HabitItem(
    val id: String,
    val title: String,
    val streak: Int = 0,
    val doneToday: Boolean = false
)

data class DoneItem(
    val id: String,
    val title: String,
    val priority: Priority,
    val completedAt: String
)

data class AppSettings(
    val intervalMinutes: Int = 60,
    val paused: Boolean = false,
    val habitFallback: Boolean = true,
    val quietHours: Boolean = true,
    val vibrate: Boolean = true,
    val malayalamUi: Boolean = false,
    val timerSound: String? = "uploaded",
    // Null means an older saved settings record; treat it as enabled after upgrading.
    val floatingTimerEnabled: Boolean? = true
)
