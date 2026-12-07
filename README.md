# RecordYou

**[Русский](#русский)** · **[English](#english)**

---

<a id="русский"></a>
## 🇷🇺 Русский

Умный Android-диктофон в дизайне **Material 3 Expressive** (Jetpack Compose) с грамотной ИИ-расшифровкой, литературной редактурой текста, конспектами и извлечением задач.

### Возможности

#### Дизайн Material 3 Expressive
- **`MaterialExpressiveTheme` + `MotionScheme.expressive()`** — физика пружин (*Spatial* и *Effects*) и динамическая палитра Android 12+ (Material You).
- **Адаптивная иконка Material 3 Expressive (`adaptive-icon` + `monochrome`)** — палитра в стиле студии записи + поддержка динамических тематических иконок Material You (Android 13+).
- **Voice-reactive морфинг (`MaterialShapes` + `Morph`)** — кнопка/индикатор записи плавно меняет геометрическую форму (`Circle` ↔ `Cookie9Sided`) в такт громкости голоса.
- **Актуальные компоненты M3E (`material3:1.5.0`):**
  - `HorizontalFloatingToolbar` — парящая панель управления в студии записи.
  - `LinearWavyProgressIndicator` — волнистый интерактивный скраббер плеера с перемоткой и метками-закладками.
  - `SplitButtonLayout` — быстрый запуск ИИ-обработки и выбор движка из выпадающего меню.
  - `ButtonGroup` — фильтры библиотеки, переключение вкладок и стилей редактуры.
  - `LoadingIndicator` / `ContainedLoadingIndicator` — морфящиеся индикаторы во время обработки аудио.

#### Запись и воспроизведение
- **Плитка быстрых настроек (Quick Settings Tile)** — старт новой записи в одно касание из шторки Android (`RecordQuickTileService`).
- **Настраиваемое качество записи AAC:** **Компакт (64 кбит/с, 24 кГц)**, **Стандарт (128 кбит/с, 44.1 кГц)** и **Высокое (256 кбит/с, 48 кГц)** с паузой и возобновлением.
- Живая скроллящаяся вейвформа и логарифмическая нормализация амплитуды.
- **Обрезка аудио (`AudioTrimmer`)** — обрезка без перекодирования (`MediaExtractor` + `MediaMuxer`) прямо с экрана записи со сдвигом таймкодов закладок и реплик.
- Закладки-таймкоды во время записи или прослушивания.
- Плеер со сменой скорости (`1.0x`, `1.5x`, `2.0x`), перемоткой ±10 сек, режимом **«Без пауз»** (`skipSilence`) и переходом по клику на любую реплику или метку.
- Экспорт и отправка через `FileProvider`: **Markdown**, субтитры **`.srt`** и оригинальный **аудиофайл `.m4a`**.

#### Грамотная ИИ-расшифровка
1. **Google Gemini**
   - Прямая мультимодальная передача аудио + структурированный JSON-вывод (таймкоды, спикеры, чистый текст, дословный текст, заголовок, TL;DR и интерактивный чеклист задач).
   - **Динамическая загрузка моделей** с вашего API-ключа (`GET /v1beta/models`) с рекомендациями для лучших моделей (`gemini-2.5-flash`, `gemini-2.5-flash-lite`, `gemini-2.5-pro`, `gemini-2.0-flash`) и автоматическим резервом при `429`/`503`.
2. **DeepSeek API**
   - Поддержка `deepseek-chat` (V3) и `deepseek-reasoner` (R1) с живой загрузкой списка через `GET /models`, отдельным ключом и структурированной редактурой/конспектом.
3. **Локальный ИИ (полностью офлайн, ~2.75 ГБ)**
   - Связка **`Whisper large-v3-turbo` (`q5_0`)** + **`Qwen3-4B` (`Q4_K_S`)** через `com.llamatik:core` (`whisper.cpp` + `llama.cpp`, `arm64-v8a`).
   - Загрузка открытых весов в 1 клик внутри приложения без регистрации, токенов и региональных ограничений (поддержка докачки и резервного зеркала).
- Интерактивный **Q&A по записи** с быстрыми пресетами (ключевые выводы, пост для Telegram, перевод на English).

#### Настройки редактуры
- Три стиля обработки: **Грамотная редактура**, **Деловой протокол**, **Бережная правка**.
- Переключение между **«Грамотно»** (без слов-паразитов и с верной пунктуацией) и **«Дословно»**, плюс ручное редактирование реплик и спикеров.
- Разделение по спикерам, выбор языка (`Авто`, `Русский`, `English`) и опция авто-расшифровки сразу после остановки записи.

### Технологический стек
- **Язык:** Kotlin (встроенный Kotlin в AGP `9.3.3`)
- **UI:** Jetpack Compose (`compose-bom:2026.09.00`), Material 3 Expressive (`1.5.0`), `androidx.graphics:graphics-shapes:1.1.0`
- **Сеть и сериализация:** OkHttp `4.12.0`, `kotlinx-serialization-json` `1.7.3`, Kotlin Coroutines
- **Локальный ИИ (on-device):** `com.llamatik:core:2.6.0` (`whisper.cpp` + `llama.cpp`, ARM64)
- **Минимальная версия Android:** API 26 (Android 8.0), `compileSdk = 37`, `targetSdk = 35`

### Сборка и запуск
1. Клонируйте репозиторий в путь **без кириллицы** (рекомендация AGP для Windows).
2. Соберите, прогоните unit-тесты и установите release-сборку (с R8-минификацией) или debug-сборку:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

<a id="english"></a>
## 🇬🇧 English

A smart Android voice recorder built in **Material 3 Expressive** (Jetpack Compose) featuring AI audio transcription, editorial text cleanup, concise summaries, and interactive action items.

### Features

#### Material 3 Expressive Design
- **`MaterialExpressiveTheme` + `MotionScheme.expressive()`** — expressive spring physics (*Spatial* & *Effects*) and Android 12+ dynamic color (Material You).
- **Material 3 Expressive Adaptive Icon (`adaptive-icon` + `monochrome`)** — studio-matched color palette plus dynamic Material You themed icon support (Android 13+).
- **Voice-reactive morphing (`MaterialShapes` + `Morph`)** — smoothly morphs the record indicator between `Circle` and `Cookie9Sided` in response to live voice amplitude.
- **Latest M3E components (`material3:1.5.0`):**
  - `HorizontalFloatingToolbar` — floating control bar in the recording studio.
  - `LinearWavyProgressIndicator` — interactive wavy scrubber with bookmark indicators and seeking.
  - `SplitButtonLayout` — one-tap AI processing with quick provider switching.
  - `ButtonGroup` — library filters, transcript view switcher, and editorial style toggles.
  - `LoadingIndicator` / `ContainedLoadingIndicator` — morphing indicators during AI transcription.

#### Recording & Playback
- **Quick Settings Tile** — launch instant recording directly from the Android notification shade (`RecordQuickTileService`).
- **Configurable AAC Recording Quality:** **Compact (64 kbps, 24 kHz)**, **Standard (128 kbps, 44.1 kHz)**, and **High (256 kbps, 48 kHz)** with pause & resume.
- Live scrolling waveform with logarithmic amplitude normalization.
- **Lossless Audio Trimming (`AudioTrimmer`)** — trims recordings via `MediaExtractor` + `MediaMuxer` right from the detail screen, automatically shifting bookmark and segment timestamps.
- Timestamped bookmarks created during recording or playback.
- Player with speed control (`1.0x`, `1.5x`, `2.0x`), ±10s seek, **Skip Silence** (`skipSilence`), and tap-to-seek on any segment or bookmark.
- **Export & Share via `FileProvider`:** **Markdown**, **`.srt` subtitles**, and original **`.m4a` audio**.

#### Smart AI Transcription
1. **Google Gemini**
   - Direct multimodal audio upload + structured JSON output (timestamps, speakers, clean editorial text, verbatim text, smart title, summary, and interactive action-item checklist).
   - **Dynamic model discovery** from your API key (`GET /v1beta/models`) with curated recommendations (`gemini-2.5-flash`, `gemini-2.5-flash-lite`, `gemini-2.5-pro`, `gemini-2.0-flash`) and automatic fallback on `429`/`503`.
2. **DeepSeek API**
   - Supports `deepseek-chat` (V3) and `deepseek-reasoner` (R1) with live model fetching via `GET /models`, separate API key, and structured editing/summarization.
3. **Local AI (100% Offline, ~2.75 GiB)**
   - **`Whisper large-v3-turbo` (`q5_0`)** + **`Qwen3-4B` (`Q4_K_S`)** powered on-device by `com.llamatik:core` (`whisper.cpp` + `llama.cpp`, `arm64-v8a`).
   - One-click in-app download from open, un-gated repositories (no login tokens or geo-restrictions, with resumable HTTP Range support and mirror fallback).
- Interactive **Transcript Q&A** with quick presets (key takeaways, Telegram post, translate to English).

#### Editorial Settings
- Three refinement styles: **Clean Editorial**, **Business Minutes**, and **Faithful Proofread**.
- Switch between **Clean** (filler-free, punctuated) and **Raw** modes, plus inline editing for transcript text and speaker labels.
- Speaker diarization, language selection (`Auto`, `Russian`, `English`), and optional auto-transcribe right after stopping a recording.

### Tech Stack
- **Language:** Kotlin (built-in AGP `9.3.3` Kotlin support)
- **UI:** Jetpack Compose (`compose-bom:2026.09.00`), Material 3 Expressive (`1.5.0`), `androidx.graphics:graphics-shapes:1.1.0`
- **Networking & Serialization:** OkHttp `4.12.0`, `kotlinx-serialization-json` `1.7.3`, Kotlin Coroutines
- **On-device AI:** `com.llamatik:core:2.6.0` (`whisper.cpp` + `llama.cpp`, ARM64)
- **Android SDK:** `minSdk = 26` (Android 8.0), `compileSdk = 37`, `targetSdk = 35`

### Build & Run
1. Clone the repository to an ASCII-only path (AGP recommendation on Windows).
2. Run unit tests and build the R8-minified release APK or debug APK:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```
