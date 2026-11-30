# AGENTS.md — Orbi Compose Multiplatform: Android + Windows Desktop (Read This First)

You are working in **`AHK\orbi-android`**, the multi-module **Kotlin Multiplatform (KMP) + Compose Multiplatform** repository powering both **Orbi for Android** (`:app`) and **Orbi for Windows Desktop** (`:desktop`), sharing one unified Compose UI & core library (`:shared`) and pairing with Windows Python engine (`..\orbi`).
The user (Timi) is Finnish: reply in short, simple, plain sentences. Times: Finland time (`Europe/Helsinki`).

## What This Is
1. **`:shared` (`shared/src/commonMain`, `androidMain`, `desktopMain`):**
   - Shared `OrbiController` interface & `OrbiStateModels.kt` (`OrbiUiState`, `DesktopHostState`, `OrbState`, timers, steps, queue).
   - **`ui/` (Unified Jetpack/Multiplatform Compose UI):** `OrbiApp.kt` (responsive `NavigationRail` >= 640dp + compact mobile header), `ChatScreen.kt`, `ChatsScreen.kt`, `UsageScreen.kt`, `SettingsScreen.kt`, `DesktopSettingsCards.kt` (Windows Talk Key, Phone Remote Server `:8765`, Trusted Folders, Windows Credential Manager keys), `PcRemoteUi.kt`, `AiFileArtifactUi.kt`, `RichMarkdownText.kt`, `SpeechReviewBar.kt`, `OrbiCoreCanvas.kt`, `ModelPickerSheet.kt`, `LocalAiSettingsSection.kt`, `CustomCommandsCard.kt`, `PlatformUi.kt` (`expect`/`actual` file/folder pickers & HTML/SVG preview).
   - **`core/` (Shared AI brains, routing & tools):** `GeminiBrain.kt`, `ClaudeBrain.kt`, `OpenAiCompatBrain.kt`, `VertexAuth.kt`, `FastCommands.kt`, `OfflineMath.kt`, `CustomCommands.kt`, `SpeechLearner.kt`, `VoiceText.kt`, `Storage.kt`, `Models.kt`, `CreditMonitor.kt`, `CommandUsage.kt`, `AttachmentUtils.kt`.
   - **`remote/` (LAN Phone Remote Client — `api: 2`):** `PcRemoteModels.kt`, `PcRemoteClient.kt`, `PcRemoteManager.kt` (synced with `..\REMOTE_CONTRACT.md` and `..\orbi\engine\remote_server.py`).
2. **`:app` (`app/src/main/java/com/example/orbi/`):**
   - Native Android app (`app.orbiassistant.orbi`, `minSdk 26`, `targetSdk 35`; **never publish** anywhere without explicit user permission).
   - `MainActivity.kt`, `OrbiApplication.kt`, `OrbiEngine.kt`, `OrbiViewModel.kt` (implements `OrbiController`), `data/Prefs.kt` (Android Keystore), `ui/AssistOverlay.kt`, and `platform/*` (`PhoneActions.kt`, `Speech.kt`, `LocalLlmManager.kt` LiteRT-LM, `OrbiFloatingOverlay.kt`, `OrbiForegroundService.kt`, `OrbiAccessibilityService.kt`, `OrbiTileService.kt`, `AssistActivity.kt`, `AttachmentProcessor.kt`, `OrbiNotification.kt`).
3. **`:desktop` (`desktop/src/main/kotlin/com/example/orbi/desktop/`):**
   - Native Windows Compose Desktop app (`Main.kt`, launched via `..\orbi\Start Orbi Compose.bat` or `:desktop:run`).
   - `DesktopPythonBridge.kt`: Spawns `python -u ..\orbi\engine\desktop_host.py`, reads `ORBI_DESKTOP_READY` handshake, communicates over `127.0.0.1` HTTP + SSE (`Bearer` auth, never sends `Origin`), and closes cleanly via `/desktop/shutdown` + stdin EOF watchdog.
   - `DesktopOrbiController.kt`: Implements `OrbiController` backed by live Windows Python engine (`claude_pro`, `antigravity`, global Talk Key, Edge TTS/Whisper, trusted folders, `:8765` Phone Remote host) with automatic standalone cloud/offline fallback when Python is absent.
   - `VoicePopupWindow.kt`: Secondary frameless, focus-safe (`WS_EX_NOACTIVATE` until clicked) voice popup when minimized, with Open-to-Save (`popup_save`) and Close-to-Discard (`popup_discard`).
   - `Win32Interop.kt` (JNA `AppUserModelID`, single-instance mutex, DWM dark titlebar & rounded border) + `DesktopLocalStores.kt` (Windows DPAPI encrypted keys in `%APPDATA%\OrbiDesktop`).

---

## Non-Negotiable Rules & UX Invariants
1. **Preserve UX & Solved Fixes:**
   - Keep smooth Compose animations, compact mobile header + wide desktop `NavigationRail`, live streaming progress steps, conversation model continuity, local-first routing, HTML/SVG preview artifacts, and floating/popup open-to-save behavior intact on both Android and Windows Desktop.
   - Keep `:shared` `commonMain` free of `android.*` imports; place platform hooks behind `expect`/`actual` in `androidMain` and `desktopMain` or `OrbiController` methods.
2. **Contract Parity (`..\REMOTE_CONTRACT.md` & `desktop_host.py`):**
   - Never change `/api/*` paths, JSON keys, or SSE event schemas in `shared/.../remote/` without updating `..\REMOTE_CONTRACT.md` and `..\orbi\engine\remote_server.py`.
   - Keep `DesktopPythonBridge.kt` + `DesktopOrbiController.kt` 100% synced with `..\orbi\engine\desktop_host.py`.
3. **Models & Security:**
   - Use current strong models only (no deprecated/weak models; never use OpenCode free models outside OpenCode).
   - Never log, print, or commit API keys, `.env`, or `keystore.properties`.
4. **Shared `AHK` Coordination:**
   - Check `..\WORKING_NOW.json` before editing; if another agent holds a lock, stop and tell the user.
   - **Log every meaningful change** at the top of `..\HANDOFF.md` (`## Log` + update line 1 `LAST EDIT: <Finland time> · <who> · orbi-android (<files>)`).

---

## Build & Verify Commands (Windows PC)
Set Android Studio JBR when running Gradle from PowerShell:
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```
- **Run Windows Desktop App:** `..\orbi\Start Orbi Compose.bat` (or `.\gradlew.bat :desktop:run`)
- **Run Desktop Unit + Live IPC Smoke Tests:** `.\gradlew.bat :desktop:test`
- **Assemble Android Debug APK:** `.\gradlew.bat :app:assembleDebug` -> `app\build\outputs\apk\debug\app-debug.apk`
- **Verify Android R8 Release Shrink (AI Studio parity):** `.\gradlew.bat :app:minifyReleaseWithR8`
  - **Mandatory AI Studio / GitHub Rule:** Always keep `compileSdk { version = release(36) { minorApiLevel = 1 } }` (`jetbrainsCompose = "1.10.3"`), never touch `signingConfigs` in `app/build.gradle.kts`, and **increment `versionCode` + `versionName` in `app/build.gradle.kts` on every Android push to GitHub** so Google AI Studio compiles and installs the exact new APK cleanly over previous builds.
- **Run Android Unit Tests:** `.\gradlew.bat :app:testDebugUnitTest`
- **Install & Check Logs on Connected Phone (ADB):**
  - `adb install -r app\build\outputs\apk\debug\app-debug.apk`
  - `adb logcat -s AndroidRuntime:E Orbi:D`
