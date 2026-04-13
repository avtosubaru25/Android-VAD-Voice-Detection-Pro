package com.konovalov.vad.example

import android.content.Context
import java.io.File
import kotlin.math.roundToInt

/**
 * Validates and prepares audio files for OpenAI Whisper API
 *
 * Whisper API Requirements:
 * - Max file size: 25 MB
 * - Supported formats: MP3, MP4, MPEG, MPGA, M4A, OGG, FLAC, WAV, WebM
 * - Recommended: Specify language (e.g., "ru" for Russian)
 */
class AudioFileValidator(private val context: Context) {

    companion object {
        // OpenAI Whisper API limits
        const val MAX_FILE_SIZE_BYTES = 25 * 1024 * 1024  // 25 MB
        const val MAX_FILE_SIZE_MB = 25

        // Supported formats
        val SUPPORTED_FORMATS = setOf("mp3", "mp4", "mpeg", "mpga", "m4a", "ogg", "flac", "wav", "webm")

        // WAV specific
        const val WAV_HEADER_SIZE = 44  // Standard WAV header
        const val BITS_PER_SAMPLE = 16
        const val CHANNELS = 1
    }

    /**
     * Represents audio file validation result
     */
    data class ValidationResult(
        val isValid: Boolean,
        val message: String,
        val fileSize: Long = 0,
        val fileSizeMB: Double = 0.0,
        val format: String = "",
        val durationSeconds: Double = 0.0,
        val canProcess: Boolean = false,
        val needsCompression: Boolean = false
    )

    /**
     * Represents audio file metadata
     */
    data class AudioMetadata(
        val file: File,
        val format: String,
        val fileSize: Long,
        val fileSizeMB: Double,
        val durationSeconds: Double,
        val sampleRate: Int,
        val channels: Int,
        val bitrate: Int
    )

    /**
     * Validate audio file for OpenAI Whisper API
     */
    fun validateFile(file: File): ValidationResult {
        // Check if file exists
        if (!file.exists()) {
            return ValidationResult(
                isValid = false,
                message = "❌ File does not exist: ${file.absolutePath}",
                canProcess = false
            )
        }

        // Check if file is readable
        if (!file.canRead()) {
            return ValidationResult(
                isValid = false,
                message = "❌ File is not readable. Check permissions.",
                canProcess = false
            )
        }

        val fileSize = file.length()
        val fileSizeMB = fileSize / (1024.0 * 1024.0)
        val format = file.extension.lowercase()

        // Check format
        if (!SUPPORTED_FORMATS.contains(format)) {
            return ValidationResult(
                isValid = false,
                message = "❌ Unsupported format: .$format\nSupported: ${SUPPORTED_FORMATS.joinToString(", ")}",
                fileSize = fileSize,
                fileSizeMB = fileSizeMB,
                format = format,
                canProcess = false
            )
        }

        // Check file size
        if (fileSize > MAX_FILE_SIZE_BYTES) {
            return ValidationResult(
                isValid = false,
                message = "❌ File is too large: ${String.format("%.2f", fileSizeMB)} MB\nMax allowed: $MAX_FILE_SIZE_MB MB",
                fileSize = fileSize,
                fileSizeMB = fileSizeMB,
                format = format,
                canProcess = false,
                needsCompression = true
            )
        }

        // Try to get audio metadata
        val metadata = try {
            getAudioMetadata(file, format)
        } catch (e: Exception) {
            FileLogger.w("AudioFileValidator", "Could not extract metadata: ${e.message}")
            null
        }

        val durationSeconds = metadata?.durationSeconds ?: estimateDuration(fileSize, format)

        return ValidationResult(
            isValid = true,
            message = "✅ File is valid for transcription\n" +
                    "Size: ${String.format("%.2f", fileSizeMB)} MB / $MAX_FILE_SIZE_MB MB\n" +
                    "Duration: ${formatDuration(durationSeconds)}\n" +
                    "Format: $format",
            fileSize = fileSize,
            fileSizeMB = fileSizeMB,
            format = format,
            durationSeconds = durationSeconds,
            canProcess = true,
            needsCompression = false
        )
    }

    /**
     * Get audio file metadata (WAV specific for now)
     */
    private fun getAudioMetadata(file: File, format: String): AudioMetadata? {
        return if (format == "wav") {
            getWavMetadata(file)
        } else {
            null
        }
    }

