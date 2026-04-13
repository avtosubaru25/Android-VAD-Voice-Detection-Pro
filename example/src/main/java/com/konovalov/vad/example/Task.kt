package com.konovalov.vad.example

data class Task(
    var id: String = "",
    var title: String = "",
    var description: String = "",
    var priority: String = "Средний", // Высокий, Средний, Низкий
    var status: String = "Ожидает", // Ожидает, В работе, Выполнено
    var deadline: String = "",
    var assignee: String = "",
    var createdAt: String = "",
    var updatedAt: String = ""
) {
    companion object {
        const val PRIORITY_HIGH = "Высокий"
        const val PRIORITY_MEDIUM = "Средний"
        const val PRIORITY_LOW = "Низкий"
        
        const val STATUS_PENDING = "Ожидает"
        const val STATUS_IN_PROGRESS = "В работе"
        const val STATUS_COMPLETED = "Выполнено"
    }
}