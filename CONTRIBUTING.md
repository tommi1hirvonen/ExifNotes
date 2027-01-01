# Contributing to Exif Notes

Thanks for your interest in contributing to Exif Notes! You can help by reporting bugs, suggesting improvements or contributing code.

- Bug reports
- Feature requests / improvement ideas
- Contributing code

## Bug reports

Before filing a bug report, search existing issues for the same problem. If there is no existing report, include:

1. A concise, specific title and description.
2. Steps to reproduce and the behavior you expected.
3. System information: Android version, device make and model.

## Feature requests / improvement ideas

Check existing issues for similar requests first. Keep each issue focused on one feature or improvement; create separate issues for unrelated ideas. Describe:

1. The current behavior or problem.
2. The proposed change.
3. Why it would be useful.

There is also a helpful article on <a href="https://medium.com/nyc-planning-digital/writing-a-proper-github-issue-97427d62a20f">Medium</a> on how to write good GitHub issues.

## Contributing code

Code contributions are welcome. Exif Notes is written in Kotlin, with Android UI built using Jetpack Compose. Before starting substantial work, open or find an issue and agree on the problem and scope with the maintainers. This helps avoid duplicate effort and gives the change clear acceptance criteria.

Keep pull requests focused on the agreed issue. Avoid unrelated cleanup; suggest it separately. Include the purpose and user impact, a link to the issue, relevant tests and any database migration impact. Maintainers may ask for changes or a smaller scope to keep review manageable.

### AI-assisted development

AI coding assistants and agents may be used to accelerate development. We welcome spec-driven, human-led agentic work. Every contribution must meet the same quality bar, regardless of the tools used. The contributor remains responsible for every line submitted and must understand, review and be able to explain the change, including generated code and tests.

For non-trivial work, agree on the issue, intended behavior and acceptance criteria with maintainers before implementation. Review all generated changes, run the relevant checks, and describe what you tested in the pull request. If AI materially contributed to the implementation or design, mention that briefly in the PR. Do not provide AI tools with project secrets, signing credentials, API keys or private user data.

AI-assisted contributions should be based on a clear, agreed problem. Contributors are expected to review and understand their changes, validate them appropriately and be ready to discuss their design during review. Work that lacks that ownership or validation is unlikely to be accepted.

### Development setup

Use Android Studio with JDK 17 and Android SDK Platform 37. Run the Gradle wrapper from the repository root. For regular development, `./gradlew :app:assembleDebug` (Windows `gradlew.bat :app:assembleDebug`) uses Android's default debug keystore when `keystore.properties` is absent. General development and tests can run without a Google API key.

#### Release build environment variables

For `:app:assembleRelease`, set these variables in the environment that launches Gradle.

| Variable | Value |
| --- | --- |
| `EXIF_NOTES_KEYSTORE_PATH` | Absolute path to the keystore file. |
| `EXIF_NOTES_KEYSTORE_PWD` | Keystore password. |
| `EXIF_NOTES_SIGNING_KEY_ALIAS` | Alias of the key Gradle uses to sign the APK. |
| `EXIF_NOTES_SIGNING_KEY_PWD` | Password for the signing key. |
| `EXIF_NOTES_GOOGLE_MAPS_API_KEY` | Google API key for map and location integrations in the release build. |

In GitHub Actions, the release workflow decodes `EXIF_NOTES_KEYSTORE_BASE64` into a temporary file and sets `EXIF_NOTES_KEYSTORE_PATH` to its path. For a local release build, point `EXIF_NOTES_KEYSTORE_PATH` directly to a keystore kept outside the repository. Ask the maintainers about the intended contributor signing setup. Keep keystores, passwords, and API keys out of Git.

