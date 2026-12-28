# Status: 1.3.1 published

2026-12-28: **bazl-1.3.1** fixes the three things the phone showed on 1.3.0.

1. **The board was a dead grey rectangle.** Nothing was drawn on it until a piece was placed, and
   no piece was ever placed in the 19 s of play in the recording (the board pixels are identical
   from 0:14 to 0:31). The picture now sits faintly on the board (24%) under the pieces, on by
   default; the frame button in the toolbar turns it off. Root cause of "no picture at all" was
   design, not a null bitmap: the eye preview at 0:25 draws the same `playPhoto()` on the phone, so
   the JPEG decodes fine there.
2. **Pale, flat tray pieces.** `itemSize` multiplied by the 1.44 tab factor twice, so every tray
   piece was drawn at 69% of its slot with a fixed-width bevel on top of it: small, washed and
   spaced out. Pieces are now drawn at their slot size (~15% of the width, six to a row) and the
   bevel and hairline widths scale with the piece.
3. **Stray white circle on the selection screen.** Not drawn by the app: that screen draws no
   circle at all, and the mark moves to wherever the finger taps (the 100 cell, then the card, then
   a tray piece). It is the screen recorder's touch indicator.

Also fixed on the way:
- `AndroidPainter.globalAlpha` was a no-op, so nothing could be drawn at reduced opacity on the
  device (the preview harness did it correctly, which is why it never showed up there). It now
  applies, and the alpha rides the canvas save/restore stack.
- The game clock restarted at 0:00 on every finger down; it now starts once when a board opens.
- The tray lift gesture turned into a horizontal scroll on small sideways drift. It now lifts on
  a 9 px upward move, and still scrolls on a real sideways swipe.
- `gate.sh` now runs `PhotoPaintTest`: it reads pixels back off the real Canvas and fails if the
  board is flat grey or the tray has no photo in it.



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
