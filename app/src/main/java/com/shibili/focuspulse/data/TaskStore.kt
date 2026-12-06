package com.shibili.focuspulse.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.shibili.focuspulse.model.AppSettings
import com.shibili.focuspulse.model.DoneItem
import com.shibili.focuspulse.model.HabitItem
import com.shibili.focuspulse.model.Priority
import com.shibili.focuspulse.model.TaskItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TaskStore(context: Context) {

    private val prefs = context.getSharedPreferences("focuspulse_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        const val ACTION_DATA_UPDATED = "com.shibili.focuspulse.DATA_UPDATED"
        private const val KEY_TASKS = "tasks"
        private const val KEY_HABITS = "habits"
        private const val KEY_DONE = "done"
        private const val KEY_SETTINGS = "settings"
        private const val KEY_LAST_DAY = "last_habit_day"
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

    fun addTask(title: String, priority: Priority) {
        val tasks = getTasks()
        tasks.add(TaskItem("t_${System.currentTimeMillis()}", title.trim(), priority, nowTime()))
        saveTasks(tasks)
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

    // The list order is the single source of truth for priority and next focus.
    // Save every task, including the current spotlight item, in the exact dragged order.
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
