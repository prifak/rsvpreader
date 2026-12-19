# RSVP Reader

Lightweight, zero-dependency RSVP (Rapid Serial Visual Presentation) e-book reader for Android 5.0+ (API 21+).

## Features
- VSync-locked Canvas engine up to 1200 WPM via Choreographer with zero per-frame allocations
- Fixed ORP focal letter, smart long-word splitting, punctuation/paragraph/acronym pacing, and gentle ramp-up
- Native parsers with no third-party libraries: FB2, FB2.ZIP, EPUB, and TXT (UTF-8 / UTF-16 / Windows-1251)
- Instant startup on large books via binary offset index (.idx) and RandomAccessFile + LRU cache
- Full-text scroll view synced to the exact current word
- AMOLED, Dark, and Light themes + Material You accent (Android 12+), Sans/Serif/Mono fonts, immersive focus mode
- ~100 KB release APK, zero permissions, fully offline, 10 UI languages

## Build

    ./gradlew assembleDebug
    ./gradlew assembleRelease

To sign release builds locally, create a gitignored `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="22%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="22%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="22%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="22%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="22%" />
</p>


## License

Licensed under the GNU General Public License v3.0 or later (GPL-3.0-or-later). See [LICENSE](LICENSE).
