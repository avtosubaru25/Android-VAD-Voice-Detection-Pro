# Тестирование StableSpeechRecognizer

## Что изменилось

Интегрирован обновленный `StableSpeechRecognizer` из файла `SimpleSpeechRecognizer.kt`, который активируется при включении галочки **"Transcription Control"**.

## Как тестировать

### 1. Установка приложения
```bash
adb install example/build/outputs/apk/debug/example-debug.apk
```

### 2. Тестирование с галочкой Transcription Control

1. **Запустите приложение**
2. **Включите галочку "Transcription Control"** ✅
3. **Нажмите кнопку записи** 🎤
4. **Должен открыться диалог "Real-time Transcription"**
5. **Говорите в микрофон** - должно появиться распознавание речи

### 3. Ожидаемое поведение

#### При включенной галочке "Transcription Control":
- Открывается диалог с real-time распознаванием
- Используется **StableSpeechRecognizer** с улучшенной стабильностью
- Показываются частичные результаты (серым цветом)
- Финальные результаты добавляются к тексту

#### При выключенной галочке:
- Работает обычная запись без real-time распознавания
- Используется стандартный WebSocket для транскрипции

### 4. Логи для отладки

Проверьте логи в Android Studio или через adb:
```bash
adb logcat | grep -E "(RealTimeTranscription|StableSpeech|SimpleSpeech)"
```

Ожидаемые логи:
```
D/RealTimeTranscriptionDialogFragment: Starting real-time recognition with Android Speech Recognition
D/RealTimeTranscriptionDialogFragment: Ready for speech
D/RealTimeTranscriptionDialogFragment: Beginning of speech
D/RealTimeTranscriptionDialogFragment: Partial: [частичный текст]
D/RealTimeTranscriptionDialogFragment: Final: [финальный текст]
```

### 5. Проверка ошибок

Если возникают ошибки:

1. **"Распознавание речи недоступно"**
   - Установите Google приложение
   - Проверьте Google Services

2. **"Микрофон используется другим приложением"**
   - Закройте другие голосовые приложения
   - Перезапустите приложение

3. **Нет разрешений**
   - Проверьте разрешения на микрофон в настройках Android

### 6. Сравнение качества

Протестируйте оба режима:

**С галочкой "Transcription Control":**
- Real-time распознавание через Android Speech Recognition
- Быстрые частичные результаты
- Работает офлайн (если поддерживается устройством)

**Без галочки:**
- WebSocket транскрипция через сервер
- Более точное распознавание
- Требует интернет-соединение

## Файлы изменений

- `RealTimeTranscriptionDialogFragment.kt` - интегрирован StableSpeechRecognizer
- `SimpleSpeechRecognizer.kt` - содержит обновленный класс StableSpeechRecognizer
- `VadWebRTCFragment.kt` - логика выбора режима по галочке

## Следующие шаги

1. Протестировать качество распознавания
2. Сравнить стабильность с предыдущей версией
3. Проверить работу на разных устройствах
4. Оптимизировать параметры распознавания при необходимости