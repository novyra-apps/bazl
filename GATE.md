# Gate before any APK goes to Ahmad

Every release candidate must pass all three checks, on the finished APK, not on the source tree.
`bash gate.sh` runs them in order; a failure stops it.

## 1. The APK declares a launcher activity

```
aapt2 dump badging bazl.apk | grep launchable-activity
```

The badging line must be present and name `com.novyra.bazl.MainActivity`. A build that installs
but shows no icon in the launcher passes `apksigner verify` and still fails here, which is exactly
how a release once shipped broken.

## 2. The real Activity boots and draws a first frame

```
cd /workspace/jigsaw/robo
java -cp "$CP" org.junit.runner.JUnitCore RoboBootTest RoboFrameTest
```

`RoboBootTest` runs onCreate/onStart/onResume, measures and draws the view, drags a tray piece with
real MotionEvents and tears the Activity down. `RoboFrameTest` runs under
`@GraphicsMode(NATIVE)`, so the frame is painted by the real Android Canvas, and writes
`robo/first-frame.png`. It fails when the frame has fewer than three distinct colours, which is what
a blank or single-colour frame looks like.

Known limitation: this build has no merged-asset directory, so Robolectric does not mount
`assets/photos`. The frame proves layout, text and buttons draw, and that the Activity's own photo
loader runs without throwing, but the photo cards are empty in it. Photo decoding is checked by the
Java2D previews (`preview/*.png`), which decode the real JPEGs.

## 3. A person looks at the frame

Open `robo/first-frame.png` and look at it before sending anything. The gate exists because three
earlier builds reached Ahmad broken while every automated check was green: one with no launcher
activity, one that died loading images at startup, one shipped without the Kotlin classes.
