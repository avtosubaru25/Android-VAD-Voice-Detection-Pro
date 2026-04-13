package com.konovalov.vad.example

import java.io.File
import kotlin.math.roundToInt

/**
 * Optimizes audio files for transcription with OpenAI Whisper API
 *
 * Handles:
 * - Caching of transcription results
 * - Compression of large files
 * - Batching of multiple files
 * - Cost estimation
 * - Retry strategy
 */
class AudioTranscriptionOptimizer {

    companion object {
        const val CACHE_DIR_NAME = "transcription_cache"
        const val RETRY_ATTEMPTS = 4
        const val INITIAL_RETRY_DELAY_MS = 2000L
        const val MAX_RETRY_DELAY_MS = 10000L

        // Pricing for different models (as of last update)
        const val WHISPER_1_PRICE_PER_MINUTE = 0.001  // $0.001 per minute
        const val GPT_4O_TRANSCRIBE_PRICE_PER_1M_TOKENS = 6.0
        const val GPT_4O_MINI_PRICE_PER_1M_TOKENS = 3.0
    }

    /**
     * Represents transcription job status
     */
    data class TranscriptionJob(
        val fileHash: String,
        val filePath: String,
        val fileName: String,
        val status: Status,
        val attempt: Int = 1,
        val timestamp: Long = System.currentTimeMillis(),
        val resultText: String? = null,
        val errorMessage: String? = null
    ) {
        enum class Status {
            PENDING,
            CACHED,
            PROCESSING,
            COMPLETED,
            FAILED,
            RETRY_SCHEDULED
        }
    }

    /**
     * Represents cost estimation
     */
    data class CostEstimate(
        val model: String,
        val durationSeconds: Double,
        val estimatedCostUSD: Double,
        val details: String
    )

    /**
     * Generate MD5 hash of file for caching
     */
    fun generateFileHash(file: File): String {
        return try {
            val bytes = file.readBytes()
            val md = java.security.MessageDigest.getInstance("MD5")
            val digest = md.digest(bytes)
            digest.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            FileLogger.e("AudioTranscriptionOptimizer", "Error generating hash: ${e.message}")
            file.absolutePath.hashCode().toString()
        }
    }

    /**
     * Check if transcription result is already cached
     */
    fun isCached(file: File, cacheDir: File): Boolean {
        if (!cacheDir.exists()) return false

        val hash = generateFileHash(file)
        val cachedFile = File(cacheDir, "${hash}_transcript.txt")
        return cachedFile.exists()
    }

    /**
     * Get cached transcription result
     */
    fun getCachedTranscription(file: File, cacheDir: File): String? {
        if (!cacheDir.exists()) return null

        val hash = generateFileHash(file)
        val cachedFile = File(cacheDir, "${hash}_transcript.txt")

        return try {
            if (cachedFile.exists()) {
                cachedFile.readText()
            } else {
                null
            }
        } catch (e: Exception) {
            FileLogger.e("AudioTranscriptionOptimizer", "Error reading cache: ${e.message}")
            null
        }
    }

