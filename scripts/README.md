# Scripts

## Camera process-death regression test

Run the host-driven test from the repository root with PowerShell 7 on Windows, macOS, or Linux. The test requires JDK 17+, Android SDK Platform 37, and an unlocked, English-language Android emulator. On macOS and Linux, the Gradle wrapper uses Bash. Use a Pixel AVD with the system camera enabled and an image that shows **Shutter** and **Done** in its capture UI. The test was exercised on a Pixel 10 AVD running Android 17.

```powershell
pwsh -NoProfile -File ./scripts/test-camera-process-death.ps1 -Serial emulator-5554
```

Omit `-Serial` if exactly one emulator is connected. The script looks for ADB on PATH, under `ANDROID_HOME` or `ANDROID_SDK_ROOT`, and in the default SDK location for your OS. Pass `-AdbPath` for a different location or `-Offline` to build with cached Gradle dependencies.

The script builds and installs `com.tommihirvonen.exifnotes.camerarestore` with the standard debug signing configuration and a placeholder for Places SDK initialization. It declines location and notification permissions, creates a roll and frame draft, opens the system camera, and uses `adb shell am kill` to end the background app. It verifies the old process exited, confirms the picture, and checks that the note and photo survive both the return to the editor and saving and reopening the frame.

Run the test on an emulator you can leave idle while it drives the UI. The script reports `PASS` on success or exits with an error identifying the failed step. It removes its isolated app on exit. If a run was interrupted and left that package installed, remove the test copy with `adb -s emulator-5554 uninstall com.tommihirvonen.exifnotes.camerarestore` before rerunning.

## Demo database loader

Run `load-demo-db.ps1` from the repository root with PowerShell 7 (`pwsh`) on Windows, macOS, or Linux. It generates `data/build/demo/exifnotes-demo.db` via `:data:generateDemoDatabase` using Robolectric, then loads the database and sample complementary pictures from `demo/pictures/` onto a connected Android emulator or device. On macOS and Linux, the Gradle wrapper uses Bash.

### Usage

```powershell
# Generate and replace the app database + push complementary pictures (debuggable build)
pwsh -NoProfile -File ./scripts/load-demo-db.ps1

# Reuse the already-generated database without running Gradle
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -SkipBuild

# Push .db and pictures .zip to Downloads for in-app import (release builds / testing Settings import)
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -PushOnly

# Generate both backups and push them to Downloads for the orphaned-frame import test
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -IncludeOrphanFrame -PushOnly

# Generate both backups locally without a connected device
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -IncludeOrphanFrame -GenerateOnly

# Target a specific device serial from 'adb devices'
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -Serial emulator-5554
```

### How it loads data

- **Default mode (debuggable builds):** Force-stops `com.tommihirvonen.exifnotes`, replaces `databases/filmnotes.db` via `run-as` (clearing stale `-wal`/`-shm`/`-journal` sidecars), pushes `demo/pictures/*.jpg` to `/sdcard/Android/data/com.tommihirvonen.exifnotes/files/Pictures/`, and launches `.MainActivity`.
- **Push-only mode (`-PushOnly`):** Pushes `exifnotes-demo.db` and `exifnotes-demo-pictures.zip` (when pictures are present) to `/sdcard/Download/`. Import them from inside the app under **Settings → Import database** and **Settings → Import complementary pictures**.
- **Generate-only mode (`-GenerateOnly`)** leaves the generated databases in `data/build/demo/`.

`-IncludeOrphanFrame` generates `exifnotes-demo-orphan-frame.db` alongside the clean demo in the same Gradle run. With `-PushOnly`, both databases go to Downloads for the [manual import test](../CONTRIBUTING.md#manually-test-importing-a-backup-with-an-orphaned-frame). The default direct-load mode installs the clean demo.

### `adb` lookup order

The loader searches for `adb` in this order.

1. `PATH`
2. `ANDROID_HOME`
3. `ANDROID_SDK_ROOT`
4. `sdk.dir` in repo-root `local.properties`
5. Default OS SDK path (`%LOCALAPPDATA%\Android\Sdk` on Windows, `~/Library/Android/sdk` on macOS, `~/Android/Sdk` on Linux)

### Source of truth

The generated `.db` file is intentionally not committed to version control. Update the dataset in:

- `data/src/test/java/com/tommihirvonen/exifnotes/database/demo/DemoDatabaseSeed.kt`
- `data/src/test/java/com/tommihirvonen/exifnotes/database/demo/DemoDatabaseGeneratorTest.kt`
