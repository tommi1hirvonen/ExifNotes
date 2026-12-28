# Scripts

## Demo database loader

- `load-demo-db.ps1` — Windows PowerShell 5.1+
- `load-demo-db.sh` — macOS / Linux (POSIX shell / bash)

Both scripts generate the Exif Notes demo database via `:data:generateDemoDatabase` (using Robolectric, no emulator required) and load both `data/build/demo/exifnotes-demo.db` and the sample complementary pictures from `demo/pictures/` onto a connected Android emulator or device.

### Usage

Windows (PowerShell):

```powershell
# Generate and replace the app database + push complementary pictures (debuggable build)
.\scripts\load-demo-db.ps1

# Reuse the already-generated database without running Gradle
.\scripts\load-demo-db.ps1 -SkipBuild

# Push .db and pictures .zip to Downloads for in-app import (release builds / testing Settings import)
.\scripts\load-demo-db.ps1 -PushOnly

# Target a specific device serial from 'adb devices'
.\scripts\load-demo-db.ps1 -Serial emulator-5554
```

macOS / Linux:

```bash
# Generate and replace the app database + push complementary pictures (debuggable build)
./scripts/load-demo-db.sh

# Reuse the already-generated database without running Gradle
./scripts/load-demo-db.sh --skip-build

# Push .db and pictures .zip to Downloads for in-app import (release builds / testing Settings import)
./scripts/load-demo-db.sh --push-only

# Target a specific device serial from 'adb devices'
./scripts/load-demo-db.sh --serial emulator-5554
```

### How it loads data

- **Default mode (debuggable builds):** Force-stops `com.tommihirvonen.exifnotes`, replaces `databases/filmnotes.db` via `run-as` (clearing stale `-wal`/`-shm`/`-journal` sidecars), pushes `demo/pictures/*.jpg` to `/sdcard/Android/data/com.tommihirvonen.exifnotes/files/Pictures/`, and launches `.MainActivity`.
- **Push-only mode (`-PushOnly` / `--push-only`):** Pushes `exifnotes-demo.db` and `exifnotes-demo-pictures.zip` (when pictures are present) to `/sdcard/Download/`. Import them from inside the app under **Settings → Import database** and **Settings → Import complementary pictures**.
  - On macOS/Linux, `zip` must be installed to build `exifnotes-demo-pictures.zip`.

### `adb` lookup order

If `adb` is not on `PATH`, both scripts automatically search:

1. `PATH`
2. `ANDROID_HOME`
3. `ANDROID_SDK_ROOT`
4. `sdk.dir` in repo-root `local.properties`
5. Default OS SDK path (`%LOCALAPPDATA%\Android\Sdk` on Windows, `~/Library/Android/sdk` on macOS, `~/Android/Sdk` on Linux)

### Source of truth

The generated `.db` file is intentionally not committed to version control. Update the dataset in:

- `data/src/test/java/com/tommihirvonen/exifnotes/database/demo/DemoDatabaseSeed.kt`
- `data/src/test/java/com/tommihirvonen/exifnotes/database/demo/DemoDatabaseGeneratorTest.kt`
