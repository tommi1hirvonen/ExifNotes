# Exif Notes

Exif Notes is an Android logbook for film photography. Record the details of each roll and frame while you shoot, then export the information for organizing and adding metadata to your scans.

<a href="https://play.google.com/store/apps/details?id=com.tommihirvonen.exifnotes"><img width="150" alt="Get it on Google Play" src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png"/></a>
<a href="https://apt.izzysoft.de/packages/com.tommihirvonen.exifnotes"><img width="150" alt="Get it at IzzyOnDroid" src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png"/></a>

Exif Notes supports Android 5.0 (API 21) and later.

## What you can do

- **Organize your kit:** Keep records for cameras, lenses, filters and accessories, and film stocks. Link compatible gear to make it quicker to enter frame details.
- **Keep a roll log:** Record film format and stock, camera, ISO, push/pull, dates, notes and more. Mark rolls as favorites, archive them, and organize them with labels.
- **Record frame details:** Track frame numbers, date and time, time zone, aperture, shutter speed, lens, focal length, filters, exposure compensation, light source, location, notes and optional complementary pictures.
- **Review and update your work:** Browse and filter rolls, view locations on a map, and batch-edit frame details when needed.
- **Export and back up your data:** Export roll data as CSV or JSON, or generate ExifTool commands. Export the database and complementary pictures separately for backup or moving to another device.

## A typical workflow

1. Add your cameras, lenses, filters and film stocks to your gear list.
2. Create a roll and select its film and camera, then record frame details as you shoot.
3. Review the roll and export its data in the format that fits your workflow.
4. To add metadata to scanned images, use the generated ExifTool commands with [ExifTool](https://exiftool.org/) on your computer. Exif Notes prepares the commands; it does not run ExifTool on your scans.

## Locations and privacy

Your rolls, frames and gear are stored in the app's local SQLite database. Google Maps, place search, address lookup and location-based time-zone lookup use Google services and require an internet connection. Builds from source need a Google API key configured to use them. These online features are optional to the general logging and export workflow.

The database backup does not include complementary pictures attached to frames. Use the separate complementary-pictures export to include those files in a backup.

## Screenshots

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/01.jpg" width="200" alt="Exif Notes roll list"/>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/02.jpg" width="200" alt="Exif Notes roll details"/>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/03.jpg" width="200" alt="Exif Notes frame details"/>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/08.jpg" width="200" alt="Exif Notes lens details"/>
</p>

## Links

- [35mmc: Bridging Analog Photography and Digital Metadata with Exif Notes](https://www.35mmc.com/21/05/2020/bridging-analog-photography-and-digital-metadata-with-exif-notes-by-babak-farshchian/)
- [Discussion on PHOTRIO](https://www.photrio.com/forum/threads/new-app-for-making-exif-notes.137618/)
- [Report a bug or request a feature](https://github.com/tommi1hirvonen/ExifNotes/issues)
- [Contributing guidelines](CONTRIBUTING.md)
- [License](COPYING) (GNU GPL-3.0-or-later)
