package com.konovalov.vad.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.*

/**
 * Простой обертка над Android SpeechRecognizer.
 * Работает БЕЗ API ключей - использует встроенные Google сервисы.
 * Работает как WhatsApp, Telegram и другие мессенджеры.
 */
class SimpleSpeechRecognizer(
    private val context: Context,
    private val languageCode: String = "ru-RU"
) {

    companion object {
        private const val TAG = "SimpleSpeechRecognizer"
    }

    interface RecognitionCallback {
        fun onReadyForSpeech()
        fun onBeginningOfSpeech()
        fun onPartialResult(text: String)
        fun onFinalResult(text: String)
        fun onError(error: String, errorCode: Int)
        fun onRmsChanged(rmsdB: Float) // Уровень звука
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private var callback: RecognitionCallback? = null
    private var isListening = false
    private val textBuilder = StringBuilder()

    /**
     * Проверяет доступность распознавания речи на устройстве.
     */
    fun isAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context)
    }

    /**
     * Запускает непрерывное распознавание речи.
     * Автоматически перезапускается после каждой паузы.
     *
     * @param callback Callback для получения результатов
     * @param continuous Если true - автоматически перезапускается
     * @param enablePartialResults Если true - включает partial results (не работает на Xiaomi/Huawei)
     */
    fun startListening(
        callback: RecognitionCallback,
        continuous: Boolean = true,
        enablePartialResults: Boolean = false
    ) {
        Log.d(TAG, "Starting listening... continuous=$continuous, partialResults=$enablePartialResults")
        FileLogger.section("Speech Recognition Started")
        FileLogger.i(TAG, "Starting listening: continuous=$continuous, partialResults=$enablePartialResults, language=$languageCode")

        if (!isAvailable()) {
            Log.e(TAG, "Speech recognition not available")
            FileLogger.e(TAG, "Speech recognition not available on this device")
            callback.onError("Распознавание речи недоступно на этом устройстве", -1)
            return
        }

        this.callback = callback

        if (speechRecognizer != null) {
            Log.w(TAG, "Already listening, stopping first...")
            FileLogger.w(TAG, "Already listening, stopping first...")
            stopListening()
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        Log.d(TAG, "SpeechRecognizer created: ${speechRecognizer != null}")
        FileLogger.d(TAG, "SpeechRecognizer created: ${speechRecognizer != null}")

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, enablePartialResults)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Убираем строгие ограничения по времени для лучшей совместимости
        }
        Log.d(TAG, "RecognizerIntent configured: language=$languageCode, partialResults=$enablePartialResults")
        FileLogger.d(TAG, "RecognizerIntent configured: language=$languageCode, partialResults=$enablePartialResults")

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "✅ CALLBACK: onReadyForSpeech called - params=$params")
                FileLogger.i(TAG, "✅ CALLBACK: onReadyForSpeech called")
                isListening = true
                callback.onReadyForSpeech()
            }

            override fun onBeginningOfSpeech() {
                Log.d(TAG, "✅ CALLBACK: onBeginningOfSpeech called")
                FileLogger.i(TAG, "✅ CALLBACK: onBeginningOfSpeech called")
                callback.onBeginningOfSpeech()
            }

            override fun onRmsChanged(rmsdB: Float) {
                // Не логируем каждый раз - слишком много
                callback.onRmsChanged(rmsdB)
            }

            override fun onBufferReceived(buffer: ByteArray?) {
                Log.d(TAG, "✅ CALLBACK: onBufferReceived called - size=${buffer?.size}")
            }

            override fun onEndOfSpeech() {
                Log.d(TAG, "✅ CALLBACK: onEndOfSpeech called")
                isListening = false

                // Автоматический перезапуск для непрерывного режима
                if (continuous) {
                    Log.d(TAG, "Scheduling auto-restart in 300ms...")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (!isListening && speechRecognizer != null) {
                            Log.d(TAG, "Auto-restarting recognition...")
                            try {
                                speechRecognizer?.startListening(recognizerIntent)
                            } catch (e: Exception) {
                                Log.e(TAG, "Error auto-restarting", e)
                            }
                        } else {
                            Log.d(TAG, "Skipping restart: isListening=$isListening, recognizer=${speechRecognizer != null}")
                        }
                    }, 300)
                }
            }

            override fun onError(error: Int) {
                isListening = false
                val errorMsg = getErrorMessage(error)
                Log.e(TAG, "❌ CALLBACK: onError called - code=$error, message=$errorMsg")
                FileLogger.e(TAG, "❌ CALLBACK: onError - code=$error, message=$errorMsg")

                // Для некритичных ошибок - перезапуск
                if (continuous && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    Log.d(TAG, "Non-critical error, scheduling restart in 500ms...")
                    FileLogger.d(TAG, "Non-critical error, scheduling restart in 500ms")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (speechRecognizer != null) {
                            Log.d(TAG, "Restarting after non-critical error...")
                            FileLogger.d(TAG, "Restarting after non-critical error")
                            try {
                                speechRecognizer?.startListening(recognizerIntent)
                            } catch (e: Exception) {
                                Log.e(TAG, "Error restarting after error", e)
                                FileLogger.e(TAG, "Error restarting after error", e)
                            }
                        }
                    }, 500)
                } else {
                    // Критичная ошибка - сообщаем
                    Log.e(TAG, "Critical error, notifying callback")
                    FileLogger.e(TAG, "Critical error, notifying callback")
                    callback.onError(errorMsg, error)
                }
            }

            override fun onResults(results: Bundle?) {
                Log.d(TAG, "✅ CALLBACK: onResults called")
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                Log.d(TAG, "Results count: ${matches?.size}, first result: ${matches?.firstOrNull()}")
                FileLogger.i(TAG, "✅ CALLBACK: onResults - count=${matches?.size}, text=${matches?.firstOrNull()}")
                if (!matches.isNullOrEmpty()) {
                    val text = matches[0]
                    Log.d(TAG, "Final result: $text")
                    FileLogger.i(TAG, "Final result: $text")
                    textBuilder.append(text).append(" ")
                    callback.onFinalResult(text)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                Log.d(TAG, "✅ CALLBACK: onPartialResults called")
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                Log.d(TAG, "Partial results count: ${matches?.size}, first: ${matches?.firstOrNull()}")
                FileLogger.d(TAG, "✅ CALLBACK: onPartialResults - count=${matches?.size}, text=${matches?.firstOrNull()}")
                if (!matches.isNullOrEmpty()) {
                    val text = matches[0]
                    Log.d(TAG, "Partial result: $text")
                    callback.onPartialResult(text)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {
                Log.d(TAG, "✅ CALLBACK: onEvent called - type=$eventType, params=$params")
                FileLogger.d(TAG, "✅ CALLBACK: onEvent - type=$eventType")
            }
        })

        try {
            Log.d(TAG, "Starting recognition with intent...")
            speechRecognizer?.startListening(recognizerIntent)
            Log.d(TAG, "Recognition started successfully")
        } catch (e: Exception) {
            Log.e(TAG, "❌ Error starting recognition", e)
            callback.onError("Ошибка запуска: ${e.message}", -1)
        }
    }

    /**
     * Останавливает распознавание речи.
     */
    fun stopListening() {
        Log.d(TAG, "Stopping listening...")
        isListening = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping recognition", e)
        } finally {
            speechRecognizer = null
        }
    }

    /**
     * Возвращает весь накопленный текст.
     */
    fun getAccumulatedText(): String {
        return textBuilder.toString().trim()
    }

    /**
     * Очищает накопленный текст.
     */
    fun clearText() {
        textBuilder.clear()
    }

    /**
     * Освобождает ресурсы.
     */
    fun destroy() {
        stopListening()
        callback = null
    }

    private fun getErrorMessage(error: Int): String {
        return when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "Ошибка записи аудио"
            SpeechRecognizer.ERROR_CLIENT -> "Ошибка клиента"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Недостаточно разрешений (нужен RECORD_AUDIO)"
            SpeechRecognizer.ERROR_NETWORK -> "Ошибка сети"
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Тайм-аут сети"
            SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознаватель занят"
            SpeechRecognizer.ERROR_SERVER -> "Ошибка сервера"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Тайм-аут речи"
            else -> "Неизвестная ошибка: $error"
        }
    }
}
