# بازل — Android build notes

## Toolchain (no Gradle, manual)
- JDK 17: /workspace/android/jdk17
- SDK: /workspace/android/sdk (platforms/android-34 = android.jar, build-tools/34.0.0)
- Kotlin: /workspace/android/kt/kotlinc
- Build: `bash /workspace/jigsaw/android/build.sh` → bazl.apk (signed, keystore.jks + keystore.properties (both local, gitignored)

## CRITICAL
- d8 MUST include `/workspace/android/kt/kotlinc/lib/kotlin-stdlib.jar`.
  Without it the APK installs but dies instantly with
  `NoClassDefFoundError: kotlin/jvm/internal/Intrinsics` (v1.0 / v1.0.1 shipped broken this way).
  Check: `dexdump -l plain classes.dex | grep "Class descriptor" | grep -c kotlin` must be > 1000.

## Source layout
- app/src/main/kotlin/com/novyra/bazl/
  - Engine.kt  — pure Kotlin game logic + touch (no android.*). Tests: app/src/test/kotlin/EngineTest.kt
  - Paint.kt   — Painter interface + palette
  - Render.kt  — every screen drawn through Painter
  - AndroidPainter.kt / JigsawView.kt / MainActivity.kt
- app/src/preview/kotlin/AwtPainter.kt — java.awt Painter + Preview.main renders PNGs of the same drawing code
- app/src/main/assets/photos/*.jpg + credits.json (24 licensed Wikimedia photos)

## Verify a build
```
aapt2 dump badging bazl.apk | grep -E "package:|launchable-activity"
aapt2 dump xmltree --file AndroidManifest.xml bazl.apk | grep -E "exported|MAIN|LAUNCHER"
dexdump -l plain <(unzip -p bazl.apk classes.dex) | grep -c kotlin
apksigner verify bazl.apk
```

## Previews
```
kotlinc Engine.kt Paint.kt Render.kt app/src/preview/kotlin/*.kt -include-runtime -d /tmp/preview.jar
java -Djava.awt.headless=true -jar /tmp/preview.jar <outdir> <assets dir>
```
AWT: font = Kufi only when the string contains Arabic chars; ASCII/mixed strings use SansSerif.
Avoid "·" and "!" in mixed Arabic strings (Kufi in AWT lacks them → tofu boxes).

## Release
GitHub repo novyra-apps/novyra-downloads, tags `bazl-x.y.z` (v1.0.x taken by another app).
Upload the APK to the release via the web UI and wait for "1 file selected" before publishing.

## License swap round (in progress, Dec 28 01:15)

Goal: replace the 16 CC BY-SA boards (02,03,04,05,06,09,10,12,13,15,16,17,18,19,20,24) with CC0 / Public domain / CC BY only.

State:
- Candidate lists (Wikimedia Commons API, license + size from page metadata): `/workspace/jigsaw/candidates.json`
- Downloaded + cropped to 900x1200 (3:4) but NOT yet installed: `/workspace/jigsaw/newphotos/<key>-c.jpg` + `manifest.json`
- Contact sheet for review: `/workspace/jigsaw/newphotos/sheet.jpg`
- Text tables: `/workspace/jigsaw/replacements.txt`, `/workspace/jigsaw/licenses-table.txt`
- Scripts: `fetch_candidates.py`, `wikimedia_slots.py`, `pass2.py`, `pass3.py`, `final_table.py`, `download_new.py`, `montage.py`

Approved-looking (10): coast1, coast2, city1, ruins1, animal1, animal2, sea3, sky3, cat2, milky1 (needs re-crop: black bars from panorama).
Need re-pick (6): dunes1 (satellite image), dunes2 (weak), alley1 (window not alley), flower2 (blurry pole), ruins2 (b/w archive), milky2 (deep-space cluster, not night sky).

Next: pick replacements for those 6 from candidates.json, re-download, install into app/src/main/assets/photos/, update credits.json (artist/license/source), rebuild APK (bump versionCode), re-render previews.

## Robolectric boot harness (works)

`/workspace/jigsaw/robo`: pom.xml pulls robolectric 4.11.1 + junit; `libs/` holds the 39 jars; `test/RoboBootTest.java` boots MainActivity, draws, drags a tray piece, tears down.
Run:
  cd /workspace/jigsaw/robo
  CP="classes:$AJ:$(ls libs/*.jar libs_aar/*/classes.jar | tr '\n' ':')/workspace/android/kt/kotlinc/lib/kotlin-stdlib.jar"
  java -cp "$CP" org.junit.runner.JUnitCore RoboBootTest
android.jar MUST be on the runtime classpath or Robolectric fails with ClassNotFoundException android.app.Application.

### Final-six picks (awaiting parent approval, Dec 28 01:15)

Processed 900x1200 in `/workspace/jigsaw/final6/<key>-c.jpg`; contact sheet `final6/sheet6.jpg`:
- dunes1 = File:Mount Batok from the Sea of Sand.jpg (CC BY 2.0)
- dunes2 = File:Muscat desert sunset (Unsplash).jpg (CC0)
- alley1 = File:Rise 1 (Unsplash).jpg (CC0)
- milky2 = File:Stars and Milky Way above a Joshua Tree (53434249204).jpg (PD)
- flower2 = File:Colorful wildflower meadows surround Tipsoo Lake. (dec8b375-...).JPG (PD)
- ruins2 = File:Villa of Frescoes (Tipasa) 05.jpg (CC BY 4.0)
- milky1 re-cropped (black bars trimmed) = File:Extended desert arc at Paranal (nik7782p-cc-extended).jpg (CC BY 4.0)

Ten already accepted from the first sheet (in `/workspace/jigsaw/newphotos/`): coast1, coast2, city1, ruins1, animal1, animal2, sea3, sky3, cat2 + milky1 (superseded by final6 crop).

Install step: copy final6 + accepted newphotos `<key>-c.jpg` over `app/src/main/assets/photos/`, rewrite matching entries in `assets/credits.json` (artist/license/source/file from candidates.json + alts.json), rebuild, bump versionCode 6 / 1.0.4, re-render previews.
