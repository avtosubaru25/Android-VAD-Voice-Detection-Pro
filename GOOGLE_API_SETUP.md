# Настройка Google Cloud Speech-to-Text API

## 📋 Обзор

Приложение использует **Google Cloud Speech-to-Text API** для распознавания речи в реальном времени в двух режимах:
- **Контроль транскрибции** - распознавание речи во время записи (каждые 3 секунды)
- **AI подсказки** - распознавание всей записи после завершения

## 🔑 Получение API ключа

### Шаг 1: Создайте проект в Google Cloud

1. Перейдите на [Google Cloud Console](https://console.cloud.google.com/)
2. Создайте новый проект или выберите существующий
3. В меню слева выберите **APIs & Services** → **Library**
4. Найдите **Cloud Speech-to-Text API**
5. Нажмите **Enable** (Включить)

### Шаг 2: Создайте API ключ

1. В меню слева выберите **APIs & Services** → **Credentials**
2. Нажмите **Create Credentials** → **API key**
3. Скопируйте созданный ключ
4. (Рекомендуется) Нажмите **Restrict Key** и ограничьте использование только Speech-to-Text API

### Шаг 3: Настройте биллинг

⚠️ **Важно**: Google Cloud Speech-to-Text - платный сервис, но есть бесплатный лимит:
- **60 минут** в месяц БЕСПЛАТНО
- После этого: $0.006 за 15 секунд аудио (~$0.024 за минуту)

Настройте платежный аккаунт:
1. В Google Cloud Console перейдите в **Billing**
2. Добавьте платежный метод (карта)
3. Включите биллинг для проекта

## 🛠️ Настройка приложения

### Вариант 1: Через gradle.properties (Рекомендуется)

1. Откройте файл `gradle.properties` в корне проекта
2. Добавьте строку:
   ```properties
   GOOGLE_SPEECH_API_KEY=ВАШ_КЛЮЧ_ЗДЕСЬ
   ```
3. Пересоберите проект

### Вариант 2: Через local.properties

1. Откройте `local.properties` (или создайте его в корне проекта)
2. Добавьте:
   ```properties
   googleSpeechApiKey=ВАШ_КЛЮЧ_ЗДЕСЬ
   ```
3. Обновите `build.gradle` чтобы читать этот ключ:
   ```gradle
   android {
       ...
       defaultConfig {
           ...
           buildConfigField "String", "GOOGLE_SPEECH_API_KEY", "\"${project.findProperty('googleSpeechApiKey') ?: ''}\""
       }
   }
   ```

### Вариант 3: Через BuildConfig (уже настроено)

Приложение автоматически ищет `GOOGLE_SPEECH_API_KEY` в BuildConfig.

## ✅ Проверка настройки

1. Запустите приложение
2. Включите "Контроль транскрибции" или "AI подсказки"
3. Начните запись
4. Если ключ не найден, вы увидите сообщение:
   ```
   ⚠️ Google Speech API ключ не найден

   Добавьте GOOGLE_SPEECH_API_KEY в gradle.properties
   ```

## 🔍 Мониторинг использования

Проверьте использование API:
1. Откройте [Google Cloud Console](https://console.cloud.google.com/)
2. Перейдите в **APIs & Services** → **Dashboard**
3. Выберите **Cloud Speech-to-Text API**
4. Посмотрите график запросов и ошибок

## 💰 Контроль расходов

### Установите лимит расходов:

1. Перейдите в **Billing** → **Budgets & alerts**
2. Создайте бюджет (например, $5/месяц)
3. Настройте уведомления на email

### Примерные расходы:

- **Контроль транскрибции**: ~0.024$ за минуту записи (отправляется каждые 3 сек)
- **AI подсказки**: ~0.024$ за минуту записи (отправляется 1 раз)
- **Бесплатный лимит**: 60 минут/месяц

**Пример**:
- 10 записей по 5 минут = 50 минут
- В рамках бесплатного лимита = $0
- Если превысить: 10 минут × $0.024 = $0.24

## 🔒 Безопасность

### ⚠️ НЕ КОММИТЬТЕ API КЛЮЧ В GIT!

Добавьте в `.gitignore`:
```
gradle.properties
local.properties
```

### Ограничьте использование ключа:

1. В Google Cloud Console → **Credentials**
2. Выберите ваш API ключ
3. **Application restrictions** → **Android apps**
4. Добавьте package name: `com.konovalov.vad.example`
5. Добавьте SHA-1 fingerprint вашего keystore
6. **API restrictions** → **Restrict key**
7. Выберите только **Cloud Speech-to-Text API**

## 📚 Дополнительная информация

- [Официальная документация](https://cloud.google.com/speech-to-text/docs)
- [Цены](https://cloud.google.com/speech-to-text/pricing)
- [Лимиты и квоты](https://cloud.google.com/speech-to-text/quotas)

## 🐛 Troubleshooting

### Ошибка: "API key not found"
- Проверьте, что добавили ключ в `gradle.properties`
- Пересоберите проект (Build → Clean Project → Rebuild Project)

### Ошибка: "API not enabled"
- Убедитесь, что включили Speech-to-Text API в Google Cloud Console

### Ошибка: "Quota exceeded"
- Проверьте лимиты в Google Cloud Console
- Убедитесь, что настроен биллинг

### Ошибка: "Permission denied"
- Проверьте ограничения API ключа
- Убедитесь, что ключ не ограничен по IP/доменам

### Пустая транскрипция
- Убедитесь, что в записи есть речь
- Проверьте качество записи
- Попробуйте говорить громче и четче
