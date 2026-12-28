# Status: paused

Stopped on 2026-12-28 at Ahmad's request ("يأست منك وقف المشروع"). Nothing was deleted: the
repository, its branches, the published release and the source tree are all as they were.

## What exists

- `main` at the commit that added the release gate. Clean tree, everything pushed.
- Published release **bazl-1.1.0** on `novyra-apps/novyra-downloads`, asset `bazl-1.1.0.apk`,
  6,040,617 bytes, md5 `9d48b2aa39f1369526089cb1f43fcbb0`. Signed with the same certificate as the
  shipped 1.0.6, so it installs over it. It was never sent to Ahmad.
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
