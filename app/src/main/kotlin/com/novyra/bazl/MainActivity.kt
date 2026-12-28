package com.novyra.bazl

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

class MainActivity : Activity() {
    private lateinit var view: JigsawView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { openFileOutput("last_error.txt", MODE_PRIVATE).use { it.write((e.toString() + "\n" + e.stackTrace.joinToString("\n")).toByteArray()) } } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
        window.setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        try {
            view = JigsawView(this)
            setContentView(view)
            // the saved game is kept so it can be continued, but the app always opens on the
            // home menu: jumping straight onto a half-played board read as a bug
            view.restoreIfAny()
        } catch (t: Throwable) {
            try { openFileOutput("last_error.txt", MODE_PRIVATE).use { it.write((t.toString() + "\n" + t.stackTrace.joinToString("\n")).toByteArray()) } } catch (_: Throwable) { }
            val tv = TextView(this)
            tv.text = "تعذّر تشغيل اللعبة\n" + t.toString() + "\n\nافتح الإعدادات ← التطبيقات ← بازل ← التخزين ← امسح البيانات ثم جرّب مرة تانية"
            tv.setPadding(48, 160, 48, 48)
            tv.textSize = 14f
            setContentView(tv)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    override fun onResume() { super.onResume(); view.postInvalidateOnAnimation() }
    override fun onPause() { super.onPause(); view.saveNow() }
    override fun onStop() { super.onStop(); view.saveNow() }
}
