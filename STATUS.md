# Status: 1.3.0 published

2026-12-28: built and published **bazl-1.3.0** on `novyra-apps/novyra-downloads`
(https://github.com/novyra-apps/novyra-downloads/releases/tag/bazl-1.3.0). It adds the
piece-selection screen, the purple identity and the reference toolbar. Nothing was deleted: the
repository, its branches and the older release are all still there.

## What exists

- `main` at the commit that added the release gate. Clean tree, everything pushed.
- Published release **bazl-1.3.0** on `novyra-apps/novyra-downloads`, asset `bazl-1.3.0.apk`,
  6,044,713 bytes, md5 `477c1ee25336d8dc377b907ed8806002`, sha256
  `7087feb9d06235954a5487f3c56ac223ba4f18881e89b234611c60757aa5d4bb`. versionCode 11 /
  versionName 1.3.0. Signed with the same certificate as the shipped 1.0.6, so it installs over it.
- Older: **bazl-1.1.0**, md5 `9d48b2aa39f1369526089cb1f43fcbb0` (superseded).
- Build path for delivery: `build.sh` (aapt2 + kotlinc + d8 + apksigner, signed with `keystore.jks`).
  Gradle exists only so the project opens in Android Studio; it is not the delivery build.
- `GATE.md` / `gate.sh`: the mandatory release gate (launcher activity in the APK's own badging, a
  Robolectric boot plus a first frame painted by the real Canvas, and a person looking at the frame).
- `Feel.kt`: every number the player feels in one file, all marked PROVISIONAL.

## What was never measured

Snap distance, lock-animation duration, the lock sound and haptic, pinch sensitivity, and group
versus single-piece movement were all waiting on a 20-30 s recording of the reference app. The
values in `Feel.kt` are starting points, not measurements.

## Layout measured from the reference (738x1600 screenshot)

Square board 88% of the width starting at 25% of the height, plain sharp-cornered `#CACACC`
rectangle; page background `#EDEEF0`; white toolbar band 0-12% with seven flat icon slots and the
timer in the middle; white tray band 80-91% with pieces at 77% of the band; `#F5F5F5` wordmark strip
below it.
