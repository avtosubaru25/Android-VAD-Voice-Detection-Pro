# Тестирование WebSocket Транскрипции

## Проблема
В логах отсутствуют записи о WebSocket транскрипции, хотя:
- API ключ OpenAI установлен в build.gradle
- Checkbox "Transcription Control" включен
- Приложение использует Android Speech Recognition вместо WebSocket

## Диагностика

### 1. Проверьте новые логи после обновления
После внесенных изменений в коде должны появиться дополнительные логи:

**В VadWebRTCFragment:**
```
🔍 Transcription diagnosis:
  - checkboxTranscriptionControl.isChecked: true/false
  - BuildConfig.OPENAI_API_KEY.isNullOrBlank(): true/false  
  - API key length: XXX
  - enableRealtimeTranscription: true/false
```

**В RecordingService:**
```
🔍 Received parameters:
  - EXTRA_REALTIME_TRANSCRIPTION: true/false
  - BuildConfig.OPENAI_API_KEY available: true/false
```

### 2. Возможные причины проблемы

1. **API ключ не определяется правильно**
   - Проверьте, что ключ не пустой в логах
   - Убедитесь, что длина ключа > 0

2. **Checkbox не активен**
   - Убедитесь, что checkboxTranscriptionControl.isChecked = true

3. **Проблема сборки**
   - Пересоберите приложение после изменений в build.gradle

### 3. Ожидаемое поведение

При правильной работе должны появиться логи:
```
🌐 WebSocket manager initialized
🌐 WebSocket connected
📝 Real-time transcription: [текст]
```

### 4. Команды для тестирования

1. Пересоберите приложение:
```bash
./gradlew clean
./gradlew assembleDebug
```

2. Установите и запустите приложение

3. Включите "Transcription Control" checkbox

4. Начните запись и проверьте логи

## Следующие шаги

1. Соберите новые логи с детальной диагностикой
2. Проверьте значения всех параметров в логах
3. При необходимости исправьте найденные проблемы