package com.konovalov.vad.example

import android.content.Context
import android.os.Environment
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object FileUtils {
    private const val TAG = "FileUtils"

    /**
     * Returns the CrazyBunny directory at external storage root: /storage/emulated/0/CrazyBunny.
     * On Android 10+ this may fail without broad storage permissions. We try to create it and
     * if we cannot, we fall back to app-specific external files directory.
     */
    fun getCrazyBunnyDir(context: Context): File {
        return try {
            val base = File(Environment.getExternalStorageDirectory(), "CrazyBunny")
            Log.d(TAG, "Attempting to create CrazyBunny at: ${base.absolutePath}")

            if (!base.exists()) {
                val created = base.mkdirs()
                Log.d(TAG, "mkdirs() result: $created, exists after: ${base.exists()}, canWrite: ${base.canWrite()}")
            }

            // If mkdirs silently failed (permissions) and directory still doesn't exist or is not writable,
            // fall back to app-specific external dir.
            if (!base.exists() || !base.canWrite()) {
                Log.w(TAG, "Cannot use /storage/emulated/0/CrazyBunny - falling back to app-specific directory")
                val fallback = context.getExternalFilesDir(null) ?: context.filesDir
                val dir = File(fallback, "CrazyBunny")
                if (!dir.exists()) dir.mkdirs()
                Log.d(TAG, "Using fallback directory: ${dir.absolutePath}")
                dir
            } else {
                Log.d(TAG, "Successfully using directory: ${base.absolutePath}")
                base
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception creating CrazyBunny directory: ${e.message}", e)
            // Fallback to app-specific external dir (visible under Android/data/<pkg>/files)
            val fallback = context.getExternalFilesDir(null) ?: context.filesDir
            val dir = File(fallback, "CrazyBunny")
            if (!dir.exists()) dir.mkdirs()
            Log.d(TAG, "Using exception fallback directory: ${dir.absolutePath}")
            dir
        }
    }

    /** Возвращает папку logs внутри CrazyBunny */
    fun getLogsDir(context: Context): File {
        val root = getCrazyBunnyDir(context)
        val logs = File(root, "logs")
        if (!logs.exists()) logs.mkdirs()
        return logs
    }

    /** Day of week translit per TZ.md requirements */
    fun getDayOfWeekTranslit(date: Date): String {
        val cal = Calendar.getInstance()
        cal.time = date
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Ponedelnik"
            Calendar.TUESDAY -> "Vtornik"
            Calendar.WEDNESDAY -> "Sreda"
            Calendar.THURSDAY -> "Chetverg"
            Calendar.FRIDAY -> "Pyatnitsa"
            Calendar.SATURDAY -> "Subbota"
            Calendar.SUNDAY -> "Voskresenye"
            else -> "Unknown"
        }
    }

    /** Base name format: YYYY-MM-DD_HH-MM_DenNedeli */
    fun makeCrazyBunnyBaseName(now: Date = Date()): String {
        val datePart = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(now)
        val dow = getDayOfWeekTranslit(now)
        return "${datePart}_${dow}"
    }

    fun makeAudioFileName(now: Date = Date()): String = makeCrazyBunnyBaseName(now) + ".wav"

    fun makeTranscriptFileName(baseNameWithoutExt: String): String = baseNameWithoutExt + "_transcript.txt"
}
