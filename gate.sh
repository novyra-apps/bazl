#!/bin/bash
# Release gate. Fails loudly at the first broken step; never prints a green summary it did not earn.
set -u
ROOT=${BAZL_ROOT:-/workspace/jigsaw/android}
ROBO=/workspace/jigsaw/robo
BT=/workspace/android/sdk/build-tools/34.0.0
AJ=/workspace/android/sdk/platforms/android-34/android.jar
export JAVA_HOME=/workspace/android/jdk17
export PATH=$JAVA_HOME/bin:$PATH
# first argument: the APK to gate (default: the manual build). second: its compiled classes
APK=${1:-$ROOT/bazl.apk}
CLASSES=${2:-$ROOT/build/classes}
fail() { echo "GATE FAILED: $*"; exit 1; }

[ -f "$APK" ] || fail "no APK at $APK"
[ -d "$CLASSES" ] || fail "no compiled classes at $CLASSES"

echo "== 1. launcher activity in the APK =="
BADGE=$($BT/aapt2 dump badging "$APK" 2>/dev/null)
echo "$BADGE" | head -1
echo "$BADGE" | grep -q "launchable-activity: name='com.novyra.bazl.MainActivity'" \
  || fail "no launchable-activity com.novyra.bazl.MainActivity in the APK"
echo "ok: launchable-activity present"

echo "== 2. boot + first frame (real Canvas, Robolectric NATIVE graphics) =="
cd "$ROBO" || fail "no robo dir"
rm -rf classes/com && cp -r "$CLASSES/com" classes/ || fail "copying classes from $CLASSES"
CP="classes:$AJ:$(ls libs/*.jar libs_aar/*/classes.jar | tr '\n' ':')$JAVA_HOME/lib/kotlin-stdlib.jar"
# kotlin-stdlib lives with the compiler, not the JDK
CP="classes:$AJ:$(ls libs/*.jar libs_aar/*/classes.jar | tr '\n' ':')/workspace/android/kt/kotlinc/lib/kotlin-stdlib.jar"
javac -cp "$CP" -d classes test/RoboBootTest.java test/RoboFrameTest.java test/PhotoPaintTest.java test/DragPlaceTest.java || fail "test compile"
java -cp "$CP" org.junit.runner.JUnitCore RoboBootTest RoboFrameTest PhotoPaintTest DragPlaceTest | tee /tmp/gate-robo.log
grep -q "RESULT: 5 passed, 0 failed" /tmp/gate-robo.log || fail "RoboBootTest checks failed"
grep -qE "^OK \([0-9]+ tests?\)" /tmp/gate-robo.log || fail "RoboFrameTest failed"
# the pixels: the picture must reach the canvas, not just the file name
grep -q "board colours=" /tmp/gate-robo.log || fail "PhotoPaintTest did not report board colours"
grep -q "flatGrey=0/" /tmp/gate-robo.log || fail "the board is flat grey on the real canvas"
# the full drag: a piece dropped on its own slot must be counted as placed
grep -q "placed=1 tray=63" /tmp/gate-robo.log || fail "dropping a piece on its slot did not place it"
grep -q "wrong drop: placed=0" /tmp/gate-robo.log || fail "a wrong drop was counted as placed"

echo "== 2b. engine + paths + 400 pieces + the four reported bugs (JVM, same sources) =="
KC=/workspace/android/kt/kotlinc/bin/kotlinc
[ -x "$KC" ] || fail "no kotlinc at $KC"
# every main source that is pure Kotlin (no android.*) goes on this list. A new file that is
# missed here fails the gate with "unresolved reference" instead of a clear message, which is
# exactly what happened with Sound.kt - so the guard below classifies every file first.
JVM_SRCS="Engine.kt Paint.kt Render.kt Feel.kt Sound.kt"
ANDROID_SRCS="AndroidPainter.kt JigsawView.kt MainActivity.kt"
for f in app/src/main/kotlin/com/novyra/bazl/*.kt; do
  b=$(basename "$f")
  case " $JVM_SRCS $ANDROID_SRCS " in
    *" $b "*) ;;
    *) fail "new source $b is not classified: add it to JVM_SRCS (pure Kotlin) or ANDROID_SRCS (needs android.jar) in gate.sh step 2b" ;;
  esac
done
SRC=""
for b in $JVM_SRCS; do SRC="$SRC app/src/main/kotlin/com/novyra/bazl/$b"; done
"$KC" -nowarn $SRC app/src/test/kotlin/AwtPainter.kt app/src/test/kotlin/EvalTest.kt \
  -include-runtime -d /tmp/gate-eval.jar || fail "eval tests do not compile"
java -Djava.awt.headless=true -Dbazl.root="$ROOT" -jar /tmp/gate-eval.jar | tee /tmp/gate-eval.log
grep -q "RESULT: .* 0 failed" /tmp/gate-eval.log || fail "engine/paths/400-piece tests failed"

echo "== 3. look at the frame =="
FRAME=$ROBO/first-frame.png
[ -f "$FRAME" ] || fail "no first-frame.png"
ls -la "$FRAME"
echo
echo "GATE PASSED on $(basename "$APK"): $(md5sum "$APK" | cut -d' ' -f1)"
echo "Now open $FRAME yourself. Nothing goes to Ahmad until you have."
