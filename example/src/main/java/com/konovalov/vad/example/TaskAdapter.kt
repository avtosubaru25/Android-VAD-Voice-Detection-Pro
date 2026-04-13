package com.konovalov.vad.example

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textview.MaterialTextView

class TaskAdapter(
    private val tasks: MutableList<Task>,
    private val onTaskChanged: (Task) -> Unit
) : RecyclerView.Adapter<TaskAdapter.TaskViewHolder>() {

    class TaskViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val taskNumberText: MaterialTextView = itemView.findViewById(R.id.taskNumberText)
        val titleEditText: TextInputEditText = itemView.findViewById(R.id.titleEditText)
        val descriptionEditText: TextInputEditText = itemView.findViewById(R.id.descriptionEditText)
        val prioritySpinner: Spinner = itemView.findViewById(R.id.prioritySpinner)
        val statusSpinner: Spinner = itemView.findViewById(R.id.statusSpinner)
        val deadlineEditText: TextInputEditText = itemView.findViewById(R.id.deadlineEditText)
        val assigneeEditText: TextInputEditText = itemView.findViewById(R.id.assigneeEditText)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_task, parent, false)
        return TaskViewHolder(view)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        val task = tasks[position]
        
        // Set task number
        holder.taskNumberText.text = "Задача #${position + 1}"
        
        // Set up text fields
        holder.titleEditText.setText(task.title)
        holder.descriptionEditText.setText(task.description)
        holder.deadlineEditText.setText(task.deadline)
        holder.assigneeEditText.setText(task.assignee)
        
        // Set up priority spinner
        val priorityAdapter = ArrayAdapter.createFromResource(
            holder.itemView.context,
            R.array.priority_options,
            android.R.layout.simple_spinner_item
        )
        priorityAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        holder.prioritySpinner.adapter = priorityAdapter
        
        val priorityPosition = when (task.priority) {
            Task.PRIORITY_HIGH -> 0
            Task.PRIORITY_MEDIUM -> 1
            Task.PRIORITY_LOW -> 2
            else -> 1
        }
        holder.prioritySpinner.setSelection(priorityPosition)
        
        // Set up status spinner
        val statusAdapter = ArrayAdapter.createFromResource(
            holder.itemView.context,
            R.array.status_options,
            android.R.layout.simple_spinner_item
        )
        statusAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        holder.statusSpinner.adapter = statusAdapter
        
        val statusPosition = when (task.status) {
            Task.STATUS_PENDING -> 0
            Task.STATUS_IN_PROGRESS -> 1
            Task.STATUS_COMPLETED -> 2
            else -> 0
        }
        holder.statusSpinner.setSelection(statusPosition)
        
        // Set up text change listeners
        holder.titleEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                task.title = s.toString()
                onTaskChanged(task)
            }
        })
        
        holder.descriptionEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                task.description = s.toString()
                onTaskChanged(task)
            }
        })
        
        holder.deadlineEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                task.deadline = s.toString()
                onTaskChanged(task)
            }
        })
        
        holder.assigneeEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                task.assignee = s.toString()
                onTaskChanged(task)
            }
        })
        
        // Set up spinner listeners
        holder.prioritySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                task.priority = when (position) {
                    0 -> Task.PRIORITY_HIGH
                    1 -> Task.PRIORITY_MEDIUM
                    2 -> Task.PRIORITY_LOW
                    else -> Task.PRIORITY_MEDIUM
                }
                onTaskChanged(task)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        
        holder.statusSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                task.status = when (position) {
                    0 -> Task.STATUS_PENDING
                    1 -> Task.STATUS_IN_PROGRESS
                    2 -> Task.STATUS_COMPLETED
                    else -> Task.STATUS_PENDING
                }
                onTaskChanged(task)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    override fun getItemCount(): Int = tasks.size
}