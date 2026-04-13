package com.konovalov.vad.example

import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Утилита для работы с Google Cloud Speech-to-Text API
 * Документация: https://cloud.google.com/speech-to-text/docs/reference/rest/v1/speech/recognize
 */
object GoogleSpeechApiHelper {

    private const val TAG = "GoogleSpeechAPI"
    private const val API_URL = "https://speech.googleapis.com/v1/speech:recognize"

    /**
     * Распознает речь из аудио данных используя Google Cloud Speech-to-Text API
     *
     * @param audioBytes Аудио данные в формате WAV или другом поддерживаемом формате
     * @param apiKey Google Cloud API ключ
     * @param languageCode Код языка (например "ru-RU", "en-US")
     * @param encoding Кодировка аудио (LINEAR16, FLAC, etc.)
     * @param sampleRate Частота дискретизации в Hz
     * @return Распознанный текст или null при ошибке
     */
    fun recognizeSpeech(
        audioBytes: ByteArray,
        apiKey: String,
        languageCode: String = "ru-RU",
        encoding: String = "LINEAR16",
        sampleRate: Int = 16000
    ): String? {
        try {
            Log.d(TAG, "Starting recognition, audio size: ${audioBytes.size} bytes")

            // Конвертируем аудио в Base64
            val audioBase64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
            Log.d(TAG, "Audio encoded to Base64, length: ${audioBase64.length}")

            // Создаем JSON запрос
            val requestJson = JSONObject().apply {
                put("config", JSONObject().apply {
                    put("encoding", encoding)
                    put("sampleRateHertz", sampleRate)
                    put("languageCode", languageCode)
                    put("enableAutomaticPunctuation", true)
                    put("model", "default") // или "command_and_search" для команд
                })
                put("audio", JSONObject().apply {
                    put("content", audioBase64)
                })
            }

            Log.d(TAG, "Sending request to Google Speech API...")

            // Отправляем запрос
            val url = URL("$API_URL?key=$apiKey")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
                doInput = true
                connectTimeout = 30000
                readTimeout = 30000
            }

            // Записываем JSON в тело запроса
            connection.outputStream.use { os ->
                val writer = os.bufferedWriter()
                writer.write(requestJson.toString())
                writer.flush()
            }

            val responseCode = connection.responseCode
            Log.d(TAG, "Response code: $responseCode")

            if (responseCode == HttpURLConnection.HTTP_OK) {
                // Читаем ответ
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                Log.d(TAG, "Response: $response")

                // Парсим JSON ответ
                val jsonResponse = JSONObject(response)

                if (jsonResponse.has("results")) {
                    val results = jsonResponse.getJSONArray("results")
                    if (results.length() > 0) {
                        val result = results.getJSONObject(0)
                        if (result.has("alternatives")) {
                            val alternatives = result.getJSONArray("alternatives")
                            if (alternatives.length() > 0) {
                                val alternative = alternatives.getJSONObject(0)
                                val transcript = alternative.getString("transcript")
                                val confidence = alternative.optDouble("confidence", 0.0)
                                Log.d(TAG, "Recognized: $transcript (confidence: $confidence)")
                                return transcript
                            }
                        }
                    }
                }

                Log.w(TAG, "No results in response")
                return null
            } else {
                // Читаем ошибку
                val errorStream = connection.errorStream
                if (errorStream != null) {
                    val error = errorStream.bufferedReader().use { it.readText() }
                    Log.e(TAG, "API Error: $error")
                } else {
                    Log.e(TAG, "HTTP error: $responseCode")
                }
                return null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Recognition error", e)
            return null
        }
    }

    /**
     * Читает API ключ из BuildConfig или возвращает пустую строку
     */
    fun getGoogleApiKey(): String {
        return try {
            val clazz = Class.forName("com.konovalov.vad.example.BuildConfig")
            val field = clazz.getDeclaredField("GOOGLE_SPEECH_API_KEY")
            field.get(null) as? String ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "GOOGLE_SPEECH_API_KEY not found in BuildConfig")
            ""
        }
    }

    /**
     * Определяет параметры аудио из WAV заголовка
     */
    data class AudioParams(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int
    )

    fun getAudioParamsFromWav(wavBytes: ByteArray): AudioParams? {
        try {
            // WAV заголовок:
            // Offset 0: "RIFF" (4 bytes)
            // Offset 8: "WAVE" (4 bytes)
            // Offset 12: "fmt " (4 bytes)
            // Offset 20: AudioFormat (2 bytes) - должно быть 1 (PCM)
            // Offset 22: NumChannels (2 bytes)
            // Offset 24: SampleRate (4 bytes)
            // Offset 34: BitsPerSample (2 bytes)

            if (wavBytes.size < 44) {
                Log.e(TAG, "WAV file too small")
                return null
            }

            // Проверяем RIFF заголовок
            val riff = String(wavBytes.sliceArray(0..3))
            val wave = String(wavBytes.sliceArray(8..11))

            if (riff != "RIFF" || wave != "WAVE") {
                Log.e(TAG, "Not a valid WAV file")
                return null
            }

            // Читаем параметры (little-endian)
            val channels = ((wavBytes[23].toInt() and 0xFF) shl 8) or (wavBytes[22].toInt() and 0xFF)
            val sampleRate = ((wavBytes[27].toInt() and 0xFF) shl 24) or
                            ((wavBytes[26].toInt() and 0xFF) shl 16) or
                            ((wavBytes[25].toInt() and 0xFF) shl 8) or
                            (wavBytes[24].toInt() and 0xFF)
            val bitsPerSample = ((wavBytes[35].toInt() and 0xFF) shl 8) or (wavBytes[34].toInt() and 0xFF)

            Log.d(TAG, "WAV params: $sampleRate Hz, $channels channels, $bitsPerSample bits")

            return AudioParams(sampleRate, channels, bitsPerSample)
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing WAV header", e)
            return null
        }
    }

    /**
     * Извлекает чистые PCM данные из WAV файла (без заголовка)
     */
    fun extractPcmDataFromWav(wavBytes: ByteArray): ByteArray? {
        try {
            // Ищем "data" chunk
            var offset = 12 // После RIFF заголовка

            while (offset < wavBytes.size - 8) {
                val chunkId = String(wavBytes.sliceArray(offset until offset + 4))
                val chunkSize = ((wavBytes[offset + 7].toInt() and 0xFF) shl 24) or
                               ((wavBytes[offset + 6].toInt() and 0xFF) shl 16) or
                               ((wavBytes[offset + 5].toInt() and 0xFF) shl 8) or
                               (wavBytes[offset + 4].toInt() and 0xFF)

                if (chunkId == "data") {
                    // Найден data chunk
                    val dataStart = offset + 8
                    val dataEnd = dataStart + chunkSize

                    if (dataEnd <= wavBytes.size) {
                        Log.d(TAG, "Extracted PCM data: $chunkSize bytes")
                        return wavBytes.sliceArray(dataStart until dataEnd)
                    }
                }

                offset += 8 + chunkSize
            }

            Log.e(TAG, "Data chunk not found in WAV")
            return null
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting PCM data", e)
            return null
        }
    }
}
