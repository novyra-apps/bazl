# بازل — handoff

Last updated 2026-12-28, at the end of the 1.3.1 round. Read this top to bottom before touching
anything; it is meant to save you from rediscovering the bugs we already paid for.

- Repo: `git@github.com:novyra-apps/bazl.git` (push with `GIT_SSH_COMMAND="ssh -i $HOME/keys/bazl_deploy -o IdentitiesOnly=yes" git push git@github.com:novyra-apps/bazl.git main`; no remote is configured, push by URL).
- Working copy: `/workspace/jigsaw/android`.
- Current: **versionCode 12 / versionName 1.3.1**. Built and gated, **not published** (see §5).

## 1. What 1.3.1 fixed, and where

Commit **`adb7dd4`** (code) and **`1f8d4d0`** (gate tests). 1.3.0 is `287b9a4`.

| Bug seen on the phone | Root cause | Fix |
| --- | --- | --- |
| Board was a dead grey rectangle for the whole recording | Nothing was drawn on the board until a piece was placed, and **no piece was ever placed** (board pixels are identical 0:14→0:31 in the device video). Not a null bitmap: the eye preview at 0:25 draws the same `playPhoto()` on the phone. | `Engine.guideOn` (default true) + `Render.drawBoard` draws the photo at 24% under the pieces. The frame button (toolbar slot 5) toggles it. |
| Tray pieces pale, flat, spaced out | `Engine.layout()` set `itemSize = cellW * 1.44f * trayScale` while `drawPieceAt` scales the outline by `trayScale` alone — the 1.44 tab factor counted twice, so every piece was drawn at 69% of its slot. Bevel widths were fixed pixels on top of that. | `trayScale = min(1.45, 0.715*trayH/cellH)`, `itemSize = cellW*trayScale`, `cellH/cellW` = the **max** outline in the set (not `pieces[0]`). Bevel and hairline widths now scale with the piece: `(scale*2.9).coerceIn(1.1,3.6)` and `(scale*1.0).coerceIn(0.6,1.4)`. |
| Nothing could be drawn at reduced opacity on the device | `AndroidPainter.globalAlpha(a) {}` was an empty method — the preview harness implemented it, the phone did not. | Real alpha (`applyAlpha`), and the alpha now rides the canvas `save`/`restore` stack (`alphaStack`). Without the stack fix the board guide's 24% leaked into every later draw. |
| Clock restarted at 0:00 on every touch | `JigsawView.onTouchEvent` ACTION_DOWN did `startedAt = now - elapsedMs`. | Removed; `startedAt` is set once when `Screen.PLAY` opens (`lastScreen` check in `onDraw`). |
| Dragging a piece out of the tray turned into a tray scroll | The old sideways test (`|dx|>18 && |dy|<10`) fired before the lift on any thumb drift. | Lift on `dy < -9` (or `dy < -4` with mostly-vertical motion); sideways scroll now needs `|dx|>14 && |dy|<6 && |dx|>|dy|*2.2`. |
| White circle on the selection screen | Not ours. `drawSelect` draws no circle, and the mark moves to wherever the finger taps (100 cell → card → tray piece). It is the screen recorder's touch indicator. | Nothing. Do not "fix" it. |

Behaviour changes to keep in mind: toolbar slot 5 used to toggle the edges-only filter; it is now
the picture guide. The edges filter moved to the 5th row of the in-game menu (`menuRows` is 5 long
now, `layoutSelect()` sizes the sheet for 5 rows).

## 2. The gate: `bash gate.sh` — 7 tests, and what each one proves

`gate.sh` fails loudly and never prints a green summary it did not earn. Steps:

1. **aapt2 badging** — the APK carries `launchable-activity: com.novyra.bazl.MainActivity`
   (this is what 1.0 was missing; nothing ships without it).
2. **Robolectric, real Canvas** (`robo/`, jars in `robo/libs`, run from `/workspace/jigsaw/robo`):
   - `RoboBootTest` (5 checks) — MainActivity boots, the view measures/lays out/draws, a 12-piece
     board draws, a MotionEvent drag moves a piece out of the tray, onPause/onStop/onDestroy run.
   - `RoboFrameTest` — a first frame is painted by the real Canvas and saved to
     `robo/first-frame.png`.
   - `PhotoPaintTest` — **reads pixels back**: the asset decodes to 900x900 with a non-black centre,
     the board has 5960 colours and **0 flat `#CACACC` pixels** (so the picture really reaches the
     canvas), the tray row has >300 colours, and with the guide off the board is exactly `#CACACC`.
     This is the test that catches a `globalAlpha` regression.
   - `DragPlaceTest` — the whole path through the real View: a piece dragged from the tray onto its
     own slot gives `placed=1`, tray 64→63, and 5749 changed board pixels; a drop in the opposite
     corner gives `placed=0` (the piece sits loose, not counted); a short drop over the tray returns
     the piece. `gate.sh` greps for `placed=1 tray=63` and `wrong drop: placed=0`.
3. **A person opens `robo/first-frame.png`.** Not optional: see §5.

