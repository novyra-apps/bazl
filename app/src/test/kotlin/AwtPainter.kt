import com.novyra.bazl.*
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class AwtImage(val buf: BufferedImage) : GameImage {
    override val w get() = buf.width
    override val h get() = buf.height
}

/**
 * The same Painter the phone implements, drawn with java.awt. Used to render screens to PNG from
 * the exact Render.kt the APK runs, so a preview cannot drift from the device.
 */
class AwtPainter(var g: Graphics2D) : Painter {
    private var saved: Graphics2D? = null
    private val stack = ArrayDeque<Pair<AffineTransform, java.awt.Shape?>>()
    private val alphaStack = ArrayDeque<Float>()
    private var alpha = 1f
    private var fontReg: Font
    private var fontBold: Font

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val f = Font.createFont(Font.TRUETYPE_FONT, File(System.getProperty("bazl.font") ?: "/workspace/fonts/kufi-var.ttf"))
        fontReg = f.deriveFont(Font.PLAIN, 12f)
        fontBold = f.deriveFont(Font.BOLD, 12f)
    }

    override fun save() { stack.addLast(g.transform to g.clip); alphaStack.addLast(alpha) }
    override fun restore() {
        val (t, c) = stack.removeLast()
        g.transform = t
        g.clip = c
        alpha = alphaStack.removeLast()
    }
    override fun translate(dx: Float, dy: Float) { g.translate(dx.toDouble(), dy.toDouble()) }
    override fun scale(sx: Float, sy: Float) { g.scale(sx.toDouble(), sy.toDouble()) }
    override fun clipRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        g.clip = RoundRectangle2D.Float(x, y, w, h, r * 2f, r * 2f)
    }
    override fun clipPath(pts: FloatArray) { g.clip = toPath(pts) }

    private fun paint(c: Int): Color = Color(c, true)
    private fun apply() {
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0f, 1f))
    }

    override fun fillRect(x: Float, y: Float, w: Float, h: Float, color: Int) {
        apply(); g.color = paint(color); g.fillRect(x.toInt(), y.toInt(), w.toInt() + 1, h.toInt() + 1)
    }
    override fun fillRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int) {
        apply(); g.color = paint(color)
        g.fill(RoundRectangle2D.Float(x, y, w, h, r * 2f, r * 2f))
    }
    override fun strokeRoundRect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int, width: Float, dash: FloatArray?) {
        apply(); g.color = paint(color)
        val old = g.stroke
        g.stroke = if (dash != null) BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, dash, 0f)
                    else BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(RoundRectangle2D.Float(x, y, w, h, r * 2f, r * 2f))
        g.stroke = old
    }
    override fun fillPath(pts: FloatArray, color: Int) { apply(); g.color = paint(color); g.fill(toPath(pts)) }
    override fun strokePath(pts: FloatArray, color: Int, width: Float) {
        apply(); g.color = paint(color)
        val old = g.stroke
        g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(toPath(pts))
        g.stroke = old
    }
    override fun drawImage(img: GameImage, x: Float, y: Float, w: Float, h: Float, alphaIn: Float) {
        if (img !is AwtImage) return
        apply()
        val old = g.composite
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (alpha * alphaIn).coerceIn(0f, 1f))
        g.drawImage(img.buf, x.toInt(), y.toInt(), w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), null)
        g.composite = old
    }
    override fun text(s: String, x: Float, y: Float, size: Float, color: Int, align: Int, bold: Boolean) {
        apply()
        val f = (if (bold) fontBold else fontReg).deriveFont(size)
        g.font = f
        g.color = paint(color)
        val fm = g.fontMetrics
        val w = fm.stringWidth(s)
        val dx = when (align) { ALIGN_CENTER -> -w / 2f; ALIGN_RIGHT -> -w.toFloat(); else -> 0f }
        g.drawString(s, x + dx, y)
    }
    override fun measureText(s: String, size: Float, bold: Boolean): Float {
        g.font = (if (bold) fontBold else fontReg).deriveFont(size)
        return g.fontMetrics.stringWidth(s).toFloat()
    }
    override fun shadow(blur: Float, dy: Float, color: Int) { }
    override fun clearShadow() { }
    override val pixelScale: Float get() = g.transform.scaleX.toFloat()

    override fun offscreen(w: Int, h: Int): GameImage =
        AwtImage(BufferedImage(w.coerceAtLeast(1), h.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB))

    override fun beginOffscreen(img: GameImage, originX: Float, originY: Float) {
        val b = (img as AwtImage).buf
        val ng = b.createGraphics()
        ng.setRenderingHints(g.renderingHints)
        ng.scale(pixelScale.toDouble(), pixelScale.toDouble())
        ng.translate(-originX.toDouble(), -originY.toDouble())
        saved = g
        g = ng
    }

    override fun endOffscreen() {
        g.dispose()
        saved?.let { g = it }
        saved = null
    }

    override fun globalAlpha(a: Float) { alpha = a; apply() }

    private fun toPath(pts: FloatArray): Path2D.Float {
        val p = Path2D.Float()
        if (pts.size >= 2) p.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { p.lineTo(pts[i], pts[i + 1]); i += 2 }
        p.closePath()
        return p
    }
}
