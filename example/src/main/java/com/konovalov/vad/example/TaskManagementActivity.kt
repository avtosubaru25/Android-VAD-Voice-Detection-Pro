package com.konovalov.vad.example

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class TaskManagementActivity : AppCompatActivity() {
    
    private lateinit var toolbar: MaterialToolbar
    private lateinit var tasksRecyclerView: RecyclerView
    private lateinit var saveToBitrixButton: MaterialButton
    private lateinit var totalTasksText: MaterialTextView
    private lateinit var completedTasksText: MaterialTextView
    private lateinit var pendingTasksText: MaterialTextView
    
    private lateinit var taskAdapter: TaskAdapter
    private val tasks = mutableListOf<Task>()
    private val gson = Gson()
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_task_management)
        
        initViews()
        setupRecyclerView()
        loadTasksFromSummary()
        updateStatistics()
    }
    
    private fun initViews() {
        toolbar = findViewById(R.id.toolbar)
        tasksRecyclerView = findViewById(R.id.tasksRecyclerView)
        saveToBitrixButton = findViewById(R.id.saveToBitrixButton)
        totalTasksText = findViewById(R.id.totalTasksText)
        completedTasksText = findViewById(R.id.completedTasksText)
        pendingTasksText = findViewById(R.id.pendingTasksText)
        
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Управление задачами"
        
        toolbar.setNavigationOnClickListener {
            finish()
        }
        
        saveToBitrixButton.setOnClickListener {
            saveToBitrix()
        }
    }
    
    private fun setupRecyclerView() {
        taskAdapter = TaskAdapter(tasks) { task ->
            updateStatistics()
        }
        tasksRecyclerView.layoutManager = LinearLayoutManager(this)
        tasksRecyclerView.adapter = taskAdapter
    }
    
    private fun loadTasksFromSummary() {
        try {
            val summaryFile = File(filesDir, "_summary.json")
            if (summaryFile.exists()) {
                val summaryContent = summaryFile.readText()
                val summaryData = gson.fromJson(summaryContent, Map::class.java)
                
                // Extract tasks from summary
                val summaryText = summaryData["summary"] as? String ?: ""
                val extractedTasks = extractTasksFromSummary(summaryText)
                
                tasks.clear()
                tasks.addAll(extractedTasks)
                taskAdapter.notifyDataSetChanged()
            } else {
                // Create sample tasks if no summary exists
                createSampleTasks()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Ошибка загрузки задач: ${e.message}", Toast.LENGTH_SHORT).show()
            createSampleTasks()
        }
    }
    
    private fun extractTasksFromSummary(summaryText: String): List<Task> {
        val extractedTasks = mutableListOf<Task>()
        val lines = summaryText.split("\n")
        var taskCounter = 1
        
        for (line in lines) {
            val trimmedLine = line.trim()
            if (trimmedLine.startsWith("- ") || trimmedLine.startsWith("• ") || 
                trimmedLine.matches(Regex("\\d+\\..+"))) {
                
                val taskTitle = trimmedLine.removePrefix("- ")
                    .removePrefix("• ")
                    .replaceFirst(Regex("^\\d+\\.\\s*"), "")
                    .trim()
                
                if (taskTitle.isNotEmpty()) {
                    val task = Task(
                        id = "task_${taskCounter}",
                        title = taskTitle,
                        description = "Задача извлечена из резюме транскрипции",
                        priority = Task.PRIORITY_MEDIUM,
                        status = Task.STATUS_PENDING,
                        deadline = "",
                        assignee = "",
                        createdAt = getCurrentDateTime(),
                        updatedAt = getCurrentDateTime()
                    )
                    extractedTasks.add(task)
                    taskCounter++
                }
            }
        }
        
        return extractedTasks
    }
    
    private fun createSampleTasks() {
        tasks.clear()
        tasks.add(Task(
            id = "sample_1",
            title = "Пример задачи 1",
            description = "Описание примера задачи",
            priority = Task.PRIORITY_HIGH,
            status = Task.STATUS_PENDING,
            deadline = "",
            assignee = "",
            createdAt = getCurrentDateTime(),
            updatedAt = getCurrentDateTime()
        ))
        taskAdapter.notifyDataSetChanged()
    }
    
    private fun saveToBitrix() {
        try {
            // Validate that we have tasks to save
            if (tasks.isEmpty()) {
                Toast.makeText(this, "Нет задач для сохранения", Toast.LENGTH_SHORT).show()
                return
            }
            
            // Validate task data
            val validTasks = tasks.filter { task ->
                task.title.isNotBlank() && task.id.isNotBlank()
            }
            
            if (validTasks.isEmpty()) {
                Toast.makeText(this, "Нет валидных задач для сохранения", Toast.LENGTH_SHORT).show()
                return
            }
            
            val bitrixData = mapOf(
                "tasks" to validTasks,
                "export_date" to getCurrentDateTime(),
                "total_tasks" to validTasks.size,
                "completed_tasks" to validTasks.count { it.status == Task.STATUS_COMPLETED },
                "pending_tasks" to validTasks.count { it.status == Task.STATUS_PENDING },
                "in_progress_tasks" to validTasks.count { it.status == Task.STATUS_IN_PROGRESS },
                "app_version" to "1.0",
                "format_version" to "bitrix24_compatible"
            )
            
            val bitrixFile = File(filesDir, "_bitrix.json")
            val jsonString = gson.toJson(bitrixData)
            bitrixFile.writeText(jsonString)
            
            Toast.makeText(this, "Задачи сохранены в Bitrix24 формате! (${validTasks.size} задач)", Toast.LENGTH_LONG).show()
            
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Ошибка сохранения: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun updateStatistics() {
        val total = tasks.size
        val completed = tasks.count { it.status == Task.STATUS_COMPLETED }
        val pending = tasks.count { it.status == Task.STATUS_PENDING }
        
        totalTasksText.text = "Всего: $total"
        completedTasksText.text = "Выполнено: $completed"
        pendingTasksText.text = "Ожидает: $pending"
    }
    
    private fun getCurrentDateTime(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date())
    }
}