Configure the Google API key with access to the Maps SDK for Android, Places SDK for Android, Geocoding API and Time Zone API. Restrict it to the APIs and applications that need it. [Google Maps Platform](https://mapsplatform.google.com/)

#### Deprecated local properties files

The root-level `googlemapsapi.properties` and `keystore.properties` files are deprecated. Exif Notes will remove support for both in a future release. Release builds prefer the environment variables above and fall back to the corresponding properties file when its environment configuration is absent. Debug builds still use `googlemapsapi.properties` for the Google API key and `keystore.properties` for custom signing when those files are present. Keep both files out of Git.

`googlemapsapi.properties` expects this property.

```properties
googleMapsKey=<locally restricted Google API key>
```

`keystore.properties` expects these properties.

```properties
storeFileMac=/absolute/path/to/your-keystore.jks
storeFileWin=C:\\path\\to\\your-keystore.jks
storePassword=<local-keystore-password>
keyAlias=<local-key-alias>
keyPassword=<local-key-password>
```

### Running automated tests

Use the Gradle wrapper from the repository root. Android Studio's bundled JDK can be selected under **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK**. From a terminal, set `JAVA_HOME` to Android Studio's `jbr` directory if Java is not already on `PATH`.

Run all local JVM unit tests with `./gradlew testDebugUnitTest` (Windows: `gradlew.bat testDebugUnitTest`). Run Android instrumentation tests across all modules with `./gradlew connectedDebugAndroidTest` (Windows: `gradlew.bat connectedDebugAndroidTest`); this requires a running emulator or attached device (`adb devices`). To focus on one module, use a qualified task such as `./gradlew :data:testDebugUnitTest`, `./gradlew :data:connectedDebugAndroidTest`, or `./gradlew :app:connectedDebugAndroidTest`. To run a single instrumentation test class, pass `-Pandroid.testInstrumentationRunnerArguments.class=<fully.qualified.TestClass>`, for example:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.tommihirvonen.exifnotes.MainActivitySmokeTest
```

Instrumentation tests cover Android runtime behavior that Robolectric cannot reliably reproduce:
- `:app` — `MainActivitySmokeTest` (Hilt DI, Compose Navigation, and real SQLite repositories end-to-end), `MainActivityLifecycleTest` (activity recreation and permission-denied handling; run standalone on a fresh install or after `adb shell pm revoke` to exercise the denied branch, since `MainActivitySmokeTest` grants permissions for the same test run), `ComplementaryPicturesWorkersTest` (`WorkManager` zip export/import workers on real storage), and `DocumentAndShareUriTest` (`SettingsDocumentGateway` and `RollShareIntentBuilder` real `content://`/`file://` URIs and `FileProvider` grants).
- `:data` — `RealSqliteSmokeTest` (real Android SQLite schema creation, integrity checks, v25→current migrations, foreign-key cascades, and `Database.importDatabase` rollback).
- `:core` — only the sample template test (`ExampleInstrumentedTest`); core logic is covered by JVM unit tests.

Run the relevant instrumentation tests after changing Hilt/navigation wiring, `MainActivity` lifecycle or permission handling, `WorkManager` workers, `ContentResolver`/`FileProvider` URI handling, or SQLite schema/migrations/`importDatabase`.

For the camera return after process death, run the [host-driven emulator regression test](scripts/README.md#camera-process-death-regression-test) with PowerShell 7 on Windows, macOS, or Linux. The test runs outside Exif Notes so it can continue after killing the app process.

Core, data, and app JVM unit tests use Robolectric with Android resources enabled; they do not need an emulator. Run `:core:testDebugUnitTest` after changing core entity behavior, sorting, conversions, parsers, or serializers. Run `:data:testDebugUnitTest` after changing schema creation, migrations, database integrity rules, or repository persistence/query behavior. Run `:app:testDebugUnitTest` after changing export builders, app helpers, services, view-model behavior, or Compose UI screens/components. Every schema change should cover fresh database creation and upgrades from affected earlier versions, including preservation/default behavior for existing rows. Keep tests independent of network services and API credentials.

The `CREATE_*` statements define the frozen v25 baseline. Do not change them for later schema versions; add schema changes as migrations in `Database.onUpgrade` and increment `DATABASE_VERSION`. Migration guards should check both `oldVersion` and `newVersion`. Fresh databases replay migrations from the baseline, so the migration tests cover the same path used by new installs.

### Demo and test database

The repository includes a deterministic demo dataset for manual testing and feature demos. Instead of committing a binary `.db` snapshot that could drift behind schema migrations, the database is built on demand through the production schema and `:data` repositories (`DemoDatabaseSeed` and `DemoDatabaseGeneratorTest`), validated with `ExifNotesIntegrityCheck`, and written to `data/build/demo/exifnotes-demo.db` (gitignored).

It includes:
- 5 cameras, including the Nikon FM2, Canon A-1, Hasselblad 500C/M (120 6×6), and the fixed-lens Olympus XA and Olympus 35 RC.
- 8 interchangeable lenses (including a zoom lens and custom aperture values) plus the two fixed lenses.
- 11 filters and accessories covering every `AttachmentType` (filters, lens hood, teleconverter, focal reducer, extension tube). Thread-size matches include 52 mm and 62 mm filters for interchangeable lenses and a 43.5 mm Skylight filter used on the Olympus 35 RC in *Berlin Long Weekend – Night*.
- Pre-added film stocks plus 1 custom stock, 8 labels, and 7 rolls (206 frames) with GPS routes, time zones, multiple exposures, flash, and all `LightSource` values.
- 4 sample complementary pictures in [`demo/pictures/`](demo/pictures/README.md) attached to *Helsinki Autumn (In Progress)*.

Generate the database without an emulator:

```bash
./gradlew :data:generateDemoDatabase       # macOS / Linux
.\gradlew.bat :data:generateDemoDatabase   # Windows
```

To generate and load both the database and complementary pictures onto a running emulator or device, run the [demo database loader](scripts/README.md#demo-database-loader) with PowerShell 7 on Windows, macOS, or Linux.

```powershell
pwsh -NoProfile -File ./scripts/load-demo-db.ps1
```

Use `-PushOnly` for release builds or to test the in-app **Settings → Import database** and **Settings → Import complementary pictures** flows from Downloads.

#### Manually test importing a backup with an orphaned frame

Generate both backups and copy them to Downloads on a connected emulator or test device.

```powershell
pwsh -NoProfile -File ./scripts/load-demo-db.ps1 -IncludeOrphanFrame -PushOnly
```

Use `-GenerateOnly` in place of `-PushOnly` to leave both files in `data/build/demo/` for manual copying. In the app, use **Settings → Import database**.

1. Import `exifnotes-demo.db`. It should import without a broken-links warning, and *Helsinki Street Walk* should have 37 frames.
2. Import `exifnotes-demo-orphan-frame.db`. At **Backup contains broken links**, choose **Keep current database**. The roll should still have 37 frames.
3. Import the orphaned variant again and choose **Import anyway**. Open the roll and verify that it has 36 frames. The orphaned frame stays in the database, but the app cannot display it under a roll.

### Project structure

- `:app` — Android application, Compose screens, platform integrations, background work and exports.
- `:core` — most domain entities are Kotlin data classes with `val` properties. Enums and sealed classes represent variants and modes. The module also contains conversions and serialization.
- `:data` — SQLite schema, migrations, integrity checks, repositories and an internal query DSL. Repositories use the DSL to compose common queries, which simplifies interaction with the underlying SQLite database.