`PhotoPaintTest` and `DragPlaceTest` live in `/workspace/jigsaw/robo/test/` — that directory is
**outside the repo**, so it is not in git. If the sandbox is rebuilt, recreate them from `gate.sh`'s
expectations or ask for them back; the assertions are what matter.

## 3. What is still missing against the reference (Jigsawscapes)

- **The left photo strip.** The reference keeps the pieces in a vertical strip on the left; we use
  the bottom tray. The parent looked at it and said to leave it ("سيبها — أنا عارف إنها زيادة عليه").
  Do not rebuild it without a new instruction.
- **Shop / coins / hint economy.** We have 3 hints and a daily gift; no store, no currency.
- **Board packs / categories.** The gallery is one flat list of 24 boards.
- **Sound and music.** Only a `ToneGenerator` blip per lock; no music, no ambient.
- **Feel constants are still PROVISIONAL** (`Feel.kt`): snap distance, lock duration, pinch
  sensitivity and group-vs-single movement were never measured against the reference.
- Screens that exist: HOME, GALLERY, SELECT, PLAY, MENU, SETTINGS, WIN, CREDITS.

## 4. Build, test, sign

```bash
cd /workspace/jigsaw/android
bash build.sh        # aapt2 + kotlinc + d8 + zipalign + apksigner -> bazl.apk
bash gate.sh         # the 7 checks above; exits non-zero on the first failure
```

- Toolchain: JDK 17 `/workspace/android/jdk17`, SDK `/workspace/android/sdk` (android-34,
  build-tools 34.0.0), Kotlin `/workspace/android/kt/kotlinc`. **No Gradle for delivery** — Gradle
  exists only so the project opens in Android Studio.
- **d8 MUST include `/workspace/android/kt/kotlinc/lib/kotlin-stdlib.jar`** or the APK installs and
  dies at launch with `NoClassDefFoundError: kotlin/jvm/internal/Intrinsics` (v1.0 and v1.0.1 shipped
  broken that way). Check: `dexdump -l plain classes.dex | grep -c kotlin` > 1000.
- Signing: `keystore.jks` + `keystore.properties` (`KS_PASS=...`) in the repo root, both gitignored.
  `CN=Novyra, O=Novyra, C=TR`, SHA-256 `a7679c9b886eea342a67470314ece220d85f38df4055567cc9993a20bc04f929`.
  It is the **same certificate as the shipped 1.0.6**, so every build installs over it. Never change
  the password and never regenerate the key.
- Photos must be CC0 / Public domain / CC BY only (never CC BY-SA), with artist, license, license URL
  and source in `credits.json` and in the in-app credits screen.

## 5. The trap that cost us a release

**A Robolectric render that looks wrong is evidence about the app, not about the harness.** In the
1.3.0 round the harness showed an empty board, it was written off as "harness limits", and the same
empty board shipped to the phone. The harness was right both times.

Rules that follow from it:

1. Never judge a frame by "does it look plausible". **Read pixels**: count colours in the board
   rect, assert the board is not flat `#CACACC`, assert a tray region has photo colours. That is
   `PhotoPaintTest`; keep it in the gate.
2. The preview (`app/src/preview`, AWT) and the device must draw the same thing. When they disagree,
   suspect a painter method that is a no-op on one side — that is exactly what `globalAlpha` was.
3. A device video is data: extract frames and diff the regions. "The board never changed" (0.0 mean
   pixel difference over 19 s) proved no piece was ever placed, which is what killed the null-bitmap
   theory.
4. Nothing goes to the user before a person has opened the frame from the build being shipped.

## 6. Release state

- **bazl-1.3.1 is built, gated and pushed, but NOT published.** The APK is
  `bazl-1.3.1.apk` in `/downloads/` and at `/workspace/jigsaw/android/bazl.apk`:
  6,044,713 bytes, md5 `415b1c3913ac048c061ed5aebc647283`,
  sha256 `dc4afc71b65593f4cb6692ab9a2a9dfc285843c5ecfd151d570c2bdd7a9c8353`, versionCode 12.
- Publishing is owned by the parent's publishing agent — a task agent does not finish the release
  upload. The last attempt stalled on the GitHub release page: the APK went into the release
  *description* editor instead of the assets input (`#releases-upload`) and nothing was published.
  If you are asked to publish: on `https://github.com/novyra-apps/novyra-downloads/releases/new` the
  asset input is `document.getElementById('releases-upload')`; the description editor's input is
  `fc-release_body` and it rejects `.apk`.
- Published earlier: **bazl-1.3.0** (versionCode 11, md5 `477c1ee25336d8dc377b907ed8806002`) at
  https://github.com/novyra-apps/novyra-downloads/releases/tag/bazl-1.3.0 — this is what Ahmad has
  installed and what the 1.3.1 bugs were reported against.

## 7. Older notes

- Layout measured from the reference (738x1600 screenshot): square board 94% of the width starting
  at 25% of the height, plain sharp-cornered `#CACACC` rectangle; page background `#EDEEF0`; white
  toolbar band 0-12% with seven flat icon slots and the timer in the middle; white tray band 80-91%
  with pieces at ~71% of the band; `#F5F5F5` wordmark strip below it.
