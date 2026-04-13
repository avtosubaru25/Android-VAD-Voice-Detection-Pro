package com.konovalov.vad.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.konovalov.vad.example.recorder.VoiceRecorder
import com.konovalov.vad.example.recorder.VoiceRecorder.AudioCallback
import com.konovalov.vad.example.recorder.WavWriter
import com.konovalov.vad.example.websocket.WebSocketManager
import com.konovalov.vad.webrtc.Vad
import com.konovalov.vad.webrtc.VadWebRTC
import com.konovalov.vad.webrtc.config.FrameSize
import com.konovalov.vad.webrtc.config.Mode
import com.konovalov.vad.webrtc.config.SampleRate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RecordingService : Service(), AudioCallback {

    companion object {
        const val ACTION_START = "com.konovalov.vad.example.action.START"
        const val ACTION_STOP = "com.konovalov.vad.example.action.STOP"
        const val ACTION_AUDIO_LEVEL = "com.konovalov.vad.example.action.AUDIO_LEVEL"
        const val ACTION_TRANSCRIPTION = "com.konovalov.vad.example.action.TRANSCRIPTION"

        const val EXTRA_SAMPLE_RATE = "extra_sample_rate"
        const val EXTRA_FRAME_SIZE = "extra_frame_size"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_SILENCE_MS = "extra_silence_ms"
        const val EXTRA_SPEECH_MS = "extra_speech_ms"
        const val EXTRA_RECORDING_MODE = "extra_recording_mode" // "speech_only" or "full"
        const val EXTRA_REALTIME_TRANSCRIPTION = "extra_realtime_transcription" // boolean
        const val EXTRA_AUDIO_LEVEL = "extra_audio_level" // float [0f..1f]
        const val EXTRA_FILE_PATH = "extra_file_path" // путь к записываемому файлу
        const val EXTRA_TRANSCRIPTION_TEXT = "extra_transcription_text" // текст транскрипции

        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "recording_channel"
    }

    private var recorder: VoiceRecorder? = null
    private var vad: VadWebRTC? = null
    private var wavWriter: WavWriter? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var recordingMode: String = "speech_only"
    private var currentRecordingFile: File? = null
    private var webSocketManager: WebSocketManager? = null
    private var realtimeTranscriptionEnabled: Boolean = false
    private var audioBuffer = mutableListOf<Byte>() // Изменено с ShortArray на Byte
    private var bufferSizeMs = 1000 // 1 секунда буфера
    private var sampleRate = 16000

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startForegroundRecording(intent)
            ACTION_STOP -> stopForegroundRecording()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundRecording(intent: Intent) {
        FileLogger.section("Recording Service Started")

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // On Android 10+ a foreground service that records audio must declare
            // FOREGROUND_SERVICE_TYPE_MICROPHONE. Passing type=none causes a crash
            // on Android 14+ (InvalidForegroundServiceTypeException).
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        // Acquire wakelock
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RecordingService:WakeLock")
        wakeLock?.acquire()

        // Build VAD with provided parameters
        val sampleRateValue = intent.getIntExtra(EXTRA_SAMPLE_RATE, SampleRate.SAMPLE_RATE_8K.value)
        val frameSize = intent.getIntExtra(EXTRA_FRAME_SIZE, FrameSize.FRAME_SIZE_240.value)
        val modeName = intent.getStringExtra(EXTRA_MODE) ?: Mode.VERY_AGGRESSIVE.name
        val silenceMs = intent.getIntExtra(EXTRA_SILENCE_MS, 300)
        val speechMs = intent.getIntExtra(EXTRA_SPEECH_MS, 50)
        recordingMode = intent.getStringExtra(EXTRA_RECORDING_MODE) ?: "speech_only"
        realtimeTranscriptionEnabled = intent.getBooleanExtra(EXTRA_REALTIME_TRANSCRIPTION, false)
        
        // Детальное логирование получения параметров
        android.util.Log.d("RecordingService", "🔍 Received parameters:")
        android.util.Log.d("RecordingService", "  - EXTRA_REALTIME_TRANSCRIPTION: $realtimeTranscriptionEnabled")
        android.util.Log.d("RecordingService", "  - BuildConfig.OPENAI_API_KEY available: ${BuildConfig.OPENAI_API_KEY.isNotEmpty()}")
        
        // Сохраняем sampleRate для WebSocket
        this.sampleRate = sampleRateValue

        // Логирование параметров для отладки
        android.util.Log.d("RecordingService", "🎙️ Starting recording with parameters:")
        android.util.Log.d("RecordingService", "  - sampleRate: $sampleRateValue Hz")
        android.util.Log.d("RecordingService", "  - frameSize: $frameSize")
        android.util.Log.d("RecordingService", "  - mode: $modeName")
        android.util.Log.d("RecordingService", "  - silenceMs: $silenceMs")
        android.util.Log.d("RecordingService", "  - speechMs: $speechMs")
        android.util.Log.d("RecordingService", "  - recordingMode: '$recordingMode' (speechOnly=${recordingMode == "speech_only"})")
        android.util.Log.d("RecordingService", "  - realtimeTranscription: $realtimeTranscriptionEnabled")

        FileLogger.i("RecordingService", "🎙️ Recording parameters:")
        FileLogger.i("RecordingService", "  - sampleRate: $sampleRateValue Hz")
        FileLogger.i("RecordingService", "  - frameSize: $frameSize")
        FileLogger.i("RecordingService", "  - mode: $modeName")
        FileLogger.i("RecordingService", "  - silenceMs: $silenceMs")
        FileLogger.i("RecordingService", "  - speechMs: $speechMs")
        FileLogger.i("RecordingService", "  - recordingMode: '$recordingMode' (speechOnly=${recordingMode == "speech_only"})")
        FileLogger.i("RecordingService", "  - realtimeTranscription: $realtimeTranscriptionEnabled")

        val srEnum = SampleRate.values().firstOrNull { it.value == sampleRateValue } ?: SampleRate.SAMPLE_RATE_8K
        val fsEnum = FrameSize.values().firstOrNull { it.value == frameSize } ?: FrameSize.FRAME_SIZE_240
        val modeEnum = Mode.valueOf(modeName)

        vad = Vad.builder()
            .setSampleRate(srEnum)
            .setFrameSize(fsEnum)
            .setMode(modeEnum)
            .setSilenceDurationMs(silenceMs)
            .setSpeechDurationMs(speechMs)
            .build()

        // Initialize WebSocket for real-time transcription if enabled
        if (realtimeTranscriptionEnabled) {
            val apiKey = BuildConfig.OPENAI_API_KEY
            if (apiKey.isNotEmpty()) {
                webSocketManager = WebSocketManager(apiKey, object : WebSocketManager.WebSocketListener {
                    override fun onConnected() {
                        android.util.Log.d("RecordingService", "🌐 WebSocket connected")
                        FileLogger.i("RecordingService", "🌐 WebSocket connected for real-time transcription")
                    }

                    override fun onDisconnected() {
                        android.util.Log.d("RecordingService", "🌐 WebSocket disconnected")
                        FileLogger.i("RecordingService", "🌐 WebSocket disconnected")
                    }

                    override fun onTranscriptionReceived(text: String) {
                        android.util.Log.d("RecordingService", "📝 Transcription: $text")
                        FileLogger.i("RecordingService", "📝 Real-time transcription: $text")
                        
                        // Broadcast transcription to UI
                        val transcriptionIntent = Intent(ACTION_TRANSCRIPTION).apply {
                            putExtra(EXTRA_TRANSCRIPTION_TEXT, text)
                        }
                        androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(this@RecordingService)
                            .sendBroadcast(transcriptionIntent)
                    }

                    override fun onError(error: String) {
                        android.util.Log.e("RecordingService", "🚨 WebSocket error: $error")
                        FileLogger.e("RecordingService", "🚨 WebSocket error: $error")
                    }

                    override fun onAudioReceived(audioData: ByteArray) {
                        // Not used for transcription
                    }
                })
                
                webSocketManager?.connect()
                FileLogger.i("RecordingService", "🌐 WebSocket manager initialized")
            } else {
                android.util.Log.w("RecordingService", "⚠️ OpenAI API key not found, real-time transcription disabled")
                FileLogger.w("RecordingService", "⚠️ OpenAI API key not found, real-time transcription disabled")
                realtimeTranscriptionEnabled = false
            }
        }

        // Prepare WAV file in CrazyBunny directory with required naming
        var outDir = FileUtils.getCrazyBunnyDir(this)
        // Extra safety: if directory was not actually created (permissions or other),
        // try to create it and then fall back to app-specific external dir.
        if (!outDir.exists()) {
            val created = try { outDir.mkdirs() } catch (_: Exception) { false }
            if (!created || !outDir.exists()) {
                val fallbackBase = getExternalFilesDir(null) ?: filesDir
                val safeDir = java.io.File(fallbackBase, "CrazyBunny")
                if (!safeDir.exists()) safeDir.mkdirs()
                outDir = safeDir
            }
        }

        val name = FileUtils.makeAudioFileName(Date())
        val outFile = java.io.File(outDir, name)
        currentRecordingFile = outFile

        FileLogger.i("RecordingService", "📁 Output file: ${outFile.absolutePath}")
        FileLogger.i("RecordingService", "📁 File name: $name")

        wavWriter = WavWriter(outFile, sampleRate, 1, 16)
        wavWriter?.open()

        FileLogger.i("RecordingService", "✅ WAV writer opened successfully")

        recorder = VoiceRecorder(this)
        recorder?.start(sampleRate, frameSize)

        FileLogger.i("RecordingService", "✅ Voice recorder started")
    }

    private fun stopForegroundRecording() {
        FileLogger.section("Recording Service Stopped")

        recorder?.stop()
        recorder = null
        FileLogger.i("RecordingService", "Voice recorder stopped")

        try {
            wavWriter?.close()
            FileLogger.i("RecordingService", "WAV writer closed")
            currentRecordingFile?.let {
                val fileSize = it.length() / 1024 // KB
                FileLogger.i("RecordingService", "📊 Final file size: $fileSize KB")
                FileLogger.i("RecordingService", "📁 Final file path: ${it.absolutePath}")
            }
        } catch (e: Exception) {
            FileLogger.e("RecordingService", "Error closing WAV writer", e)
        }
        wavWriter = null

        try {
            vad?.close()
            FileLogger.i("RecordingService", "VAD closed")
        } catch (e: Exception) {
            FileLogger.e("RecordingService", "Error closing VAD", e)
        }
        vad = null

        // Clean up WebSocket connection
        webSocketManager?.let {
            // Send any remaining audio buffer before disconnecting
            if (audioBuffer.isNotEmpty()) {
                val remainingBuffer = audioBuffer.toByteArray()
                it.sendAudioData(remainingBuffer)
                it.commitAudioBuffer() // Signal end of audio stream
                audioBuffer.clear()
                FileLogger.i("RecordingService", "🌐 Sent final audio buffer (${remainingBuffer.size} bytes)")
            }
            it.disconnect()
            FileLogger.i("RecordingService", "🌐 WebSocket disconnected and cleaned up")
        }
        webSocketManager = null

        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                FileLogger.i("RecordingService", "WakeLock released")
            }
        }
        wakeLock = null

        stopForeground(true)
        stopSelf()

        FileLogger.i("RecordingService", "Service stopped")
        FileLogger.separator()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopForegroundRecording()
    }

    override fun onAudio(audioData: ShortArray) {
        val localVad = vad
        val localWriter = wavWriter
        if (localVad == null || localWriter == null) return

        val isSpeech = localVad.isSpeech(audioData)

        // Детальное логирование для отладки Speech Only режима
        android.util.Log.d("RecordingService", "VAD Result: isSpeech=$isSpeech, recordingMode=$recordingMode, audioDataSize=${audioData.size}")

        // Send audio to WebSocket for real-time transcription if enabled
        if (realtimeTranscriptionEnabled && webSocketManager != null) {
            // Convert ShortArray to ByteArray for WebSocket
            val byteBuffer = ByteBuffer.allocate(audioData.size * 2)
            byteBuffer.order(ByteOrder.LITTLE_ENDIAN)
            for (sample in audioData) {
                byteBuffer.putShort(sample)
            }
            val audioBytes = byteBuffer.array()
            
            // Add to buffer for batching
            audioBuffer.addAll(audioBytes.asList())
            
            // Send buffer when it reaches target size (e.g., 100ms of audio)
            val targetBufferSize = (sampleRate * 2 * bufferSizeMs) / 1000 // 2 bytes per sample
            if (audioBuffer.size >= targetBufferSize) {
                val bufferToSend = audioBuffer.toByteArray()
                webSocketManager?.sendAudioData(bufferToSend)
                audioBuffer.clear()
                FileLogger.d("RecordingService", "🌐 Sent ${bufferToSend.size} bytes to WebSocket")
            }
        }

        if (recordingMode == "speech_only") {
            if (isSpeech) {
                localWriter.write(audioData)
                android.util.Log.d("RecordingService", "✅ SPEECH DETECTED - Writing audio data to file")
                FileLogger.d("RecordingService", "✅ SPEECH - Writing audio (size=${audioData.size})")
            } else {
                android.util.Log.d("RecordingService", "🔇 SILENCE DETECTED - Skipping audio data in speech_only mode")
                FileLogger.d("RecordingService", "🔇 SILENCE - Skipping audio (size=${audioData.size})")
            }
        } else {
            localWriter.write(audioData)
            android.util.Log.d("RecordingService", "📝 FULL MODE - Writing all audio data to file")
            FileLogger.d("RecordingService", "📝 FULL MODE - Writing all audio (size=${audioData.size})")
        }

        // Broadcast audio level for UI visualization and file path for real-time transcription
        var sum = 0.0
        for (s in audioData) {
            sum += (s * s).toDouble()
        }
        val rms = Math.sqrt(sum / audioData.size)
        val level = (rms / Short.MAX_VALUE).coerceIn(0.0, 1.0).toFloat()

        // Используем LocalBroadcastManager для безопасной передачи данных внутри приложения
        val intent = Intent(ACTION_AUDIO_LEVEL).apply {
            setPackage(packageName) // Явно указываем пакет для безопасности
            putExtra(EXTRA_AUDIO_LEVEL, level)
            putExtra("is_speech", isSpeech) // Добавляем информацию о детекции речи для UI
            currentRecordingFile?.let { putExtra(EXTRA_FILE_PATH, it.absolutePath) }
        }
        androidx.localbroadcastmanager.content.LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, RecordingService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )

        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentPending = PendingIntent.getActivity(
            this, 0, contentIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Идёт запись")
            .setContentText("Нажмите Стоп, чтобы завершить")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(contentPending)
            .addAction(android.R.drawable.ic_media_pause, "Стоп", stopPending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(null) // Отключаем звук
            .setVibrate(null) // Отключаем вибрацию
            .setSilent(true) // Беззвучное уведомление
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Запись аудио",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                // Отключаем звук и вибрацию для уведомления
                setSound(null, null)
                enableVibration(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
