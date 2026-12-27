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
}

object Col {
    const val PAPER = 0xFFF7F0E5.toInt()
    const val PAPER2 = 0xFFEFE4D3.toInt()
    const val PAPER3 = 0xFFE6D9C4.toInt()
    const val WHITE = 0xFFFFFCF7.toInt()
    const val INK = 0xFF1F2A31.toInt()
    const val INK2 = 0xFF5A686F.toInt()
    const val TEAL = 0xFF14574F.toInt()
    const val TEAL2 = 0xFF2C7A6D.toInt()
    const val TERRA = 0xFFC4623C.toInt()
    const val SAFF = 0xFFE3A63C.toInt()
    const val SLOT = 0x8CD6C5AA.toInt()
    const val SLOT_LINE = 0x59786046
    const val CARD = 0xFFEDE1CC.toInt()
}
