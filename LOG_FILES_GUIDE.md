# 📝 Логирование в файл - Инструкция

## 📋 Обзор

Приложение автоматически записывает **детальные логи** в текстовые файлы, которые сохраняются в папку **CrazyBunny** вместе с аудиозаписями.

Это позволяет анализировать работу приложения без подключения к `adb logcat`.

---

## 📁 Где находятся логи?

Логи сохраняются в той же папке, что и записи:

```
/storage/emulated/0/CrazyBunny/
├── log_2024-01-15_14-30-45.txt  ← Файл с логами
├── audio_2024-01-15_14-30-50.wav
├── audio_2024-01-15_14-31-20.wav
└── ...
```

**Путь к папке:**
- `/storage/emulated/0/CrazyBunny/` (основное хранилище)
- или `/Android/data/com.konovalov.vad.example/files/CrazyBunny/` (если нет прав)

---

## 📄 Формат файла логов

### Имя файла:
```
log_YYYY-MM-DD_HH-MM-SS.txt
```

Пример: `log_2025-01-15_14-30-45.txt`

### Содержимое:

```
================================================================================
📋 CrazyBunny Application Log
Started: 2025-01-15 14:30:45.123
Device: Xiaomi Redmi Note 9
Android: 11 (API 30)
================================================================================

2025-01-15 14:30:45.234 I/MainActivity: Application started

================================================================================
📌 Recording Started
================================================================================
2025-01-15 14:30:50.456 I/VadWebRTCFragment: 🚀 Starting recording
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - speechOnly: true
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - transcriptionControl: false
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - aiHints: false
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - sampleRate: SAMPLE_RATE_8K
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - frameSize: FRAME_SIZE_240
2025-01-15 14:30:50.456 I/VadWebRTCFragment:   - mode: VERY_AGGRESSIVE

================================================================================
📌 Recording Service Started
================================================================================
2025-01-15 14:30:50.567 I/RecordingService: 🎙️ Recording parameters:
2025-01-15 14:30:50.567 I/RecordingService:   - sampleRate: 8000 Hz
2025-01-15 14:30:50.567 I/RecordingService:   - frameSize: 240
2025-01-15 14:30:50.567 I/RecordingService:   - mode: VERY_AGGRESSIVE
2025-01-15 14:30:50.567 I/RecordingService:   - recordingMode: 'speech_only' (speechOnly=true)
2025-01-15 14:30:50.567 I/RecordingService: 📁 Output file: /storage/emulated/0/CrazyBunny/audio_2025-01-15_14-30-50.wav
2025-01-15 14:30:50.567 I/RecordingService: ✅ WAV writer opened successfully
2025-01-15 14:30:50.567 I/RecordingService: ✅ Voice recorder started

2025-01-15 14:30:51.000 D/RecordingService: ✅ SPEECH - Writing audio (size=480)
2025-01-15 14:30:51.050 D/RecordingService: ✅ SPEECH - Writing audio (size=480)
2025-01-15 14:30:51.100 D/RecordingService: 🔇 SILENCE - Skipping audio (size=480)
2025-01-15 14:30:51.150 D/RecordingService: 🔇 SILENCE - Skipping audio (size=480)

================================================================================
📌 Recording Service Stopped
================================================================================
2025-01-15 14:31:00.000 I/RecordingService: Voice recorder stopped
2025-01-15 14:31:00.001 I/RecordingService: WAV writer closed
2025-01-15 14:31:00.001 I/RecordingService: 📊 Final file size: 245 KB
2025-01-15 14:31:00.001 I/RecordingService: 📁 Final file path: /storage/emulated/0/CrazyBunny/audio_2025-01-15_14-30-50.wav
2025-01-15 14:31:00.001 I/RecordingService: Service stopped
--------------------------------------------------------------------------------
```

---

## 🔍 Что логируется?

### 1. Запуск приложения
- Время запуска
- Модель устройства
- Версия Android

