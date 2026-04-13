package com.konovalov.vad.example

import android.Manifest
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.media.MediaPlayer
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.textfield.TextInputEditText
import com.konovalov.vad.example.ui.RealTimeTranscriptionDialogFragment
import com.konovalov.vad.example.ui.AiHintsDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.switchmaterial.SwitchMaterial
import android.content.Intent
import com.konovalov.vad.example.RecordingService
import com.konovalov.vad.webrtc.Vad
import com.konovalov.vad.webrtc.VadWebRTC
import com.konovalov.vad.webrtc.config.FrameSize
import com.konovalov.vad.webrtc.config.Mode
import com.konovalov.vad.webrtc.config.SampleRate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AlertDialog
import android.widget.Toast
import android.util.TypedValue
import android.graphics.Color
import android.util.LruCache
import kotlinx.coroutines.*
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter


class VadWebRTCFragment : Fragment(),
    View.OnClickListener,
    AdapterView.OnItemSelectedListener {

    private val DEFAULT_SAMPLE_RATE = SampleRate.SAMPLE_RATE_8K
    private val DEFAULT_FRAME_SIZE = FrameSize.FRAME_SIZE_240
    private val DEFAULT_MODE = Mode.VERY_AGGRESSIVE
    private val DEFAULT_SILENCE_DURATION_MS = 300
    private val DEFAULT_SPEECH_DURATION_MS = 50

    private var apiKeyWarningShown = false  // Показываем предупреждение только один раз

    private lateinit var recordingButton: FloatingActionButton
    private lateinit var bitrixButton: FloatingActionButton
    private lateinit var observeButton: MaterialButton
    private lateinit var playPauseButton: MaterialButton
    private lateinit var summaryButton: MaterialButton
    private lateinit var transcriptionButton: MaterialButton
    private lateinit var settingsButton: MaterialButton
    private lateinit var transcriptionProgressLayout: LinearLayout
    private lateinit var transcriptionProgressBar: ProgressBar
    private lateinit var transcriptionProgressText: TextView
    private lateinit var checkboxTranscriptionControl: MaterialCheckBox
    private lateinit var checkboxAiHints: MaterialCheckBox
    private lateinit var checkboxPromptTechnical: MaterialCheckBox
    private lateinit var checkboxPromptBusinessJson: MaterialCheckBox
    private lateinit var checkboxPromptExecutive: MaterialCheckBox
    private var realTimeDialog: RealTimeTranscriptionDialogFragment? = null
    private var aiHintsDialog: AiHintsDialogFragment? = null
    private var isUpdatingMode: Boolean = false
    private lateinit var transcriptionModelSpinner: Spinner
    private lateinit var playerSeekBar: SeekBar
    private lateinit var currentTimeText: TextView
    private lateinit var totalTimeText: TextView
    private var recordingDuration: TextView? = null
    // UI: лейбл "Стоимость" (+ рядом баланс)
    private var transcriptionModelPriceLabel: TextView? = null
    // Последние значения для отображения
    private var lastRequestCost: Double? = null
    private var lastKnownBalance: Double? = null

    private lateinit var sampleRateSpinner: Spinner
    private lateinit var frameSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var speechOnlySwitch: SwitchMaterial

    private lateinit var sampleRateAdapter: ArrayAdapter<String>
    private lateinit var frameAdapter: ArrayAdapter<String>
    private lateinit var modeAdapter: ArrayAdapter<String>

    // VAD Presets
    data class VadPreset(
        val name: String,
        val sampleRate: SampleRate,
        val frameSize: FrameSize,
        val mode: Mode
    )

    private val vadPresets = listOf(
        VadPreset("Lecture", SampleRate.SAMPLE_RATE_16K, FrameSize.FRAME_SIZE_480, Mode.VERY_AGGRESSIVE),
        VadPreset("Interview", SampleRate.SAMPLE_RATE_16K, FrameSize.FRAME_SIZE_320, Mode.AGGRESSIVE),
        VadPreset("Music", SampleRate.SAMPLE_RATE_48K, FrameSize.FRAME_SIZE_960, Mode.NORMAL),
        VadPreset("Noisy", SampleRate.SAMPLE_RATE_8K, FrameSize.FRAME_SIZE_240, Mode.VERY_AGGRESSIVE)
    )

    // Transcription cache
    private val transcriptionCache = LruCache<String, String>(10)
    private var transcriptionJob: Job? = null

    // Recording duration tracking
    private var recordingStartTime: Long = 0
    private val durationUpdateRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                val elapsed = System.currentTimeMillis() - recordingStartTime
                recordingDuration?.text = formatDuration(elapsed)
                recordingDuration?.visibility = View.VISIBLE
                uiHandler.postDelayed(this, 1000)
            }
        }
    }

    // === SUMMARY API ===
    private fun createSummary(transcriptText: String, modelId: String = selectedSummaryModelId): String? {
        return try {
            val modelInfo = summaryModelInfos.find { it.id == modelId } ?: summaryModelInfos.first()
            val apiKey = if (modelInfo.baseUrl.contains("openai.com")) {
                getOpenAIKey()
            } else {
                getOpenRouterKey()
            }
            
            if (apiKey.isEmpty()) return null
            
            val url = java.net.URL("${modelInfo.baseUrl}/chat/completions")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json")
                
                // Дополнительные заголовки для OpenRouter
                if (modelInfo.baseUrl.contains("openrouter.ai")) {
                    setRequestProperty("HTTP-Referer", "https://crazybunny.app")
                    setRequestProperty("X-Title", "CrazyBunny Voice Recorder")
                }
                
                // Организация для OpenAI
                if (modelInfo.baseUrl.contains("openai.com")) {
                    val orgId = getOpenAIOrg()
                    if (orgId.isNotEmpty()) setRequestProperty("OpenAI-Organization", orgId)
                }
                
                doOutput = true
            }

            val prompt = when (selectedPromptType) {
                SummaryPromptType.TECHNICAL -> """
Act as a professional technical meeting minutes writer.

Tone: formal
Format: Technical meeting summary
Length: 300-500 words

TRANSCRIPT:
$transcriptText

Tasks:
1. Highlight action items with owners and deadlines
2. Highlight the agreements and decisions made
3. List key discussion points
4. Use bullet points for clarity

Output format:
📅 Дата совещания: [определи из контекста или укажи дату записи]
⏱️ Длительность: [примерная длительность]

👥 Участники:
- [список всех участников из транскрипции]

🎯 Ключевые темы обсуждения:
- [Тема 1 с кратким описанием]
- [Тема 2 с кратким описанием]

✅ Принятые решения:
- [Решение 1 с обоснованием]
- [Решение 2 с обоснованием]

📝 Задачи и действия:
- [Задача] - Ответственный: [Имя] - Срок: [Дата] - Приоритет: [Высокий/Средний/Низкий]
- [Задача] - Ответственный: [Имя] - Срок: [Дата] - Приоритет: [Высокий/Средний/Низкий]

⚠️ Нерешённые вопросы:
- [Вопрос требующий последующего обсуждения]

🔄 Следующая встреча:
- Дата: [если упоминалась]
- Темы: [если упоминались]

ВАЖНО: Используй ТОЛЬКО информацию из транскрипции. Не придумывай!
Ответ на РУССКОМ языке."""

                SummaryPromptType.BUSINESS_JSON -> """
Ты — профессиональный бизнес-аналитик, который анализирует совещания.

Проанализируй следующую транскрипцию совещания и создай структурированный JSON-отчёт:

ТРАНСКРИПЦИЯ:
$transcriptText

Создай JSON со следующей структурой:

{
  "meeting_info": {
    "date": "YYYY-MM-DD",
    "duration_minutes": 0,
    "participants": ["Участник 1", "Участник 2"]
  },

  "key_topics": [
    {
      "topic": "Название темы",
      "summary": "Краткое описание обсуждения (2-3 предложения)",
      "importance": "high/medium/low"
    }
  ],

  "decisions": [
    {
      "decision": "Что решили",
      "rationale": "Почему так решили",
      "impact": "Какое влияние на бизнес"
    }
  ],

  "tasks": [
    {
      "task_id": "TASK-001",
      "title": "Название задачи",
      "description": "Подробное описание что нужно сделать",
      "assignee": "Имя ответственного",
      "deadline": "YYYY-MM-DD",
      "priority": "high/medium/low",
      "status": "new",
      "estimated_hours": 0,
      "dependencies": []
    }
  ],

  "risks": [
    {
      "risk": "Описание риска",
      "probability": "high/medium/low",
      "mitigation": "Как минимизировать"
    }
  ],

  "next_steps": [
    "Следующий шаг 1",
    "Следующий шаг 2"
  ],

  "follow_up_meeting": {
    "needed": true,
    "suggested_date": "YYYY-MM-DD",
    "topics": ["Тема 1", "Тема 2"]
  }
}

ВАЖНО:
- Используй ТОЛЬКО информацию из транскрипции
- Не придумывай данные, которых нет
- Deadline указывай только если чётко упоминался в обсуждении
- Все задачи должны быть КОНКРЕТНЫМИ и ИЗМЕРИМЫМИ
- Приоритет определяй по важности для бизнеса

Ответь ТОЛЬКО в формате JSON без markdown блоков и без дополнительного текста."""

                SummaryPromptType.EXECUTIVE -> """
Ты — исполнительный помощник CEO, который составляет краткие саммари совещаний.

КОНТЕКСТ:
Руководитель очень занят и читает саммари за 30 секунд. Ему нужна самая суть.

ТРАНСКРИПЦИЯ СОВЕЩАНИЯ:
$transcriptText

Создай краткий Executive Summary в следующем формате:

━━━━━━━━━━━━━━━━━━━━
📊 EXECUTIVE SUMMARY
━━━━━━━━━━━━━━━━━━━━

🎯 ГЛАВНОЕ (1-2 предложения):
[Самая важная информация — что случилось и какой результат]

💡 КЛЮЧЕВЫЕ РЕШЕНИЯ:
1. [Решение] → [Влияние на бизнес]
2. [Решение] → [Влияние на бизнес]

🚀 ДЕЙСТВИЯ (с дедлайнами):
• [Действие] — [Кто] — [Когда] — [Зачем]
• [Действие] — [Кто] — [Когда] — [Зачем]

⚠️ РИСКИ & ВНИМАНИЕ:
• [Что требует внимания CEO]

📈 МЕТРИКИ (если упоминались):
• [KPI] — [Текущее значение] → [Цель]

🔄 СЛЕДУЮЩИЙ ШАГ:
[Что происходит дальше и когда]

━━━━━━━━━━━━━━━━━━━━

ТРЕБОВАНИЯ:
- Максимум 200 слов
- Только факты из транскрипции
- Без воды и общих фраз
- Фокус на действиях и результатах
- Выделяй цифры и дедлайны"""
            }

            val requestBody = org.json.JSONObject().apply {
                put("model", modelId)
                put("messages", org.json.JSONArray().apply {
                    put(org.json.JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
                put("max_tokens", 1500)
                put("temperature", 0.3)
            }

            val out = conn.outputStream
            out.write(requestBody.toString().toByteArray(Charsets.UTF_8))
            out.flush()
            out.close()

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = java.io.BufferedReader(java.io.InputStreamReader(stream)).use { br ->
                val sb = StringBuilder()
                var line: String?
                while (true) {
                    line = br.readLine()
                    if (line == null) break
                    sb.append(line)
                }
                sb.toString()
            }

            try {
                val root = org.json.JSONObject(resp)
                val choices = root.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    val choice = choices.optJSONObject(0)
                    val message = choice?.optJSONObject("message")
                    val content = message?.optString("content")
                    if (!content.isNullOrEmpty()) return content.trim()
                }
            } catch (_: Exception) {}
            
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getOpenRouterKey(): String {
        return try {
            val clazz = Class.forName("com.konovalov.vad.example.BuildConfig")
            val field = clazz.getDeclaredField("OPENROUTER_API_KEY")
            val value = field.get(null) as? String
            value ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private data class ModelInfo(
        val id: String,
        val name: String,
        val priceLabel: String,
        val supportsDiarization: Boolean
    )

    private val transcriptionModelInfos = listOf(
        ModelInfo(
            id = "whisper-1",
            name = "Whisper (whisper-1)",
            priceLabel = "~$0.36/hour",
            supportsDiarization = false
        ),
        ModelInfo(
            id = "gpt-4o-transcribe",
            name = "GPT-4o Transcribe",
            priceLabel = "$6.00 per 1M audio tokens",
            supportsDiarization = false
        ),
        ModelInfo(
            id = "gpt-4o-mini-transcribe",
            name = "GPT-4o mini Transcribe",
            priceLabel = "$3.00 per 1M audio tokens",
            supportsDiarization = false
        ),
        ModelInfo(
            id = "gpt-4o-transcribe-diarize",
            name = "GPT-4o Transcribe Diarize (speakers)",
            priceLabel = "$6.00 per 1M audio tokens",
            supportsDiarization = true
        )
    )

    private var selectedTranscriptionModelId: String = "gpt-4o-transcribe"

    // === SUMMARY MODELS ===
    private data class SummaryModelInfo(
        val id: String,
        val name: String,
        val priceLabel: String,
        val baseUrl: String
    )

    private val summaryModelInfos = listOf(
        SummaryModelInfo(
            id = "gpt-4o",
            name = "GPT-4o",
            priceLabel = "$5.00 per 1M tokens",
            baseUrl = "https://api.openai.com/v1"
        ),
        SummaryModelInfo(
            id = "gpt-4o-mini",
            name = "GPT-4o mini",
            priceLabel = "$0.15 per 1M tokens",
            baseUrl = "https://api.openai.com/v1"
        ),
        SummaryModelInfo(
            id = "claude-3-5-sonnet-20241022",
            name = "Claude 3.5 Sonnet",
            priceLabel = "$3.00 per 1M tokens",
            baseUrl = "https://openrouter.ai/api/v1"
        ),
        SummaryModelInfo(
            id = "x-ai/grok-2-1212",
            name = "Grok 2",
            priceLabel = "$2.00 per 1M tokens",
            baseUrl = "https://openrouter.ai/api/v1"
        ),
        SummaryModelInfo(
            id = "x-ai/grok-beta",
            name = "Grok Beta",
            priceLabel = "$5.00 per 1M tokens",
            baseUrl = "https://openrouter.ai/api/v1"
        ),
        SummaryModelInfo(
            id = "deepseek/deepseek-chat",
            name = "DeepSeek Chat",
            priceLabel = "$0.14 per 1M tokens",
            baseUrl = "https://openrouter.ai/api/v1"
        ),
        SummaryModelInfo(
            id = "google/gemini-2.0-flash-exp",
            name = "Gemini 2.0 Flash",
            priceLabel = "$0.075 per 1M tokens",
            baseUrl = "https://openrouter.ai/api/v1"
        )
    )

    private var selectedSummaryModelId: String = "gpt-4o-mini"
    private var autoSummaryEnabled: Boolean = true // Автоматическое создание саммари после транскрипции

    // Типы промптов для Summary
    enum class SummaryPromptType {
        TECHNICAL,      // Промпт #1: Технический формат
        BUSINESS_JSON,  // Промпт #2: Бизнес JSON для Битрикс24
        EXECUTIVE       // Промпт #3: Краткий Executive Summary
    }

    private var selectedPromptType: SummaryPromptType = SummaryPromptType.TECHNICAL

    private fun createSummaryForCurrent() {
        val file = lastRecordedFile ?: run {
            Toast.makeText(requireContext(), "Нет файла для создания summary", Toast.LENGTH_SHORT).show()
            return
        }
        val transcriptFile = File(getTranscriptsDir(), "${file.nameWithoutExtension}_transcript.txt")

        if (!transcriptFile.exists()) {
            // Если transcript файла нет, сначала создаем transcript, а затем summary
            Toast.makeText(requireContext(), "📝 Сначала создаю транскрипцию, потом summary...", Toast.LENGTH_SHORT).show()
            // Включаем автоматическое создание summary после транскрипции
            autoSummaryEnabled = true
            transcribeCurrentToCloud()
            return
        }

        val transcriptText = try {
            transcriptFile.readText()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка чтения транскрипции: ${e.message}", Toast.LENGTH_SHORT).show()
            return
        }

        if (transcriptText.isBlank()) {
            Toast.makeText(requireContext(), "Транскрипция пуста", Toast.LENGTH_SHORT).show()
            return
        }

        // Создаём summary для текущего файла
        performSummaryGeneration(transcriptText, file)
    }
    
    private fun showSummaryModelDialog(transcriptText: String, audioFile: File) {
        val modelNames = summaryModelInfos.map { "${it.name} (${it.priceLabel})" }.toTypedArray()
        
        AlertDialog.Builder(requireContext())
            .setTitle("Choose Summary Model")
            .setSingleChoiceItems(modelNames, summaryModelInfos.indexOfFirst { it.id == selectedSummaryModelId }) { dialog, which ->
                selectedSummaryModelId = summaryModelInfos[which].id
                dialog.dismiss()

                // Запускаем создание саммари
                performSummaryGeneration(transcriptText, audioFile)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    
    private fun performSummaryGeneration(transcriptText: String, audioFile: File) {
        // Показываем прогресс
        val progressDialog = AlertDialog.Builder(requireContext())
            .setTitle("Generating Summary")
            .setMessage("Please wait...")
            .setCancelable(false)
            .create()
        progressDialog.show()
        
        // Запускаем в фоновом потоке
        Thread {
            try {
                val summary = createSummary(transcriptText, selectedSummaryModelId)
                
                uiHandler.post {
                    progressDialog.dismiss()
                    
                    if (summary != null) {
                        // Сохраняем саммари в файл
                        val summaryFile = getSummaryOutputFile(audioFile.nameWithoutExtension)
                        try {
                            summaryFile.writeText(summary)
                            
                            // Показываем результат
                            showSummaryResult(summary, summaryFile)
                        } catch (e: Exception) {
                            Toast.makeText(requireContext(), "Error saving summary: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        Toast.makeText(requireContext(), "Failed to generate summary", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                uiHandler.post {
                    progressDialog.dismiss()
                    Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun showSummaryResult(summary: String, summaryFile: File) {
        AlertDialog.Builder(requireContext())
            .setTitle("Summary Generated")
            .setMessage("Summary saved to: ${summaryFile.name}\n\nPreview:\n${summary.take(200)}${if (summary.length > 200) "..." else ""}")
            .setPositiveButton("Share") { _, _ ->
                shareSummary(summaryFile)
            }
            .setNeutralButton("View Full") { _, _ ->
                showFullSummary(summary)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // Определяем имя файла для Summary по типу промпта
    private fun getSummaryOutputFile(baseName: String): File {
        val suffix = if (selectedPromptType == SummaryPromptType.BUSINESS_JSON) "_summary.json" else "_summary.txt"
        return File(getTranscriptsDir(), baseName + suffix)
    }
    
    private fun shareSummary(summaryFile: File) {
        try {
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                summaryFile
            )
            
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Audio Summary - ${summaryFile.nameWithoutExtension}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            
            startActivity(Intent.createChooser(intent, "Share Summary"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error sharing summary: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun showFullSummary(summary: String) {
        AlertDialog.Builder(requireContext())
            .setTitle("Full Summary")
            .setMessage(summary)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun autoCreateSummaryAfterTranscription(audioFile: File) {
        if (!autoSummaryEnabled) return
        
        val transcriptFile = File(getTranscriptsDir(), "${audioFile.nameWithoutExtension}_transcript.txt")
        if (!transcriptFile.exists()) return
        
        val transcriptText = try {
            transcriptFile.readText().trim()
        } catch (e: Exception) {
            return
        }
        
        if (transcriptText.isBlank()) return
        
        // Автоматически создаем саммари с выбранной по умолчанию моделью
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val summary = createSummary(transcriptText, selectedSummaryModelId)
                
                withContext(Dispatchers.Main) {
                    if (summary != null && summary.isNotBlank()) {
                        // Сохраняем саммари в файл
                        val summaryFile = getSummaryOutputFile(audioFile.nameWithoutExtension)
                        try {
                            summaryFile.writeText(summary)
                            
                            // Показываем уведомление об успешном создании саммари
                            Toast.makeText(requireContext(), "✅ Auto-summary created", Toast.LENGTH_SHORT).show()
                            
                            // Обновляем UI чтобы показать кнопку Summary
                            updateFileUi(true)
                            
                        } catch (e: Exception) {
                            Toast.makeText(requireContext(), "❌ Failed to save summary", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(requireContext(), "❌ Auto-summary failed", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ Auto-summary error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Bitrix24 Task Management Functions
    private fun updateBitrixButtonState() {
        val hasTasks = checkForTasksInSummary()
        val hasBitrixFile = lastRecordedFile?.let { hasBitrixFile(it) } ?: false
        
        // Обновляем иконку в зависимости от статуса
        if (hasBitrixFile) {
            // Файл уже сохранен в Bitrix
            bitrixButton.setImageResource(android.R.drawable.ic_menu_save)
            bitrixButton.clearAnimation()
            bitrixButton.scaleX = 1.0f
            bitrixButton.scaleY = 1.0f
        } else if (hasTasks) {
            // Есть задачи для сохранения - анимация пульсации
            bitrixButton.setImageResource(android.R.drawable.ic_menu_upload)
            bitrixButton.animate()
                .scaleX(1.1f)
                .scaleY(1.1f)
                .setDuration(500)
                .withEndAction {
                    bitrixButton.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(500)
                        .withEndAction {
                            if (checkForTasksInSummary() && !hasBitrixFile(lastRecordedFile ?: return@withEndAction)) {
                                updateBitrixButtonState() // Повторяем анимацию
                            }
                        }
                }
        } else {
            // Нет задач - обычное состояние
            bitrixButton.setImageResource(android.R.drawable.ic_menu_upload)
            bitrixButton.clearAnimation()
            bitrixButton.scaleX = 1.0f
            bitrixButton.scaleY = 1.0f
        }
    }

    private fun checkForTasksInSummary(): Boolean {
        lastRecordedFile?.let { audioFile ->
            val summaryFile = File(audioFile.parent, "${audioFile.nameWithoutExtension}_summary.json")
            if (summaryFile.exists()) {
                try {
                    val summaryContent = summaryFile.readText()
                    // Проверяем наличие задач в JSON
                    return summaryContent.contains("\"tasks\"") && 
                           summaryContent.contains("\"title\"") &&
                           !summaryContent.contains("\"tasks\": []")
                } catch (e: Exception) {
                    return false
                }
            }
        }
        return false
    }

    private fun openTaskManagementScreen() {
        // Всегда открываем экран управления задачами Bitrix, независимо от наличия summary
        // TODO: Создать и открыть экран управления задачами Bitrix24
        Toast.makeText(requireContext(), "📋 Bitrix24 Task Management - Coming Soon", Toast.LENGTH_SHORT).show()
        FileLogger.i("VadWebRTCFragment", "📋 Opening Bitrix24 task management screen")
    }

    // === FILE STATUS HELPERS ===
    private fun hasTranscriptFile(audioFile: File): Boolean {
        val transcriptFile = File(getTranscriptsDir(), "${audioFile.nameWithoutExtension}_transcript.txt")
        return transcriptFile.exists()
    }

    private fun hasSummaryFile(audioFile: File): Boolean {
        val summaryJsonFile = File(getTranscriptsDir(), "${audioFile.nameWithoutExtension}_summary.json")
        val summaryTxtFile = File(getTranscriptsDir(), "${audioFile.nameWithoutExtension}_summary.txt")
        return summaryJsonFile.exists() || summaryTxtFile.exists()
    }

    private fun hasBitrixFile(audioFile: File): Boolean {
        val bitrixFile = File(audioFile.parent, "${audioFile.nameWithoutExtension}_bitrix.json")
        return bitrixFile.exists()
    }

    private fun getFileStatusString(audioFile: File): String {
        val transcriptStatus = if (hasTranscriptFile(audioFile)) "✅" else "❌"
        val summaryStatus = if (hasSummaryFile(audioFile)) "✅" else "❌"
        val bitrixStatus = if (hasBitrixFile(audioFile)) "✅" else "❌"
        return "T:$transcriptStatus S:$summaryStatus B:$bitrixStatus"
    }

    private fun openSettingsDialog() {
        val dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_api_settings, null)
        
        // Initialize UI elements
        val openaiApiKeyEditText = dialogView.findViewById<TextInputEditText>(R.id.openaiApiKeyEditText)
        val openrouterApiKeyEditText = dialogView.findViewById<TextInputEditText>(R.id.openrouterApiKeyEditText)
        val bitrixWebhookEditText = dialogView.findViewById<TextInputEditText>(R.id.bitrixWebhookEditText)
        
        val testOpenaiButton = dialogView.findViewById<MaterialButton>(R.id.testOpenaiButton)
        val testOpenrouterButton = dialogView.findViewById<MaterialButton>(R.id.testOpenrouterButton)
        val testBitrixButton = dialogView.findViewById<MaterialButton>(R.id.testBitrixButton)
        
        val openaiBalanceText = dialogView.findViewById<TextView>(R.id.openaiBalanceText)
        val openrouterBalanceText = dialogView.findViewById<TextView>(R.id.openrouterBalanceText)
        
        val summaryModelSpinner = dialogView.findViewById<Spinner>(R.id.summaryModelSpinner)
        val summaryModelPriceText = dialogView.findViewById<TextView>(R.id.summaryModelPriceText)
        val testModelButton = dialogView.findViewById<MaterialButton>(R.id.testModelButton)
        
        val saveButton = dialogView.findViewById<MaterialButton>(R.id.saveButton)
        val cancelButton = dialogView.findViewById<MaterialButton>(R.id.cancelButton)
        
        // Load existing API keys
        val apiKeysFile = File(getOutputDir(), "api_keys.txt")
        if (apiKeysFile.exists()) {
            val lines = apiKeysFile.readLines()
            lines.forEach { line ->
                val parts = line.split("=", limit = 2)
                if (parts.size == 2) {
                    when (parts[0]) {
                        "openai" -> openaiApiKeyEditText.setText(parts[1])
                        "openrouter" -> openrouterApiKeyEditText.setText(parts[1])
                        "bitrix" -> bitrixWebhookEditText.setText(parts[1])
                    }
                }
            }
        }
        
        // Setup summary model spinner
        val modelNames = resources.getStringArray(R.array.summary_models)
        val modelValues = resources.getStringArray(R.array.summary_model_values)
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, modelNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        summaryModelSpinner.adapter = adapter
        
        summaryModelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedModel = modelNames[position]
                summaryModelPriceText.text = "Selected: $selectedModel"
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        
        // Test connection buttons
        testOpenaiButton.setOnClickListener {
            val apiKey = openaiApiKeyEditText.text.toString().trim()
            if (apiKey.isNotEmpty()) {
                fetchOpenAIBalanceForSettings(apiKey, openaiBalanceText)
            } else {
                Toast.makeText(requireContext(), "Please enter OpenAI API key", Toast.LENGTH_SHORT).show()
            }
        }
        
        testOpenrouterButton.setOnClickListener {
            val apiKey = openrouterApiKeyEditText.text.toString().trim()
            if (apiKey.isNotEmpty()) {
                fetchOpenRouterBalance(apiKey, openrouterBalanceText)
            } else {
                Toast.makeText(requireContext(), "Please enter OpenRouter API key", Toast.LENGTH_SHORT).show()
            }
        }
        
        testBitrixButton.setOnClickListener {
            val webhook = bitrixWebhookEditText.text.toString().trim()
            if (webhook.isNotEmpty()) {
                // Simple test - just check if URL is valid
                try {
                    java.net.URL(webhook)
                    Toast.makeText(requireContext(), "Bitrix webhook URL is valid", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(requireContext(), "Invalid webhook URL", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(requireContext(), "Please enter Bitrix webhook URL", Toast.LENGTH_SHORT).show()
            }
        }
        
        // Test model button
        testModelButton.setOnClickListener {
            val selectedPosition = summaryModelSpinner.selectedItemPosition
            if (selectedPosition >= 0) {
                val modelValue = modelValues[selectedPosition]
                Toast.makeText(requireContext(), "Testing model: $modelValue", Toast.LENGTH_SHORT).show()
                // Here you could add actual model testing logic
            }
        }
        
        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogView)
            .create()
        
        saveButton.setOnClickListener {
            // Save API keys to file
            val apiKeysFile = File(getOutputDir(), "api_keys.txt")
            val content = buildString {
                val openaiKey = openaiApiKeyEditText.text.toString().trim()
                val openrouterKey = openrouterApiKeyEditText.text.toString().trim()
                val bitrixWebhook = bitrixWebhookEditText.text.toString().trim()
                
                if (openaiKey.isNotEmpty()) appendLine("openai=$openaiKey")
                if (openrouterKey.isNotEmpty()) appendLine("openrouter=$openrouterKey")
                if (bitrixWebhook.isNotEmpty()) appendLine("bitrix=$bitrixWebhook")
            }
            
            try {
                apiKeysFile.writeText(content)
                Toast.makeText(requireContext(), "API keys saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Failed to save API keys: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            
            dialog.dismiss()
        }
        
        cancelButton.setOnClickListener {
            dialog.dismiss()
        }
        
        dialog.show()
    }

    private lateinit var vad: VadWebRTC
    private var isRecording = false
    private var lastRecordedFile: File? = null
    private var mediaPlayer: MediaPlayer? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val progressRunnable = object : Runnable {
        override fun run() {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) {
                    playerSeekBar.progress = mp.currentPosition
                    currentTimeText.text = formatTime(mp.currentPosition)
                    uiHandler.postDelayed(this, 500)
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_vad_webrtc, parent, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        vad = Vad.builder()
            .setSampleRate(DEFAULT_SAMPLE_RATE)
            .setFrameSize(DEFAULT_FRAME_SIZE)
            .setMode(DEFAULT_MODE)
            .setSilenceDurationMs(DEFAULT_SILENCE_DURATION_MS)
            .setSpeechDurationMs(DEFAULT_SPEECH_DURATION_MS)
            .build()

        // Initialize views
        sampleRateSpinner = view.findViewById(R.id.sampleRateSpinner)
        frameSpinner = view.findViewById(R.id.frameSampleRateSpinner)
        modeSpinner = view.findViewById(R.id.modeSpinner)
        speechOnlySwitch = view.findViewById(R.id.speechOnlySwitch)
        recordingDuration = view.findViewById(R.id.recordingDuration)

        sampleRateAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, getSampleRates())
        sampleRateSpinner.adapter = sampleRateAdapter
        val initialFrames = getFrameSizes(DEFAULT_SAMPLE_RATE)
        frameAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, initialFrames)
        frameSpinner.adapter = frameAdapter
        modeAdapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, modes())
        modeSpinner.adapter = modeAdapter

        sampleRateSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                val selected = SampleRate.valueOf(sampleRateAdapter.getItem(position)!!)
                vad.sampleRate = selected
                val frames = getFrameSizes(selected)
                frameAdapter.clear()
                frameAdapter.addAll(frames)
                frameAdapter.notifyDataSetChanged()
                if (frames.isNotEmpty()) {
                    frameSpinner.setSelection(0)
                    vad.frameSize = FrameSize.valueOf(frames[0])
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        frameSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                val value = frameAdapter.getItem(position) ?: return
                vad.frameSize = FrameSize.valueOf(value)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                val value = modeAdapter.getItem(position) ?: return
                vad.mode = Mode.valueOf(value)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Устанавливаем начальные цвета переключателя Speech Only
        updateSpeechOnlySwitchColors(speechOnlySwitch.isChecked)

        speechOnlySwitch.setOnCheckedChangeListener { _, isChecked ->
            speechOnly = isChecked
            android.util.Log.d("VadWebRTCFragment", "🔘 Speech Only switch changed: $isChecked")
            FileLogger.i("VadWebRTCFragment", "🔘 Speech Only switch changed: $isChecked")

            // Обновляем цвета переключателя
            updateSpeechOnlySwitchColors(isChecked)
        }



        recordingButton = view.findViewById(R.id.recordingActionButton)
        recordingButton.setOnClickListener(this)
        recordingButton.isEnabled = false

        // Устанавливаем иконку микрофона программно (белый цвет иконки)
        recordingButton.setImageResource(R.drawable.ic_microphone)
        recordingButton.setImageTintList(ColorStateList.valueOf(
            ContextCompat.getColor(requireContext(), R.color.colorPrimaryText)  // Белый для иконки
        ))

        recordingButton.isEnabled = true

        bitrixButton = view.findViewById(R.id.bitrixButton)
        bitrixButton.setOnClickListener(this)
        updateBitrixButtonState()

        settingsButton = view.findViewById(R.id.settingsButton)
        settingsButton.setOnClickListener { openSettingsDialog() }

        observeButton = view.findViewById(R.id.observeButton)
        playPauseButton = view.findViewById(R.id.playPauseButton)
        summaryButton = view.findViewById(R.id.summaryButton)
        transcriptionButton = view.findViewById(R.id.transcriptionButton)
        transcriptionModelSpinner = view.findViewById(R.id.transcriptionModelSpinner)
        transcriptionModelPriceLabel = view.findViewById(R.id.transcriptionModelPriceLabel)
        // Инициализируем подпись "Стоимость" + "Баланс"
        updatePriceAndBalance(null, null)
        playerSeekBar = view.findViewById(R.id.playerSeekBar)
        currentTimeText = view.findViewById(R.id.currentTimeText)
        totalTimeText = view.findViewById(R.id.totalTimeText)
        currentTimeText.text = "0:00"
        totalTimeText.text = "0:00"

        // Кнопка Open: открыть список записей. По требованию пользователя показываем только размер файла.
        // Обычное нажатие — режим просмотра (без галочек), долгий — сразу режим выбора (с галочками) для удаления
        observeButton.setOnClickListener { openPlayListDialog(startSelectionMode = false) }
        observeButton.setOnLongClickListener {
            openPlayListDialog(startSelectionMode = true)
            true
        }
        playPauseButton.setOnClickListener { togglePlayback() }
        // Кнопка Summary: открывает список файлов summary (как Open)
        summaryButton.setOnClickListener { openSummaryListDialog(startSelectionMode = false) }
        summaryButton.setOnLongClickListener {
            createSummaryForCurrent()
            true
        }

        val modelNames = transcriptionModelInfos.map { it.name }
        transcriptionModelSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            modelNames
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        val defaultIndex = transcriptionModelInfos.indexOfFirst { it.id == selectedTranscriptionModelId }.let { if (it >= 0) it else 0 }
        transcriptionModelSpinner.setSelection(defaultIndex)
        transcriptionModelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                val info = transcriptionModelInfos[position]
                selectedTranscriptionModelId = info.id
                // Смена модели — пока неизвестна стоимость запроса для новой модели
                updatePriceAndBalance(null, lastKnownBalance)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) { }
        }

        // Инициализация выпадающего списка модели Summary на главном экране
        view.findViewById<Spinner>(R.id.summaryModelSpinner).apply {
            val summaryNames = summaryModelInfos.map { it.name }
            adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                summaryNames
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

            val summaryDefaultIndex = summaryModelInfos.indexOfFirst { it.id == selectedSummaryModelId }.let { if (it >= 0) it else 0 }
            setSelection(summaryDefaultIndex)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    val info = summaryModelInfos[position]
                    selectedSummaryModelId = info.id
                }
                override fun onNothingSelected(parent: AdapterView<*>?) { }
            }
        }

        // === Промпт Summary: чекбоксы (взаимоисключающие) ===
        checkboxPromptTechnical = view.findViewById(R.id.checkboxPromptTechnical)
        checkboxPromptBusinessJson = view.findViewById(R.id.checkboxPromptBusinessJson)
        checkboxPromptExecutive = view.findViewById(R.id.checkboxPromptExecutive)

        fun applyPromptSelection(type: SummaryPromptType) {
            selectedPromptType = type
            // временно убираем слушатели
            checkboxPromptTechnical.setOnCheckedChangeListener(null)
            checkboxPromptBusinessJson.setOnCheckedChangeListener(null)
            checkboxPromptExecutive.setOnCheckedChangeListener(null)

            checkboxPromptTechnical.isChecked = type == SummaryPromptType.TECHNICAL
            checkboxPromptBusinessJson.isChecked = type == SummaryPromptType.BUSINESS_JSON
            checkboxPromptExecutive.isChecked = type == SummaryPromptType.EXECUTIVE

            // возвращаем слушатели
            checkboxPromptTechnical.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) applyPromptSelection(SummaryPromptType.TECHNICAL)
            }
            checkboxPromptBusinessJson.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) applyPromptSelection(SummaryPromptType.BUSINESS_JSON)
            }
            checkboxPromptExecutive.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) applyPromptSelection(SummaryPromptType.EXECUTIVE)
            }
        }
        // По умолчанию — текущий выбранный тип
        applyPromptSelection(selectedPromptType)

        // Кнопка транскрипции: открывает список файлов транскрипции (как Open)
        transcriptionButton.setOnClickListener { openTranscriptionListDialog(startSelectionMode = false) }
        transcriptionButton.setOnLongClickListener {
            createTranscriptionForCurrent()
            true
        }

        // === Режимы работы: чекбоксы ===
        checkboxTranscriptionControl = view.findViewById(R.id.checkboxTranscriptionControl)
        checkboxAiHints = view.findViewById(R.id.checkboxAiHints)
        // Нельзя выбрать оба сразу — обеспечиваем взаимоисключение
        checkboxTranscriptionControl.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingMode) return@setOnCheckedChangeListener
            isUpdatingMode = true
            try {
                android.util.Log.d("VadWebRTCFragment", "📝 Transcription Control checkbox: $isChecked")
                FileLogger.i("VadWebRTCFragment", "📝 Transcription Control checkbox changed: $isChecked")
                if (isChecked && checkboxAiHints.isChecked) {
                    // Снимаем второй чекбокс, не вызывая повторных слушателей
                    checkboxAiHints.isChecked = false
                    FileLogger.w("VadWebRTCFragment", "Auto-disabled AI Hints (mutual exclusion)")
                    // Сообщение пользователю — используем безопасный context
                    context?.let { ctx ->
                        Toast.makeText(ctx, "Выберите только один режим", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (t: Throwable) {
                FileLogger.e("VadWebRTCFragment", "Error toggling transcription control", t)
                context?.let { ctx ->
                    Toast.makeText(ctx, "Ошибка переключения режима: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isUpdatingMode = false
            }
        }
        // Убираем управление саммори-чекбоксом: возвращаем прежний UX без постоянной фиксации модели

        checkboxAiHints.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingMode) return@setOnCheckedChangeListener
            isUpdatingMode = true
            try {
                android.util.Log.d("VadWebRTCFragment", "🤖 AI Hints checkbox: $isChecked")
                FileLogger.i("VadWebRTCFragment", "🤖 AI Hints checkbox changed: $isChecked")
                if (isChecked && checkboxTranscriptionControl.isChecked) {
                    checkboxTranscriptionControl.isChecked = false
                    FileLogger.w("VadWebRTCFragment", "Auto-disabled Transcription Control (mutual exclusion)")
                    context?.let { ctx ->
                        Toast.makeText(ctx, "Выберите только один режим", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (t: Throwable) {
                context?.let { ctx ->
                    Toast.makeText(ctx, "Ошибка переключения режима: ${t.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isUpdatingMode = false
            }
        }

        playerSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                mediaPlayer?.let { mp ->
                    mp.seekTo(playerSeekBar.progress)
                }
            }
        })

        // Включим кнопку PLAY, если на диске уже есть записи
        updateLastRecordedFileFromDisk()
        val hasFileAtStart = lastRecordedFile?.exists() == true
        updateFileUi(hasFileAtStart)
    }

    // === OUTPUT DIRECTORY ===
    private fun getOutputDir(): File {
        // Папка CrazyBunny на внешнем накопителе (с fallback на app-specific при ограничениях Android 12)
        val ctx = requireContext()
        val dir = FileUtils.getCrazyBunnyDir(ctx)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    // === TRANSCRIPTS DIRECTORY (корень приложения) ===
    private fun getTranscriptsDir(): File {
        // Согласно TZ.md все файлы в ОДНОЙ папке CrazyBunny
        return getOutputDir()
    }

    // === DURATION FORMATTING ===
    private fun formatDuration(millis: Long): String {
        val seconds = (millis / 1000) % 60
        val minutes = (millis / 60000) % 60
        val hours = millis / 3600000
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }

    /**
     * Обновляет цвета переключателя Speech Only
     * Зелёный - когда включен (VAD активен, записывается только речь)
     * Серый - когда выключен (записывается всё)
     */
    private fun updateSpeechOnlySwitchColors(isEnabled: Boolean) {
        if (isEnabled) {
            // Зелёный цвет - включен (только речь)
            speechOnlySwitch.thumbTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
            speechOnlySwitch.trackTintList = ColorStateList.valueOf(Color.parseColor("#2E7D32"))
        } else {
            // Серый цвет - выключен (всё подряд)
            speechOnlySwitch.thumbTintList = ColorStateList.valueOf(Color.parseColor("#757575"))
            speechOnlySwitch.trackTintList = ColorStateList.valueOf(Color.parseColor("#BDBDBD"))
        }
    }

    // === VAD PRESET ===
    private fun applyPreset(preset: VadPreset) {
        vad.sampleRate = preset.sampleRate
        vad.frameSize = preset.frameSize
        vad.mode = preset.mode

        sampleRateSpinner.setSelection(SampleRate.values().indexOf(preset.sampleRate))
        modeSpinner.setSelection(Mode.values().indexOf(preset.mode))

        Toast.makeText(requireContext(), "Profile: ${preset.name}", Toast.LENGTH_SHORT).show()
    }

    // === CACHE MANAGEMENT ===
    private fun getCachedTranscription(fileHash: String): String? {
        return transcriptionCache.get(fileHash)
    }

    private fun cacheTranscription(fileHash: String, transcript: String) {
        transcriptionCache.put(fileHash, transcript)
    }

    private fun getFileHash(file: File): String {
        return "${file.name}_${file.length()}_${file.lastModified()}"
    }

    // === TRANSCRIPTION MENU ===
    private fun showTranscriptionMenu() {
        openTranscriptionListDialog(startSelectionMode = false)
    }

    private fun openTranscriptionListDialog(startSelectionMode: Boolean = false) {
        val dir = getTranscriptsDir()
        // Только файлы транскрипции
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith("_transcript.txt") }
            ?.sortedByDescending { it.lastModified() }
        if (files.isNullOrEmpty()) {
            AlertDialog.Builder(requireContext())
                .setTitle("📄 Транскрипции")
                .setMessage("Нет транскрипций")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        fun shortSize(bytes: Long): String {
            return if (bytes >= 1024 * 1024) {
                String.format(Locale.getDefault(), "%.1fMB", bytes / 1024f / 1024f)
            } else {
                String.format(Locale.getDefault(), "%.0fKB", bytes / 1024f)
            }
        }

        val names = files.map {
            val size = shortSize(it.length())
            "${it.name} • ${size}"
        }

        val inflater = LayoutInflater.from(requireContext())
        val root = inflater.inflate(R.layout.dialog_play_list, null)
        val listView = root.findViewById<android.widget.ListView>(R.id.recordingsPlayListView)
        val selectAllInline = root.findViewById<android.widget.CheckBox>(R.id.selectAllInline)

        var selectionMode = startSelectionMode

        fun makePlainAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_1, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        fun makeChoiceAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_multiple_choice, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        // Инициализация адаптера в зависимости от режима
        if (!selectionMode) {
            listView.adapter = makePlainAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_NONE
            selectAllInline.visibility = View.GONE
        } else {
            listView.adapter = makeChoiceAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
            selectAllInline.visibility = View.VISIBLE
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("📄 Транскрипции")
            .setView(root)
            .setNeutralButton("Delete selected", null)
            .setNegativeButton("Close", null)
            .create()

        dialog.setOnShowListener {
            // Делаем кнопки белыми!
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.WHITE)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)

            // Кнопка удаления доступна только в режиме выбора
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = selectionMode

            // Нажатие по элементу — открытие файла (если не в режиме выбора)
            listView.setOnItemClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    val selectedFile = files[which]
                    dialog.dismiss()
                    // Открываем содержимое транскрипции во встроенном диалоге (как для Summary)
                    viewTranscriptionFile(selectedFile)
                } else {
                    // В режиме выбора просто отмечаем/снимаем галочку
                    val current = listView.isItemChecked(which)
                    listView.setItemChecked(which, !current)
                }
            }

            // Долгий тап по элементу — включаем режим галочек
            listView.setOnItemLongClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    selectionMode = true
                    listView.adapter = makeChoiceAdapter()
                    listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = true
                    // Показать чекбокс "Select all" и навесить обработчик
                    selectAllInline.visibility = View.VISIBLE
                    selectAllInline.setOnCheckedChangeListener { _, isChecked ->
                        for (i in 0 until names.size) {
                            listView.setItemChecked(i, isChecked)
                        }
                    }
                    // ✅ Автоматически отмечаем файл, по которому был долгий тап
                    listView.setItemChecked(which, true)
                }
                true
            }

            // Кнопка удаления выбранных
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                val checked = listView.checkedItemPositions
                val indices = mutableSetOf<Int>()
                for (i in 0 until names.size) {
                    if (checked.get(i)) indices.add(i)
                }
                if (indices.isNotEmpty()) {
                    deleteSelectedTranscripts(files, indices)
                    dialog.dismiss()
                } else {
                    Toast.makeText(requireContext(), "Выберите файлы для удаления", Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    private fun openTranscriptFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/plain")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            startActivity(Intent.createChooser(intent, "Открыть транскрипцию"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка открытия: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun deleteSelectedTranscripts(files: List<File>, indices: Set<Int>) {
        val toDelete = indices.map { files[it] }
        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Удалить транскрипции?")
            .setMessage("Удалить ${toDelete.size} файлов?")
            .setPositiveButton("Удалить") { _, _ ->
                toDelete.forEach { it.delete() }
                Toast.makeText(requireContext(), "Удалено ${toDelete.size} файлов", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }


    // === SUMMARY MENU ===
    private fun showSummaryMenu() {
        openSummaryListDialog(startSelectionMode = false)
    }

    private fun openSummaryListDialog(startSelectionMode: Boolean = false) {
        val dir = getTranscriptsDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
        if (files.isNullOrEmpty()) {
            AlertDialog.Builder(requireContext())
                .setTitle("📝 Summary")
                .setMessage("Нет файлов")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        fun shortSize(bytes: Long): String {
            return if (bytes >= 1024 * 1024) {
                String.format(Locale.getDefault(), "%.1fMB", bytes / 1024f / 1024f)
            } else {
                String.format(Locale.getDefault(), "%.0fKB", bytes / 1024f)
            }
        }

        val names = files.map {
            val size = shortSize(it.length())
            "${it.name} • ${size}"
        }

        val inflater = LayoutInflater.from(requireContext())
        val root = inflater.inflate(R.layout.dialog_play_list, null)
        val listView = root.findViewById<android.widget.ListView>(R.id.recordingsPlayListView)
        val selectAllInline = root.findViewById<android.widget.CheckBox>(R.id.selectAllInline)

        var selectionMode = startSelectionMode

        fun makePlainAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_1, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        fun makeChoiceAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_multiple_choice, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        // Инициализация адаптера в зависимости от режима
        if (!selectionMode) {
            listView.adapter = makePlainAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_NONE
            selectAllInline.visibility = View.GONE
        } else {
            listView.adapter = makeChoiceAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
            selectAllInline.visibility = View.VISIBLE
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("📝 Summary")
            .setView(root)
            .setNeutralButton("Delete selected", null)
            .setNegativeButton("Close", null)
            .create()

        dialog.setOnShowListener {
            // Делаем кнопки белыми!
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.WHITE)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)

            // Кнопка удаления доступна только в режиме выбора
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = selectionMode

            // Нажатие по элементу — открытие файла (если не в режиме выбора)
            listView.setOnItemClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    val selectedFile = files[which]
                    dialog.dismiss()
                    // Открываем файл в прокручиваемом диалоге
                    viewSummaryFile(selectedFile)
                } else {
                    // В режиме выбора просто отмечаем/снимаем галочку
                    val current = listView.isItemChecked(which)
                    listView.setItemChecked(which, !current)
                }
            }

            // Долгий тап по элементу — включаем режим галочек
            listView.setOnItemLongClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    selectionMode = true
                    listView.adapter = makeChoiceAdapter()
                    listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = true
                    selectAllInline.visibility = View.VISIBLE
                    selectAllInline.setOnCheckedChangeListener { _, isChecked ->
                        for (i in 0 until names.size) {
                            listView.setItemChecked(i, isChecked)
                        }
                    }
                    // ✅ Автоматически ставим галочку на файл, по которому был долгий тап
                    listView.setItemChecked(which, true)
                }
                true
            }

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                val checked = listView.checkedItemPositions
                val indices = mutableSetOf<Int>()
                for (i in 0 until names.size) {
                    if (checked.get(i)) indices.add(i)
                }
                if (indices.isNotEmpty()) {
                    deleteSelectedSummaries(files, indices)
                    dialog.dismiss()
                } else {
                    Toast.makeText(requireContext(), "Выберите файлы для удаления", Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    private fun summarizeTextFile(file: File) {
        try {
            // Читаем содержимое текстового файла
            val transcriptText = file.readText()

            if (transcriptText.isBlank()) {
                Toast.makeText(requireContext(), "Файл пустой", Toast.LENGTH_SHORT).show()
                return
            }

            // Создаем псевдо-аудио файл для именования результата
            val audioFileName = file.nameWithoutExtension.replace("_transcript", "") + ".wav"
            val pseudoAudioFile = File(file.parent, audioFileName)

            Toast.makeText(requireContext(), "Создание summary для ${file.name}...", Toast.LENGTH_SHORT).show()

            // Отправляем на суммаризацию
            performSummaryGeneration(transcriptText, pseudoAudioFile)

        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка чтения файла: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun deleteSelectedSummaries(files: List<File>, indices: Set<Int>) {
        val toDelete = indices.map { files[it] }
        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Удалить summary?")
            .setMessage("Удалить ${toDelete.size} файлов?")
            .setPositiveButton("Удалить") { _, _ ->
                toDelete.forEach { it.delete() }
                Toast.makeText(requireContext(), "Удалено ${toDelete.size} файлов", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun shareLatestSummary() {
        try {
            val dir = getTranscriptsDir()
            val candidateTxt = lastRecordedFile?.let { File(dir, it.nameWithoutExtension + "_summary.txt") }
            val candidateJson = lastRecordedFile?.let { File(dir, it.nameWithoutExtension + "_summary.json") }
            val file = when {
                candidateJson?.exists() == true -> candidateJson
                candidateTxt?.exists() == true -> candidateTxt
                else -> {
                    val all = dir.listFiles { f -> f.isFile && (f.name.endsWith("_summary.txt") || f.name.endsWith("_summary.json")) }
                    all?.maxByOrNull { it.lastModified() }
                }
            }
            if (file == null || !file.exists()) {
                Toast.makeText(requireContext(), "No summary to share", Toast.LENGTH_SHORT).show()
                return
            }
            val uri = FileProvider.getUriForFile(
                requireContext(),
                requireContext().packageName + ".fileprovider",
                file
            )
            val share = Intent(Intent.ACTION_SEND).apply {
                type = if (file.name.endsWith(".json")) "application/json" else "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_SUBJECT, "Summary: ${file.name}")
            }
            startActivity(Intent.createChooser(share, "Share summary"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun chooseTranscriptToSummarize() {
        try {
            val dir = getTranscriptsDir()
            val transcriptFiles = dir.listFiles { f ->
                f.isFile && f.name.endsWith("_transcript.txt")
            }?.sortedBy { it.name } ?: emptyList()

            if (transcriptFiles.isEmpty()) {
                Toast.makeText(requireContext(), "No transcript files found", Toast.LENGTH_SHORT).show()
                return
            }

            val names = transcriptFiles.map { it.name }.toTypedArray()
            AlertDialog.Builder(requireContext())
                .setTitle("Choose transcript to summarize")
                .setItems(names) { _, which ->
                    val transcriptFile = transcriptFiles[which]
                    try {
                        val transcriptText = transcriptFile.readText()
                        val base = transcriptFile.name.removeSuffix("_transcript.txt")
                        // Pseudo-audio file used only for naming the summary output
                        val pseudoAudio = File(dir, "$base.wav")
                        performSummaryGeneration(transcriptText, pseudoAudio)
                    } catch (ex: Exception) {
                        Toast.makeText(requireContext(), "Read failed: ${ex.message}", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun summarizeAllTranscripts() {
        val dir = getTranscriptsDir()
        val transcriptFiles = dir.listFiles { f ->
            f.isFile && f.name.endsWith("_transcript.txt")
        }?.toList() ?: emptyList()

        if (transcriptFiles.isEmpty()) {
            Toast.makeText(requireContext(), "No transcripts to summarize", Toast.LENGTH_SHORT).show()
            return
        }

        val progressDialog = AlertDialog.Builder(requireContext())
            .setTitle("Batch Summarizing")
            .setMessage("Generating summaries...")
            .setCancelable(false)
            .create()
        progressDialog.show()

        Thread {
            var errors = 0
            transcriptFiles.forEach { tf ->
                try {
                    val transcriptText = tf.readText()
                    val base = tf.name.removeSuffix("_transcript.txt")
                    val summary = createSummary(transcriptText, selectedSummaryModelId)
                    if (summary != null) {
                        val out = File(dir, "${base}_summary.txt")
                        out.writeText(summary)
                    } else {
                        errors++
                    }
                } catch (e: Exception) {
                    errors++
                }
            }
            uiHandler.post {
                progressDialog.dismiss()
                val msg = if (errors == 0) "All summaries created" else "Completed with $errors errors"
                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun shareLatestTranscript() {
        try {
            val dir = getOutputDir()
            val candidateFromLast = lastRecordedFile?.let { File(it.parent, it.nameWithoutExtension + "_transcript.txt") }
            val txt = when {
                candidateFromLast?.exists() == true -> candidateFromLast
                else -> {
                    val allTxt = dir.listFiles { f -> f.isFile && f.name.endsWith("_transcript.txt") }
                    allTxt?.maxByOrNull { it.lastModified() }
                }
            }
            if (txt == null || !txt.exists()) {
                Toast.makeText(requireContext(), "No transcript to share", Toast.LENGTH_SHORT).show()
                return
            }
            val uri = FileProvider.getUriForFile(
                requireContext(),
                requireContext().packageName + ".fileprovider",
                txt
            )
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_SUBJECT, "Transcript: ${txt.name}")
            }
            startActivity(Intent.createChooser(share, "Share transcript"))
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Share failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTranscriptsDirDialog() {
        try {
            val dir = getTranscriptsDir()
            AlertDialog.Builder(requireContext())
                .setTitle("Transcripts Directory")
                .setMessage(dir.absolutePath)
                .setPositiveButton("Copy path") { _, _ ->
                    try {
                        val cm = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val clip = android.content.ClipData.newPlainText("TranscriptsDir", dir.absolutePath)
                        cm.setPrimaryClip(clip)
                        Toast.makeText(requireContext(), "Path copied", Toast.LENGTH_SHORT).show()
                    } catch (ex: Exception) {
                        Toast.makeText(requireContext(), "Copy failed: ${ex.message}", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Close", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // === CANCELLABLE TRANSCRIPTION ===
    private fun transcribeSelectedAudioCancellable() {
        transcriptionJob?.cancel()

        transcriptionJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                val src: android.net.Uri? = selectedFileUri ?: lastRecordedFile?.let {
                    FileProvider.getUriForFile(
                        requireContext(),
                        requireContext().packageName + ".fileprovider",
                        it
                    )
                }

                if (src == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(requireContext(), "No audio for transcription", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                val apiKey = getOpenAIKey()
                if (apiKey.isBlank()) {
                    withContext(Dispatchers.Main) {
                        AlertDialog.Builder(requireContext())
                            .setTitle("OpenAI API key required")
                            .setMessage("Please set OPENAI_API_KEY in BuildConfig or provide the key in app settings.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    return@launch
                }

                val name = getDisplayName(src)
                val file = lastRecordedFile
                val fileHash = if (file != null) getFileHash(file) else name

                val cached = getCachedTranscription(fileHash)
                if (cached != null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(requireContext(), "From cache!", Toast.LENGTH_LONG).show()
                        val estCost = estimateTranscriptionCost(src, selectedTranscriptionModelId)
                        lastRequestCost = estCost
                        updatePriceAndBalance(lastRequestCost, lastKnownBalance)
                        saveTranscript(name, cached, estCost, lastKnownBalance)
                    }
                    return@launch
                }

                val mime = getMimeType(src) ?: ("audio/" + detectAudioFormat(name))
                val bytes = readBytesFromUri(src)

                if (bytes == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(requireContext(), "Failed to read audio", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "Transcribing...", Toast.LENGTH_SHORT).show()
                }

                val transcript = postToOpenAITranscriptions(name, mime, bytes, selectedTranscriptionModelId)

                withContext(Dispatchers.Main) {
                    if (transcript.isNullOrEmpty()) {
                        Toast.makeText(requireContext(), "Transcription failed", Toast.LENGTH_SHORT).show()
                    } else {
                        cacheTranscription(fileHash, transcript)
                        // Сразу посчитаем ориентировочную стоимость
                        val estCost = estimateTranscriptionCost(src, selectedTranscriptionModelId)
                        lastRequestCost = estCost
                        saveTranscript(name, transcript, estCost, lastKnownBalance)
                        // Обновим подпись стоимости/баланса
                        updatePriceAndBalance(lastRequestCost, lastKnownBalance)
                        val msg = if (estCost != null) "✓ Saved! Стоимость ≈ $" + String.format("%.4f", estCost) else "✓ Saved!"
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                        // Запросим баланс OpenAI (неофициальный endpoint, может не работать для всех аккаунтов)
                        CoroutineScope(Dispatchers.IO).launch {
                            val balance = fetchOpenAIBalance()
                            withContext(Dispatchers.Main) {
                                balance?.let {
                                    lastKnownBalance = it
                                    updatePriceAndBalance(lastRequestCost, lastKnownBalance)
                                    Toast.makeText(requireContext(), "Осталось: $" + String.format("%.2f", it), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    AlertDialog.Builder(requireContext())
                        .setTitle("Transcription error")
                        .setMessage(e.message ?: "Unknown error")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun safeTranscribeCurrent() {
        try {
            val dir = getOutputDir()
            val exists = lastRecordedFile?.exists() == true
            if (!exists) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }
                if (!files.isNullOrEmpty()) {
                    lastRecordedFile = files.first()
                }
            }
            transcribeSelectedAudioCancellable()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Транскрибирует текущий файл используя Google Speech API и отображает результат в диалоге AI подсказок
     */
    private fun safeTranscribeCurrentWithAiHints() {
        try {
            val dir = getOutputDir()
            val exists = lastRecordedFile?.exists() == true
            if (!exists) {
                val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
                    ?.sortedByDescending { it.lastModified() }
                if (!files.isNullOrEmpty()) {
                    lastRecordedFile = files.first()
                } else {
                    aiHintsDialog?.updateHints("Ошибка: файл записи не найден")
                    return
                }
            }

            val file = lastRecordedFile ?: return

            transcriptionJob = CoroutineScope(Dispatchers.IO).launch {
                try {
                    withContext(Dispatchers.Main) {
                        aiHintsDialog?.updateHints("🎙️ Загружаю аудио файл...")
                    }

                    // Читаем WAV файл
                    val wavBytes = file.readBytes()

                    if (wavBytes.isEmpty()) {
                        withContext(Dispatchers.Main) {
                            aiHintsDialog?.updateHints("❌ Ошибка: файл пустой")
                        }
                        return@launch
                    }

                    withContext(Dispatchers.Main) {
                        aiHintsDialog?.updateHints("☁️ Отправка в Google Speech API...\nРазмер: ${wavBytes.size / 1024} KB")
                    }

                    // Получаем API ключ
                    val apiKey = GoogleSpeechApiHelper.getGoogleApiKey()
                    if (apiKey.isEmpty()) {
                        withContext(Dispatchers.Main) {
                            aiHintsDialog?.updateHints("❌ Google Speech API ключ не найден\n\nДобавьте GOOGLE_SPEECH_API_KEY в gradle.properties")
                        }
                        return@launch
                    }

                    // Получаем параметры аудио из WAV заголовка
                    val audioParams = GoogleSpeechApiHelper.getAudioParamsFromWav(wavBytes)
                    if (audioParams == null) {
                        withContext(Dispatchers.Main) {
                            aiHintsDialog?.updateHints("❌ Ошибка: не удалось прочитать параметры WAV файла")
                        }
                        return@launch
                    }

                    // Отправляем на распознавание
                    val transcript = GoogleSpeechApiHelper.recognizeSpeech(
                        audioBytes = wavBytes,
                        apiKey = apiKey,
                        languageCode = "ru-RU",
                        encoding = "LINEAR16",
                        sampleRate = audioParams.sampleRate
                    )

                    withContext(Dispatchers.Main) {
                        if (transcript != null && transcript.isNotBlank()) {
                            // Сохраняем транскрипцию
                            saveTranscript(file.name, transcript)

                            // Показываем результат в диалоге
                            val result = buildString {
                                appendLine("✅ ТРАНСКРИПЦИЯ (Google Speech API):")
                                appendLine()
                                appendLine(transcript)
                                appendLine()
                                appendLine("━━━━━━━━━━━━━━━━━")
                                appendLine()
                                appendLine("💡 AI ПОДСКАЗКИ:")
                                appendLine("• Файл: ${file.name}")
                                appendLine("• Размер: ${wavBytes.size / 1024} KB")
                                appendLine("• Sample Rate: ${audioParams.sampleRate} Hz")
                                appendLine("• Движок: Google Cloud Speech-to-Text API")
                                appendLine()
                                appendLine("Нажмите кнопку для завершения")
                            }
                            aiHintsDialog?.updateHints(result)
                        } else {
                            aiHintsDialog?.updateHints("❌ Ошибка: пустая транскрипция от Google API\n\nВозможно, в записи нет речи")
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        aiHintsDialog?.updateHints("❌ Ошибка: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            aiHintsDialog?.updateHints("❌ Ошибка: ${e.message}")
        }
    }

    private fun cancelTranscription() {
        transcriptionJob?.cancel()
        Toast.makeText(requireContext(), "❌ Cancelled", Toast.LENGTH_SHORT).show()
    }

    // === CLOUD TRANSCRIPTION ===
    private fun transcribeCurrentToCloud() {
        val file = lastRecordedFile
        if (file == null || !file.exists()) {
            Toast.makeText(requireContext(), "❌ No recording to transcribe", Toast.LENGTH_SHORT).show()
            return
        }

        // Проверяем, есть ли уже transcript файл
        val transcriptFile = File(getTranscriptsDir(), "${file.nameWithoutExtension}_transcript.txt")
        if (transcriptFile.exists()) {
            Toast.makeText(requireContext(), "✅ Transcript already exists", Toast.LENGTH_SHORT).show()
            return
        }

        transcriptionJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                val bytes = file.readBytes()
                val mimeType = "audio/wav"
                val fileName = file.name
                
                // Используем существующий метод для отправки в OpenAI
                val transcript = postToOpenAITranscriptions(fileName, mimeType, bytes, selectedTranscriptionModelId)
                
                withContext(Dispatchers.Main) {
                    if (transcript != null && transcript.isNotBlank()) {
                        // Сохраняем результат в файл
                        saveTranscript(file.nameWithoutExtension, transcript)
                        
                        // Обновляем UI
                        updateFileUi(true)
                        
                        Toast.makeText(requireContext(), "✅ Transcription completed", Toast.LENGTH_SHORT).show()
                        
                        // Автоматически запускаем создание Summary
                        autoCreateSummaryAfterTranscription(file)
                        
                    } else {
                        Toast.makeText(requireContext(), "❌ Transcription failed", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ Error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                // Cleanup if needed
            }
        }
    }

    /**
     * Transcribe the currently playing file (on long press of transcription button)
     * Uses AudioFileValidator and AudioTranscriptionOptimizer for best practices
     */
    private fun transcribeCurrentPlayingFile() {
        val fileToTranscribe = lastRecordedFile

        if (fileToTranscribe == null || !fileToTranscribe.exists()) {
            Toast.makeText(
                requireContext(),
                "❌ No file to transcribe. Play or record a file first.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        // Initialize validators and optimizers
        val validator = AudioFileValidator(requireContext())
        val optimizer = AudioTranscriptionOptimizer()
        val cacheDir = File(requireContext().cacheDir, AudioTranscriptionOptimizer.CACHE_DIR_NAME)

        // Log file details
        validator.logValidationDetails(fileToTranscribe)

        // Validate file
        val validation = validator.validateFile(fileToTranscribe)
        if (!validation.canProcess) {
            Toast.makeText(
                requireContext(),
                validation.message,
                Toast.LENGTH_LONG
            ).show()
            return
        }

        // Check if transcript already exists (both local and cache)
        val transcriptFile = File(getTranscriptsDir(), "${fileToTranscribe.nameWithoutExtension}_transcript.txt")
        if (transcriptFile.exists()) {
            Toast.makeText(
                requireContext(),
                "✅ Transcript already exists for this file",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        // Check cache
        val cachedTranscript = optimizer.getCachedTranscription(fileToTranscribe, cacheDir)
        if (cachedTranscript != null) {
            Toast.makeText(
                requireContext(),
                "💾 Using cached transcription (saved time & money!)",
                Toast.LENGTH_SHORT
            ).show()

            // Save cached result to transcript file
            saveTranscript(fileToTranscribe.nameWithoutExtension, cachedTranscript)
            updateFileUi(true)
            return
        }

        // Estimate cost
        val costEstimate = optimizer.estimateCost(validation.durationSeconds, selectedTranscriptionModelId)
        val costMessage = String.format(
            "⏳ Starting transcription...\nDuration: %s\nEstimated cost: $%.4f",
            optimizer.formatDuration(validation.durationSeconds),
            costEstimate.estimatedCostUSD
        )
        Toast.makeText(requireContext(), costMessage, Toast.LENGTH_SHORT).show()

        // Start transcription with retry logic
        transcribeFileWithRetry(fileToTranscribe, validator, optimizer, cacheDir, attempt = 1)
    }

    /**
     * Transcribe file with exponential backoff retry strategy
     */
    private fun transcribeFileWithRetry(
        file: File,
        validator: AudioFileValidator,
        optimizer: AudioTranscriptionOptimizer,
        cacheDir: File,
        attempt: Int
    ) {
        if (attempt > AudioTranscriptionOptimizer.RETRY_ATTEMPTS) {
            Toast.makeText(
                requireContext(),
                "❌ Transcription failed after ${attempt - 1} attempts. Please try again later.",
                Toast.LENGTH_LONG
            ).show()
            FileLogger.e("VadWebRTCFragment", "❌ Transcription failed after ${attempt - 1} attempts")
            return
        }

        val startTime = System.currentTimeMillis()
        val validation = validator.validateFile(file)

        transcriptionJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                FileLogger.i(
                    "VadWebRTCFragment",
                    "🎙️ Transcribing file: ${file.name} (Attempt $attempt/${AudioTranscriptionOptimizer.RETRY_ATTEMPTS})"
                )

                // Read file bytes
                val bytes = file.readBytes()
                val fileName = file.name

                // Call OpenAI transcription API
                val transcript = postToOpenAITranscriptions(
                    fileName,
                    "audio/wav",
                    bytes,
                    selectedTranscriptionModelId
                )

                withContext(Dispatchers.Main) {
                    if (transcript != null && transcript.isNotBlank()) {
                        val processingTime = System.currentTimeMillis() - startTime

                        // Save to transcript file
                        saveTranscript(file.nameWithoutExtension, transcript)

                        // Cache the result
                        optimizer.cacheTranscription(file, transcript, cacheDir)

                        // Log metrics
                        optimizer.logTranscriptionMetrics(
                            fileName,
                            validation.fileSizeMB,
                            validation.durationSeconds,
                            selectedTranscriptionModelId,
                            success = true,
                            processingTime
                        )

                        // Update UI
                        updateFileUi(true)

                        Toast.makeText(
                            requireContext(),
                            "✅ Transcription completed!\nProcessing time: ${String.format("%.1f", processingTime / 1000.0)}s",
                            Toast.LENGTH_SHORT
                        ).show()

                        FileLogger.i(
                            "VadWebRTCFragment",
                            "✅ Transcription saved and cached"
                        )

                        // Automatically create summary
                        autoCreateSummaryAfterTranscription(file)

                    } else {
                        // Retry on failure
                        if (attempt < AudioTranscriptionOptimizer.RETRY_ATTEMPTS) {
                            val retryDelay = optimizer.getRetryDelayMs(attempt)
                            Toast.makeText(
                                requireContext(),
                                "⚠️ Attempt $attempt failed. Retrying in ${retryDelay / 1000}s...",
                                Toast.LENGTH_SHORT
                            ).show()

                            FileLogger.w(
                                "VadWebRTCFragment",
                                "⚠️ Transcription returned null/blank. Scheduling retry in ${retryDelay}ms"
                            )

                            // Schedule retry
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                transcribeFileWithRetry(file, validator, optimizer, cacheDir, attempt + 1)
                            }, retryDelay)
                        } else {
                            Toast.makeText(
                                requireContext(),
                                "❌ Transcription failed or returned empty",
                                Toast.LENGTH_LONG
                            ).show()
                            FileLogger.e("VadWebRTCFragment", "❌ Transcription returned null/blank after all retries")
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    // Retry on exception
                    if (attempt < AudioTranscriptionOptimizer.RETRY_ATTEMPTS) {
                        val retryDelay = optimizer.getRetryDelayMs(attempt)
                        Toast.makeText(
                            requireContext(),
                            "⚠️ Attempt $attempt failed: ${e.message}\nRetrying in ${retryDelay / 1000}s...",
                            Toast.LENGTH_LONG
                        ).show()

                        FileLogger.w(
                            "VadWebRTCFragment",
                            "⚠️ Transcription error on attempt $attempt: ${e.message}. Scheduling retry."
                        )

                        // Schedule retry
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            transcribeFileWithRetry(file, validator, optimizer, cacheDir, attempt + 1)
                        }, retryDelay)
                    } else {
                        Toast.makeText(
                            requireContext(),
                            "❌ Error: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                        FileLogger.e("VadWebRTCFragment", "❌ Transcription error after all retries: ${e.message}", e)
                    }
                }
            }
        }
    }

    // === BATCH TRANSCRIPTION ===
    private fun transcribeAllRecordings() {
        val dir = getOutputDir()
        val files = dir.listFiles { f ->
            f.isFile && f.name.startsWith("record_") && f.name.endsWith(".wav")
        } ?: return

        if (files.isEmpty()) {
            Toast.makeText(requireContext(), "No files to transcribe", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(requireContext())
            .setTitle("🎙️ Batch Transcription")
            .setMessage("Transcribe ${files.size} file(s)?\n\nEstimated cost: ~$${String.format("%.2f", files.size * 0.1)}")
            .setPositiveButton("Start") { _, _ ->
                transcriptionJob = CoroutineScope(Dispatchers.IO).launch {
                    var success = 0
                    var failed = 0
                    var skipped = 0

                    for ((index, file) in files.withIndex()) {
                        if (!isActive) break

                        val txtFile = File(file.parent, file.nameWithoutExtension + "_transcript.txt")
                        if (txtFile.exists()) {
                            skipped++
                            continue
                        }

                        withContext(Dispatchers.Main) {
                            Toast.makeText(requireContext(), "📝 Processing ${index + 1}/${files.size}: ${file.name}", Toast.LENGTH_SHORT).show()
                        }

                        val uri = FileProvider.getUriForFile(requireContext(), requireContext().packageName + ".fileprovider", file)
                        val bytes = readBytesFromUri(uri)

                        if (bytes != null) {
                            val transcript = postToOpenAITranscriptions(file.name, "audio/wav", bytes, selectedTranscriptionModelId)
                            if (transcript != null) {
                                val estCost = estimateTranscriptionCost(uri, selectedTranscriptionModelId)
                                saveTranscript(file.name, transcript, estCost, lastKnownBalance)
                                success++
                            } else {
                                failed++
                            }
                        } else {
                            failed++
                        }

                        delay(500)
                    }

                    withContext(Dispatchers.Main) {
                        val summary = buildString {
                            append("✓ Completed!\n\n")
                            append("Success: $success\n")
                            if (failed > 0) append("Failed: $failed\n")
                            if (skipped > 0) append("Skipped: $skipped (already transcribed)")
                        }
                        AlertDialog.Builder(requireContext())
                            .setTitle("Batch Transcription")
                            .setMessage(summary)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveTranscript(fileName: String, transcript: String, estCost: Double? = null, balanceUsd: Double? = null) {
        try {
            val header = buildString {
                appendLine("Transcript")
                appendLine("Model: $selectedTranscriptionModelId")
                appendLine("File: $fileName")
                if (estCost != null) appendLine("Estimated Cost: $" + String.format("%.4f", estCost))
                if (balanceUsd != null) appendLine("Balance (USD): $" + String.format("%.2f", balanceUsd))
                appendLine("Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
                appendLine("---")
            }
            val content = header + transcript
            val base = fileName.substringBeforeLast('.')
            // Сохраняем _transcript.txt рядом с аудио в CrazyBunny
            val out = File(getOutputDir(), FileUtils.makeTranscriptFileName(base))
            out.writeText(content)
        } catch (_: Exception) {}
    }

    // === FILE MANAGEMENT ===
    private fun openRecordingsList() {
        try {
            val dir = getOutputDir()
            if (!dir.exists()) dir.mkdirs()
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
                ?.sortedByDescending { it.lastModified() }
            if (files.isNullOrEmpty()) {
                // Открываем диалог даже при отсутствии файлов
                AlertDialog.Builder(requireContext())
                    .setTitle("📂 Recorded Files")
                    .setMessage("No recorded files yet")
                    .setPositiveButton("OK", null)
                    .show()
                return
            }

            val names = files.map {
                val sdf = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
                "${it.name} (${sdf.format(Date(it.lastModified()))})"
            }.toTypedArray()
            val selectedItems = mutableSetOf<Int>()

            AlertDialog.Builder(requireContext())
                .setTitle("📂 Recorded Files")
                .setMultiChoiceItems(names, null) { _, which, isChecked ->
                    if (isChecked) selectedItems.add(which) else selectedItems.remove(which)
                }
                .setPositiveButton("▶ Play") { _, _ ->
                    if (selectedItems.size == 1) {
                        lastRecordedFile = files[selectedItems.first()]
                        selectedFileUri = null
                        updateFileUi(true)
                        startPlayback()
                    } else if (selectedItems.isEmpty()) {
                        Toast.makeText(requireContext(), "Select a file to play", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(requireContext(), "Select only one file to play", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNeutralButton("🗑️ Delete") { _, _ ->
                    if (selectedItems.isNotEmpty()) {
                        deleteSelectedFiles(files, selectedItems)
                    } else {
                        Toast.makeText(requireContext(), "Select files to delete", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Failed to open list", Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteSelectedFiles(files: List<File>, indices: Set<Int>) {
        val filesSize = indices.sumOf { files[it].length() } / 1024 / 1024
        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Delete ${indices.size} file(s)?")
            .setMessage("Total size: ${filesSize}MB\nThis action cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                var deleted = 0
                var failedCount = 0
                indices.forEach { index ->
                    val file = files[index]
                    if (file.delete()) {
                        deleted++
                        // Удаляем _transcript.txt и рядом, и в корневом каталоге транскриптов
                        val txtNearby = File(file.parent, file.nameWithoutExtension + "_transcript.txt")
                        txtNearby.delete()
                        val txtRoot = File(getTranscriptsDir(), file.nameWithoutExtension + "_transcript.txt")
                        txtRoot.delete()
                    } else {
                        failedCount++
                    }
                }
                val message = if (failedCount > 0) {
                    "Deleted: $deleted, Failed: $failedCount"
                } else {
                    "✓ Deleted: $deleted file(s)"
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()

                if (lastRecordedFile != null && indices.any { files[it].absolutePath == lastRecordedFile!!.absolutePath }) {
                    lastRecordedFile = null
                    updateFileUi(false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun playLatestRecordingOrToast() {
        val dir = getOutputDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }
        if (files.isNullOrEmpty()) {
            Toast.makeText(requireContext(), "No recorded files yet", Toast.LENGTH_SHORT).show()
            return
        }
        lastRecordedFile = files.first()
        selectedFileUri = null
        updateFileUi(true)
        startPlayback()
    }

    // Диалог воспроизведения: белый шрифт, немного крупнее; нажатие по файлу — сразу играть; долгий тап по файлу — включить режим с галочками для удаления
    private fun openPlayListDialog(startSelectionMode: Boolean = false) {
        val dir = getOutputDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }
        if (files.isNullOrEmpty()) {
            AlertDialog.Builder(requireContext())
                .setTitle("📂 Recorded Files")
                .setMessage("No recorded files yet")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        fun shortSize(bytes: Long): String {
            return if (bytes >= 1024 * 1024) {
                String.format(Locale.getDefault(), "%.1fMB", bytes / 1024f / 1024f)
            } else {
                String.format(Locale.getDefault(), "%.0fKB", bytes / 1024f)
            }
        }

        // Обновляем формат списка: имя файла + размер, и рядом — галочки T/S (транскрипция/саммори)
        val names = files.map {
            val size = shortSize(it.length())
            val t = if (hasTranscriptFile(it)) "T:✅" else "T:❌"
            val s = if (hasSummaryFile(it)) "S:✅" else "S:❌"
            "${it.name} • ${size} • ${t} ${s}"
        }

        val inflater = LayoutInflater.from(requireContext())
        val root = inflater.inflate(R.layout.dialog_play_list, null)
        val listView = root.findViewById<android.widget.ListView>(R.id.recordingsPlayListView)
        val selectAllInline = root.findViewById<android.widget.CheckBox>(R.id.selectAllInline)

        var selectionMode = startSelectionMode

        fun makePlainAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_1, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        fun makeChoiceAdapter(): ArrayAdapter<String> = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_multiple_choice, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }

        // Инициализация адаптера в зависимости от режима
        if (!selectionMode) {
            listView.adapter = makePlainAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_NONE
            selectAllInline.visibility = View.GONE
        } else {
            listView.adapter = makeChoiceAdapter()
            listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
            selectAllInline.visibility = View.VISIBLE
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("📂 Recorded Files")
            .setView(root)
            .setNeutralButton("Delete selected", null)
            .setNegativeButton("Close", null)
            .create()

        dialog.setOnShowListener {
            // Делаем кнопки белыми!
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.WHITE)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)

            // Кнопка удаления доступна только в режиме выбора
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = selectionMode

            // Нажатие по элементу — воспроизведение (если не в режиме выбора)
            listView.setOnItemClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    lastRecordedFile = files[which]
                    selectedFileUri = null
                    updateFileUi(true)
                    startPlayback()
                    dialog.dismiss()
                } else {
                    // В режиме выбора просто отмечаем/снимаем галочку
                    val current = listView.isItemChecked(which)
                    listView.setItemChecked(which, !current)
                }
            }

            // Долгий тап по элементу — включаем режим галочек
            listView.setOnItemLongClickListener { _, _, which, _ ->
                if (!selectionMode) {
                    selectionMode = true
                    listView.adapter = makeChoiceAdapter()
                    listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = true
                    // Показать чекбокс "Select all" и навесить обработчик
                    selectAllInline.visibility = View.VISIBLE
                    selectAllInline.setOnCheckedChangeListener { _, isChecked ->
                        for (i in 0 until names.size) {
                            listView.setItemChecked(i, isChecked)
                        }
                    }
                    // ✅ Автоматически отмечаем файл, по которому был долгий тап
                    listView.setItemChecked(which, true)
                }
                true
            }

            // Кнопка удаления выбранных
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                val checked = listView.checkedItemPositions
                val indices = mutableSetOf<Int>()
                for (i in 0 until names.size) {
                    if (checked.get(i)) indices.add(i)
                }
                if (indices.isNotEmpty()) {
                    deleteSelectedFiles(files, indices)
                    dialog.dismiss()
                } else {
                    Toast.makeText(requireContext(), "Select files to delete", Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    private fun openDeleteDialog() {
        val dir = getOutputDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
            ?.sortedByDescending { it.lastModified() }
        if (files.isNullOrEmpty()) {
            AlertDialog.Builder(requireContext())
                .setTitle("📂 Recorded Files")
                .setMessage("No recorded files yet")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val names = files.map {
            val sdf = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault())
            val size = if (it.length() >= 1024 * 1024) String.format(Locale.getDefault(), "%.1fMB", it.length() / 1024f / 1024f) else String.format(Locale.getDefault(), "%.0fKB", it.length() / 1024f)
            "${it.name} • ${sdf.format(Date(it.lastModified()))} • ${size}"
        }

        val inflater = LayoutInflater.from(requireContext())
        val root = inflater.inflate(R.layout.dialog_delete_recordings, null)
        val selectAll = root.findViewById<android.widget.CheckBox>(R.id.selectAllCheckbox)
        val listView = root.findViewById<android.widget.ListView>(R.id.recordingsListView)

        val adapter = object : ArrayAdapter<String>(requireContext(), android.R.layout.simple_list_item_multiple_choice, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                (v as? TextView)?.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(Color.WHITE)
                }
                return v
            }
        }
        listView.adapter = adapter
        listView.choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE

        selectAll.setOnCheckedChangeListener { _, isChecked ->
            for (i in 0 until adapter.count) {
                listView.setItemChecked(i, isChecked)
            }
        }

        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Delete Recordings")
            .setView(root)
            .setPositiveButton("Delete selected") { _, _ ->
                val checked = listView.checkedItemPositions
                val indices = mutableSetOf<Int>()
                for (i in 0 until adapter.count) {
                    if (checked.get(i)) indices.add(i)
                }
                if (indices.isNotEmpty()) deleteSelectedFiles(files, indices)
                else Toast.makeText(requireContext(), "Select files to delete", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Delete all") { _, _ -> deleteAllRecordings() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteCurrentRecording() {
        val file = lastRecordedFile
        if (file == null || !file.exists()) {
            Toast.makeText(requireContext(), "Nothing is playing", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Delete current?")
            .setMessage(file.name)
            .setPositiveButton("Delete") { _, _ ->
                stopPlayback()
                val ok = file.delete()
                val txtFile = File(file.parent, file.nameWithoutExtension + ".txt")
                txtFile.delete()
                lastRecordedFile = null
                updateFileUi(false)
                val msg = if (ok) "✓ Deleted" else "Failed to delete"
                Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteAllRecordings() {
        val dir = getOutputDir()
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("record_") && f.name.endsWith(".wav") }
        if (files.isNullOrEmpty()) {
            Toast.makeText(requireContext(), "No files", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle("🗑️ Delete ALL recordings?")
            .setMessage("This action cannot be undone.")
            .setPositiveButton("Delete all") { _, _ ->
                var deleted = 0
                var failed = 0
                files.forEach { f ->
                    if (f.delete()) {
                        deleted++
                        // Удаляем .txt и рядом, и в корневом каталоге транскриптов
                        val txtNearby = File(f.parent, f.nameWithoutExtension + ".txt")
                        txtNearby.delete()
                        val txtRoot = File(getTranscriptsDir(), f.nameWithoutExtension + ".txt")
                        txtRoot.delete()
                    } else failed++
                }
                if (lastRecordedFile != null) {
                    lastRecordedFile = null
                    stopPlayback()
                    updateFileUi(false)
                }
                val msg = if (failed > 0) "Deleted: $deleted, Failed: $failed" else "✓ Deleted all ($deleted)"
                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // === OPENAI API ===
    private fun postToOpenAITranscriptions(fileName: String, mimeType: String, bytes: ByteArray, modelId: String): String? {
        return try {
            val apiKey = getOpenAIKey()
            if (apiKey.isEmpty()) return null
            val url = java.net.URL("https://api.openai.com/v1/audio/transcriptions")
            val boundary = "Boundary-" + System.currentTimeMillis()
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $apiKey")
                // Optional organization header for enterprise/org accounts
                val orgId = getOpenAIOrg()
                if (orgId.isNotEmpty()) setRequestProperty("OpenAI-Organization", orgId)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                doOutput = true
            }

            val out = conn.outputStream
            val crlf = "\r\n"
            val twoHyphens = "--"
            fun writeString(s: String) { out.write(s.toByteArray(Charsets.UTF_8)) }

            writeString(twoHyphens + boundary + crlf)
            writeString("Content-Disposition: form-data; name=\"model\"" + crlf + crlf)
            writeString(modelId + crlf)

            if (modelId == "gpt-4o-transcribe-diarize") {
                writeString(twoHyphens + boundary + crlf)
                writeString("Content-Disposition: form-data; name=\"response_format\"" + crlf + crlf)
                writeString("diarized_json" + crlf)
            }

            writeString(twoHyphens + boundary + crlf)
            writeString("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"" + crlf)
            writeString("Content-Type: " + mimeType + crlf + crlf)
            out.write(bytes)
            writeString(crlf)

            writeString(twoHyphens + boundary + twoHyphens + crlf)
            out.flush()
            out.close()

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = java.io.BufferedReader(java.io.InputStreamReader(stream)).use { br ->
                val sb = StringBuilder()
                var line: String?
                while (true) {
                    line = br.readLine()
                    if (line == null) break
                    sb.append(line)
                }
                sb.toString()
            }
            try {
                val root = org.json.JSONObject(resp)
                if (modelId == "gpt-4o-transcribe-diarize") {
                    val segments = root.optJSONArray("segments")
                    if (segments != null && segments.length() > 0) {
                        val sb = StringBuilder()
                        for (i in 0 until segments.length()) {
                            val seg = segments.optJSONObject(i)
                            if (seg != null) {
                                val speaker = seg.optString("speaker", "Speaker")
                                val text = seg.optString("text", seg.optString("transcript"))
                                val start = seg.optDouble("start", -1.0)
                                val end = seg.optDouble("end", -1.0)
                                val time = if (start >= 0 && end >= 0) {
                                    val s = java.lang.String.format(java.util.Locale.US, "[%02d:%02d-%02d:%02d] ", (start/60).toInt(), (start%60).toInt(), (end/60).toInt(), (end%60).toInt())
                                    s
                                } else ""
                                sb.append(time).append(speaker).append(": ").append(text).append('\n')
                            }
                        }
                        val res = sb.toString()
                        if (res.isNotEmpty()) return res
                    }
                }
                val txt = root.optString("text")
                if (!txt.isNullOrEmpty()) return txt
            } catch (_: Exception) {}
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getOpenAIKey(): String {
        return try {
            // Достаём значение из BuildConfig через рефлексию, чтобы избежать проблемы
            // с "Unresolved reference BuildConfig" при несинхронизированном проекте
            val clazz = Class.forName("com.konovalov.vad.example.BuildConfig")
            val field = clazz.getDeclaredField("OPENAI_API_KEY")
            val value = field.get(null) as? String
            value ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun getOpenAIOrg(): String {
        return try {
            val clazz = Class.forName("com.konovalov.vad.example.BuildConfig")
            val field = clazz.getDeclaredField("OPENAI_ORG")
            val value = field.get(null) as? String
            value ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun getDisplayName(uri: android.net.Uri): String {
        return try {
            requireContext().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && idx != -1) cursor.getString(idx) else "audio"
            } ?: "audio"
        } catch (_: Exception) {
            "audio"
        }
    }

    private fun detectAudioFormat(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".wav") -> "wav"
            lower.endsWith(".mp3") -> "mp3"
            lower.endsWith(".m4a") -> "mp4"
            lower.endsWith(".aac") -> "aac"
            else -> "wav"
        }
    }

    private fun getMimeType(uri: android.net.Uri): String? {
        return try {
            requireContext().contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
    }

    // === COST ESTIMATION AND BALANCE ===
    private fun estimateTranscriptionCost(uri: android.net.Uri, modelId: String): Double? {
        return try {
            val mmr = android.media.MediaMetadataRetriever()
            mmr.setDataSource(requireContext(), uri)
            val durStr = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
            mmr.release()
            val durationMs = durStr?.toLongOrNull() ?: return null
            val minutes = durationMs / 60000.0
            val rate = getRateForModel(modelId)
            if (rate <= 0.0) null else minutes * rate
        } catch (_: Exception) {
            null
        }
    }

    private fun getRateForModel(modelId: String): Double {
        // ВНИМАНИЕ: ставки могут меняться. При необходимости обновите значения.
        // Если не уверены, задайте через настройки/BuildConfig и читайте оттуда.
        val rates = mapOf(
            // Whisper-1 (исторически) ~ $0.006/мин
            "whisper-1" to 0.006,
            // Примерные ставки для новых моделей (обновите при необходимости):
            "gpt-4o-transcribe" to 0.01,
            "gpt-4o-mini-transcribe" to 0.002
        )
        return rates[modelId] ?: 0.01 // дефолт: $0.01/мин
    }

    private fun fetchOpenAIBalance(): Double? {
        // Попытка 1: старый (неофициальный) endpoint credit_grants — может быть недоступен.
        fun httpGet(urlStr: String, apiKey: String, orgId: String): Pair<Int, String>? {
            return try {
                val url = java.net.URL(urlStr)
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $apiKey")
                    if (orgId.isNotEmpty()) setRequestProperty("OpenAI-Organization", orgId)
                    doInput = true
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = java.io.BufferedReader(java.io.InputStreamReader(stream)).use { br ->
                    val sb = StringBuilder()
                    var line: String?
                    while (true) {
                        line = br.readLine()
                        if (line == null) break
                        sb.append(line)
                    }
                    sb.toString()
                }
                Pair(code, resp)
            } catch (_: Exception) {
                null
            }
        }

        return try {
            val apiKey = getOpenAIKey()
            val orgId = getOpenAIOrg()
            if (apiKey.isEmpty()) return null

            // Сначала пробуем credit_grants
            httpGet("https://api.openai.com/v1/dashboard/billing/credit_grants", apiKey, orgId)?.let { (code, body) ->
                if (code in 200..299) {
                    val root = org.json.JSONObject(body)
                    val avail = root.optDouble("total_available", Double.NaN)
                    if (!avail.isNaN()) return avail
                }
            }

            // Фолбэк: считаем остаток как hard_limit_usd - usage (за текущий месяц)
            // 1) Получаем лимит
            val sub = httpGet("https://api.openai.com/v1/dashboard/billing/subscription", apiKey, orgId)
            val hardLimitUsd = try {
                sub?.second?.let { org.json.JSONObject(it).optDouble("hard_limit_usd", Double.NaN) }
            } catch (_: Exception) { null }

            if (hardLimitUsd == null || hardLimitUsd.isNaN()) return null

            // 2) Получаем usage за текущий месяц
            val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            val now = calendar.time
            
            // Первый день текущего месяца
            calendar.set(java.util.Calendar.DAY_OF_MONTH, 1)
            val start = calendar.time
            
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val startStr = dateFormat.format(start)
            val endStr = dateFormat.format(now)
            val usageUrl = "https://api.openai.com/v1/dashboard/billing/usage?start_date=$startStr&end_date=$endStr"
            val usage = httpGet(usageUrl, apiKey, orgId)
            val totalUsageUsd = try {
                usage?.second?.let { org.json.JSONObject(it).optDouble("total_usage", Double.NaN) }?.let { cents ->
                    if (cents.isNaN()) null else cents / 100.0
                }
            } catch (_: Exception) { null }

            if (totalUsageUsd == null) return null

            val remaining = hardLimitUsd - totalUsageUsd
            if (remaining < 0) 0.0 else remaining
        } catch (_: Exception) {
            null
        }
    }

    // === UI: отображение "Стоимость" и "Баланс" ===
    private fun updatePriceAndBalance(cost: Double?, balance: Double?) {
        val tv = transcriptionModelPriceLabel ?: return
        val costStr = cost?.let { "$" + String.format(Locale.getDefault(), "%.4f", it) } ?: "—"
        val balStr = balance?.let { "$" + String.format(Locale.getDefault(), "%.2f", it) } ?: "—"
        tv.text = "Стоимость: $costStr    Баланс: $balStr"
    }

    private fun readBytesFromUri(uri: android.net.Uri): ByteArray? {
        return try {
            requireContext().contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    private fun getSampleRates(): List<String> = SampleRate.values().map { it.name }.toList()
    private fun getFrameSizes(sampleRate: SampleRate): List<String> =
        vad.supportedParameters.get(sampleRate)?.map { it.name }?.toList() ?: emptyList()
    private fun modes(): List<String> = Mode.values().map { it.name }.toList()

    // === RECORDING CONTROL ===
    private fun startRecording() {
        // Проверяем наличие API ключей перед началом записи (показываем только 1 раз)
        val hasAnyApiKey = checkApiKeysExist()

        if (!hasAnyApiKey && !apiKeyWarningShown) {
            Toast.makeText(requireContext(),
                "⚠️ API ключи не найдены. Нажмите ⚙️ для настройки",
                Toast.LENGTH_SHORT).show()
            FileLogger.w("VadWebRTCFragment", "⚠️ Recording started without API keys configured")
            apiKeyWarningShown = true
        }
        
        FileLogger.section("Recording Started")
        FileLogger.i("VadWebRTCFragment", "🚀 Starting recording")
        FileLogger.i("VadWebRTCFragment", "  - speechOnly: $speechOnly")
        FileLogger.i("VadWebRTCFragment", "  - transcriptionControl: ${checkboxTranscriptionControl.isChecked}")
        FileLogger.i("VadWebRTCFragment", "  - aiHints: ${checkboxAiHints.isChecked}")
        FileLogger.i("VadWebRTCFragment", "  - sampleRate: ${vad.sampleRate.name}")
        FileLogger.i("VadWebRTCFragment", "  - frameSize: ${vad.frameSize.name}")
        FileLogger.i("VadWebRTCFragment", "  - mode: ${vad.mode.name}")

        isRecording = true
        recordingStartTime = System.currentTimeMillis()
        uiHandler.post(durationUpdateRunnable)

        val intent = Intent(requireContext(), RecordingService::class.java).apply {
            action = RecordingService.ACTION_START
            putExtra(RecordingService.EXTRA_SAMPLE_RATE, vad.sampleRate.value)
            putExtra(RecordingService.EXTRA_FRAME_SIZE, vad.frameSize.value)
            putExtra(RecordingService.EXTRA_MODE, vad.mode.name)
            putExtra(RecordingService.EXTRA_SILENCE_MS, DEFAULT_SILENCE_DURATION_MS)
            putExtra(RecordingService.EXTRA_SPEECH_MS, DEFAULT_SPEECH_DURATION_MS)
            val mode = if (speechOnly) "speech_only" else "full"
            putExtra(RecordingService.EXTRA_RECORDING_MODE, mode)
            
            // ВАЖНО: WebSocket транскрипция ОТКЛЮЧЕНА
            // Используем только встроенное Android распознавание через SimpleSpeechRecognizer
            // WebSocket вызывает проблемы: не выводит текст на экран, показывает "Подключение к OpenAI"
            val enableRealtimeTranscription = false

            android.util.Log.d("VadWebRTCFragment", "🔍 WebSocket transcription: DISABLED (using Android Speech Recognition)")
            FileLogger.i("VadWebRTCFragment", "WebSocket transcription: DISABLED")

            putExtra(RecordingService.EXTRA_REALTIME_TRANSCRIPTION, enableRealtimeTranscription)

            // Логирование для отладки
            android.util.Log.d("VadWebRTCFragment", "🚀 Starting recording with speechOnly=$speechOnly, mode='$mode', realtimeTranscription=$enableRealtimeTranscription")
            FileLogger.i("VadWebRTCFragment", "Recording mode: '$mode' (speechOnly=$speechOnly, realtimeTranscription=$enableRealtimeTranscription)")
        }
        androidx.core.content.ContextCompat.startForegroundService(requireContext(), intent)
        FileLogger.d("VadWebRTCFragment", "RecordingService started")

        recordingButton.setImageResource(R.drawable.ic_stop)
        recordingButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(requireContext(), R.color.recordRed)
        )

        recordingButton.animate()
            .scaleX(1.15f)
            .scaleY(1.15f)
            .setDuration(300)
            .withEndAction {
                recordingButton.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(300)
                    .start()
            }
            .start()

        // waveformView.clear()  // Закомментировано: элемент не используется в этом layout
        updateFileUi(false)
        Toast.makeText(requireContext(), "🔴 Recording started", Toast.LENGTH_SHORT).show()

        // Если включён режим контроля транскрипции — показываем оверлей с распознаванием речи
        if (checkboxTranscriptionControl.isChecked) {
            try {
                val dialog = RealTimeTranscriptionDialogFragment()
                dialog.setCallback(object : RealTimeTranscriptionDialogFragment.Callback {
                    override fun onStopRequested() {
                        stopRecording()
                    }
                    override fun onTranscriptUpdated(text: String) {
                        // Можно обновлять какие-то индикаторы, если понадобится
                    }
                    override fun onError(message: String) {
                        // Используем безопасный контекст, чтобы избежать падения, если фрагмент временно не присоединён
                        context?.let { ctx ->
                            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                })
                dialog.setLanguageTag(java.util.Locale.getDefault().toLanguageTag())

                // ВАЖНО: Всегда используем встроенное Android распознавание речи (SimpleSpeechRecognizer)
                // WebSocket режим отключен, так как он вызывает проблемы и не выводит текст на экран
                dialog.setUseWebSocketTranscription(false)

                android.util.Log.d("VadWebRTCFragment", "📱 Using Android Speech Recognition (not WebSocket)")
                FileLogger.i("VadWebRTCFragment", "📱 Transcription mode: Android Speech Recognition")
                
                realTimeDialog = dialog
                // Небольшая задержка перед показом диалога и используем childFragmentManager для снижения риска IllegalStateException
                uiHandler.post {
                    if (isAdded && realTimeDialog != null) {
                        try {
                            realTimeDialog?.show(childFragmentManager, "rt_transcription")
                        } catch (t: Throwable) {
                            context?.let { ctx ->
                                Toast.makeText(ctx, "Не удалось открыть диалог: ${t.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                context?.let { ctx ->
                    Toast.makeText(ctx, "Не удалось запустить распознавание: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        // Если включён режим AI подсказок — показываем полноэкранный оверлей
        else if (checkboxAiHints.isChecked) {
            try {
                val dialog = AiHintsDialogFragment()
                dialog.setCallback(object : AiHintsDialogFragment.Callback {
                    override fun onStopRequested() {
                        stopRecording()
                    }
                    override fun onHintUpdated(text: String) {
                        // Можно обновлять какие-то индикаторы, если понадобится
                    }
                })
                aiHintsDialog = dialog
                // Небольшая задержка перед показом диалога
                uiHandler.post {
                    if (isAdded && aiHintsDialog != null) {
                        try {
                            aiHintsDialog?.show(childFragmentManager, "ai_hints")
                        } catch (t: Throwable) {
                            context?.let { ctx ->
                                Toast.makeText(ctx, "Не удалось открыть диалог AI подсказок: ${t.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                context?.let { ctx ->
                    Toast.makeText(ctx, "Не удалось запустить AI подсказки: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val REQUEST_PERMISSIONS = 1001

    private fun hasAllRequiredPermissions(): Boolean {
        val ctx = context ?: return false
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(
                android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            )
        }
        
        // Проверяем каждое разрешение отдельно
        FileLogger.i("VadWebRTCFragment", "🔍 Checking permissions (Android ${Build.VERSION.SDK_INT}):")
        perms.forEach { perm ->
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
            FileLogger.i("VadWebRTCFragment", "  - $perm: ${if (granted) "✅ GRANTED" else "❌ DENIED"}")
        }
        
        val standardPermsOk = perms.all { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

        // Check MANAGE_EXTERNAL_STORAGE for Android 11+ (needed for /storage/emulated/0/CrazyBunny)
        val storageManageOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasManageStorage = Environment.isExternalStorageManager()
            FileLogger.i("VadWebRTCFragment", "  - MANAGE_EXTERNAL_STORAGE: ${if (hasManageStorage) "✅ GRANTED" else "❌ DENIED"}")
            hasManageStorage
        } else {
            FileLogger.i("VadWebRTCFragment", "  - MANAGE_EXTERNAL_STORAGE: ✅ NOT REQUIRED (Android < 11)")
            true
        }

        val allOk = standardPermsOk && storageManageOk
        FileLogger.i("VadWebRTCFragment", "🎯 All permissions OK: $allOk")
        return allOk
    }

    private fun requestRequiredPermissions() {
        val ctx = context ?: return

        // First check if we need MANAGE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = android.net.Uri.parse("package:" + ctx.packageName)
                Toast.makeText(ctx, "Предоставьте разрешение на доступ к хранилищу для создания папки CrazyBunny", Toast.LENGTH_LONG).show()
                startActivity(intent)
            } catch (e: Exception) {
                // Fallback to general settings
                val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                Toast.makeText(ctx, "Предоставьте разрешение на доступ к хранилищу", Toast.LENGTH_LONG).show()
                startActivity(intent)
            }
        }

        // Then request standard permissions
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(
                arrayOf(
                    android.Manifest.permission.READ_MEDIA_AUDIO,
                    android.Manifest.permission.RECORD_AUDIO
                ),
                REQUEST_PERMISSIONS
            )
        } else {
            requestPermissions(
                arrayOf(
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.RECORD_AUDIO
                ),
                REQUEST_PERMISSIONS
            )
        }
    }

    private fun ensurePermissionsAndStartRecording() {
        FileLogger.i("VadWebRTCFragment", "🔐 Checking permissions...")
        android.util.Log.d("VadWebRTCFragment", "🔐 Checking permissions...")
        
        if (hasAllRequiredPermissions()) {
            FileLogger.i("VadWebRTCFragment", "✅ All permissions granted, starting recording")
            startRecording()
        } else {
            FileLogger.w("VadWebRTCFragment", "❌ Missing permissions, requesting...")
            requestRequiredPermissions()
        }
    }

    private fun stopRecording() {
        isRecording = false
        uiHandler.removeCallbacks(durationUpdateRunnable)

        val finalDuration = recordingDuration?.text.toString()
        recordingDuration?.text = "00:00"
        recordingDuration?.visibility = View.GONE

        val intent = Intent(requireContext(), RecordingService::class.java).apply {
            action = RecordingService.ACTION_STOP
        }
        requireContext().startService(intent)
        recordingButton.setImageResource(R.drawable.ic_microphone)
        recordingButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(requireContext(), R.color.colorAccent)
        )

        updateLastRecordedFileFromDisk()
        val hasFile = lastRecordedFile?.exists() == true
        updateFileUi(hasFile)

        if (hasFile) {
            Toast.makeText(requireContext(), "✓ Recording saved ($finalDuration)", Toast.LENGTH_LONG).show()
            // Если активен контроль транскрипции — сохраняем текст из оверлея
            if (checkboxTranscriptionControl.isChecked && realTimeDialog != null) {
                try {
                    val transcript = realTimeDialog?.getTranscript().orEmpty()
                    if (transcript.isNotBlank()) {
                        saveTranscript(lastRecordedFile!!.name, transcript)
                        Toast.makeText(requireContext(), "Сохранена транскрипция (реалтайм)", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(requireContext(), "Ошибка сохранения транскрипции: ${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    realTimeDialog?.dismissAllowingStateLoss()
                    realTimeDialog = null
                }
            } else if (checkboxAiHints.isChecked && aiHintsDialog != null) {
                // Для режима AI подсказок — используем OpenAI транскрипцию и показываем результат в диалоге
                aiHintsDialog?.updateHints("Обрабатываю запись...\nОтправка в OpenAI для транскрипции...")
                safeTranscribeCurrentWithAiHints()
            } else {
                // Нет галочек: ни контроль транскрипции, ни AI-подсказки — автоматически делаем транскрипцию
                // По завершении транскрипции autoCreateSummaryAfterTranscription() запустит Summary
                transcribeCurrentToCloud()
            }
        } else {
            // Если файл не сохранился, закрываем диалоги
            realTimeDialog?.dismissAllowingStateLoss()
            realTimeDialog = null
            aiHintsDialog?.dismissAllowingStateLoss()
            aiHintsDialog = null
        }
    }

    override fun onClick(v: View) {
        when (v.id) {
            R.id.recordingActionButton -> {
                FileLogger.i("VadWebRTCFragment", "🎯 Recording button clicked - isRecording: $isRecording")
                android.util.Log.d("VadWebRTCFragment", "🎯 Recording button clicked - isRecording: $isRecording")
                
                if (!isRecording) {
                    FileLogger.i("VadWebRTCFragment", "🚀 Attempting to start recording...")
                    ensurePermissionsAndStartRecording()
                } else {
                    FileLogger.i("VadWebRTCFragment", "🛑 Attempting to stop recording...")
                    stopRecording()
                }
            }
            R.id.bitrixButton -> {
                FileLogger.i("VadWebRTCFragment", "📋 Bitrix button clicked")
                android.util.Log.d("VadWebRTCFragment", "📋 Bitrix button clicked")
                openTaskManagementScreen()
            }
            R.id.settingsButton -> {
                FileLogger.i("VadWebRTCFragment", "⚙️ Settings button clicked")
                android.util.Log.d("VadWebRTCFragment", "⚙️ Settings button clicked")
                openSettingsDialog()
            }
        }
    }

    override fun onItemSelected(adapterView: AdapterView<*>, view: View, position: Int, l: Long) {}

    // PermissionsDispatcher-related code removed per new requirements

    override fun onNothingSelected(p0: AdapterView<*>?) {}

    override fun onDestroyView() {
        super.onDestroyView()
        vad.close()
        stopPlayback()
        transcriptionJob?.cancel()
        realTimeDialog?.dismissAllowingStateLoss()
        realTimeDialog = null
        aiHintsDialog?.dismissAllowingStateLoss()
        aiHintsDialog = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (allGranted) {
                startRecording()
            } else {
                Toast.makeText(requireContext(), "Нужны разрешения для записи аудио и доступа к медиа", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun createNewRecordFile(): File {
        val dir = getOutputDir()
        if (!dir.exists()) dir.mkdirs()
        val name = FileUtils.makeAudioFileName(Date())
        return File(dir, name)
    }

    private fun updateLastRecordedFileFromDisk() {
        val dir = getOutputDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
        lastRecordedFile = files?.maxByOrNull { it.lastModified() }
    }

    private fun updateFileUi(hasFile: Boolean) {
        playPauseButton.isEnabled = hasFile
        playerSeekBar.isEnabled = hasFile
        
        // Показываем кнопку транскрибирования только если есть файл и нет transcript файла
        val hasTranscript = hasFile && lastRecordedFile?.let { file ->
            hasTranscriptFile(file)
        } ?: false
        
        val hasSummary = hasFile && lastRecordedFile?.let { file ->
            hasSummaryFile(file)
        } ?: false
        
        val hasBitrix = hasFile && lastRecordedFile?.let { file ->
            hasBitrixFile(file)
        } ?: false
        
        // Обновляем текст кнопок с индикаторами статуса
        summaryButton.text = if (hasSummary) "✅ SUMMARY" else "📝 SUMMARY"

        // Показываем кнопку Summary всегда когда есть файл (независимо от наличия transcript)
        summaryButton.visibility = if (hasFile) View.VISIBLE else View.GONE
        summaryButton.isEnabled = hasFile
        
        // Обновляем состояние кнопки Битрикс24 с индикатором
        updateBitrixButtonState()
        
        if (!hasFile) {
            playPauseButton.text = "▶ PLAY"
            try {
                playPauseButton.setIcon(null) // убираем серый треугольник-иконку
            } catch (_: Exception) {}
            playerSeekBar.progress = 0
        }
    }

    // === PLAYBACK CONTROL ===
    private fun togglePlayback() {
        mediaPlayer?.let { mp ->
            if (mp.isPlaying) {
                mp.pause()
                playPauseButton.text = "▶ PLAY"
                playPauseButton.setIcon(null) // убираем иконку, оставляем только текст
                uiHandler.removeCallbacks(progressRunnable)
            } else {
                mp.start()
                playPauseButton.text = "⏸ PAUSE"
                playPauseButton.setIcon(null) // убираем иконку, оставляем только текст
                uiHandler.post(progressRunnable)
            }
            return
        }
        startPlayback()
    }

    private fun startPlayback() {
        if (lastRecordedFile == null) {
            // Попробуем найти последнюю запись на диске, если файл ещё не выбран
            updateLastRecordedFileFromDisk()
        }
        val file = lastRecordedFile ?: run {
            Toast.makeText(requireContext(), "No recorded file to play", Toast.LENGTH_SHORT).show()
            return
        }
        stopPlayback()
        mediaPlayer = MediaPlayer()
        try {
            val uri = selectedFileUri
            if (uri != null) {
                mediaPlayer?.setDataSource(requireContext(), uri)
            } else {
                mediaPlayer?.setDataSource(file.absolutePath)
            }
            mediaPlayer?.setOnPreparedListener { mp ->
                playerSeekBar.max = mp.duration
                mp.start()
            playPauseButton.text = "⏸ PAUSE"
            playPauseButton.setIcon(null)
                totalTimeText.text = formatTime(mp.duration)
                uiHandler.post(progressRunnable)
            }
            mediaPlayer?.setOnCompletionListener {
            playPauseButton.text = "▶ PLAY"
            playPauseButton.setIcon(null)
                playerSeekBar.progress = 0
                currentTimeText.text = "0:00"
            }
            mediaPlayer?.prepareAsync()
        } catch (e: Exception) {
            stopPlayback()
            Toast.makeText(requireContext(), "Failed to play: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopPlayback() {
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) mp.stop()
            } catch (_: Exception) {}
            mp.release()
        }
        mediaPlayer = null
        uiHandler.removeCallbacks(progressRunnable)
            playPauseButton.text = "▶ PLAY"
            try {
                playPauseButton.setIcon(null)
            } catch (_: Exception) {}
    }

    private fun formatTime(ms: Int): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
    }

    private lateinit var waveformView: com.konovalov.vad.example.ui.WaveformView
    private var speechOnly: Boolean = true

    private val audioLevelReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action == RecordingService.ACTION_AUDIO_LEVEL) {
                val lvl = intent.getFloatExtra(RecordingService.EXTRA_AUDIO_LEVEL, 0f)
                val isSpeech = intent.getBooleanExtra("is_speech", false)
                
                android.util.Log.d("VadWebRTCFragment", "BroadcastReceiver: level=$lvl, isSpeech=$isSpeech, speechOnly=$speechOnly")

                // Добавляем уровень в waveform с учетом детекции речи
                // waveformView.addLevel(lvl)  // Закомментировано: элемент не используется
                
                // Визуальная индикация детекции речи в режиме Speech Only
                if (speechOnly) {
                    // Меняем цвет кнопки записи в зависимости от детекции речи
                    val color = if (isSpeech) {
                        ContextCompat.getColor(requireContext(), android.R.color.holo_green_light)
                    } else {
                        ContextCompat.getColor(requireContext(), android.R.color.holo_red_light)
                    }
                    recordingButton.backgroundTintList = ColorStateList.valueOf(color)
                }
            }
        }
    }

// ЗАМЕНИ onResume() ЦЕЛИКОМ:

    override fun onResume() {
        super.onResume()
        val filter = android.content.IntentFilter(RecordingService.ACTION_AUDIO_LEVEL)
        // Используем совместимый API, чтобы всегда передавать флаг и удовлетворить lint
        androidx.core.content.ContextCompat.registerReceiver(
            requireContext(),
            audioLevelReceiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }
    override fun onPause() {
        super.onPause()
        try { requireContext().unregisterReceiver(audioLevelReceiver) } catch (_: Exception) {}
    }

    private var selectedFileUri: android.net.Uri? = null

    // API Settings helper functions
    private fun checkApiKeysExist(): Boolean {
        val apiKeysFile = File(getOutputDir(), "api_keys.txt")

        FileLogger.d("VadWebRTCFragment", "🔑 Checking API keys file: ${apiKeysFile.absolutePath}")

        if (!apiKeysFile.exists()) {
            FileLogger.w("VadWebRTCFragment", "🔑 API keys file does not exist")
            return false
        }

        try {
            val lines = apiKeysFile.readLines()
            var hasOpenAI = false
            var hasOpenRouter = false
            var hasBitrix = false

            FileLogger.d("VadWebRTCFragment", "🔑 Reading API keys file (${lines.size} lines)")

            for (line in lines) {
                val parts = line.split("=", limit = 2)
                if (parts.size == 2 && parts[1].trim().isNotEmpty()) {
                    when (parts[0].trim()) {
                        "OPENAI_API_KEY" -> {
                            hasOpenAI = true
                            FileLogger.i("VadWebRTCFragment", "🔑 Found OpenAI API key")
                        }
                        "OPENROUTER_API_KEY" -> {
                            hasOpenRouter = true
                            FileLogger.i("VadWebRTCFragment", "🔑 Found OpenRouter API key")
                        }
                        "BITRIX_WEBHOOK_KEY" -> {
                            hasBitrix = true
                            FileLogger.i("VadWebRTCFragment", "🔑 Found Bitrix webhook key")
                        }
                    }
                }
            }

            val result = hasOpenAI || hasOpenRouter || hasBitrix
            FileLogger.i("VadWebRTCFragment", "🔑 API keys check result: $result (OpenAI=$hasOpenAI, OpenRouter=$hasOpenRouter, Bitrix=$hasBitrix)")

            return result
        } catch (e: Exception) {
            FileLogger.e("VadWebRTCFragment", "Error checking API keys: ${e.message}")
            return false
        }
    }

    private fun loadApiKeys(
        openaiKeyInput: com.google.android.material.textfield.TextInputEditText,
        openrouterKeyInput: com.google.android.material.textfield.TextInputEditText,
        bitrixKeyInput: com.google.android.material.textfield.TextInputEditText,
        bitrixDomainInput: com.google.android.material.textfield.TextInputEditText
    ) {
        val apiKeysFile = File(getOutputDir(), "api_keys.txt")
        if (apiKeysFile.exists()) {
            try {
                val lines = apiKeysFile.readLines()
                for (line in lines) {
                    val parts = line.split("=", limit = 2)
                    if (parts.size == 2) {
                        when (parts[0].trim()) {
                            "OPENAI_API_KEY" -> openaiKeyInput.setText(parts[1].trim())
                            "OPENROUTER_API_KEY" -> openrouterKeyInput.setText(parts[1].trim())
                            "BITRIX_WEBHOOK_KEY" -> bitrixKeyInput.setText(parts[1].trim())
                            "BITRIX_DOMAIN" -> bitrixDomainInput.setText(parts[1].trim())
                        }
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Error loading API keys: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveApiKeys(
        openaiKey: String,
        openrouterKey: String,
        bitrixKey: String,
        bitrixDomain: String
    ) {
        val apiKeysFile = File(getOutputDir(), "api_keys.txt")
        try {
            val content = buildString {
                appendLine("OPENAI_API_KEY=$openaiKey")
                appendLine("OPENROUTER_API_KEY=$openrouterKey")
                appendLine("BITRIX_WEBHOOK_KEY=$bitrixKey")
                appendLine("BITRIX_DOMAIN=$bitrixDomain")
            }
            apiKeysFile.writeText(content)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error saving API keys: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun testOpenAIConnection(apiKey: String, balanceText: TextView) {
        if (apiKey.isBlank()) {
            Toast.makeText(requireContext(), "Please enter OpenAI API key", Toast.LENGTH_SHORT).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = java.net.URL("https://api.openai.com/v1/usage")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Authorization", "Bearer $apiKey")
                connection.setRequestProperty("Content-Type", "application/json")

                val responseCode = connection.responseCode
                withContext(Dispatchers.Main) {
                    if (responseCode == 200) {
                        Toast.makeText(requireContext(), "✅ OpenAI connection successful", Toast.LENGTH_SHORT).show()
                        // Try to get balance
                        fetchOpenAIBalanceForSettings(apiKey, balanceText)
                    } else {
                        Toast.makeText(requireContext(), "❌ OpenAI connection failed: $responseCode", Toast.LENGTH_SHORT).show()
                        balanceText.text = "Connection failed"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ OpenAI error: ${e.message}", Toast.LENGTH_SHORT).show()
                    balanceText.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun testOpenRouterConnection(apiKey: String, balanceText: TextView) {
        if (apiKey.isBlank()) {
            Toast.makeText(requireContext(), "Please enter OpenRouter API key", Toast.LENGTH_SHORT).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = java.net.URL("https://openrouter.ai/api/v1/auth/key")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Authorization", "Bearer $apiKey")

                val responseCode = connection.responseCode
                withContext(Dispatchers.Main) {
                    if (responseCode == 200) {
                        Toast.makeText(requireContext(), "✅ OpenRouter connection successful", Toast.LENGTH_SHORT).show()
                        fetchOpenRouterBalance(apiKey, balanceText)
                    } else {
                        Toast.makeText(requireContext(), "❌ OpenRouter connection failed: $responseCode", Toast.LENGTH_SHORT).show()
                        balanceText.text = "Connection failed"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ OpenRouter error: ${e.message}", Toast.LENGTH_SHORT).show()
                    balanceText.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun testBitrixConnection(webhookKey: String, domain: String) {
        if (webhookKey.isBlank() || domain.isBlank()) {
            Toast.makeText(requireContext(), "Please enter Bitrix webhook key and domain", Toast.LENGTH_SHORT).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = java.net.URL("https://$domain/rest/$webhookKey/user.current")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"

                val responseCode = connection.responseCode
                withContext(Dispatchers.Main) {
                    if (responseCode == 200) {
                        Toast.makeText(requireContext(), "✅ Bitrix24 connection successful", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(requireContext(), "❌ Bitrix24 connection failed: $responseCode", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ Bitrix24 error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun fetchOpenAIBalanceForSettings(apiKey: String, balanceText: TextView) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = java.net.URL("https://api.openai.com/v1/dashboard/billing/credit_grants")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Authorization", "Bearer $apiKey")

                if (connection.responseCode == 200) {
                    val response = connection.inputStream.bufferedReader().readText()
                    val balance = parseOpenAIBalance(response)
                    withContext(Dispatchers.Main) {
                        balanceText.text = if (balance != null) "Balance: $${String.format("%.2f", balance)}" else "Balance: Unknown"
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        balanceText.text = "Balance: Error ${connection.responseCode}"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    balanceText.text = "Balance: Error"
                }
            }
        }
    }

    private fun fetchOpenRouterBalance(apiKey: String, balanceText: TextView) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = java.net.URL("https://openrouter.ai/api/v1/auth/key")
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Authorization", "Bearer $apiKey")

                if (connection.responseCode == 200) {
                    val response = connection.inputStream.bufferedReader().readText()
                    val balance = parseOpenRouterBalance(response)
                    withContext(Dispatchers.Main) {
                        balanceText.text = if (balance != null) "Balance: $${String.format("%.2f", balance)}" else "Balance: Unknown"
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        balanceText.text = "Balance: Error ${connection.responseCode}"
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    balanceText.text = "Balance: Error"
                }
            }
        }
    }

    private fun parseOpenAIBalance(response: String): Double? {
        return try {
            // Simple JSON parsing for balance
            val balanceRegex = "\"total_available\":\\s*(\\d+\\.?\\d*)".toRegex()
            val match = balanceRegex.find(response)
            match?.groupValues?.get(1)?.toDouble()
        } catch (e: Exception) {
            null
        }
    }

    private fun parseOpenRouterBalance(response: String): Double? {
        return try {
            // Simple JSON parsing for OpenRouter balance
            val balanceRegex = "\"credit_left\":\\s*(\\d+\\.?\\d*)".toRegex()
            val match = balanceRegex.find(response)
            match?.groupValues?.get(1)?.toDouble()
        } catch (e: Exception) {
            null
        }
    }

    private fun testSummaryModel(modelInfo: SummaryModelInfo) {
        val testText = "This is a test transcript to verify the model is working correctly."
        
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val summary = createSummary(testText, modelInfo.id)
                withContext(Dispatchers.Main) {
                    if (summary != null) {
                        Toast.makeText(requireContext(), "✅ Model test successful", Toast.LENGTH_SHORT).show()
                        AlertDialog.Builder(requireContext())
                            .setTitle("Model Test Result")
                            .setMessage("Model: ${modelInfo.name}\n\nTest Summary:\n$summary")
                            .setPositiveButton("OK", null)
                            .show()
                    } else {
                        Toast.makeText(requireContext(), "❌ Model test failed", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(requireContext(), "❌ Model test error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * View transcription file content in a dialog (like summaries)
     */
    private fun viewTranscriptionFile(file: File) {
        try {
            val content = file.readText()

            if (content.isBlank()) {
                Toast.makeText(requireContext(), "Файл пустой", Toast.LENGTH_SHORT).show()
                return
            }

            val dialog = AlertDialog.Builder(requireContext())
                .setTitle("📄 ${file.name.replace("_transcript.txt", "")}")
                .setMessage(content)
                .setPositiveButton("Копировать") { _, _ ->
                    val cm = requireActivity().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Transcription", content)
                    cm.setPrimaryClip(clip)
                    Toast.makeText(requireContext(), "✅ Скопировано", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Закрыть", null)
                .create()

            dialog.setOnShowListener {
                // Белый шрифт для текста
                dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(Color.WHITE)
                // Белый шрифт для заголовка
                dialog.findViewById<android.widget.TextView>(android.R.id.title)?.setTextColor(Color.WHITE)
                // Белый шрифт для кнопок
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
            }

            dialog.show()

            FileLogger.i("VadWebRTCFragment", "✅ Opened transcript: ${file.name}")
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
            FileLogger.e("VadWebRTCFragment", "Error opening transcript: ${e.message}", e)
        }
    }

    /**
     * View summary file content in a dialog
     */
    private fun viewSummaryFile(file: File) {
        try {
            val content = file.readText()

            if (content.isBlank()) {
                Toast.makeText(requireContext(), "Файл пустой", Toast.LENGTH_SHORT).show()
                return
            }

            val dialog = AlertDialog.Builder(requireContext())
                .setTitle("📝 ${file.name.replace("_summary.txt", "").replace("_summary.json", "")}")
                .setMessage(content)
                .setPositiveButton("Копировать") { _, _ ->
                    val cm = requireActivity().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Summary", content)
                    cm.setPrimaryClip(clip)
                    Toast.makeText(requireContext(), "✅ Скопировано", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Закрыть", null)
                .create()

            dialog.setOnShowListener {
                // Белый шрифт для текста
                dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(Color.WHITE)
                // Белый шрифт для заголовка
                dialog.findViewById<android.widget.TextView>(android.R.id.title)?.setTextColor(Color.WHITE)
                // Белый шрифт для кнопок
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
            }

            dialog.show()

            FileLogger.i("VadWebRTCFragment", "✅ Opened summary: ${file.name}")
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
            FileLogger.e("VadWebRTCFragment", "Error opening summary: ${e.message}", e)
        }
    }

    /**
     * Create transcription for current file (like Summary)
     */
    private fun createTranscriptionForCurrent() {
        val file = lastRecordedFile ?: return
        val transcriptFile = File(getTranscriptsDir(), "${file.nameWithoutExtension}_transcript.txt")

        if (!transcriptFile.exists()) {
            Toast.makeText(requireContext(), "📄 Нет транскрипции. Создаём...", Toast.LENGTH_SHORT).show()
            transcribeCurrentPlayingFile()
            return
        }

        val transcriptText = try {
            transcriptFile.readText()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка чтения: ${e.message}", Toast.LENGTH_SHORT).show()
            return
        }

        if (transcriptText.isBlank()) {
            Toast.makeText(requireContext(), "Транскрипция пуста", Toast.LENGTH_SHORT).show()
            return
        }

        // Показываем результат
        showTranscriptionResult(transcriptText, transcriptFile)
    }

    /**
     * Show transcription result window (like Summary)
     */
    private fun showTranscriptionResult(transcription: String, transcriptFile: File) {
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("🎙️ Транскрипция")
            .setMessage("Транскрипция сохранена: ${transcriptFile.name}\n\nПредпросмотр:\n${transcription.take(200)}${if (transcription.length > 200) "..." else ""}")
            .setPositiveButton("Копировать") { _, _ ->
                val cm = requireActivity().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("Transcription", transcription)
                cm.setPrimaryClip(clip)
                Toast.makeText(requireContext(), "✅ Скопировано в буфер", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Полная версия") { _, _ ->
                showFullTranscription(transcription)
            }
            .setNegativeButton("Закрыть", null)
            .create()

        dialog.show()

        // Делаем текст белым
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.WHITE)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
    }

    /**
     * Show full transcription in scrollable dialog
     */
    private fun showFullTranscription(transcription: String) {
        try {
            val dialog = AlertDialog.Builder(requireContext())
                .setTitle("🎙️ Полная транскрипция")
                .setMessage(transcription)
                .setPositiveButton("Копировать") { _, _ ->
                    val cm = requireActivity().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Transcription", transcription)
                    cm.setPrimaryClip(clip)
                    Toast.makeText(requireContext(), "✅ Скопировано", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Закрыть", null)
                .create()

            dialog.setOnShowListener {
                // Белый шрифт для текста
                dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(Color.WHITE)
                // Белый шрифт для заголовка
                dialog.findViewById<android.widget.TextView>(android.R.id.title)?.setTextColor(Color.WHITE)
                // Белый шрифт для кнопок
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.WHITE)
            }

            dialog.show()

            FileLogger.i("VadWebRTCFragment", "✅ Opened full transcription")
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
            FileLogger.e("VadWebRTCFragment", "Error showing full transcription: ${e.message}", e)
        }
    }

}
