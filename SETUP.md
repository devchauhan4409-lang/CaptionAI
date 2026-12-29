# CaptionAI — Setup & Build Guide

CaptionAI is a native Android application built with **Kotlin**, **Jetpack Compose**, **Material 3**, **AndroidX Media3**, and **whisper.cpp (v1.9.6)** via **Android NDK / JNI**. It transcribes speech (Hindi, English, and mixed Hindi-English) completely on-device, lets users edit and style captions, and exports MP4 videos with subtitles permanently burned into frames while preserving original audio and aspect ratio.

---

## 1. Prerequisites & Verified Environment

| Component | Version Used |
| --- | --- |
| JDK | OpenJDK 21 |
| Android Gradle Plugin | `8.13.2` |
| Gradle Wrapper | `8.13` |
| Kotlin | `2.4.0` (with Compose & Serialization plugins) |
| Compile / Target SDK | `36` |
| Minimum SDK | `26` (Android 8.0) |
| Android NDK | `28.2.13676358` |
| CMake | `3.31.6` |
| `whisper.cpp` | `v1.9.6` (`00c1630c14fc8fc187aa4c5ae3975d81ac2e6517`) |
| Jetpack Compose BOM | `2026.05.01` (`material3:1.4.0`, `material-icons-extended:1.7.8`) |
| AndroidX Media3 | `1.11.2` (`exoplayer`, `ui`, `effect`, `transformer`, `common`) |
| Navigation Compose | `2.9.8` |
| Lifecycle | `2.10.0` |
| DataStore Preferences | `1.2.1` |
| Core KTX | `1.18.0` |
| Activity Compose | `1.12.4` |
| Kotlinx Coroutines | `1.11.0` |
| Kotlinx Serialization JSON | `1.11.0` |

> **Compatibility Note:** `androidx.core:core-ktx:1.20.0` requires `compileSdk 37` and AGP `9.1.0+`, so CaptionAI intentionally pins `core-ktx:1.18.0` and `compose-bom:2026.05.01` to match `platforms;android-36` and AGP `8.13.2`.

---

## 2. Environment Setup Steps

### A. Install Android NDK & CMake

```bash
yes | sdkmanager "ndk;28.2.13676358" "cmake;3.31.6"
```

Verify installation:
```bash
ls "$ANDROID_HOME/ndk/28.2.13676358" "$ANDROID_HOME/cmake/3.31.6"
```

### B. Clone `whisper.cpp` Source (v1.9.6)

```bash
mkdir -p third_party
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git third_party/whisper.cpp
```

### C. Configure `local.properties`

Create `local.properties` at the repository root pointing to your Android SDK:

```properties
sdk.dir=/opt/android-sdk
```

---

## 3. Build & Test Commands

### Build Debug APK

```bash
./gradlew :app:assembleDebug
```

Output APK location:
```
app/build/outputs/apk/debug/app-debug.apk
```

Both `arm64-v8a` (modern 64-bit Android phones) and `x86_64` (Android emulators) native libraries (`libcaptionai_whisper.so`, `libggml*.so`) are compiled with `-O3` and 16 KB ELF page-size alignment (`-Wl,-z,max-page-size=16384`).

### Run Unit Tests

```bash
./gradlew :app:testDebugUnitTest
```

### Install on a Connected Android Device (API 26+)

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## 4. Whisper Multilingual Models (On-Demand Download)

No model weights are bundled in the APK to keep downloads small. Models are downloaded once from the official `ggerganov/whisper.cpp` Hugging Face repository and stored locally in app-private storage (`filesDir/models/`), excluded from cloud backups.

All models are strictly **multilingual** (never English-only `.en`):

| Model ID | File | Exact Size | Recommended RAM | Hindi Quality |
| --- | --- | --- | --- | --- |
| `tiny` | `ggml-tiny.bin` | 74 MB | 4 GB+ | Basic |
| `base-q5_1` | `ggml-base-q5_1.bin` | 57 MB | 4 GB+ | Fair |
| `base` | `ggml-base.bin` | 141 MB | 6 GB+ | Good |
| `small-q5_1` *(default)* | `ggml-small-q5_1.bin` | 182 MB | 8 GB+ | Great |
| `small` | `ggml-small.bin` | 465 MB | 8 GB+ | Best |

---

## 5. Architecture Overview

- **`app/src/main/cpp/`**
  - `CMakeLists.txt`: Builds `whisper.cpp` v1.9.6 + `ggml` CPU backend (`GGML_OPENMP=OFF`) into `libcaptionai_whisper.so`.
  - `whisper_jni.cpp`: Crash-safe JNI bridge exposing context init/free, `abort_callback` cancellation, `progress_callback` updates, language detection, and raw UTF-8 `byte[]` segment/token output (preventing Modified UTF-8 crashes on Devanagari characters).