    /**
     * Cache transcription result
     */
    fun cacheTranscription(file: File, transcript: String, cacheDir: File) {
        try {
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }

            val hash = generateFileHash(file)
            val cacheFile = File(cacheDir, "${hash}_transcript.txt")

            cacheFile.writeText(transcript)
            FileLogger.i("AudioTranscriptionOptimizer", "✅ Cached: ${cacheFile.absolutePath}")
        } catch (e: Exception) {
            FileLogger.e("AudioTranscriptionOptimizer", "Error caching result: ${e.message}")
        }
    }

    /**
     * Calculate retry delay with exponential backoff
     * Attempt 1: 2 sec
     * Attempt 2: 5 sec
     * Attempt 3: 10 sec
     * Attempt 4: 10 sec (max)
     */
    fun getRetryDelayMs(attempt: Int): Long {
        return when (attempt) {
            1 -> INITIAL_RETRY_DELAY_MS
            2 -> 5000L
            3 -> 10000L
            else -> MAX_RETRY_DELAY_MS
        }
    }

    /**
     * Estimate cost for transcription
     */
    fun estimateCost(durationSeconds: Double, model: String): CostEstimate {
        val durationMinutes = durationSeconds / 60.0
        val durationHours = durationMinutes / 60.0

        val (estimatedCost, details) = when (model) {
            "whisper-1" -> {
                val cost = durationMinutes * WHISPER_1_PRICE_PER_MINUTE
                Pair(cost, "~$0.001 per minute")
            }
            "gpt-4o-transcribe", "gpt-4o-transcribe-diarize" -> {
                // Rough estimate: ~100 tokens per minute
                val estimatedTokens = (durationMinutes * 100).toInt()
                val cost = (estimatedTokens / 1_000_000.0) * GPT_4O_TRANSCRIBE_PRICE_PER_1M_TOKENS
                Pair(cost, "$GPT_4O_TRANSCRIBE_PRICE_PER_1M_TOKENS per 1M tokens")
            }
            "gpt-4o-mini-transcribe" -> {
                val estimatedTokens = (durationMinutes * 100).toInt()
                val cost = (estimatedTokens / 1_000_000.0) * GPT_4O_MINI_PRICE_PER_1M_TOKENS
                Pair(cost, "$GPT_4O_MINI_PRICE_PER_1M_TOKENS per 1M tokens")
            }
            else -> Pair(0.0, "Unknown model")
        }

        return CostEstimate(
            model = model,
            durationSeconds = durationSeconds,
            estimatedCostUSD = estimatedCost,
            details = details
        )
    }

    /**
     * Check if batching is feasible for multiple files
     */
    fun canBatchProcess(files: List<File>): Boolean {
        val totalSize = files.sumOf { it.length() }
        val maxBatchSize = AudioFileValidator.MAX_FILE_SIZE_BYTES * 5  // 5 files max

        return files.size <= 5 && totalSize <= maxBatchSize
    }

    /**
     * Get optimal batch size for parallel processing
     * OpenAI suggests max 60 requests per minute
     */
    fun getOptimalBatchSize(fileCount: Int): Int {
        return when {
            fileCount <= 3 -> fileCount  // Process all in parallel
            fileCount <= 10 -> 5  // Process in groups of 5
            fileCount <= 30 -> 3  // Process in groups of 3
            else -> 2  // Process in groups of 2 (rate limiting)
        }
    }

    /**
     * Format file size for display
     */
    fun formatFileSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format("%.2f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    /**
     * Format duration for display
     */
    fun formatDuration(seconds: Double): String {
        val hours = (seconds / 3600).toInt()
        val minutes = ((seconds % 3600) / 60).toInt()
        val secs = (seconds % 60).toInt()

        return when {
            hours > 0 -> String.format("%d:%02d:%02d", hours, minutes, secs)
            minutes > 0 -> String.format("%d:%02d", minutes, secs)
            else -> String.format("0:%02d", secs)
        }
    }

    /**
     * Log transcription metrics
     */
    fun logTranscriptionMetrics(
        fileName: String,
        fileSizeMB: Double,
        durationSeconds: Double,
        model: String,
        success: Boolean,
        processingTimeMs: Long
    ) {
        FileLogger.section("Transcription Metrics")
        FileLogger.i("AudioTranscriptionOptimizer", "File: $fileName")
        FileLogger.i("AudioTranscriptionOptimizer", "Size: ${String.format("%.2f", fileSizeMB)} MB")
        FileLogger.i("AudioTranscriptionOptimizer", "Duration: ${formatDuration(durationSeconds)}")
        FileLogger.i("AudioTranscriptionOptimizer", "Model: $model")
        FileLogger.i("AudioTranscriptionOptimizer", "Status: ${if (success) "✅ SUCCESS" else "❌ FAILED"}")

        val costEstimate = estimateCost(durationSeconds, model)
        FileLogger.i("AudioTranscriptionOptimizer", "Estimated Cost: \$${String.format("%.4f", costEstimate.estimatedCostUSD)}")

        val processingTimeSeconds = processingTimeMs / 1000.0
        val speedFactor = durationSeconds / processingTimeSeconds
        FileLogger.i("AudioTranscriptionOptimizer", "Processing Time: ${String.format("%.2f", processingTimeSeconds)} sec (${String.format("%.2f", speedFactor)}x speed)")

        FileLogger.separator()
    }

    /**
     * Get recommended parameters based on file properties
     */
    fun getRecommendedParameters(
        fileSizeMB: Double,
        durationSeconds: Double,
        isHighQuality: Boolean = false
    ): Map<String, String> {
        val model = when {
            isHighQuality && durationSeconds < 600 -> "gpt-4o-transcribe-diarize"
            isHighQuality -> "gpt-4o-transcribe"
            durationSeconds < 300 -> "whisper-1"
            else -> "gpt-4o-mini-transcribe"
        }

        return mapOf(
            "model" to model,
            "language" to "ru",
            "response_format" to "json",
            "temperature" to "0.0",
            "prompt" to "Transcribe this audio accurately. It may contain technical terms, proper names, and other specialized vocabulary."
        )
    }

    /**
     * Check if API key is valid (basic check)
     */
    fun isValidAPIKey(apiKey: String): Boolean {
        return apiKey.isNotBlank() &&
               apiKey.length > 20 &&
               apiKey.startsWith("sk-")
    }
}
