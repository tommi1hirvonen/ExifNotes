# Exif Notes agent instructions

## Project overview

Exif Notes is an Android film-photography logbook. It records gear, rolls and frame details, and exports roll data or ExifTool commands for use with scanned images. The app is written in Kotlin, uses Jetpack Compose, and supports Android 5.0 (API 21) and later. The project compiles against Android SDK 37 and uses JDK 17.

The Gradle modules are:

- `:app` — Compose UI, Android integrations, background work and exports.
- `:core` — domain entities, conversions and serialization. Most entities are data classes with `val` properties; enums and sealed classes represent variants and modes.
- `:data` — SQLite schema, migrations, integrity checks and repositories. Repositories use its internal query DSL to build common database queries.

## Agent workflow

- Keep changes focused on the requested behavior. For substantial or ambiguous changes, agree on the problem and acceptance criteria with the user before implementation.
- Before finishing, inspect your diff, run the relevant checks, and report what changed and which checks you ran. Do not make broad, speculative changes.
- Follow existing Kotlin and Compose patterns. Keep domain model properties immutable; use data-class `copy` when updating values.
- Use the `:data` query DSL in repositories for routine database queries instead of bypassing it with ad hoc SQLite query code.
- The `CREATE_*` statements are the frozen schema baseline for database version 25. Do not edit them for later versions. Add schema changes as migrations in `Database.onUpgrade` (checking both `oldVersion` and `newVersion`), increment `DATABASE_VERSION`, and test both fresh creation and upgrades from affected versions.
- GitHub Actions assembles the debug APK and runs JVM tests in all modules. Run and report the relevant local checks and distinguish them from GitHub Actions results.

## Build and validation

The Gradle wrapper is IDE-independent. The app targets Java/Kotlin bytecode 17 and the current Gradle/Android Gradle Plugin requires JDK 17 or newer. Use any compatible JDK, including Android Studio's bundled `jbr` if available. If `JAVA_HOME` is missing or incorrect, locate a JDK 17+ and set it for the current session; do not change machine-wide Java settings.

Builds require Android SDK Platform 37. Gradle locates the SDK through `ANDROID_HOME` or `sdk.dir` in the local, untracked `local.properties`. Android Studio is optional; the SDK command-line tools can install the required platform.

- Run JVM unit tests with `./gradlew testDebugUnitTest` (Windows: `.\gradlew.bat testDebugUnitTest`). They use Robolectric and need no emulator.
- Run instrumentation tests with `./gradlew connectedDebugAndroidTest` (Windows: `.\gradlew.bat connectedDebugAndroidTest`) only when an emulator or attached device is available. Without Android Studio, the SDK command-line tools can install the emulator and system image. If no device is available, skip these tests and report that.
- For a focused change, prefer `:core:testDebugUnitTest`, `:data:testDebugUnitTest`, or `:app:testDebugUnitTest`.
- Run instrumentation tests for changes involving Android lifecycle/permissions, Hilt/navigation, WorkManager, content/file URIs, or real SQLite migrations and imports. Keep tests independent of network services and API credentials.

## Local credentials

Treat `googlemapsapi.properties` and `keystore.properties` as off-limits. Never open, search, print, copy, or transmit their contents, or dump environment variables (test tasks load `google_maps_key` when present). Do not put their values in output, logs, tests, or generated files. This is a handling rule, not an access-control boundary.

The Google API key is optional for general builds and tests. The build supplies an empty value when the properties file is absent. If a Google-backed feature or signed build needs local credentials, ask the human developer to validate it in a trusted environment.
