package com.shibili.focuspulse.ui

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.shibili.focuspulse.R
import com.shibili.focuspulse.model.DoneItem
import com.shibili.focuspulse.model.HabitItem
import com.shibili.focuspulse.model.Priority
import com.shibili.focuspulse.model.TaskItem
import com.shibili.focuspulse.model.TimingMode

class TaskAdapter(
    private val onPromote: (TaskItem) -> Unit,
    private val onDone: (TaskItem) -> Unit,
    private val onDelete: (TaskItem) -> Unit,
    private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
) : RecyclerView.Adapter<TaskAdapter.VH>() {

    private val items = mutableListOf<TaskItem>()

    fun submitList(list: List<TaskItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun moveItem(fromPosition: Int, toPosition: Int) {
        if (fromPosition !in items.indices || toPosition !in items.indices) return
        val moved = items.removeAt(fromPosition)
        items.add(toPosition, moved)
        notifyItemMoved(fromPosition, toPosition)
    }

    fun currentItems(): List<TaskItem> = items.toList()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvPriority: TextView = v.findViewById(R.id.tvItemPriority)
        val tvTime: TextView = v.findViewById(R.id.tvItemTime)
        val tvTitle: TextView = v.findViewById(R.id.tvItemTitle)
        val btnFocus: Button = v.findViewById(R.id.btnItemFocus)
        val dragHandle: TextView = v.findViewById(R.id.tvItemDragHandle)
        val btnDone: Button = v.findViewById(R.id.btnItemDone)
        val btnDelete: Button = v.findViewById(R.id.btnItemDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_task, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    private fun formatClock(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, seconds)
        else String.format("%02d:%02d", minutes, seconds)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        holder.tvTitle.text = item.title
        val now = System.currentTimeMillis()
        val mode = item.timingMode ?: TimingMode.STOPWATCH
        val duration = item.durationMinutes.takeIf { it in 1..360 } ?: 25
        val timingText = if (item.startedAtMillis == null) {
            if (mode == TimingMode.TIMER) "⏱ Timer • $duration min" else "◴ Stopwatch • ready"
        } else if (mode == TimingMode.TIMER) {
            val remaining = ((item.timerEndAtMillis ?: now) - now).coerceAtLeast(0L)
            "⏱ ${formatClock(remaining)} left"
        } else {
            val elapsed = item.elapsedMillis + (now - item.startedAtMillis).coerceAtLeast(0L)
            "◴ ${formatClock(elapsed)}"
        }
        holder.tvTime.text = timingText
        holder.tvPriority.text = "P${position + 1} • ${item.priority.name}"

        val (bgRes, txtRes) = when (item.priority) {
            Priority.URGENT -> R.color.rose_50 to R.color.rose_600
            Priority.HIGH -> R.color.amber_50 to R.color.amber_600
            Priority.NORMAL -> R.color.sky_50 to R.color.sky_600
        }
        holder.tvPriority.setBackgroundColor(ContextCompat.getColor(ctx, bgRes))
        holder.tvPriority.setTextColor(ContextCompat.getColor(ctx, txtRes))

        holder.btnFocus.visibility = View.GONE
        holder.dragHandle.setOnLongClickListener {
            onStartDrag(holder)
            true
        }
        holder.itemView.setOnLongClickListener {
            onStartDrag(holder)
            true
        }
        holder.btnFocus.setOnClickListener { onPromote(item) }
        holder.btnDone.setOnClickListener { onDone(item) }
        holder.btnDelete.setOnClickListener { onDelete(item) }
    }
}

class HabitAdapter(
    private val onToggle: (HabitItem) -> Unit,
    private val onDelete: (HabitItem) -> Unit
) : RecyclerView.Adapter<HabitAdapter.VH>() {

    private val items = mutableListOf<HabitItem>()

    fun submitList(list: List<HabitItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cbDone: CheckBox = v.findViewById(R.id.cbHabitDone)
        val tvTitle: TextView = v.findViewById(R.id.tvHabitTitle)
        val tvStreak: TextView = v.findViewById(R.id.tvHabitStreak)
        val btnDelete: Button = v.findViewById(R.id.btnHabitDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_habit, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.cbDone.setOnCheckedChangeListener(null)
        holder.cbDone.isChecked = item.doneToday
        holder.tvTitle.text = item.title
        holder.tvTitle.paintFlags = if (item.doneToday) {
            holder.tvTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        } else {
            holder.tvTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        }
        holder.tvStreak.text = "${item.streak} day streak"
        holder.cbDone.setOnCheckedChangeListener { _, _ -> onToggle(item) }
        holder.btnDelete.setOnClickListener { onDelete(item) }
    }
}

class DoneAdapter(
    private val onRestore: (DoneItem) -> Unit
) : RecyclerView.Adapter<DoneAdapter.VH>() {

    private val items = mutableListOf<DoneItem>()

    fun submitList(list: List<DoneItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvTitle: TextView = v.findViewById(R.id.tvDoneTitle)
        val tvTime: TextView = v.findViewById(R.id.tvDoneTime)
        val btnRestore: Button = v.findViewById(R.id.btnDoneRestore)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_done, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.title
        holder.tvTitle.paintFlags = holder.tvTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        holder.tvTime.text = "Done at ${item.completedAt}"
        holder.btnRestore.setOnClickListener { onRestore(item) }
    }
}
