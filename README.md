# 🎙️ Android Voice Activity Detection (VAD) Pro

![Android](https://img.shields.io/badge/Platform-Android%2021+-green?style=for-the-badge&logo=android)
![VAD](https://img.shields.io/badge/Models-WebRTC_|_Silero_|_YamNet-red?style=for-the-badge)
![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)
![Telegram](https://img.shields.io/badge/Join-Telegram-blue?style=for-the-badge&logo=telegram)

> **👑 Элитная библиотека детекции голоса (VAD) для Android.**  
> Интеллектуальный анализ аудио в реальном времени с поддержкой трех передовых моделей. Полностью автономная работа без интернета.

---

## 📢 Наш канал в Telegram
Следите за обновлениями и новыми версиями здесь:  
👉 **[@alligatorCCCP](https://t.me/alligatorCCCP)**

---

## ☕ Поддержать проект
Если этот софт сэкономил ваше время или заработал вам денег, буду благодарен за "чашечку кофе":  

**TON Wallet:**  
`UQA7lZoftylpJmdMt_FQp9g6Go-DV1Fsn64nyxy8yojHLMDn`  

---

## 💎 Особенности библиотеки
Библиотека разработана для обработки аудио в реальном времени и идентификации присутствия человеческой речи даже в условиях сильного шума.

### 🚀 Тройная мощь (3 модели):
1.  **⚡ WebRTC VAD:** Основана на GMM. Максимальная скорость, минимальный вес (158 КБ). Идеальна для простых сценариев.
2.  **🧠 Silero VAD:** Enterprise-grade решение на базе DNN (ONNX Runtime). Точность мирового уровня.
3.  **🌊 YamNet VAD:** Мощная нейросеть от Google (Tensorflow Lite). Распознает 521 класс звуков (голос, музыка, животные и др.).

---

## 🛠 Технологический стек
- **Core:** Java / Kotlin
- **DL Engines:** ONNX Runtime Mobile, Tensorflow Lite
- **Algorithms:** GMM, DNN, Mobilenet_v1
- **Real-time:** Обработка чанков 16-bit Mono PCM

---

## 🏁 Быстрый старт (Gradle)

1. Добавьте JitPack в ваш корневой `build.gradle`:
```groovy
allprojects {
   repositories {
     maven { url 'https://jitpack.io' }
   }
}
```

2. Добавьте нужную модель:
```groovy
// Silero (Рекомендуется по точности)
implementation 'com.github.gkonovalov.android-vad:silero:2.0.10'
```

---

## 🔥 Другие проекты экосистемы
| Проект | Описание | Ссылка |
| :--- | :--- | :--- |
| **🛸 Blockchain Server** | Мониторинг Ethereum в реальном времени | [View](https://github.com/avtosubaru25/blockchain_full_token_server) |
| **💎 LomMaster** | Расчет прибыли для ювелиров | [View](https://github.com/avtosubaru25/LomMaster-Profit-Calc) |
| **🐝 VidBee** | Платформа для работы с видео | [View](https://github.com/avtosubaru25/VidBee) |

---

## 👨‍💻 Разработчик
**🔥 AI AGENT & Speech Engineering Expert 🔥**  
GitHub: [avtosubaru25](https://github.com/avtosubaru25)  
Telegram: [@alligatorCCCP](https://t.me/alligatorCCCP)  

---
## 🆘 Support
Если возникли технические вопросы, пишите в канал: [@alligatorCCCP](https://t.me/alligatorCCCP)

---
*Сделано с ❤️ для Android разработчиков.*