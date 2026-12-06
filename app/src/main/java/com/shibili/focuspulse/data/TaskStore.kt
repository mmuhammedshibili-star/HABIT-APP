package com.shibili.focuspulse.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.shibili.focuspulse.model.AppSettings
import com.shibili.focuspulse.model.DoneItem
import com.shibili.focuspulse.model.HabitItem
import com.shibili.focuspulse.model.Priority
import com.shibili.focuspulse.model.TaskItem
import com.shibili.focuspulse.model.TimingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TaskStore(context: Context) {

    private val prefs = context.getSharedPreferences("focuspulse_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    init {
        if (!prefs.getBoolean(KEY_MANUAL_TIMING_MIGRATED, false)) {
            val existing = getTasks()
            if (existing.any { it.startedAtMillis != null || it.timingMode != null }) {
                saveTasks(existing.map { it.copy(
                    timingMode = null, remainingMillis = null, elapsedMillis = 0L,
                    startedAtMillis = null, timerEndAtMillis = null
                ) })
            }
            prefs.edit().remove(KEY_ACTIVE_TASK_ID).putBoolean(KEY_MANUAL_TIMING_MIGRATED, true).apply()
        }
    }

    companion object {
        const val ACTION_DATA_UPDATED = "com.shibili.focuspulse.DATA_UPDATED"
        private const val KEY_TASKS = "tasks"
        private const val KEY_HABITS = "habits"
        private const val KEY_DONE = "done"
        private const val KEY_SETTINGS = "settings"
        private const val KEY_LAST_DAY = "last_habit_day"
        private const val KEY_TASK_HISTORY = "task_name_history"
        private const val KEY_ACTIVE_TASK_ID = "active_timed_task_id"
        private const val KEY_MANUAL_TIMING_MIGRATED = "manual_timing_migrated"
    }

    fun nowTime(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    fun getTasks(): MutableList<TaskItem> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<TaskItem>>() {}.type
        val list: MutableList<TaskItem> = try {
            gson.fromJson(raw, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
        return list
    }

    fun saveTasks(tasks: List<TaskItem>) {
        prefs.edit().putString(KEY_TASKS, gson.toJson(tasks)).apply()
    }

    fun addTask(
        title: String,
        priority: Priority,
        timingMode: TimingMode? = null,
        durationMinutes: Int = 25
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val tasks = getTasks()
        tasks.add(
            TaskItem(
                "t_${System.currentTimeMillis()}",
                cleanTitle,
                priority,
                nowTime(),
                timingMode,
                durationMinutes.coerceIn(1, 360),
                if (timingMode == TimingMode.TIMER) durationMinutes.coerceIn(1, 360) * 60_000L else null
            )
        )
        saveTasks(tasks)
        rememberTaskName(cleanTitle)
    }

    fun rememberTaskName(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val names = getTaskHistory().toMutableList()
        names.removeAll { it.equals(clean, ignoreCase = true) }
        names.add(0, clean)
        prefs.edit().putString(KEY_TASK_HISTORY, gson.toJson(names.take(100))).apply()
    }

    fun getTaskHistory(): List<String> {
        val raw = prefs.getString(KEY_TASK_HISTORY, null)
        if (raw == null) {
            // On upgrade, seed suggestions from tasks already in the user's local queue and Done list.
            val seeded = (getTasks().map { it.title } + getDone().map { it.title })
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase(Locale.getDefault()) }
                .take(100)
            prefs.edit().putString(KEY_TASK_HISTORY, gson.toJson(seeded)).apply()
            return seeded
        }
        val type = object : TypeToken<List<String>>() {}.type
        return try { gson.fromJson<List<String>>(raw, type) ?: emptyList() }
        catch (_: Exception) { emptyList() }
    }

    fun getTaskSuggestions(prefix: String): List<String> {
        val query = prefix.trim()
        if (query.isEmpty()) return emptyList()
        return getTaskHistory().filter { it.startsWith(query, ignoreCase = true) }.take(8)
    }

    private fun durationFor(task: TaskItem): Int =
        task.durationMinutes.takeIf { it in 1..360 } ?: 25

    /**
     * Keeps one task active at a time. When the queue head changes, the old task
     * is paused and its remaining/elapsed time is persisted before the new head starts.
     */
    // Timers are user-started from the Focus card; rendering the queue never starts them.
    fun syncActiveTiming(now: Long = System.currentTimeMillis()) = Unit

    fun startTaskTiming(id: String, mode: TimingMode, durationMinutes: Int): TaskItem? {
        val tasks = getTasks()
        val index = tasks.indexOfFirst { it.id == id }
        if (index < 0) return null
        val now = System.currentTimeMillis()
        // FocusPulse runs one focus clock at a time. Pause any other task before starting this one.
        tasks.indices.forEach { otherIndex ->
            if (otherIndex != index) {
                val other = tasks[otherIndex]
                val otherStarted = other.startedAtMillis
                if (otherStarted != null) {
                    tasks[otherIndex] = if ((other.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER) {
                        other.copy(startedAtMillis = null, timerEndAtMillis = null,
                            remainingMillis = ((other.timerEndAtMillis ?: now) - now).coerceAtLeast(0L))
                    } else {
                        other.copy(startedAtMillis = null,
                            elapsedMillis = other.elapsedMillis + (now - otherStarted).coerceAtLeast(0L))
                    }
                }
            }
        }
        val duration = durationMinutes.coerceIn(1, 360)
        val item = tasks[index].copy(
            timingMode = mode,
            durationMinutes = duration,
            remainingMillis = if (mode == TimingMode.TIMER) duration * 60_000L else null,
            elapsedMillis = 0L,
            startedAtMillis = now,
            timerEndAtMillis = if (mode == TimingMode.TIMER) now + duration * 60_000L else null
        )
        tasks[index] = item
        saveTasks(tasks)
        prefs.edit().putString(KEY_ACTIVE_TASK_ID, id).apply()
        return item
    }

    fun pauseTaskTiming(id: String): TaskItem? {
        val tasks = getTasks()
        val index = tasks.indexOfFirst { it.id == id }
        if (index < 0) return null
        val item = tasks[index]
        val started = item.startedAtMillis ?: return item
        val now = System.currentTimeMillis()
        val mode = item.timingMode ?: TimingMode.STOPWATCH
        val paused = if (mode == TimingMode.TIMER) {
            val remaining = ((item.timerEndAtMillis ?: now) - now).coerceAtLeast(0L)
            item.copy(startedAtMillis = null, timerEndAtMillis = null, remainingMillis = remaining)
        } else {
            item.copy(startedAtMillis = null, elapsedMillis = item.elapsedMillis + (now - started).coerceAtLeast(0L))
        }
        tasks[index] = paused
        saveTasks(tasks)
        return paused
    }

    fun resumeTaskTiming(id: String): TaskItem? {
        val tasks = getTasks()
        val index = tasks.indexOfFirst { it.id == id }
        if (index < 0) return null
        val item = tasks[index]
        if (item.startedAtMillis != null) return item
        val now = System.currentTimeMillis()
        tasks.indices.forEach { otherIndex ->
            if (otherIndex != index) {
                val other = tasks[otherIndex]
                val otherStarted = other.startedAtMillis
                if (otherStarted != null) {
                    tasks[otherIndex] = if ((other.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER) {
                        other.copy(startedAtMillis = null, timerEndAtMillis = null,
                            remainingMillis = ((other.timerEndAtMillis ?: now) - now).coerceAtLeast(0L))
                    } else {
                        other.copy(startedAtMillis = null,
                            elapsedMillis = other.elapsedMillis + (now - otherStarted).coerceAtLeast(0L))
                    }
                }
            }
        }
        val mode = item.timingMode ?: TimingMode.STOPWATCH
        val remaining = item.remainingMillis ?: item.durationMinutes.coerceIn(1, 360) * 60_000L
        val resumed = item.copy(
            startedAtMillis = now,
            timerEndAtMillis = if (mode == TimingMode.TIMER) now + remaining else null
        )
        tasks[index] = resumed
        saveTasks(tasks)
        return resumed
    }

    fun stopTaskTiming(id: String): TaskItem? {
        val tasks = getTasks()
        val index = tasks.indexOfFirst { it.id == id }
        if (index < 0) return null
        val item = tasks[index]
        val stopped = if (item.startedAtMillis != null) {
            val now = System.currentTimeMillis()
            if ((item.timingMode ?: TimingMode.STOPWATCH) == TimingMode.TIMER) {
                item.copy(startedAtMillis = null, timerEndAtMillis = null,
                    remainingMillis = ((item.timerEndAtMillis ?: now) - now).coerceAtLeast(0L))
            } else {
                item.copy(startedAtMillis = null, elapsedMillis = item.elapsedMillis + (now - item.startedAtMillis).coerceAtLeast(0L))
            }
        } else item
        tasks[index] = stopped.copy(timingMode = null, remainingMillis = null, elapsedMillis = 0L,
            startedAtMillis = null, timerEndAtMillis = null)
        saveTasks(tasks)
        prefs.edit().remove(KEY_ACTIVE_TASK_ID).apply()
        return tasks[index]
    }

    fun continueTopTimer(): TaskItem? {
        val top = getTasks().firstOrNull() ?: return null
        return startTaskTiming(top.id, TimingMode.TIMER, top.durationMinutes)
    }

    fun continueTopTimer(): TaskItem? {
        val tasks = getTasks()
        if (tasks.isEmpty()) return null
        val top = tasks.first()
        if ((top.timingMode ?: TimingMode.STOPWATCH) != TimingMode.TIMER) return null
        val duration = durationFor(top) * 60_000L
        val now = System.currentTimeMillis()
        val updated = top.copy(
            remainingMillis = duration,
            elapsedMillis = 0L,
            startedAtMillis = now,
            timerEndAtMillis = now + duration
        )
        tasks[0] = updated
        saveTasks(tasks)
        prefs.edit().putString(KEY_ACTIVE_TASK_ID, updated.id).apply()
        return updated
    }

    fun completeTopTask(): TaskItem? {
        val tasks = getTasks()
        if (tasks.isEmpty()) return null
        val top = tasks.removeAt(0)
        saveTasks(tasks)
        val done = getDone()
        done.add(0, DoneItem(top.id, top.title, top.priority, nowTime()))
        saveDone(done)
        return top
    }

    fun completeTaskById(id: String): TaskItem? {
        val tasks = getTasks()
        val idx = tasks.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val item = tasks.removeAt(idx)
            saveTasks(tasks)
            val done = getDone()
            done.add(0, DoneItem(item.id, item.title, item.priority, nowTime()))
            saveDone(done)
            return item
        }
        return null
    }

    // Manual order is the source of truth for priority and the next focus task.
    // Persist the entire list, including the first (spotlight) task.
    fun saveQueueOrder(orderedTasks: List<TaskItem>) {
        saveTasks(orderedTasks)
    }

    fun reorderTasks(fromId: String, toId: String) {
        val tasks = getTasks()
        val from = tasks.indexOfFirst { it.id == fromId }
        val to = tasks.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0 || from == to) return
        val moved = tasks.removeAt(from)
        tasks.add(to, moved)
        saveTasks(tasks)
    }

    fun deleteTaskById(id: String) {
        val tasks = getTasks()
        tasks.removeAll { it.id == id }
        saveTasks(tasks)
    }

    fun promoteTaskToTop(id: String) {
        val tasks = getTasks()
        val idx = tasks.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val item = tasks.removeAt(idx).copy(priority = Priority.URGENT)
            tasks.add(0, item)
            prefs.edit().putString(KEY_TASKS, gson.toJson(tasks)).apply()
        }
    }

    fun skipTopTask() {
        val tasks = getTasks()
        if (tasks.size <= 1) return
        val first = tasks.removeAt(0)
        val adjusted = if (first.priority == Priority.URGENT && tasks.first().priority != Priority.URGENT) {
            first.copy(priority = Priority.HIGH)
        } else {
            first
        }
        tasks.add(adjusted)
        prefs.edit().putString(KEY_TASKS, gson.toJson(tasks)).apply()
    }

    fun getHabits(): MutableList<HabitItem> {
        resetHabitsIfNewDay()
        val raw = prefs.getString(KEY_HABITS, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<HabitItem>>() {}.type
        return try {
            gson.fromJson(raw, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun resetHabitsIfNewDay() {
        val today = todayKey()
        val lastDay = prefs.getString(KEY_LAST_DAY, null)
        if (lastDay != null && lastDay != today) {
            val raw = prefs.getString(KEY_HABITS, null)
            if (raw != null) {
                val type = object : TypeToken<MutableList<HabitItem>>() {}.type
                val list: MutableList<HabitItem> = try {
                    gson.fromJson(raw, type) ?: mutableListOf()
                } catch (_: Exception) {
                    mutableListOf()
                }
                val updated = list.map { h ->
                    val newStreak = if (h.doneToday) h.streak else 0
                    h.copy(streak = newStreak, doneToday = false)
                }
                prefs.edit().putString(KEY_HABITS, gson.toJson(updated)).apply()
            }
        }
        prefs.edit().putString(KEY_LAST_DAY, today).apply()
    }

    fun saveHabits(habits: List<HabitItem>) {
        prefs.edit().putString(KEY_HABITS, gson.toJson(habits)).apply()
    }

    fun addHabit(title: String) {
        val habits = getHabits()
        habits.add(0, HabitItem("h_${System.currentTimeMillis()}", title.trim(), 0, false))
        saveHabits(habits)
    }

    fun toggleHabit(id: String) {
        val habits = getHabits()
        val idx = habits.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val h = habits[idx]
            val nowDone = !h.doneToday
            val streak = if (nowDone) h.streak + 1 else (h.streak - 1).coerceAtLeast(0)
            habits[idx] = h.copy(doneToday = nowDone, streak = streak)
            saveHabits(habits)
        }
    }

    fun deleteHabit(id: String) {
        val habits = getHabits()
        habits.removeAll { it.id == id }
        saveHabits(habits)
    }

    fun getDone(): MutableList<DoneItem> {
        val raw = prefs.getString(KEY_DONE, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<DoneItem>>() {}.type
        return try {
            gson.fromJson(raw, type) ?: mutableListOf()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveDone(done: List<DoneItem>) {
        prefs.edit().putString(KEY_DONE, gson.toJson(done)).apply()
    }

    fun restoreDone(id: String) {
        val done = getDone()
        val idx = done.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val item = done.removeAt(idx)
            saveDone(done)
            addTask(item.title, item.priority)
        }
    }

    fun clearDone() {
        saveDone(emptyList())
    }

    fun getSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return try {
            gson.fromJson(raw, AppSettings::class.java) ?: AppSettings()
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, gson.toJson(settings)).apply()
    }
}
