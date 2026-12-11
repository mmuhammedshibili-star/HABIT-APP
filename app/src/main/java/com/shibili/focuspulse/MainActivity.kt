package com.shibili.focuspulse

import android.Manifest
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.ItemTouchHelper
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Spinner
import android.widget.AdapterView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.shibili.focuspulse.data.TaskStore
import com.shibili.focuspulse.model.Priority
import com.shibili.focuspulse.model.TimingMode
import com.shibili.focuspulse.scheduler.ReminderScheduler
import com.shibili.focuspulse.scheduler.TaskTimerScheduler
import com.shibili.focuspulse.service.OverlayService
import android.widget.NumberPicker
import com.shibili.focuspulse.ui.DoneAdapter
import com.shibili.focuspulse.ui.HabitAdapter
import com.shibili.focuspulse.ui.TaskAdapter

class MainActivity : AppCompatActivity() {

    private lateinit var store: TaskStore
    private lateinit var taskAdapter: TaskAdapter
    private lateinit var taskTouchHelper: ItemTouchHelper
    private lateinit var habitAdapter: HabitAdapter
    private lateinit var doneAdapter: DoneAdapter
    private var previewPlayer: MediaPlayer? = null
    private var completionPlayer: MediaPlayer? = null

    private var selectedPriority: Priority = Priority.URGENT
    private var captureHabitMode: Boolean = false

