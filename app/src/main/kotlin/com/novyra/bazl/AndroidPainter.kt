package com.novyra.bazl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint

class BitmapImage(val bmp: Bitmap) : GameImage {
    override val w get() = bmp.width
    override val h get() = bmp.height
}

class AndroidPainter(var c: Canvas, val density: Float) : Painter {
    private var savedCanvas: Canvas? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val typeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private var gAlpha = 1f

    private fun applyAlpha(p: Paint, color: Int) {
        p.color = color
        if (gAlpha < 0.999f) p.alpha = (Color.alpha(color) * gAlpha).toInt().coerceIn(0, 255)
    }

    // the alpha rides on the canvas stack: Render brackets every alpha change in save/restore,
    // and without this the board guide's 24% leaked into everything drawn after it
    private val alphaStack = ArrayDeque<Float>()
    override fun save() { c.save(); alphaStack.addLast(gAlpha) }
    override fun restore() { c.restore(); if (alphaStack.isNotEmpty()) gAlpha = alphaStack.removeLast() }
    override fun translate(dx: Float, dy: Float) { c.translate(dx, dy) }
    override fun scale(sx: Float, sy: Float) { c.scale(sx, sy) }

    override fun clipRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        rect.set(x, y, x + w, y + h); path.reset(); path.addRoundRect(rect, r, r, Path.Direction.CW); c.clipPath(path)
    }
    override fun clipPath(pts: FloatArray) { buildPath(pts); c.clipPath(path) }

    override fun fillRect(x: Float, y: Float, w: Float, h: Float, color: Int) { applyAlpha(fill, color); c.drawRect(x, y, x + w, y + h, fill) }
    override fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
        applyAlpha(fill, color); rect.set(x, y, x + w, y + h); c.drawRoundRect(rect, r, r, fill)
    }
    override fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, width: Float, dash: FloatArray?) {
        applyAlpha(stroke, color); stroke.strokeWidth = width
        stroke.pathEffect = if (dash != null) android.graphics.DashPathEffect(dash, 0f) else null
        rect.set(x, y, x + w, y + h); c.drawRoundRect(rect, r, r, stroke)
        stroke.pathEffect = null
    }
    override fun fillPath(pts: FloatArray, color: Int) { applyAlpha(fill, color); buildPath(pts); c.drawPath(path, fill) }
    override fun strokePath(pts: FloatArray, color: Int, width: Float) {
        applyAlpha(stroke, color); stroke.strokeWidth = width; buildPath(pts); c.drawPath(path, stroke)
    }
    override fun drawImage(img: GameImage, x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        val b = (img as BitmapImage).bmp
        val old = fill.alpha
        fill.alpha = (alpha.coerceIn(0f, 1f) * gAlpha * 255).toInt().coerceIn(0, 255)
        rect.set(x, y, x + w, y + h)
        c.drawBitmap(b, null, rect, fill)
        fill.alpha = old
    }
    override fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int, bold: Boolean) {
        applyAlpha(textPaint, color); textPaint.textSize = size
        textPaint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else typeface
        textPaint.textAlign = when (align) { ALIGN_CENTER -> Paint.Align.CENTER; ALIGN_RIGHT -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
        c.drawText(s, x, y, textPaint)
    }
    override fun measureText(s: String, size: Float, bold: Boolean): Float {
        textPaint.textSize = size
        textPaint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else typeface
        return textPaint.measureText(s)
    }
    override fun shadow(blur: Float, dy: Float, color: Int) { fill.setShadowLayer(blur, 0f, dy, color) }
    override fun clearShadow() { fill.clearShadowLayer() }
    /**
     * Real alpha on the device. This used to be a no-op, so anything drawn at a reduced opacity
     * (the picture guide under the pieces, the preview overlay, a fading ghost) came out at full
     * strength on the phone while the preview showed it correctly.
     */
    override fun offscreen(w: Int, h: Int): GameImage? =
        BitmapImage(Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888))

    override fun beginOffscreen(img: GameImage, originX: Float, originY: Float) {
        val b = (img as BitmapImage).bmp
        savedCanvas = c
        c = Canvas(b)
        c.translate(-originX, -originY)
    }

    override fun endOffscreen() {
        savedCanvas?.let { c = it }
        savedCanvas = null
    }

    override fun globalAlpha(a: Float) { gAlpha = a.coerceIn(0f, 1f) }

    private fun buildPath(pts: FloatArray) {
        path.reset()
        if (pts.size >= 2) path.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { path.lineTo(pts[i], pts[i + 1]); i += 2 }
        path.close()
    }
}
