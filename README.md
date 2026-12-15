# mp3roid Karaoke

[![Downloads](https://img.shields.io/github/downloads/Natrium11-sudo/MP3roidKaraoke/total?label=Downloads)](https://github.com/Natrium11-sudo/MP3roidKaraoke/releases)

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/mp3roid_karaoke_logo.png" width="180" alt="mp3roid Karaoke logo">
</p>

<p align="center">
  <b>Karaoke player for Android – search, tap, start singing.</b><br>
  Kid-friendly YouTube karaoke search with a full-screen landscape player.
</p>

<p align="center">
  <img alt="Android" src="https://img.shields.io/badge/Android-7.0%2B-3ddc84?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.3-7f52ff?logo=kotlin&logoColor=white">
  <img alt="Media3" src="https://img.shields.io/badge/Media3-ExoPlayer-ff6f00">
  <img alt="Status" src="https://img.shields.io/badge/Status-Beta-blue">
  <img alt="License" src="https://img.shields.io/badge/License-GPLv3-blue">
</p>

---

## Screenshots

| Start | Search | Player |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01-start.png" width="240"> | <img src="docs/screenshots/02-suche.png" width="240"> | <img src="docs/screenshots/03-player.png" width="430"> |

Captured in the Android emulator (Android 17, 1080 × 2400).

## Features

- **Karaoke-only search** – every query automatically gets “karaoke” appended,
  so you get actual karaoke tracks instead of the original songs.
- **Curated and kid-friendly** – results are filtered against a whitelist of
  known karaoke channels (Sing King, KaraFun, Stingray Karaoke, …).
  YouTube Shorts (≤ 60 s) are hidden.
- **Full-screen player** – ExoPlayer (Media3) in landscape, controls fade out
  automatically, ±10 second seeking, play/pause, screen rotation.
- **Stream resolution with fallbacks** – Piped → Invidious → YouTube InnerTube.
  If one source is unreachable, the next one is used automatically.
- **Custom videos** – videos can optionally be played directly; ad and tracker
  domains are blocked in the WebView fallback.
- **No account, no tracking** – no sign-in, no analytics, no ads.

## Requirements

| Tool | Version |
| --- | --- |
| Android Studio / Android SDK | Platform **36+**, Build-Tools 36+ |
| JDK | **17+** (Gradle uses the toolchain JDK) |
| Gradle | via the wrapper (`./gradlew`) – nothing extra to install |

Tested with AGP 9.3.2, Kotlin 2.3.20 and `minSdk 24` (Android 7.0).

## Building

```bash
git clone https://github.com/Natrium11-sudo/MP3roidKaraoke.git
cd MP3roidKaraoke

# 1. Make the SDK path known (the file is gitignored)
cp local.properties.example local.properties
$EDITOR local.properties          # adjust sdk.dir

# 2. Build a debug APK
./gradlew assembleDebug           # -> app/build/outputs/apk/debug/app-debug.apk

# 3. Install directly on a connected device / emulator
./gradlew installDebug
```

Alternatively, just open the project in Android Studio – it will create a
`local.properties` with the SDK path automatically.

## Release build & signing

The release build is **optionally signed**: if a `keystore.properties` exists
in the project root, the APK is signed with it; otherwise an unsigned APK is
produced.

```bash
# Generate your own upload key (once – keep it safe!)
keytool -genkeypair -v -keystore my-release.jks -alias my-alias \
        -keyalg RSA -keysize 2048 -validity 10000

cp keystore.properties.example keystore.properties
$EDITOR keystore.properties       # set storeFile / passwords / alias

./gradlew assembleRelease         # -> app/build/outputs/apk/release/
```

> ⚠️ `keystore.properties`, `*.jks` and `local.properties` are listed in
> `.gitignore` and must **never** end up in the repository. If you lose the
> key, you can no longer update your app.

## Project structure

```
app/src/main/java/com/mp3roid/karaoke/
├── KaraokeApp.kt              Application: NewPipe Extractor & config init
├── MainActivity.kt            Search + result grid
├── PlayerActivity.kt          Full-screen player (ExoPlayer)
├── config/ConfigFetcher.kt    optional remote configuration of the providers
├── data/VideoItem.kt          data model + watch/embed URLs
├── data/Whitelist.kt          allowed karaoke channels
├── extractor/                 search & stream resolution (Piped/Invidious/InnerTube)
├── ui/SearchAdapter.kt        GridView adapter
└── web/AdBlockWebViewClient.kt ad/tracker blocker for the WebView fallback
```

## Configuration

- **Channel whitelist:** `app/src/main/java/com/mp3roid/karaoke/data/Whitelist.kt`
- **Remote config:** `ConfigFetcher.kt` can optionally load a JSON file to change
  the stream providers without shipping a new APK. Set `CONFIG_URL` to your own
  URL (empty = disabled):

  ```json
  {
    "stream_provider_url": "https://instance.example/latest_version?id=",
    "backup_provider_url": "https://backup.example/latest_version?id=",
    "cipher_patch_version": "2"
  }
  ```

## How it works

1. Search queries the YouTube InnerTube API and filters the hits against the
   channel whitelist.
2. For playback, public Piped and Invidious instances are queried in turn; the
   player API serves as the last fallback.
3. ExoPlayer plays the resolved direct stream URL – nothing is downloaded or
   stored permanently.

## Important note on NewPipeExtractor

The project bundles the unmodified [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)
JAR together with its runtime dependencies in `app/libs/`. NewPipeExtractor is
licensed under **GPL-3.0**, which is why this project as a whole is released
under **GPL-3.0** (see [LICENSE](LICENSE)).

That means in particular:

- Any distributed build (including the signed APK from the releases page) must
  be accompanied by the corresponding source code – publishing this repository
  fulfils that.
- If you modify NewPipeExtractor or this app, the modified sources must be made
  available under the GPL-3.0 as well.
- The extractor version shipped here is pinned as a JAR and does **not** update
  itself. YouTube changes its player regularly; if streams stop working, update
  the JAR from the upstream project and rebuild.

## Legal notice

This project is an unofficial client and is not affiliated with YouTube or
Google. No content is hosted or shipped; playback happens via public
interfaces. Use is at your own risk and must comply with the terms of service
of the respective services as well as applicable copyright law.

## Third-party libraries

| Library | License |
| --- | --- |
| [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) | GPL-3.0 |
| [AndroidX Media3 / ExoPlayer](https://github.com/androidx/media) | Apache-2.0 |
| [jsoup](https://jsoup.org/) | MIT |
| [Rhino](https://github.com/mozilla/rhino) | MPL-2.0 |
| [nanojson](https://github.com/mmastrac/nanojson) | Apache-2.0 |
| [protobuf-javalite](https://github.com/protocolbuffers/protobuf) | BSD-3-Clause |
| [Gson](https://github.com/google/gson) | Apache-2.0 |

The JARs in `app/libs/` belong to the projects listed above and are used
unmodified.

## License

This project is licensed under the **GNU General Public License v3.0** – see
[LICENSE](LICENSE) for the full text. The license follows from the bundled
NewPipeExtractor (GPL-3.0).

## Publishing a release

```bash
# Build and sign (requires keystore.properties + the keystore file)
./gradlew assembleRelease

# Tag the commit and create a GitHub release with the APK attached
git tag v1.0.0-beta.1
git push origin v1.0.0-beta.1
gh release create v1.0.0-beta.1 \
  app/build/outputs/apk/release/app-release.apk \
  --title "v1.0.0-beta.1" --prerelease
```

Before every push, make sure that `git status` and `git log` contain neither
`keystore.properties`, `*.jks` nor `local.properties`.

## Contributing

Issues and pull requests are welcome. Please run this before opening a PR:

```bash
./gradlew assembleDebug
```
