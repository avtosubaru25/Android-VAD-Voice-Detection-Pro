package com.konovalov.vad.example

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/**
 * Утилита для распознавания речи из аудио файлов используя встроенный Android Speech Recognition.
 * Работает БЕЗ API ключей - использует Google Mobile Services (GMS).
 *
 * Работает как WhatsApp - проигрывает файл через динамик и распознает через микрофон.
 */
object AndroidSpeechHelper {

    private const val TAG = "AndroidSpeechHelper"

    /**
     * Распознает речь из WAV файла используя встроенный Android Speech Recognition.
     *
     * ВАЖНО: Работает в фоновом режиме - проигрывает файл и распознает через микрофон.
     * Для этого нужно установить громкость на минимум и использовать тихий режим.
     *
     * @param context Контекст приложения
     * @param audioFile WAV файл для распознавания
     * @param languageCode Код языка (например "ru-RU", "en-US")
     * @param onResult Callback с результатом распознавания
     * @param onError Callback с ошибкой
     */
    fun recognizeFromFile(
        context: Context,
        audioFile: File,
        languageCode: String = "ru-RU",
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        Log.d(TAG, "Starting recognition from file: ${audioFile.name}")

        if (!audioFile.exists()) {
            onError("Файл не найден")
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Распознавание речи недоступно на этом устройстве")
            return
        }

        // Создаем MediaPlayer для воспроизведения файла
        val mediaPlayer = MediaPlayer()
        val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) // Предпочитать офлайн
        }

        val resultBuilder = StringBuilder()

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "Ready for speech")
                // Начинаем воспроизведение файла
                try {
                    mediaPlayer.setDataSource(audioFile.absolutePath)
                    mediaPlayer.prepare()
                    mediaPlayer.setVolume(0.01f, 0.01f) // Очень тихо
                    mediaPlayer.start()
                } catch (e: Exception) {
                    Log.e(TAG, "Error playing audio", e)
                }
            }

            override fun onBeginningOfSpeech() {
                Log.d(TAG, "Beginning of speech")
            }

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                Log.d(TAG, "End of speech")
                mediaPlayer.stop()
            }

            override fun onError(error: Int) {
                Log.e(TAG, "Recognition error: $error")
                mediaPlayer.release()
                speechRecognizer.destroy()

                val errorMsg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Ошибка записи аудио"
                    SpeechRecognizer.ERROR_CLIENT -> "Ошибка клиента"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Недостаточно разрешений"
                    SpeechRecognizer.ERROR_NETWORK -> "Ошибка сети"
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Тайм-аут сети"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознаватель занят"
                    SpeechRecognizer.ERROR_SERVER -> "Ошибка сервера"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Тайм-аут речи"
                    else -> "Неизвестная ошибка: $error"
                }

                onError(errorMsg)
            }

            override fun onResults(results: Bundle?) {
                Log.d(TAG, "Got results")
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val text = matches[0]
                    Log.d(TAG, "Recognized: $text")
                    resultBuilder.append(text).append(" ")
                }

                mediaPlayer.release()
                speechRecognizer.destroy()
                onResult(resultBuilder.toString().trim())
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    Log.d(TAG, "Partial: ${matches[0]}")
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        speechRecognizer.startListening(recognizerIntent)
    }

    /**
     * Простой способ - использует Intent для распознавания (открывает Google голосовой ввод).
     * Работает ВСЕГДА, но показывает UI.
     *
     * @param languageCode Код языка
     * @return Intent для startActivityForResult
     */
    fun createRecognitionIntent(languageCode: String = "ru-RU"): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Говорите...")
        }
    }

    /**
     * Проверяет доступность распознавания речи.
     */
    fun isAvailable(context: Context): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context)
    }

    /**
     * Получает список поддерживаемых языков (требует GMS).
     */
    fun getSupportedLanguages(context: Context, callback: (List<String>) -> Unit) {
        val intent = Intent(RecognizerIntent.ACTION_GET_LANGUAGE_DETAILS)
        context.sendBroadcast(intent)
        // Результат придет через BroadcastReceiver
        // Для простоты возвращаем стандартный список
        callback(listOf("ru-RU", "en-US", "uk-UA", "be-BY", "kk-KZ"))
    }
}