### 2. Изменение настроек
- `🔘 Speech Only switch changed: true/false`
- `📝 Transcription Control checkbox changed: true/false`
- `🤖 AI Hints checkbox changed: true/false`

### 3. Начало записи
- Все параметры VAD (sampleRate, frameSize, mode)
- Режим записи (speech_only / full)
- Состояние всех галочек
- Путь к файлу записи

### 4. Процесс записи
- `✅ SPEECH - Writing audio` - когда обнаружена речь и пишется в файл
- `🔇 SILENCE - Skipping audio` - когда тишина и аудио пропускается (в Speech Only режиме)
- `📝 FULL MODE - Writing all audio` - когда пишется всё подряд (Full режим)

### 5. Окончание записи
- Размер финального файла
- Путь к финальному файлу

### 6. Распознавание речи (если включено)
- `✅ CALLBACK: onReadyForSpeech` - система готова слушать
- `✅ CALLBACK: onBeginningOfSpeech` - началась речь
- `✅ CALLBACK: onResults` - получен финальный результат с текстом
- `❌ CALLBACK: onError` - ошибка с кодом и описанием

### 7. Ошибки
- Все исключения с полным стектрейсом
- Критические ошибки с контекстом

---

## 📱 Как просмотреть логи на телефоне?

### Способ 1: Через файловый менеджер

1. Откройте **Файлы** (Files) или любой файловый менеджер
2. Перейдите в **Внутреннее хранилище** (Internal Storage)
3. Найдите папку **CrazyBunny**
4. Откройте файл `log_*.txt` любым текстовым редактором

### Способ 2: Через ADB (с компьютера)

```bash
# Скачать все логи на компьютер
adb pull /storage/emulated/0/CrazyBunny/ ./logs/

# Посмотреть последний лог
adb shell cat /storage/emulated/0/CrazyBunny/log_*.txt | tail -100
```

### Способ 3: Поделиться файлом

1. Откройте файл `log_*.txt` в файловом менеджере
2. Нажмите **Поделиться** (Share)
3. Отправьте через Telegram, WhatsApp, Email и т.д.

---

## 🔍 Диагностика проблем

### Проблема: "Speech Only не работает"

**Что проверить в логе:**

1. **Проверьте режим записи:**
   ```
   Найдите строку:
   I/RecordingService:   - recordingMode: 'speech_only' (speechOnly=true)

   Если там 'full' - галочка Speech Only была выключена!
   ```

2. **Проверьте детекцию речи:**
   ```
   Найдите строки:
   D/RecordingService: ✅ SPEECH - Writing audio
   D/RecordingService: 🔇 SILENCE - Skipping audio

   Если только SILENCE - VAD не слышит вашу речь (говорите громче или ближе)
   Если только SPEECH - VAD работает, но возможно слишком чувствительный
   ```

3. **Проверьте размер файла:**
   ```
   Найдите строку:
   I/RecordingService: 📊 Final file size: 245 KB

   Если 0 KB или очень мало - речь не была обнаружена
   ```

---

### Проблема: "Пилик-пилик каждые несколько секунд"

**Что проверить в логе:**

1. **Проверьте наличие SimpleSpeechRecognizer:**
   ```
   Найдите строки:
   I/SimpleSpeechRecognizer: Starting listening

   Если они ЕСТЬ - значит включена "Контроль транскрибции"!
   ```

2. **Проверьте ошибки распознавания:**
   ```
   Найдите строки:
   E/SimpleSpeechRecognizer: ❌ CALLBACK: onError - code=8, message=Распознаватель занят

   Код 8 (ERROR_RECOGNIZER_BUSY) = конфликт микрофона!
   ```

3. **Решение:**
   ```
   Найдите строку:
   I/VadWebRTCFragment:   - transcriptionControl: true

   Если true - ОТКЛЮЧИТЕ галочку "Контроль транскрибции"!
   ```

---

### Проблема: "Файл не создается"

