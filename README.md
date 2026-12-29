# Bazl — jigsaw puzzle (Android, Kotlin)

Native Android jigsaw puzzle game. Package `com.novyra.bazl`. Built without Gradle: the build is a
small shell script that drives the Android SDK build-tools and the Kotlin compiler directly.

- 24 puzzle photos, all CC0 / Public domain / CC BY (see `app/src/main/assets/credits.json`)
- Board, tray, groups, pinch-zoom, undo, hints, best times
- No third-party runtime dependencies; the only packaged library is `kotlin-stdlib.jar`

## Repository layout

```
app/src/main/AndroidManifest.xml      version code / name live here
app/src/main/kotlin/com/novyra/bazl/  Engine.kt (pure logic), Paint.kt, Render.kt,
                                      AndroidPainter.kt, JigsawView.kt, MainActivity.kt
app/src/main/res/                     strings, colors, themes, launcher icons
app/src/main/assets/photos/           24 puzzle images (900x1200, 3:4, JPEG q86)
app/src/main/assets/credits.json      per-image title, artist, license, license URL, source
app/src/test/kotlin/EngineTest.kt     engine tests (plain JVM, no test framework needed)
app/src/preview/kotlin/AwtPainter.kt  Java2D renderer that writes PNGs of game screens
build.sh                              the whole build: aapt2 -> kotlinc -> d8 -> zipalign -> apksigner
BUILD-NOTES.md                        toolchain notes and history
```

`Engine.kt` has no Android imports: it can be compiled and tested on a plain JVM, which is how the
tests and the preview renderer work.

## Toolchain

| Tool | Version used |
| --- | --- |
| JDK | Temurin 17 (any 17.x works) |
| Android SDK build-tools | 34.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`) |
| Android platform jar | `android-34` |
| Kotlin compiler | 2.1.0 (`kotlinc`) |
| minSdk / targetSdk | 24 / 34 |

The build needs no AGP and no Gradle wrapper.

## Signing key

The release keystore is **not in this repository** and must never be committed.
`keystore.jks` and `keystore.properties` are both in `.gitignore`.

- Keystore file: `keystore.jks` (PKCS12), alias `bazl`, RSA 2048, validity 10000 days,
  DN `CN=Novyra, O=Novyra, C=TR`
- Certificate SHA-256:
  `BF:98:E6:B1:5E:8A:0F:6B:6B:CD:B6:A6:C0:B4:CE:E5:4F:E6:86:9E:72:0A:D7:EA:80:BD:01:18:CF:5B:D9:B5`
  This is the key every build from 1.3.2 on must use. The certificate shipped up to 1.3.1
  (`A7:67:9C:9B…`) was lost on 2026-12-29; that is why 1.3.2 does not install over 1.3.1.
- The owner holds the keystore and its password. `build.sh` reads the password from
  `keystore.properties` (`KS_PASS=...`) or from the `KS_PASS` environment variable.

Every published build must be signed with this key. A different key means installed users can never
receive an update. Losing it means the app can never be updated at all.

## Build (Linux / macOS / WSL / Git Bash on Windows)

Set the four paths at the top of `build.sh` (`SDK`, `BT`, `AJ`, `KC`, `JAVA_HOME`) to your own
install locations, then:

```bash
bash build.sh
```

It produces `bazl.apk` in the repository root, signed and verified. Steps it performs:

1. `aapt2 compile --dir res -o res.zip`
2. `aapt2 link` with `AndroidManifest.xml`, `-A assets`, `--java gen`, min 24, target 34
3. `kotlinc` compiles `app/src/main/kotlin/com/novyra/bazl/*.kt` against `android.jar`
4. `javac` compiles the generated `R.java`
5. `d8 --min-api 24` turns the classes into `classes.dex` **including `kotlin-stdlib.jar`**
6. the dex is zipped into the linked APK, `zipalign -f 4`, then `apksigner sign`
7. `apksigner verify` proves the result is signed

> **Critical:** step 5 must include `kotlin-stdlib.jar` on the `d8` command line. Without it the APK
> installs and then dies on launch with `NoClassDefFoundError: kotlin.jvm.internal.Intrinsics`.

### Windows notes

Run the build from **Git Bash** or **WSL**, not `cmd`/PowerShell: the script uses `find`, `rm -rf`
and shell globbing. Use forward-slash paths (`C:/android/sdk`). `zip` must be on `PATH`
(Git for Windows ships one). If you prefer PowerShell, run `wsl bash build.sh` from the repo root.

### Rebuilding the same APK

The build is not bit-reproducible (zip timestamps and dex ordering vary), so compare behaviour and
version, not hashes. To rebuild a specific release, check out its tag, set `versionCode` /
`versionName` in `AndroidManifest.xml` to that release's values, and build. For reference,
`1.0.5` was `versionCode 7`, 7,171,113 bytes, md5 `0cf9758d99b9b03dc90cc946136301de`.

## Tests

```bash
kotlinc -classpath "$ANDROID_JAR" -nowarn \
  app/src/main/kotlin/com/novyra/bazl/Engine.kt \
  app/src/main/kotlin/com/novyra/bazl/Paint.kt \
  app/src/main/kotlin/com/novyra/bazl/Render.kt \
  app/src/test/kotlin/EngineTest.kt -include-runtime -d tests.jar
java -jar tests.jar
```

The suite covers drag/drop, snapping, groups, undo, sorting, tray scrolling, pinch focal point and
pan clamping. It prints `19 passed, 0 failed`.

## Preview renders

`app/src/preview/kotlin/AwtPainter.kt` draws the real `Renderer` through a Java2D `Painter`, so a
desktop machine can produce PNGs of every screen without a device:

```bash
kotlinc app/src/main/kotlin/com/novyra/bazl/{Engine,Paint,Render}.kt \
  app/src/preview/kotlin/*.kt -include-runtime -d preview.jar
java -Djava.awt.headless=true -jar preview.jar ./preview app/src/main/assets
```

The renders are design proofs, not device screenshots.

## Image licensing

All 24 photos are CC0, Public domain, CC BY 2.0, CC BY 3.0 or CC BY 4.0. **No CC BY-SA and no
image with identifiable people.** `credits.json` carries `title_ar`, `cat`, `license`, `artist`,
`file`, `source` and `license_url` for each, and the in-app credits screen shows artist, license,
license URL and source per board.

## Secrets policy

This tree contains no credentials. Do not commit keystores, `keystore.properties`, `.env` files,
API keys, tokens or signing passwords. They are ignored by `.gitignore`; keep them outside the
repository.
