# RecordYou

Умный Android-диктофон в дизайне **Material 3 Expressive** (Jetpack Compose) с двухрежимной ИИ-расшифровкой, литературной редактурой текста, конспектами и извлечением задач.

---

## Возможности

### Дизайн Material 3 Expressive
- **`MaterialExpressiveTheme` + `MotionScheme.expressive()`** — физика пружин (*Spatial* и *Effects*) и динамическая палитра Android 12+ (Material You).
- **Voice-reactive морфинг (`MaterialShapes` + `Morph`)** — кнопка/индикатор записи плавно меняет геометрическую форму (`Circle` ↔ `Cookie9Sided`) в такт громкости голоса.
- **Актуальные компоненты M3E (`material3:1.5.0`):**
  - `HorizontalFloatingToolbar` — парящая панель управления в студии записи.
  - `LinearWavyProgressIndicator` — волнистый интерактивный скраббер плеера с перемоткой и метками-закладками.
  - `SplitButtonLayout` — быстрый запуск ИИ-обработки и выбор движка из выпадающего меню.
  - `ButtonGroup` — фильтры библиотеки, переключение вкладок и стилей редактуры.
  - `LoadingIndicator` / `ContainedLoadingIndicator` — морфящиеся индикаторы во время обработки аудио.

### Запись и воспроизведение
- Запись в `MPEG-4 / AAC` (44.1 кГц, 128 кбит/с) с паузой/возобновлением.
- Живая скроллящаяся вейвформа и логарифмическая нормализация амплитуды.
- Закладки-таймкоды прямо во время записи или прослушивания.
- Плеер со сменой скорости (`1.0x`, `1.5x`, `2.0x`), перемоткой ±10 сек и переходом по клику на любую реплику или метку.
- Полнотекстовый поиск по названиям, тегам, резюме и тексту расшифровок, а также экспорт в **Markdown**.

### Грамотная ИИ-расшифровка (5 режимов работы)
1. **Google Gemini (Cloud API)**
   - Прямая мультимодальная передача аудио + структурированный JSON-вывод (таймкоды, спикеры, чистый текст, дословный текст, заголовок, TL;DR и список задач).
   - **Динамическая загрузка моделей** с вашего API-ключа (`GET /v1beta/models`) — автоматически подтягиваются все актуальные модели с поддержкой `generateContent` и сортируются от новейших к старым.
2. **Локально на телефоне (Офлайн, без интернета и серверов)**
   - Декодирование `.m4a` через `MediaExtractor` + `MediaCodec` в `16 кГц моно PCM` и распознавание чанками через системный `SpeechRecognizer.createOnDeviceSpeechRecognizer` (`EXTRA_AUDIO_SOURCE`, Android 13+).
   - Постобработка через **Gemini Nano** (ML Kit GenAI Prompt / AICore) с проверкой статуса и загрузкой модели, либо автоматический откат на встроенный локальный редактор (`LocalEditorialRefiner`).
3. **Локальные модели на ПК / сервере по Wi-Fi**
   - Поддержка **Faster-Whisper / Speaches** (`/v1/audio/transcriptions`) и **Whisper.cpp** (`/inference` с авто-упаковкой в WAV 16 кГц).
   - Редактура текста через локальную **Ollama** (`/api/chat` — например, `qwen2.5:7b`, `gemma3:4b`, `llama3.2`) + встроенная проверка доступности серверов.
4. **OpenAI / Совместимый API** — двухступенчатый пайплайн `Whisper` (`verbose_json`) + `LLM-редактор`.
5. **Демо-режим** — локальная симуляция с привязкой к длительности и закладкам для тестирования интерфейса без API-ключа.

### Настройки редактуры
- Три стиля обработки: **Грамотная редактура**, **Деловой протокол**, **Бережная правка**.
- Переключение между **«Грамотно»** (без слов-паразитов и с верной пунктуацией) и **«Дословно»**, плюс ручное редактирование реплик и спикеров.
- Разделение по спикерам, выбор языка (`Русский`, `English`, `Авто`) и опция авто-расшифровки сразу после остановки записи.

---

## Технологический стек

- **Язык:** Kotlin (встроенный Kotlin в AGP `9.3.3`)
- **UI:** Jetpack Compose (`compose-bom:2026.09.00`), Material 3 Expressive (`1.5.0`), `androidx.graphics:graphics-shapes:1.1.0`
- **Локальный ИИ:** `com.google.mlkit:genai-prompt:1.0.0-beta5` (Gemini Nano / AICore), Android `SpeechRecognizer` + `MediaCodec`
- **Сеть и сериализация:** OkHttp `4.12.0`, `kotlinx-serialization-json` `1.7.3`, Kotlin Coroutines
- **Минимальная версия Android:** API 26 (Android 8.0), `compileSdk = 37`, `targetSdk = 35`

---

## Структура проекта

```text
app/src/main/java/com/expressive/voicerecorder/
├── MainActivity.kt                     # Точка входа, edge-to-edge и анимация переходов
├── RecorderViewModel.kt                # Состояние экранов, ИИ-маршрутизация и диагностика
├── model/RecordingModels.kt            # Модели записей, сегментов, меток и настроек ИИ
├── audio/
│   ├── AudioRecorderController.kt      # Запись AAC, пауза/возобновление, RMS-уровень и метки
│   ├── AudioPlayerController.kt        # Плеер со сменой скорости и позиционным тикером
│   └── WaveformUtils.kt                # Логарифмическая нормализация и ресемплинг пиков
├── ai/
│   ├── AiTranscriptionService.kt       # Промпты и JSON-парсер структурированной расшифровки
│   ├── GeminiTranscriptionClient.kt    # Gemini Multimodal API + живой список моделей
│   ├── GeminiNanoRefiner.kt            # On-device Gemini Nano через ML Kit GenAI Prompt
│   ├── OnDeviceTranscriptionClient.kt  # MediaCodec -> PCM 16kHz + On-Device SpeechRecognizer
│   ├── LocalServerTranscriptionClient.kt # Faster-Whisper / Whisper.cpp + Ollama
│   ├── LocalEditorialRefiner.kt        # Офлайн-очистка слов-паразитов и пунктуации
│   ├── OpenAiTranscriptionClient.kt    # Whisper + Chat Completions
│   └── DemoTranscriptionClient.kt      # Автономная демо-симуляция
├── data/RecordingRepository.kt         # Локальное JSON-хранилище, настройки и экспорт в Markdown
└── ui/
    ├── theme/                          # MaterialExpressiveTheme и MorphPolygonShape
    ├── components/                     # VoiceReactiveMorphOrb, WavyAudioScrubber, вейвформы
    └── screens/                        # LibraryScreen, RecordingStudioScreen, DetailScreen, AiSettingsSheet
```

---

## Сборка и запуск

1. Клонируйте репозиторий в путь **без кириллицы** (рекомендация AGP для Windows).
2. Откройте проект в Android Studio с поддержкой **AGP 9.3+ / Gradle 9.5+ / SDK 37** или соберите из терминала:

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

3. Для использования **Google Gemini** откройте настройки ИИ в правом верхнем углу экрана, вставьте ключ из Google AI Studio и нажмите **«Проверить ключ и загрузить модели»**.
