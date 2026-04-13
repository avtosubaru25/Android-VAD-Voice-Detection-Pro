# 📝 Логирование - Быстрый старт

## ✅ Что добавлено?

Приложение теперь **автоматически записывает детальные логи** в текстовые файлы в папке **CrazyBunny**.

---

## 🚀 Как использовать?

### 1. Просто используйте приложение!

Логирование работает **автоматически**:
- При запуске приложения создается файл `log_YYYY-MM-DD_HH-MM-SS.txt`
- Все действия записываются в этот файл
- Файл сохраняется в `/storage/emulated/0/CrazyBunny/`

### 2. Найдите файл с логами

**На телефоне:**
1. Откройте приложение **Файлы** (Files)
2. Перейдите в **Внутреннее хранилище**
3. Откройте папку **CrazyBunny**
4. Найдите файл `log_2025-01-15_14-30-45.txt` (с текущей датой/временем)

**Через ADB:**
```bash
adb pull /storage/emulated/0/CrazyBunny/ ./logs/
```

### 3. Откройте файл

Просто откройте `.txt` файл в любом текстовом редакторе:
- Блокнот (на телефоне)
- Notepad++ (на ПК)
- VS Code (на ПК)
- Или просто отправьте файл через Telegram/WhatsApp

---

## 📊 Что логируется?

### ✅ Запуск приложения
```
📋 CrazyBunny Application Log
Started: 2025-01-15 14:30:45.123
Device: Xiaomi Redmi Note 9
Android: 11 (API 30)
```

### ✅ Изменение настроек
```
I/VadWebRTCFragment: 🔘 Speech Only switch changed: true
I/VadWebRTCFragment: 📝 Transcription Control checkbox changed: false
I/VadWebRTCFragment: 🤖 AI Hints checkbox changed: false
```

### ✅ Начало записи
```
================================================================================
📌 Recording Started
================================================================================
I/VadWebRTCFragment: 🚀 Starting recording
I/VadWebRTCFragment:   - speechOnly: true
I/VadWebRTCFragment:   - transcriptionControl: false
I/VadWebRTCFragment:   - aiHints: false
I/VadWebRTCFragment:   - sampleRate: SAMPLE_RATE_8K
I/VadWebRTCFragment:   - frameSize: FRAME_SIZE_240
I/VadWebRTCFragment:   - mode: VERY_AGGRESSIVE
```

### ✅ Процесс записи
```
D/RecordingService: ✅ SPEECH - Writing audio (size=480)
D/RecordingService: 🔇 SILENCE - Skipping audio (size=480)
```

### ✅ Распознавание речи (если включено)
```
================================================================================
📌 Speech Recognition Started
================================================================================
I/SimpleSpeechRecognizer: ✅ CALLBACK: onReadyForSpeech called
I/SimpleSpeechRecognizer: ✅ CALLBACK: onBeginningOfSpeech called
I/SimpleSpeechRecognizer: ✅ CALLBACK: onResults - count=1, text=привет
E/SimpleSpeechRecognizer: ❌ CALLBACK: onError - code=8, message=Распознаватель занят
```

### ✅ Окончание записи
```
================================================================================
📌 Recording Service Stopped
================================================================================
I/RecordingService: 📊 Final file size: 245 KB
I/RecordingService: 📁 Final file path: /storage/emulated/0/CrazyBunny/audio_2025-01-15_14-30-50.wav
```

---

## 🔍 Быстрая диагностика

### Проблема: "Speech Only не работает"

**Откройте лог и найдите:**
```bash
# 1. Проверьте режим:
I/RecordingService:   - recordingMode: 'speech_only'
                                       ^^^^^^^^^^^^^ должно быть 'speech_only'!

# 2. Проверьте детекцию:
D/RecordingService: ✅ SPEECH - Writing audio
D/RecordingService: 🔇 SILENCE - Skipping audio
                    ^^^^^^^^^^^ если только SILENCE = VAD не слышит речь!

# 3. Проверьте размер файла:
I/RecordingService: 📊 Final file size: 245 KB
                                        ^^^^^^ если 0 или мало = нет речи!
```

---

### Проблема: "Пилик-пилик каждые несколько секунд"

**Откройте лог и найдите:**
```bash
# 1. Проверьте галочки:
I/VadWebRTCFragment:   - transcriptionControl: true
                                                ^^^^ ОШИБКА! Должно быть false!

# 2. Проверьте ошибки:
E/SimpleSpeechRecognizer: ❌ CALLBACK: onError - code=8
                                                  ^^^^^^ код 8 = микрофон занят!
```

**Решение:** Отключите галочку "Контроль транскрибции"!

---

### Проблема: "Файл не создается или пустой"

**Откройте лог и найдите:**
```bash
# 1. Проверьте создание файла:
I/RecordingService: 📁 Output file: /storage/emulated/0/CrazyBunny/audio_*.wav
                    ^^^^^^^^^^^ путь к файлу

# 2. Проверьте запуск:
I/RecordingService: ✅ WAV writer opened successfully
I/RecordingService: ✅ Voice recorder started
                    ^^^^^^^^^^^ если НЕТ = ошибка запуска!

# 3. Проверьте ошибки:
E/RecordingService: Error closing WAV writer
                    ^^^^^^ описание ошибки
```

---

## 📝 Подробная документация

Полная документация в файле: **LOG_FILES_GUIDE.md**

Там описано:
- Формат файлов логов
- Все типы сообщений
- Детальная диагностика всех проблем
- Примеры анализа логов

---

## 🎯 Итог

**Теперь у вас есть:**
1. ✅ Автоматическое логирование всех действий
2. ✅ Файлы логов в папке CrazyBunny
3. ✅ Детальная информация для диагностики
4. ✅ Удобный просмотр без ADB

**Просто:**
1. Воспроизведите проблему
2. Закройте приложение
3. Откройте файл `log_*.txt`
4. Найдите нужную информацию

**Готово! 🎉**