- **`engine/media/`**
  - `VideoMetadataReader.kt`: Reads duration, resolution, rotation, MIME type, and generates a downscaled thumbnail.
  - `AudioExtractor.kt`: Low-memory streaming `MediaExtractor` + `MediaCodec` decoder writing 16 kHz mono float32 PCM directly to disk.
  - `SubtitleCanvasRenderer.kt`: Shared WYSIWYG Canvas renderer (used by **both** live Editor preview and Media3 Transformer export) with Devanagari shaping via `StaticLayout`, outlines, shadows, rounded pills, Viral active-word pop, and Karaoke word-by-word fill.
  - `SubtitleBitmapOverlay.kt`: Dynamic cached Media3 `BitmapOverlay` burning timed subtitles into every exported frame.
  - `VideoExporter.kt`: Media3 `Transformer` + `OverlayEffect` pipeline exporting H.264/AAC MP4 to `Movies/CaptionAI` with progress polling, cancellation, storage checks, and `ACTION_SEND` sharing.
- **`engine/whisper/`**
  - `WhisperBridge.kt`: Lifecycle-safe Kotlin JNI wrapper (`Closeable`).
  - `TranscriptionEngine.kt`: Runs 45-second chunked inference (~2.9 MB float buffer per chunk) with smooth progress, language locking on auto-detect, and prompt cancellation.
- **`data/`**
  - `ProjectRepository.kt`: Atomic temp-file-and-rename JSON persistence in `filesDir/projects/` with interrupted-job recovery on restart.
  - `SettingsRepository.kt`: DataStore Preferences (default model, language, CPU threads).
  - `ModelManager.kt`: Resumable HTTPS model downloader with disk-space validation and atomic rename.
- **`ui/`**
  - `HomeScreen`, `UploadScreen`, `ProcessingScreen`, `EditorScreen` (with `TimelineBar`, `PresetPickerPanel`, `StyleCustomizerPanel`), `ExportScreen`, and `SettingsScreen`.

---

## 6. Privacy Guarantees

- No user login or account required.
- No analytics, ads, or tracking SDKs.
- Videos and audio tracks are **never** uploaded to any server.
- Network access (`INTERNET`) is used exclusively for optional on-demand Whisper model downloads from Hugging Face.
- After a model is downloaded, CaptionAI works fully offline.

---

## 7. Verification Status

### Tested & Passing in This Environment
- **Debug APK Build (`./gradlew :app:assembleDebug`)**: Passed (`app/build/outputs/apk/debug/app-debug.apk`, 30 MB).
- **Native Libraries & 16 KB ELF Page Alignment**: `libcaptionai_whisper.so`, `libggml.so`, `libggml-base.so`, `libggml-cpu.so`, and `libc++_shared.so` built cleanly for both `arm64-v8a` and `x86_64`. `llvm-readelf` confirmed `0x4000` (16 KB) `LOAD` alignment on `libcaptionai_whisper.so` and `libggml-cpu.so`.
- **JVM Unit Tests (`./gradlew :app:testDebugUnitTest`)**: 9/9 passed (Devanagari UTF-8 split-byte token merging, Hinglish token grouping, segment split/merge/add/update/delete, timing clamp, active segment/word lookup, SRT formatting, all 5 presets, Project JSON crash-recovery round-trip, and multilingual-only model catalog validation).
- **Real `whisper.cpp v1.9.6` + `ggml-small-q5_1.bin` Transcription Tests (Linux host CLI)**:
  - **English (`jfk.wav`, auto-detect)**: Verbatim accurate (`00:00:00.000 --> 00:00:11.000`).
  - **Hindi sentence (`hindi_test.wav`, gTTS)**: Accurate Devanagari output with minor quantized-model phonetic drift; `-l hi` + Hindi prompt improved `वीडियो` / `हिंदी` spelling.
  - **Hindi human pronunciation (`mahadevi.wav`, Wikimedia Commons)**: Properly transcribed as `Mahadevi Verma` (Latin script under auto-detect — manual Hindi mode lets users target Devanagari).
  - **Hinglish (`hinglish_test.wav`, gTTS)**: Legible Devanagari output with accurate timing (`00:00:00.000 --> 00:00:08.000`).
  - **True EN→HI code-switch (`code_switch.wav`, gTTS)**: Split cleanly at the exact language switch (`04.860s`) with English in Latin script and Hindi in Devanagari under both `auto` and Hinglish modes.

### Not Yet Runtime-Tested (Requires Android Device / KVM Emulator)
This remote Linux VM has no `/dev/kvm` or attached Android device, so the following on-device flows must be verified on an Android phone (8 GB RAM recommended, API 26+):
- Photo Picker / SAF URI selection and persistence across app restarts.
- `MediaExtractor` + `MediaCodec` audio extraction on device MP4/MOV clips.
- Live Compose UI rendering, ExoPlayer playback, and `SubtitleCanvasRenderer` Devanagari font shaping.
- Media3 `Transformer` + `OverlayEffect` MP4 export to `Movies/CaptionAI`, original audio preservation, and `ACTION_SEND` sharing.

