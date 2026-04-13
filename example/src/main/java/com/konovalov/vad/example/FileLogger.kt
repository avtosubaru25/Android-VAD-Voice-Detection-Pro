package com.konovalov.vad.example

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.*

/**
 * Логгер, который пишет логи одновременно в:
 * 1. Android Logcat (для adb)
 * 2. Файл в папке CrazyBunny (для просмотра позже)
 */
object FileLogger {

    private const val TAG = "FileLogger"
    private var logFile: File? = null
    private var logWriter: PrintWriter? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    /**
     * Инициализация логгера с созданием файла в CrazyBunny
     */
    fun init(context: Context) {
        try {
            val crazyBunnyDir = FileUtils.getCrazyBunnyDir(context)
            if (!crazyBunnyDir.exists()) {
                crazyBunnyDir.mkdirs()
            }

            // Используем отдельную папку для логов внутри CrazyBunny
            val logsDir = File(crazyBunnyDir, "logs")
            if (!logsDir.exists()) {
                logsDir.mkdirs()
            }

            // Имя файла: log_2024-01-15_14-30-45.txt
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(Date())
            logFile = File(logsDir, "log_$timestamp.txt")

            logWriter = PrintWriter(FileWriter(logFile, true), true)

            Log.d(TAG, "FileLogger initialized: ${logFile?.absolutePath}")

            // Записываем заголовок
            writeLine("=" .repeat(80))
            writeLine("📋 CrazyBunny Application Log")
            writeLine("Started: ${dateFormat.format(Date())}")
            writeLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            writeLine("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            writeLine("=" .repeat(80))
            writeLine("")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to init FileLogger", e)
        }
    }

    /**
     * Закрывает логгер
     */
    fun close() {
        try {
            logWriter?.close()
            logWriter = null
            Log.d(TAG, "FileLogger closed")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing FileLogger", e)
        }
    }

    /**
     * Записывает DEBUG сообщение
     */
    fun d(tag: String, message: String) {
        Log.d(tag, message)
        writeLog("D", tag, message)
    }

    /**
     * Записывает INFO сообщение
     */
    fun i(tag: String, message: String) {
        Log.i(tag, message)
        writeLog("I", tag, message)
    }

    /**
     * Записывает WARNING сообщение
     */
    fun w(tag: String, message: String) {
        Log.w(tag, message)
        writeLog("W", tag, message)
    }

    /**
     * Записывает ERROR сообщение
     */
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        Log.e(tag, message, throwable)
        writeLog("E", tag, message)
        if (throwable != null) {
            writeLog("E", tag, "Exception: ${throwable.message}")
            writeLog("E", tag, "Stack trace: ${throwable.stackTraceToString()}")
        }
    }

    /**
     * Записывает разделитель
     */
    fun separator() {
        writeLine("-".repeat(80))
    }

    /**
     * Записывает заголовок секции
     */
    fun section(title: String) {
        writeLine("")
        writeLine("=" .repeat(80))
        writeLine("📌 $title")
        writeLine("=" .repeat(80))
    }

    /**
     * Внутренний метод записи лога
     */
    private fun writeLog(level: String, tag: String, message: String) {
        val timestamp = dateFormat.format(Date())
        val logLine = "$timestamp $level/$tag: $message"
        writeLine(logLine)
    }

    /**
     * Записывает строку в файл
     */
    private fun writeLine(line: String) {
        try {
            logWriter?.println(line)
            logWriter?.flush()
        } catch (e: Exception) {
            Log.e(TAG, "Error writing to log file", e)
        }
    }

    /**
     * Получает путь к файлу лога
     */
    fun getLogFilePath(): String? {
        return logFile?.absolutePath
    }
}
