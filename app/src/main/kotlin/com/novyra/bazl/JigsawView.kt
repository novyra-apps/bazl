package com.novyra.bazl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

class JigsawView(context: Context) : View(context) {

    val engine = Engine()
    var renderer: Renderer? = null
    private val images = ArrayList<GameImage?>()
    private var pinchStart = 0f
    private var pinchScale0 = 1f
    private var lastTapT = 0L
    private var winFrames = 0
    private val peekHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val peekRun = Runnable {
        if (engine.screen == Screen.PLAY && engine.pieces.isNotEmpty()) {
            engine.peek = true
            invalidate()
        }
    }
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var lastScreen: Screen? = null

    private var photoFiles: List<String> = emptyList()

    private val prefs by lazy { context.getSharedPreferences("bazl", Context.MODE_PRIVATE) }
    private var tone: ToneGenerator? = null

    // Synthesised PCM, one static track per sound, built once. ToneGenerator stays as the
    // fallback for a device that refuses an AudioTrack.
    private val tracks = HashMap<String, android.media.AudioTrack>()
    private var tracksReady = false

    private fun buildTracks() {
        if (tracksReady) return
        tracksReady = true
        for (k in arrayOf("lock", "line", "win", "hint", "buy")) {
            try {
                val pcm = Sound.pcm(k)
                val at = android.media.AudioTrack(
                    AudioManager.STREAM_MUSIC, Sound.RATE, android.media.AudioFormat.CHANNEL_OUT_MONO,
                    android.media.AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, android.media.AudioTrack.MODE_STATIC
                )
                at.write(pcm, 0, pcm.size)
                at.setVolume(0.9f)
                tracks[k] = at
            } catch (e: Throwable) { }
        }
    }

    private fun beep(kind: String) {
        if (!engine.soundOn) return
        try {
            buildTracks()
            val at = tracks[kind] ?: tracks["lock"]
            if (at != null) {
                at.stop()
                at.reloadStaticData()
                at.play()
                return
            }
        } catch (e: Throwable) { }
        beepTone(kind)
    }