**Что проверить в логе:**

1. **Проверьте путь к файлу:**
   ```
   Найдите строку:
   I/RecordingService: 📁 Output file: /storage/emulated/0/CrazyBunny/...

   Убедитесь что путь правильный
   ```

2. **Проверьте запуск рекордера:**
   ```
   Найдите строки:
   I/RecordingService: ✅ WAV writer opened successfully
   I/RecordingService: ✅ Voice recorder started

   Если их НЕТ - ошибка при запуске!
   ```

3. **Проверьте ошибки:**
   ```
   Найдите строки с E/ (Error):
   E/RecordingService: Error closing WAV writer

   Там будет описание ошибки
   ```

---

## 📊 Примеры анализа

### Пример 1: Успешная запись Speech Only

```
✅ Правильный лог:

I/VadWebRTCFragment:   - speechOnly: true
I/VadWebRTCFragment:   - transcriptionControl: false
I/RecordingService:   - recordingMode: 'speech_only'
D/RecordingService: ✅ SPEECH - Writing audio
D/RecordingService: ✅ SPEECH - Writing audio
D/RecordingService: 🔇 SILENCE - Skipping audio
I/RecordingService: 📊 Final file size: 245 KB

✅ Всё работает! Речь детектируется и пишется в файл.
```

---

### Пример 2: Конфликт микрофона

```
❌ Проблемный лог:

I/VadWebRTCFragment:   - speechOnly: true
I/VadWebRTCFragment:   - transcriptionControl: true  ← ❌ ОШИБКА!
I/SimpleSpeechRecognizer: Starting listening
I/RecordingService:   - recordingMode: 'speech_only'
E/SimpleSpeechRecognizer: ❌ CALLBACK: onError - code=8, message=Распознаватель занят
E/SimpleSpeechRecognizer: ❌ CALLBACK: onError - code=8, message=Распознаватель занят

❌ Проблема: Одновременно включены Speech Only + Transcription Control!
✅ Решение: Отключить "Контроль транскрибции"
```

---

### Пример 3: VAD не слышит речь

```
⚠️ Проблемный лог:

I/RecordingService:   - recordingMode: 'speech_only'
D/RecordingService: 🔇 SILENCE - Skipping audio
D/RecordingService: 🔇 SILENCE - Skipping audio
D/RecordingService: 🔇 SILENCE - Skipping audio
... (только SILENCE, нет SPEECH)
I/RecordingService: 📊 Final file size: 1 KB  ← Почти пустой файл

⚠️ Проблема: VAD не обнаруживает речь
✅ Решение:
   - Говорите громче
   - Подойдите ближе к микрофону
   - Уменьшите фоновый шум
   - Измените Mode с VERY_AGGRESSIVE на NORMAL
```

---

## 🎯 Краткая памятка

```
┌─────────────────────────────────────────────────────────┐
│  Где логи?                                             │
│  → /storage/emulated/0/CrazyBunny/log_*.txt           │
├─────────────────────────────────────────────────────────┤
│  Как открыть?                                          │
│  → Файлы → CrazyBunny → log_*.txt                     │
├─────────────────────────────────────────────────────────┤
│  Что искать при проблемах?                             │
│  → recordingMode: 'speech_only' или 'full'             │
│  → transcriptionControl: true или false                │
│  → ✅ SPEECH / 🔇 SILENCE                              │
│  → E/ (строки с ошибками)                              │
│  → Final file size: N KB                               │
└─────────────────────────────────────────────────────────┘
```

---

## 💡 Совет

**Создавайте новый лог для каждого теста:**

1. Закройте приложение полностью
2. Откройте снова (создастся новый log_*.txt)
3. Выполните тест
4. Закройте приложение
5. Откройте файл лога - там будет только этот тест!

Так проще анализировать конкретную проблему без лишней информации.

---

**Готово! Теперь все логи сохраняются в CrazyBunny! 📝🎉**
