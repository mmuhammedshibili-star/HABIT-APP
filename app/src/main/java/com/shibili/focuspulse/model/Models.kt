package com.shibili.focuspulse.model

enum class Priority(val weight: Int) {
    URGENT(3),
    HIGH(2),
    NORMAL(1)
}

data class TaskItem(
    val id: String,
    val title: String,
    val priority: Priority,
    val createdAt: String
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
    val malayalamUi: Boolean = false
)
