# Demo Complementary Pictures

This directory contains sample complementary pictures referenced by the Exif Notes demo database (`data/src/test/java/com/tommihirvonen/exifnotes/database/demo/DemoDatabaseSeed.kt`).

## Files

All images are attached to the **Helsinki Autumn (In Progress)** roll:

| File                          | Frame | Subject                               | Size         |
|-------------------------------|-------|---------------------------------------|--------------|
| `demo-helsinki-autumn-01.jpg` | 1     | Töölönlahti Bay shoreline path        | `1024 × 683` |
| `demo-helsinki-autumn-02.jpg` | 2     | Finlandia Hall-style modernist façade | `1024 × 683` |
| `demo-helsinki-autumn-03.jpg` | 3     | Hesperia Park walkway and benches     | `1024 × 683` |
| `demo-helsinki-autumn-04.jpg` | 4     | Etu-Töölö (Museokatu-style) street    | `1024 × 683` |

## Technical constraints

- Exif Notes caps complementary pictures at **`MAX_SIZE = 1024` px** on the longer side (`ComplementaryPicturesManager.MAX_SIZE`).
- Files must be flat `.jpg` images stored in `context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)` (`/sdcard/Android/data/com.tommihirvonen.exifnotes/files/Pictures/`).
- Only the filename (not a path) is stored in `Frame.pictureFilename`.
- `DemoDatabaseGeneratorTest` verifies that every referenced `pictureFilename` exists here with a `.jpg` extension.

## Origin and note

These 4 images are **AI-generated demo placeholders** created to resemble late-October 35mm color negative photographs in Helsinki. They are not real film scans or third-party stock photos.

To load them onto an emulator or device together with the demo database, see [`scripts/README.md`](../../scripts/README.md).