- Older releases: bazl-1.1.0 (md5 `9d48b2aa39f1369526089cb1f43fcbb0`), bazl-1.0.6 (the build the
  phone had before 1.3.0).
- Never delete the repository, its branches, its tags or old releases.

## 8. Dec 29 round: gems, a shop, and a baked board: the win dialog never opened (fixed), tray scroll direction (fixed)

Two defects found by writing executable tests for the paths the gate never touched. Both are in
`Engine.kt`, both covered by `app/src/test/kotlin/EvalTest.kt` (step 2b of `gate.sh`, no Robolectric
needed):

1. **Finishing a board never showed the win dialog.** `snapGroup()` set `win = true` but nothing
   ever set `screen = Screen.WIN`, so `drawWin`, the win screen's tap handling and the "best time"
   card were unreachable code. Every board ended on a dead, completed board with no way forward
   except the toolbar. Fixed: `screen = Screen.WIN` when the last piece lands.
2. **The tray only scrolled one way.** `trayScroll = pressScroll + (sx - pressX)` moved the strip
   the wrong way: a finger swiping left (the natural gesture to reach later pieces) was clamped to
   0, and only a right swipe moved anything. Fixed to `pressScroll - (sx - pressX)`.

Also measured in this round: 400 pieces (20x20) build in ~2 ms, all 400 place by dragging at
~0.7 ms per drag, 40/40 board taps hit their piece, 1000 hit probes in 50 ms, a full 400-piece
frame draws in ~310 ms through the JVM/AWT painter (7 MB heap) - **the draw cost needs a real
device measurement**, it is the one number that could still hurt on a phone.

Not built/published in this round: the sandbox was rebuilt, so `keystore.jks` and the deploy key
are gone. Re-signing needs the original keystore + `KS_PASS` (Drive has `novyra-games.keystore`
backed up 2026-12-15) or every build lands under a new certificate and will not install over 1.3.1.

### 8b. What was added after the evaluation

**Gems (the chip that used to lie).** `Economy` in `Engine.kt` owns the numbers: a finished board
pays 10/12/15/20/25/40/60 gems for 16/36/64/100/144/256/400 pieces, a hint costs 20, the daily gift
pays 25 once a day. `Screen.SHOP` is new: three hint packs (1/20, 3/50, 10/150), a greyed-out state
you cannot afford, the daily-gift card, and a back button to wherever it was opened from. Entry
points: the gem chip on HOME, the hint button when hints run out, and the win card. Bought hints now
survive a new board (`startGame` no longer resets them), and gems/hints/gift-day are persisted in
`SharedPreferences` - the gift day was not saved before, so the daily gift could be taken every
launch.

**Baked board (`Painter.offscreen`).** The placed pieces are drawn once into an offscreen surface
and blitted as one image; the bake is rebuilt only when the photo, the piece count, the placed count
or the board rect changes. Painters that cannot hand out a surface return null and the renderer
draws every piece as before. Measured in the JVM/AWT harness at 400 pieces / 300 placed: the baked
frame and the drawn frame are **pixel-identical** (mean channel difference 0.00), and the bake is
not cheaper there (51 ms vs 47 ms) because Java2D's scaled blit is the floor - **the device decides**.
The gate asserts the pixels match, that the bake happens once for two frames, that placing a piece
rebuilds it, and that the bake never costs more than 25% extra on the JVM.

### 8c. 1.3.3 work (not in 1.3.2): feel, sound

**Feel - the snap reach was measured, not guessed.** `SNAP_FRACTION` is a fraction of the piece, so
at 400 pieces a quarter of a piece is 4 px: too tight to hit. The old code covered that with a fixed
`24f / k` floor, which on a 400-piece board is 1.3 piece-widths - the board grabbed pieces that were
clearly somewhere else. `Feel.snapReachPx()` now clamps the reach to 7..22 screen px; per count:
16 -> 22.0, 36 -> 15.3, 64 -> 11.5, 100 -> 9.2, 144 -> 7.6, 256 -> 7.0, 400 -> 7.0 px. Still
PROVISIONAL (the two bounds are a matter of feel), but no longer wrong by construction.

**Sound - synthesised, not shipped as files.** `Sound.kt` builds every sound as PCM: a 54 ms wooden
tick for a lock, a doubled brighter tick (110 ms) for a closed row, a three-note rising figure
(520 ms) only for a finished board, a two-step pop for a hint, a coin pair for a purchase. All start
and end at zero, peak 0.45 full scale, deterministic noise so the tests are stable. `JigsawView`
plays them through one static `AudioTrack` per sound built once at startup, with the old
`ToneGenerator` kept as the fallback. The gate checks duration, peak, no clipping, that the five
sounds are actually different, that none clicks at the edges, and that the lock decays.

Polish list (next round): at 64 pieces the seam highlight reads as thick white lines - it should be
as quiet as it is at 400.
