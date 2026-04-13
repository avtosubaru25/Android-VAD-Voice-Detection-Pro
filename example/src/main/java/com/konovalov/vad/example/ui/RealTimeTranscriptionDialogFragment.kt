package com.konovalov.vad.example.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.konovalov.vad.example.SimpleSpeechRecognizer
import com.konovalov.vad.example.RecordingService

/**
 * Полноэкранный оверлей для реального времени транскрипции.
 * Поддерживает два режима:
 * 1. Android Speech Recognition (встроенный, как WhatsApp)
 * 2. OpenAI WebSocket real-time transcription
 */
class RealTimeTranscriptionDialogFragment : DialogFragment() {

    companion object {
        private const val TAG = "RealTimeTranscription"
    }

    interface Callback {
        fun onStopRequested()
        fun onTranscriptUpdated(text: String)
        fun onError(message: String)
    }

    private var callback: Callback? = null
    private lateinit var transcriptText: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var stopButton: FloatingActionButton
    private val builder = StringBuilder()
    private var languageTag: String = "ru-RU"
    private var useWebSocketTranscription: Boolean = false

    private var speechRecognizer: SimpleSpeechRecognizer? = null
    private var currentPartialText: String = ""

    // WebSocket transcription receiver
    private val transcriptionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                RecordingService.ACTION_TRANSCRIPTION -> {
                    val transcriptionText = intent.getStringExtra(RecordingService.EXTRA_TRANSCRIPTION_TEXT)
                    if (!transcriptionText.isNullOrBlank()) {
                        activity?.runOnUiThread {
                            appendText(transcriptionText)
                        }
                    }
                }
            }
        }
    }

    fun setCallback(cb: Callback) { this.callback = cb }
    fun setLanguageTag(tag: String) { this.languageTag = tag }
    fun setUseWebSocketTranscription(useWebSocket: Boolean) { 
        this.useWebSocketTranscription = useWebSocket 
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Полноэкранный стиль диалога
        setStyle(STYLE_NORMAL, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(
            com.konovalov.vad.example.R.layout.dialog_realtime_transcription, container, false
        )

        transcriptText = view.findViewById(com.konovalov.vad.example.R.id.transcriptText)
        scrollView = view.findViewById(com.konovalov.vad.example.R.id.scrollView)
        stopButton = view.findViewById(com.konovalov.vad.example.R.id.stopButton)

        stopButton.setOnClickListener {
            callback?.onStopRequested()
        }

        updateText("🎤 Инициализация...\nПроверка доступности распознавания речи...")

        return view
    }

    override fun onStart() {
        super.onStart()
        // Делаем диалог полноэкранным
        dialog?.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        }

        // Регистрируем receiver для WebSocket транскрипции
        if (useWebSocketTranscription) {
            val filter = IntentFilter(RecordingService.ACTION_TRANSCRIPTION)
            LocalBroadcastManager.getInstance(requireContext()).registerReceiver(transcriptionReceiver, filter)
            updateText("🌐 Подключение к OpenAI...\nИнициализация WebSocket соединения...")
            Log.d(TAG, "WebSocket transcription mode enabled")
        } else {
            // Запускаем стандартное распознавание Android
            startRealtimeRecognition()
        }
    }

    private fun startRealtimeRecognition() {
        Log.d(TAG, "Starting real-time recognition with Android Speech Recognition")

        val ctx = context ?: run {
            showError("Ошибка: контекст недоступен")
            return
        }

        speechRecognizer = SimpleSpeechRecognizer(ctx, languageTag)

        if (!speechRecognizer!!.isAvailable()) {
            showError("⚠️ Распознавание речи недоступно\n\nУстановите Google приложение или Google Services")
            return
        }

        updateText("🎤 Слушаю... Говорите...")

        // Используем обновленный SimpleSpeechRecognizer с улучшенной стабильностью
        speechRecognizer?.startListening(
            callback = object : SimpleSpeechRecognizer.RecognitionCallback {
                override fun onReadyForSpeech() {
                    Log.d(TAG, "Ready for speech")
                    activity?.runOnUiThread {
                        if (builder.isEmpty()) {
                            updateText("🎤 Готов слушать. Говорите...")
                        }
                    }
                }

                override fun onBeginningOfSpeech() {
                    Log.d(TAG, "Beginning of speech")
                    activity?.runOnUiThread {
                        if (builder.isEmpty()) {
                            updateText("🎤 Слушаю...")
                        }
                    }
                }

                override fun onPartialResult(text: String) {
                    Log.d(TAG, "Partial: $text")
                    activity?.runOnUiThread {
                        currentPartialText = text
                        // Показываем частичный результат серым цветом
                        val fullText = if (builder.isEmpty()) {
                            "🔄 $text..."
                        } else {
                            "${builder.toString()}\n\n🔄 $text..."
                        }
                        updateText(fullText)
                    }
                }

                override fun onFinalResult(text: String) {
                    Log.d(TAG, "Final: $text")
                    activity?.runOnUiThread {
                        currentPartialText = ""
                        appendText(text)
                    }
                }

                override fun onError(error: String, errorCode: Int) {
                    Log.e(TAG, "Error: $error (code: $errorCode)")
                    activity?.runOnUiThread {
                        // Показываем ошибку только если это критично
                        if (errorCode == android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                            showError("⚠️ $error\n\nМикрофон используется другим приложением.\nЗакройте другие голосовые приложения.")
                        } else if (errorCode == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            showError("⚠️ $error\n\nРазрешите доступ к микрофону.")
                        } else if (errorCode != android.speech.SpeechRecognizer.ERROR_NO_MATCH &&
                                   errorCode != android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            // Для других некритичных ошибок просто логируем
                            if (builder.isEmpty()) {
                                updateText("⚠️ $error\nПопробуйте говорить...")
                            }
                        }
                    }
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Можно добавить визуализацию уровня звука
                }
            },
            continuous = true,
            enablePartialResults = true
        )
    }

    private fun updateText(text: String) {
        if (::transcriptText.isInitialized) {
            transcriptText.text = text
            scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun appendText(text: String) {
        if (text.isNotBlank()) {
            builder.append(text).append("\n")
            transcriptText.text = builder.toString()
            scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
            callback?.onTranscriptUpdated(builder.toString())
        }
    }

    private fun showError(message: String) {
        if (::transcriptText.isInitialized) {
            transcriptText.text = message
        }
        callback?.onError(message)
    }

    fun getTranscript(): String = builder.toString()

    override fun onStop() {
        super.onStop()
        
        if (useWebSocketTranscription) {
            // Отменяем регистрацию receiver для WebSocket
            try {
                LocalBroadcastManager.getInstance(requireContext()).unregisterReceiver(transcriptionReceiver)
                Log.d(TAG, "WebSocket transcription receiver unregistered")
            } catch (e: Exception) {
                Log.w(TAG, "Error unregistering transcription receiver: ${e.message}")
            }
        } else {
            // Останавливаем стандартное распознавание Android
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Останавливаем распознавание
        speechRecognizer?.destroy()
        speechRecognizer = null
    }
}