    private fun beepTone(kind: String) {
        try {
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 45)
            val t = when (kind) {
                "win" -> ToneGenerator.TONE_PROP_PROMPT
                "hint" -> ToneGenerator.TONE_PROP_BEEP2
                else -> ToneGenerator.TONE_PROP_ACK
            }
            val ms = when (kind) {
                "win" -> Feel.WIN_TONE_MS
                "line" -> Feel.LINE_TONE_MS
                else -> Feel.SNAP_TONE_MS
            }
            tone?.startTone(t, ms)
        } catch (e: Exception) { }
    }

    private fun haptic(kind: String) {
        if (!engine.vibrateOn) return
        // PROVISIONAL (see Feel.kt): a light tick at every lock, no firmer tier for lines
        val c = when (kind) {
            "snap" -> HapticFeedbackConstants.KEYBOARD_TAP   // light tick
            "line" -> HapticFeedbackConstants.KEYBOARD_TAP   // same light tick
            "win" -> HapticFeedbackConstants.LONG_PRESS
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        performHapticFeedback(c)
    }

    private fun loadPrefs() {
        engine.soundOn = prefs.getBoolean("sound", true)
        engine.vibrateOn = prefs.getBoolean("vibrate", true)
        engine.showTime = prefs.getBoolean("timer", true)
        engine.gems = prefs.getInt("gems", 0)
        engine.hints = prefs.getInt("hints", 3)
        engine.giftDay = prefs.getInt("giftDay", -1)
        val b = prefs.getString("best", "") ?: ""
        for (part in b.split(";")) {
            val kv = part.split("=")
            if (kv.size == 2) kv[1].toLongOrNull()?.let { engine.best[kv[0]] = it }
        }
    }

    private fun savePrefs() {
        val b = engine.best.entries.joinToString(";") { "${it.key}=${it.value}" }
        prefs.edit()
            .putBoolean("sound", engine.soundOn)
            .putBoolean("vibrate", engine.vibrateOn)
            .putBoolean("timer", engine.showTime)
            .putString("best", b)
            .putInt("gems", engine.gems)
            .putInt("hints", engine.hints)
            .putInt("giftDay", engine.giftDay)
            .apply()
    }

    fun saveNow() {
        savePrefs()
        if (engine.screen == Screen.PLAY && !engine.win && engine.pieces.isNotEmpty()) {
            prefs.edit().putString("save", engine.serialize()).apply()
        }
    }

    fun restoreIfAny(): Boolean {
        val data = prefs.getString("save", null) ?: return false
        val ok = engine.restore(data)
        if (!ok) prefs.edit().remove("save").apply()
        else startedAt = System.currentTimeMillis() - engine.elapsedMs
        return ok
    }

    fun clearSave() { prefs.edit().remove("save").apply() }

    /** The share button on the selection screen: hands the app's name to any app the phone has. */
    private fun shareBoard() {
        try {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            send.type = "text/plain"
            send.putExtra(android.content.Intent.EXTRA_TEXT, "بازل — قطعة قطعة، بتصير الصورة")
            context.startActivity(android.content.Intent.createChooser(send, "مشاركة بازل"))
        } catch (t: Throwable) { crashLog(t) }
    }

    private fun crashLog(t: Throwable) {
        try {
            val sw = java.io.StringWriter()
            t.printStackTrace(java.io.PrintWriter(sw))
            context.openFileOutput("last_error.txt", Context.MODE_PRIVATE).use { it.write(sw.toString().toByteArray()) }
        } catch (e: Throwable) { }
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); tone?.release(); tone = null }

    init {
        engine.photos = photoFiles
        setBackgroundColor(Color.TRANSPARENT)
        loadPhotos()
        loadPrefs()
        engine.onEvent = { ev ->
            if (ev == "share") shareBoard() else { beep(ev); haptic(ev) }
            if (ev == "buy" || ev == "gift" || ev == "win") savePrefs()
            if (ev == "win") { winFrames = 24; postInvalidateOnAnimation() }
        }
        renderer = Renderer(engine, images)
        engine.vw = resources.displayMetrics.widthPixels.toFloat()
        engine.vh = resources.displayMetrics.heightPixels.toFloat()
        engine.layout()
    }

    private fun loadPhotos() {
        images.clear()
        val credits = ArrayList<Credit>()
        val keys = ArrayList<String>()
        try {
            val txt = context.assets.open("credits.json").bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(txt)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val key = o.getString("key")
                keys.add(key)
                credits.add(
                    Credit(
                        key, o.optString("title_ar"), o.optString("cat"), o.optString("license"),
                        o.optString("artist"), o.optString("file"), o.optString("source"),
                        o.optString("license_url")
                    )
                )
            }
        } catch (e: Exception) { }
        photoFiles = keys
        engine.photos = keys
        engine.credits = credits
        for (k in keys) {
            try {
                val tb = decodeThumb(k)
                images.add(if (tb != null) BitmapImage(tb) else null)
            } catch (e: Throwable) { images.add(null) }
        }
    }

    private fun decodeThumb(key: String): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
        return context.assets.open("photos/$key-c.jpg").use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private var fullIndex = -1
    private var loadingFull = false

    private fun ensureFullPhoto() {
        if (engine.screen != Screen.PLAY) return
        val idx = engine.photoIndex
        if (idx == fullIndex || loadingFull) return
        loadingFull = true
        Thread {
            var bmp: Bitmap? = null
            try {
                val key = photoFiles.getOrNull(idx)
                if (key != null) bmp = context.assets.open("photos/$key-c.jpg").use { BitmapFactory.decodeStream(it) }
            } catch (e: Throwable) { }
            post {
                val old = (renderer?.fullPhoto as? BitmapImage)?.bmp
                if (bmp != null) {
                    renderer?.fullPhoto = BitmapImage(bmp)
                    fullIndex = idx
                    if (old != null && old != bmp) old.recycle()
                }
                loadingFull = false
                invalidate()
            }
        }.start()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        engine.vw = w.toFloat()
        engine.vh = h.toFloat()
        engine.safeBottom = if (Build.VERSION.SDK_INT >= 21) 18f else 0f
        engine.layout()
    }

    override fun onDraw(canvas: Canvas) {
        // the clock starts once, when a board opens. It used to be re-anchored on every finger
        // down, so the timer restarted at 0:00 each time the player touched the screen
        if (engine.screen == Screen.PLAY && lastScreen != Screen.PLAY) {
            startedAt = System.currentTimeMillis()
            engine.elapsedMs = 0L
        }
        lastScreen = engine.screen
        if (engine.running && !engine.win) engine.elapsedMs = System.currentTimeMillis() - startedAt
        ensureFullPhoto()
        try {
            renderer?.draw(AndroidPainter(canvas, resources.displayMetrics.density))
        } catch (t: Throwable) {
            crashLog(t)
            canvas.drawColor(0xFFF7F0E5.toInt())
        }
        if (engine.win && winFrames > 0) { winFrames--; postInvalidateOnAnimation() }
        else if ((engine.running && !engine.win) || engine.isAnimating()) postInvalidateOnAnimation()
    }

    private var startedAt = 0L

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; downT = System.currentTimeMillis()
                if (engine.screen != Screen.PLAY) { invalidate(); return true }
                engine.onDown(x, y)
                // hold a finger down to peek at the picture (reference-app behaviour)
                if (y > 78f && y < engine.trayRect.y) {
                    peekHandler.removeCallbacks(peekRun)
                    peekHandler.postDelayed(peekRun, 380L)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    if (pinchStart == 0f) { pinchStart = d; pinchScale0 = engine.viewScale }
                    else engine.onPinch(d / pinchStart, pinchScale0,
                        (e.getX(0) + e.getX(1)) / 2f, (e.getY(0) + e.getY(1)) / 2f)
                } else engine.onMove(x, y)
                if (engine.peek && Math.abs(x - downX) > 18f) { peekHandler.removeCallbacks(peekRun); engine.peek = false }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount >= 2) {
                    pinchStart = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    pinchScale0 = engine.viewScale
                }
            }
            MotionEvent.ACTION_POINTER_UP -> pinchStart = 0f
            MotionEvent.ACTION_UP -> {
                pinchStart = 0f
                peekHandler.removeCallbacks(peekRun)
                if (engine.peek) { engine.peek = false; invalidate() }
                if (engine.screen != Screen.PLAY) {
                    if (Math.abs(x - downX) < 24f && Math.abs(y - downY) < 24f) engine.tapUI(x, y)
                    invalidate(); return true
                }
                val wasTap = Math.abs(x - downX) < 12f && Math.abs(y - downY) < 12f && System.currentTimeMillis() - downT < 320
                engine.onUp(x, y)
                if (wasTap) engine.tapUI(x, y)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pinchStart = 0f
                peekHandler.removeCallbacks(peekRun)
                engine.peek = false
                engine.onUp(x, y)
                invalidate()
            }
        }
        return true
    }

    fun tick() {
        if (engine.running && !engine.win) engine.elapsedMs = System.currentTimeMillis() - startedAt
    }
}