    private val timingTicker = Handler(Looper.getMainLooper())
    private val timingTick = object : Runnable {
        override fun run() {
            if (::taskAdapter.isInitialized) taskAdapter.notifyDataSetChanged()
            timingTicker.postDelayed(this, 1000L)
        }
    }

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            renderAll()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = TaskStore(this)
        requestNotificationPermissionIfNeeded()
        setupLists()
        setupListeners()
        ReminderScheduler.scheduleNext(this)
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE_FLOATING_TIMER))
        val filter = IntentFilter(TaskStore.ACTION_DATA_UPDATED)
        ContextCompat.registerReceiver(this, updateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        timingTicker.removeCallbacks(timingTick)
        timingTicker.post(timingTick)
        renderAll()
    }

    override fun onPause() {
        super.onPause()
        timingTicker.removeCallbacks(timingTick)
        try {
            unregisterReceiver(updateReceiver)
        } catch (_: Exception) {
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
    }

    private fun setupLists() {
        val rvQueue = findViewById<RecyclerView>(R.id.rvQueue)
        rvQueue.layoutManager = LinearLayoutManager(this)
        taskAdapter = TaskAdapter(
            onPromote = {
                store.promoteTaskToTop(it.id)
                renderAll()
            },
            onDone = {
                val completed = store.completeTaskById(it.id)
                renderAll()
                completed?.let { task -> showCompletionDialog(task.title) }
            },
            onDelete = {
                store.deleteTaskById(it.id)
                renderAll()
            },
            onStartDrag = { holder -> taskTouchHelper.startDrag(holder) }
        )
        rvQueue.adapter = taskAdapter
        val dragCallback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun isLongPressDragEnabled(): Boolean = false
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                taskAdapter.moveItem(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                store.saveQueueOrder(taskAdapter.currentItems())
                renderAll()
            }
        }
        taskTouchHelper = ItemTouchHelper(dragCallback)
        taskTouchHelper.attachToRecyclerView(rvQueue)

        val rvHabits = findViewById<RecyclerView>(R.id.rvHabits)
        rvHabits.layoutManager = LinearLayoutManager(this)
        habitAdapter = HabitAdapter(
            onToggle = {
                store.toggleHabit(it.id)
                renderAll()
            },
            onDelete = {
                store.deleteHabit(it.id)
                renderAll()
            }
        )
        rvHabits.adapter = habitAdapter

        val rvDone = findViewById<RecyclerView>(R.id.rvDone)
        rvDone.layoutManager = LinearLayoutManager(this)
        doneAdapter = DoneAdapter(
            onRestore = {
                store.restoreDone(it.id)
                renderAll()
            }
        )
        rvDone.adapter = doneAdapter
    }

    private fun setupListeners() {
        val etQuick = findViewById<AutoCompleteTextView>(R.id.etQuickTask)
        val historyAdapter = ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, store.getTaskHistory().toMutableList())
        etQuick.setAdapter(historyAdapter)
        etQuick.threshold = 1
        etQuick.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val matches = store.getTaskSuggestions(s?.toString().orEmpty())
                historyAdapter.clear()
                historyAdapter.addAll(matches)
                if (matches.isNotEmpty() && etQuick.hasFocus()) etQuick.showDropDown()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        val submitQuick = {
            val text = etQuick.text.toString().trim()
            if (text.isNotEmpty()) {
                if (captureHabitMode) {
                    store.addHabit(text)
                    Toast.makeText(this, "Habit added", Toast.LENGTH_SHORT).show()
                } else {
                    store.addTask(text, selectedPriority)
                    Toast.makeText(this, "Task captured", Toast.LENGTH_SHORT).show()
                }
                etQuick.text.clear()
                historyAdapter.clear()
                historyAdapter.addAll(store.getTaskHistory())
                ReminderScheduler.scheduleNext(this)
                renderAll()
            }
        }

        findViewById<Button>(R.id.btnQuickAdd).setOnClickListener { submitQuick() }
        etQuick.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitQuick()
                true
            } else false
        }

        findViewById<Button>(R.id.btnTypeTask).setOnClickListener {
            captureHabitMode = false
            renderQuickControls()
        }
        findViewById<Button>(R.id.btnTypeHabit).setOnClickListener {
            captureHabitMode = true
            renderQuickControls()
        }

        findViewById<Button>(R.id.btnPrioUrgent).setOnClickListener {
            selectedPriority = Priority.URGENT
            renderQuickControls()
        }
        findViewById<Button>(R.id.btnPrioHigh).setOnClickListener {
            selectedPriority = Priority.HIGH
            renderQuickControls()
        }
        findViewById<Button>(R.id.btnPrioNormal).setOnClickListener {
            selectedPriority = Priority.NORMAL
            renderQuickControls()
        }

        findViewById<Button>(R.id.btnFocusClock).setOnClickListener {
            val top = store.getTasks().firstOrNull()
            if (top == null) {
                Toast.makeText(this, "Add a task and move it to the top first", Toast.LENGTH_SHORT).show()
            } else if (top.timingMode != null) {
                // Reopen the existing running/paused clock instead of resetting its progress.
                startActivity(Intent(this, FocusModeActivity::class.java)
                    .putExtra(FocusModeActivity.EXTRA_TASK_ID, top.id))
            } else {
                showFocusModePicker(top.id)
            }
        }

        findViewById<Button>(R.id.btnSpotlightDone).setOnClickListener {
            val tasks = store.getTasks()
            if (tasks.isNotEmpty()) {
                val completed = store.completeTopTask()
                ReminderScheduler.scheduleNext(this)
                renderAll()
                completed?.let { task -> showCompletionDialog(task.title) }
            } else {
                val undone = store.getHabits().firstOrNull { !it.doneToday }
                if (undone != null) {
                    store.toggleHabit(undone.id)
                    renderAll()
                }
            }
        }

        findViewById<Button>(R.id.btnSpotlightSkip).setOnClickListener {
            store.skipTopTask()
            renderAll()
        }

        findViewById<Button>(R.id.btnTestOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                openOverlayPermissionSettings()
                Toast.makeText(this, "Please allow 'Display over other apps' first", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (store.getTasks().isEmpty() && store.getHabits().none { !it.doneToday }) {
                Toast.makeText(this, "Add a task first to test the pop-up", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
        }

        findViewById<Button>(R.id.btnBannerGrant).setOnClickListener { openOverlayPermissionSettings() }
        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener { openOverlayPermissionSettings() }
        findViewById<Button>(R.id.btnGrantExactAlarm).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            } else {
                Toast.makeText(this, "Exact alarms are already allowed on this Android version", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnPauseToggle).setOnClickListener {
            val cur = store.getSettings()
            store.saveSettings(cur.copy(paused = !cur.paused))
            ReminderScheduler.scheduleNext(this)
            renderAll()
        }

        findViewById<Button>(R.id.btnLangToggle).setOnClickListener {
            val cur = store.getSettings()
            store.saveSettings(cur.copy(malayalamUi = !cur.malayalamUi))
            renderAll()
        }

        val etHabit = findViewById<EditText>(R.id.etNewHabit)
        findViewById<Button>(R.id.btnAddHabit).setOnClickListener {
            val text = etHabit.text.toString().trim()
            if (text.isNotEmpty()) {
                store.addHabit(text)
                etHabit.text.clear()
                renderAll()
            }
        }

        findViewById<Button>(R.id.btnClearDone).setOnClickListener {
            store.clearDone()
            renderAll()
        }

        val setInterval = { mins: Int ->
            val cur = store.getSettings()
            store.saveSettings(cur.copy(intervalMinutes = mins))
            ReminderScheduler.scheduleNext(this)
            Toast.makeText(this, "Reminder interval set to $mins min", Toast.LENGTH_SHORT).show()
            renderAll()
        }
        findViewById<Button>(R.id.btnInt60).setOnClickListener { setInterval(60) }
        findViewById<Button>(R.id.btnInt30).setOnClickListener { setInterval(30) }
        findViewById<Button>(R.id.btnInt120).setOnClickListener { setInterval(120) }
        findViewById<Button>(R.id.btnInt1).setOnClickListener { setInterval(1) }

        val timerSoundSpinner = findViewById<Spinner>(R.id.spTimerSound)
        val timerSoundChoices = listOf("Uploaded notification sound", "Phone default notification")
        timerSoundSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, timerSoundChoices
        )
        timerSoundSpinner.setSelection(if (store.getSettings().timerSound == "device") 1 else 0)
        timerSoundSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val choice = if (position == 1) "device" else "uploaded"
                val current = store.getSettings()
                if (current.timerSound != choice) store.saveSettings(current.copy(timerSound = choice))
            }
        }
        findViewById<Button>(R.id.btnPreviewTimerSound).setOnClickListener {
            previewTimerSound()
        }

        findViewById<SwitchMaterial>(R.id.swHabitFallback).setOnCheckedChangeListener { _, checked ->
            val cur = store.getSettings()
            if (cur.habitFallback != checked) {
                store.saveSettings(cur.copy(habitFallback = checked))
            }
        }
        findViewById<SwitchMaterial>(R.id.swQuietHours).setOnCheckedChangeListener { _, checked ->
            val cur = store.getSettings()
            if (cur.quietHours != checked) {
                store.saveSettings(cur.copy(quietHours = checked))
            }
        }
        findViewById<SwitchMaterial>(R.id.swVibrate).setOnCheckedChangeListener { _, checked ->
            val cur = store.getSettings()
            if (cur.vibrate != checked) {
                store.saveSettings(cur.copy(vibrate = checked))
            }
        }

        findViewById<SwitchMaterial>(R.id.swFloatingTimer).setOnCheckedChangeListener { _, checked ->
            val cur = store.getSettings()
            if (cur.floatingTimerEnabled != checked) {
                store.saveSettings(cur.copy(floatingTimerEnabled = checked))
            }
            if (!checked) {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE_FLOATING_TIMER))
            }
        }

        val tabFocus = findViewById<LinearLayout>(R.id.tabFocus)
        val tabHabits = findViewById<LinearLayout>(R.id.tabHabits)
        val tabDone = findViewById<LinearLayout>(R.id.tabDone)
        val tabSettings = findViewById<LinearLayout>(R.id.tabSettings)

        findViewById<BottomNavigationView>(R.id.bottomNav).setOnItemSelectedListener { item ->
            tabFocus.visibility = if (item.itemId == R.id.nav_focus) View.VISIBLE else View.GONE
            tabHabits.visibility = if (item.itemId == R.id.nav_habits) View.VISIBLE else View.GONE
            tabDone.visibility = if (item.itemId == R.id.nav_done) View.VISIBLE else View.GONE
            tabSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            true
        }
    }

    private fun showCompletionDialog(taskTitle: String) {
        val quotes = listOf(
            "Small steps every day lead to big changes.",
            "Consistency beats intensity. You showed up.",
            "You kept a promise to yourself. That matters.",
            "Progress is built one finished task at a time.",
            "Today, you turned intention into action.",
            "One win at a time. Keep your momentum."
        )
        val view = layoutInflater.inflate(R.layout.dialog_completion, null)
        view.findViewById<TextView>(R.id.tvCompletionTask).text = taskTitle
        view.findViewById<TextView>(R.id.tvCompletionQuote).text = "“${quotes.random()}”"
        val dialog = AlertDialog.Builder(this).setView(view).create()
        view.findViewById<Button>(R.id.btnCompletionContinue).setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            try { completionPlayer?.release() } catch (_: Exception) {}
            completionPlayer = null
        }
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        view.findViewById<View>(R.id.tvCompletionIcon).apply {
            scaleX = 0.72f
            scaleY = 0.72f
            alpha = 0f
            animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420L).start()
        }
        playCompletionSound()
    }

    private fun playCompletionSound() {
        try {
            completionPlayer?.release()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: return
            val player = MediaPlayer()
            completionPlayer = player
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(this, uri)
            player.isLooping = false
            player.setOnCompletionListener {
                it.release()
                if (completionPlayer === it) completionPlayer = null
            }
            player.prepare()
            player.start()
        } catch (_: Exception) {
            try { completionPlayer?.release() } catch (_: Exception) {}
            completionPlayer = null
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun renderQuickControls() {
        val priorityRow = findViewById<LinearLayout>(R.id.priorityRow)
        priorityRow.visibility = if (captureHabitMode) View.GONE else View.VISIBLE

        fun stylePriorityButton(id: Int, priority: Priority, selectedColor: Int) {
            val button = findViewById<Button>(id)
            val selected = selectedPriority == priority
            val background = if (selected) selectedColor else R.color.slate_100
            val foreground = if (selected) R.color.white else R.color.slate_700
            // Material buttons use backgroundTint; setBackgroundColor alone is overridden by it.
            button.backgroundTintList = ContextCompat.getColorStateList(this, background)
            button.setTextColor(ContextCompat.getColor(this, foreground))
            button.isSelected = selected
            button.alpha = if (selected) 1f else 0.92f
        }

        stylePriorityButton(R.id.btnPrioUrgent, Priority.URGENT, R.color.rose_600)
        stylePriorityButton(R.id.btnPrioHigh, Priority.HIGH, R.color.amber_600)
        stylePriorityButton(R.id.btnPrioNormal, Priority.NORMAL, R.color.sky_600)

        val taskButton = findViewById<Button>(R.id.btnTypeTask)
        val habitButton = findViewById<Button>(R.id.btnTypeHabit)
        val taskSelected = !captureHabitMode
        taskButton.backgroundTintList = ContextCompat.getColorStateList(
            this, if (taskSelected) R.color.indigo_50 else R.color.white
        )
        taskButton.setTextColor(ContextCompat.getColor(
            this, if (taskSelected) R.color.indigo_700 else R.color.slate_700
        ))
        habitButton.backgroundTintList = ContextCompat.getColorStateList(
            this, if (captureHabitMode) R.color.indigo_50 else R.color.white
        )
        habitButton.setTextColor(ContextCompat.getColor(
            this, if (captureHabitMode) R.color.indigo_700 else R.color.slate_700
        ))
    }

    private fun renderAll() {
        TaskTimerScheduler.schedule(this)
        val settings = store.getSettings()
        val ml = settings.malayalamUi
        val hasOverlay = Settings.canDrawOverlays(this)

        findViewById<LinearLayout>(R.id.bannerPermission).visibility = if (hasOverlay) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvOverlayPermStatus).text =
            if (hasOverlay) "Display Over Other Apps: Granted" else "Display Over Other Apps: Not Granted"

        findViewById<TextView>(R.id.tvSubtitle).text = if (ml) "ഒരു സമയം ഒരു ടാസ്ക്" else "One task at a time"
        findViewById<Button>(R.id.btnLangToggle).text = if (ml) "EN" else "ML"
        findViewById<Button>(R.id.btnPauseToggle).text = when {
            settings.paused && ml -> "നിർത്തി"
            settings.paused -> "Paused"
            ml -> "സജീവം"
            else -> "Active"
        }

        findViewById<TextView>(R.id.lblQuickCapture).text = if (ml) "വേഗം ടാസ്ക് ചേർക്കുക" else "QUICK CAPTURE"
        findViewById<EditText>(R.id.etQuickTask).hint = if (ml) "മനസ്സിൽ വന്ന ടാസ്ക് എഴുതൂ..." else "What just popped into your mind?"
        findViewById<TextView>(R.id.lblNowFocusing).text = if (ml) "ഇപ്പോൾ ചെയ്യേണ്ട ടാസ്ക്" else "NOW FOCUSING ON"
        findViewById<TextView>(R.id.lblQueueTitle).text = if (ml) "പ്രയോറിറ്റി ക്രമം — പിടിച്ച് വലിക്കുക" else "DRAG TO SET PRIORITY (TOP = NEXT FOCUS)"
        findViewById<Button>(R.id.btnSpotlightDone).text = if (ml) "ചെയ്തു തീർത്തു" else "Mark Done"
        findViewById<Button>(R.id.btnSpotlightSkip).text = if (ml) "മാറ്റിവയ്ക്കുക" else "Skip"

        findViewById<Button>(R.id.btnFocusClock).contentDescription =
            if (ml) "ഫോക്കസ് ടൈമർ തുറക്കുക" else "Open focus timer"

        renderQuickControls()

        // Spotlight + Queue
        val tasks = store.getTasks()
        val habits = store.getHabits()
        val tvTitle = findViewById<TextView>(R.id.tvSpotlightTitle)
        val tvPrio = findViewById<TextView>(R.id.tvSpotlightPriority)

        if (tasks.isNotEmpty()) {
            val top = tasks.first()
            tvTitle.text = top.title
            tvPrio.visibility = View.VISIBLE
            tvPrio.text = "#1 • ${top.priority.name}"
            val color = when (top.priority) {
                Priority.URGENT -> R.color.rose_600
                Priority.HIGH -> R.color.amber_600
                Priority.NORMAL -> R.color.sky_600
            }
            tvPrio.setBackgroundColor(ContextCompat.getColor(this, color))
        } else {
            val undoneHabit = if (settings.habitFallback) habits.firstOrNull { !it.doneToday } else null
            if (undoneHabit != null) {
                tvTitle.text = undoneHabit.title
                tvPrio.visibility = View.VISIBLE
                tvPrio.text = "HABIT"
                tvPrio.setBackgroundColor(ContextCompat.getColor(this, R.color.emerald_600))
            } else {
                tvTitle.text = if (ml) "എല്ലാ ടാസ്കുകളും തീർത്തു!" else "All priority tasks cleared!"
                tvPrio.visibility = View.GONE
            }
        }

        // One ordered list controls both the visible cards and the spotlight.
        // The first card is draggable too; moving it changes the next focus task.
        findViewById<TextView>(R.id.tvQueueCount).text = tasks.size.toString()
        findViewById<TextView>(R.id.tvQueueEmpty).visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
        taskAdapter.submitList(tasks)

        // Habits
        val doneHabits = habits.count { it.doneToday }
        val pct = if (habits.isNotEmpty()) (doneHabits * 100) / habits.size else 0
        findViewById<TextView>(R.id.tvHabitProgress).text = "$doneHabits / ${habits.size} Done Today"
        findViewById<TextView>(R.id.tvHabitPct).text = "$pct%"
        habitAdapter.submitList(habits)

        // Done
        val doneList = store.getDone()
        findViewById<TextView>(R.id.tvDoneHeader).text = "${doneList.size} Tasks Finished"
        doneAdapter.submitList(doneList)

        // Settings
        findViewById<SwitchMaterial>(R.id.swHabitFallback).isChecked = settings.habitFallback
        findViewById<SwitchMaterial>(R.id.swQuietHours).isChecked = settings.quietHours
        findViewById<SwitchMaterial>(R.id.swVibrate).isChecked = settings.vibrate
        findViewById<SwitchMaterial>(R.id.swFloatingTimer).isChecked = settings.floatingTimerEnabled != false

        val highlightInt = { id: Int, mins: Int ->
            val btn = findViewById<Button>(id)
            val active = settings.intervalMinutes == mins
            btn.setBackgroundColor(ContextCompat.getColor(this, if (active) R.color.indigo_600 else R.color.slate_100))
            btn.setTextColor(ContextCompat.getColor(this, if (active) R.color.white else R.color.slate_700))
        }
        highlightInt(R.id.btnInt60, 60)
        highlightInt(R.id.btnInt30, 30)
        highlightInt(R.id.btnInt120, 120)
        highlightInt(R.id.btnInt1, 1)
    }
    private fun showFocusModePicker(taskId: String) {
        val modes = arrayOf("Timer (countdown)", "Stopwatch (count up)")
        AlertDialog.Builder(this)
            .setTitle("Choose focus clock")
            .setItems(modes) { _, which ->
                if (which == 0) showTimerDurationPicker(taskId) else startFocus(taskId, TimingMode.STOPWATCH, 25)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTimerDurationPicker(taskId: String) {
        val picker = NumberPicker(this).apply {
            minValue = 1
            maxValue = 180
            value = 25
            setFormatter { "$it min" }
        }
        AlertDialog.Builder(this)
            .setTitle("Choose timer duration")
            .setView(picker)
            .setPositiveButton("Start") { _, _ -> startFocus(taskId, TimingMode.TIMER, picker.value) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startFocus(taskId: String, mode: TimingMode, minutes: Int) {
        val started = store.startTaskTiming(taskId, mode, minutes) ?: return
        TaskTimerScheduler.schedule(this)
        val intent = Intent(this, FocusModeActivity::class.java).putExtra(FocusModeActivity.EXTRA_TASK_ID, started.id)
        startActivity(intent)
    }


    private fun previewTimerSound() {
        try {
            previewPlayer?.release()
            val player = MediaPlayer()
            previewPlayer = player
            val soundUri = if (store.getSettings().timerSound == "device") {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            } else {
                Uri.parse("android.resource://$packageName/${R.raw.timer_notification}")
            } ?: return

            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(this, soundUri)
            player.isLooping = false
            player.setOnCompletionListener {
                it.release()
                if (previewPlayer === it) previewPlayer = null
            }
            player.prepare()
            player.start()
        } catch (_: Exception) {
            previewPlayer?.release()
            previewPlayer = null
            Toast.makeText(this, "Could not preview this sound", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStop() {
        previewPlayer?.release()
        previewPlayer = null
        try { completionPlayer?.release() } catch (_: Exception) {}
        completionPlayer = null
        super.onStop()
    }


}