    /**
     * Extract metadata from WAV file
     */
    private fun getWavMetadata(file: File): AudioMetadata? {
        return try {
            file.inputStream().use { input ->
                val buffer = ByteArray(WAV_HEADER_SIZE)
                if (input.read(buffer) < WAV_HEADER_SIZE) return null

                // Parse WAV header
                // Bytes 22-23: channels
                val channels = buffer[22].toInt() and 0xFF or ((buffer[23].toInt() and 0xFF) shl 8)

                // Bytes 24-27: sample rate
                val sampleRate = buffer[24].toInt() and 0xFF or
                        ((buffer[25].toInt() and 0xFF) shl 8) or
                        ((buffer[26].toInt() and 0xFF) shl 16) or
                        ((buffer[27].toInt() and 0xFF) shl 24)

                // Bytes 28-31: byte rate
                val byteRate = buffer[28].toInt() and 0xFF or
                        ((buffer[29].toInt() and 0xFF) shl 8) or
                        ((buffer[30].toInt() and 0xFF) shl 16) or
                        ((buffer[31].toInt() and 0xFF) shl 24)

                val bitrate = byteRate * 8

                // Calculate duration from file size
                val audioDataSize = file.length() - WAV_HEADER_SIZE
                val durationSeconds = audioDataSize.toDouble() / byteRate.toDouble()

                AudioMetadata(
                    file = file,
                    format = "wav",
                    fileSize = file.length(),
                    fileSizeMB = file.length() / (1024.0 * 1024.0),
                    durationSeconds = durationSeconds,
                    sampleRate = sampleRate,
                    channels = channels,
                    bitrate = bitrate
                )
            }
        } catch (e: Exception) {
            FileLogger.e("AudioFileValidator", "Error reading WAV metadata: ${e.message}")
            null
        }
    }

    /**
     * Estimate audio duration based on file size and format
     * This is a rough estimate
     */
    private fun estimateDuration(fileSize: Long, format: String): Double {
        // Average bitrates for different formats (in kbps)
        val averageBitrate = when (format) {
            "wav" -> 256  // 16-bit mono at 16kHz
            "mp3" -> 128
            "m4a", "aac" -> 96
            else -> 128
        }

        // Duration in seconds = (fileSize in bytes * 8) / (bitrate in bits/sec)
        return (fileSize * 8.0) / (averageBitrate * 1000.0)
    }

    /**
     * Format duration in human-readable format
     */
    private fun formatDuration(seconds: Double): String {
        val minutes = (seconds / 60).toInt()
        val secs = (seconds % 60).toInt()
        return String.format("%02d:%02d", minutes, secs)
    }

    /**
     * Get file size in MB
     */
    fun getFileSizeMB(file: File): Double {
        return file.length() / (1024.0 * 1024.0)
    }

    /**
     * Check if file needs compression
     */
    fun needsCompression(file: File): Boolean {
        return file.length() > MAX_FILE_SIZE_BYTES
    }

    /**
     * Calculate compression ratio needed
     * Returns the ratio (e.g., 0.5 means compress to 50% of original size)
     */
    fun getCompressionRatio(file: File): Double {
        val currentSize = file.length().toDouble()
        return MAX_FILE_SIZE_BYTES.toDouble() / currentSize
    }

    /**
     * Get recommended parameters for sending to API
     */
    fun getAPIParameters(file: File): Map<String, Any> {
        val validation = validateFile(file)

        return mapOf(
            "file" to file,
            "model" to "whisper-1",  // Default, can be overridden
            "language" to "ru",  // Russian language (improves accuracy by 5-10%)
            "response_format" to "json",
            "temperature" to 0.0,  // Deterministic (no creativity)
            "prompt" to "This is an audio transcription task. Please transcribe the audio accurately.",
            "isValid" to validation.isValid,
            "estimatedDuration" to validation.durationSeconds,
            "fileSizeMB" to validation.fileSizeMB,
            "needsCompression" to validation.needsCompression
        )
    }

    /**
     * Log validation details for debugging
     */
    fun logValidationDetails(file: File) {
        FileLogger.section("Audio File Validation")
        FileLogger.i("AudioFileValidator", "File: ${file.name}")
        FileLogger.i("AudioFileValidator", "Path: ${file.absolutePath}")
        FileLogger.i("AudioFileValidator", "Size: ${String.format("%.2f", getFileSizeMB(file))} MB")

        val validation = validateFile(file)
        FileLogger.i("AudioFileValidator", "Format: ${validation.format}")
        FileLogger.i("AudioFileValidator", "Valid: ${validation.isValid}")
        FileLogger.i("AudioFileValidator", "Duration: ${formatDuration(validation.durationSeconds)}")
        FileLogger.i("AudioFileValidator", "Message: ${validation.message}")
        FileLogger.separator()
    }
}
