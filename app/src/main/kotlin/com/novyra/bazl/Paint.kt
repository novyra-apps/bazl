package com.novyra.bazl

/** A loaded photo the renderer can blit. */
interface GameImage { val w: Int; val h: Int }

const val ALIGN_LEFT = 0
const val ALIGN_CENTER = 1
const val ALIGN_RIGHT = 2

/**
 * The whole UI is drawn through this tiny surface so the exact same drawing code can run on
 * Android (Canvas) and on the JVM (java.awt) for PNG previews and visual tests.
 */
interface Painter {
    fun save()
    fun restore()
    fun translate(dx: Float, dy: Float)
    fun scale(sx: Float, sy: Float)
    fun clipRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float)
    fun clipPath(pts: FloatArray)
    fun fillRect(x: Float, y: Float, w: Float, h: Float, color: Int)
    fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int)
    fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, width: Float, dash: FloatArray?)
    fun fillPath(pts: FloatArray, color: Int)
    fun strokePath(pts: FloatArray, color: Int, width: Float)
    fun drawImage(img: GameImage, x: Float, y: Float, w: Float, h: Float, alpha: Float)
    fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int, bold: Boolean)
    fun measureText(s: String, size: Float, bold: Boolean): Float
    fun shadow(blur: Float, dy: Float, color: Int)
    fun clearShadow()
    fun globalAlpha(a: Float)

    // ---- offscreen surface, for caching a finished board ----
    // The board is drawn piece by piece, so its cost grows with the piece count. A painter that
    // can hand out an offscreen surface lets the renderer bake the placed pieces once and blit
    // one image per frame. Painters that cannot return null and the renderer falls back to
    // drawing every piece, which is what the tests compare against.
    /** Device pixels per logical pixel. */
    val pixelScale: Float get() = 1f
    fun offscreen(w: Int, h: Int): GameImage? = null
    fun beginOffscreen(img: GameImage, originX: Float, originY: Float) {}
    fun endOffscreen() {}
}

object Col {
    // Palette measured on the Jigsawscapes screenshot (738x1600): neutral light gray page,
    // pure white surfaces, and a darker gray board.
    const val PAPER = 0xFFEDEEF0.toInt()     // page background (237,237,239)
    const val PAPER2 = 0xFFE2E4E7.toInt()
    const val PAPER3 = 0xFFD2D5DA.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val BOARD = 0xFFCACACC.toInt()     // empty board (202,202,204)
    const val STRIP = 0xFFF5F5F5.toInt()     // wordmark strip under the tray (245,245,245)
    const val INK = 0xFF1F2A31.toInt()
    const val INK2 = 0xFF5A686F.toInt()
    // The purple identity, measured on the reference's selection screen: a deep purple for the
    // primary button and the selected number, a light lavender for the selected cell and the
    // reward chip, the light gray page and white cards.
    const val PURPLE = 0xFF5C3DA6.toInt()   // primary (109,74,182 on the reference, deepened)
    const val PURPLE_D = 0xFF4A2E88.toInt() // pressed / gradient foot
    const val LAV = 0xFFF2E6FA.toInt()      // selected cell (242,230,250)
    const val LAV2 = 0xFFE7C9F9.toInt()     // reward chip (231,201,249)
    const val CARD = 0xFFFFFFFF.toInt()
}
