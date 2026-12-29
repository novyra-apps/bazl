package com.novyra.bazl

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** Draws every screen from engine state. Used by the Android View and by the PNG preview tool. */
class Renderer(val e: Engine, var photos: List<GameImage?> = emptyList()) {
    /** Full-resolution bitmap for the photo being played; falls back to the thumbnail. */
    var fullPhoto: GameImage? = null

    /** Off for the pixel comparison in the tests. */
    var cacheEnabled = true
    private var placedCache: GameImage? = null
    private var placedKey = ""
    /** how many times the baked board was rebuilt, for the tests */
    var cacheBuilt = 0

    /** Below this many placed pieces, baking costs more than it saves. */
    private val cacheMinPieces = 60
    /** Room for the bevel and the seam line that run just outside the board edge. */
    private val cachePad = 4f

    private fun playPhoto(): GameImage? = fullPhoto ?: photos.getOrNull(e.photoIndex)

    private fun piecePath(p: Piece, cx: Float, cy: Float, scale: Float): FloatArray {
        val out = FloatArray(p.pts.size)
        var i = 0
        while (i < p.pts.size) {
            out[i] = cx + (p.pts[i] - p.cx) * scale
            out[i + 1] = cy + (p.pts[i + 1] - p.cy) * scale
            i += 2
        }
        return out
    }

    fun draw(pt: Painter) {
        when (e.screen) {
            Screen.PLAY -> drawPlay(pt)
            Screen.HOME -> drawHome(pt)
            Screen.GALLERY -> drawGallery(pt)
            Screen.SELECT -> drawSelect(pt)
            Screen.MENU -> { drawPlay(pt); drawMenu(pt) }
            Screen.WIN -> { drawPlay(pt); drawWin(pt) }
            Screen.SETTINGS -> drawSettings(pt)
            Screen.CREDITS -> drawCredits(pt)
            Screen.SHOP -> drawShop(pt)
        }
        e.toast?.let { if (System.currentTimeMillis() < e.toastUntil) drawToast(pt, it) }
    }

    private fun paper(pt: Painter) {
        // one flat background: the two-tone band left a visible seam across the screen
        pt.fillRect(0f, 0f, e.vw, e.vh, Col.PAPER)
    }

    // ---------------- play ----------------
    private fun drawPlay(pt: Painter) {
        paper(pt)
        // measured: a white band behind the toolbar, ending at 12% of the height with a soft edge
        pt.fillRect(0f, 0f, e.vw, e.tbBand, Col.WHITE)
        pt.fillRect(0f, e.tbBand, e.vw, 3f, 0x14000000)
        pt.fillRect(0f, e.tbBand + 3f, e.vw, 4f, 0x0B000000)
        pt.fillRect(0f, e.tbBand + 7f, e.vw, 5f, 0x06000000)
        drawBoard(pt)
        val now = System.currentTimeMillis()
        val k = e.k()
        val moving = ArrayList<Group>()
        val lockedGroups = ArrayList<Group>()
        for (g in e.groups) {
            val gx = g.offsetX(now); val gy = g.offsetY(now)
            val locked = abs(gx) < 0.5f && abs(gy) < 0.5f && g.animDur == 0L
            if (!locked) { moving.add(g); continue }
            lockedGroups.add(g)
        }
        drawPlaced(pt, lockedGroups, k)
        for (g in moving) {
            var gx = g.offsetX(now); var gy = g.offsetY(now)
            if (g === e.dragGroup) { gx += e.magnetDX; gy += e.magnetDY }
            for (p in g.pieces) drawPieceAt(pt, p, e.board.x + (p.cx + gx) * k, e.board.y + (p.cy + gy) * k, k, true, 1f, true)
        }
        // brief highlight on the seams that just closed (not the whole piece outline)
        val fg = e.flashGroup
        if (fg != null && e.flashDur > 0L) {
            val age = now - e.flashT0
            if (age in 0 until e.flashDur) {
                val fade = 1f - age.toFloat() / e.flashDur
                // a light touch: the whole grid flashing white on every lock is noise, not feedback
                val a = (fade * 0.34f * 255f).toInt().coerceIn(0, 255)
                drawSeams(pt, fg, k, (a shl 24) or 0xFFFFFF)
            }
        }
        drawTray(pt)
        if (e.previewOn || e.peek) drawPreview(pt)
        drawToolbar(pt)
    }

    /**
     * The placed pieces: either every piece drawn again each frame, or one baked image that is
     * rebuilt only when the board, the zoom or the placed count changes. Both paths draw the same
     * thing - the tests compare their pixels.
     */
    private fun drawPlaced(pt: Painter, locked: List<Group>, k: Float) {
        fun drawAll() {
            for (g in locked) for (p in g.pieces) drawPieceAt(pt, p, e.board.x + p.cx * k, e.board.y + p.cy * k, k, false, 1f, true)
        }
        if (!cacheEnabled || e.placed < cacheMinPieces) { drawAll(); return }
        val key = "${e.photoIndex}|${e.count}|${e.placed}|${e.board.x.toInt()}|${e.board.y.toInt()}|${e.board.w.toInt()}|${e.board.h.toInt()}"
        if (placedCache == null || key != placedKey) {
            val ps = pt.pixelScale
            val w = ((e.board.w + cachePad * 2) * ps).toInt()
            val h = ((e.board.h + cachePad * 2) * ps).toInt()
            val img = pt.offscreen(w, h)
            if (img == null) { drawAll(); return }
            pt.beginOffscreen(img, e.board.x - cachePad, e.board.y - cachePad)
            drawAll()
            pt.endOffscreen()
            placedCache = img
            placedKey = key
            cacheBuilt++
        }
        pt.drawImage(placedCache!!, e.board.x - cachePad, e.board.y - cachePad, e.board.w + cachePad * 2, e.board.h + cachePad * 2, 1f)
    }

    private fun drawBoard(pt: Painter) {
        // Measured on the reference: a plain rectangle, sharp corners, no shadow, no border
        // line. The picture is revealed piece by piece, so an empty board is just flat gray.
        val b = e.board
        pt.fillRect(b.x, b.y, b.w, b.h, Col.BOARD)
        if (!e.guideOn) return
        // The picture stays faintly on the board under the pieces. A board with nothing on it
        // reads as a broken game (it did on the phone), and a guide is also what makes the
        // first piece easy to aim.
        val img = playPhoto() ?: return
        pt.save()
        pt.clipRoundRect(b.x, b.y, b.w, b.h, 0f)
        pt.globalAlpha(0.24f)
        pt.drawImage(img, b.x, b.y, b.w, b.h, 1f)
        pt.restore()
    }

    private fun drawPieceAt(pt: Painter, p: Piece, cx: Float, cy: Float, scale: Float, shadowed: Boolean, alpha: Float, onBoard: Boolean = false) {
        pt.save()
        if (alpha < 1f) pt.globalAlpha(alpha)
        if (shadowed) pt.shadow(7f, 4f, 0x4A2A3540)
        val pp = piecePath(p, cx, cy, scale)
        // On the board a piece is its photo: filling the outline white first and then clipping the
        // photo into it left a white hairline of bleed on every side, which is what made the seams
        // read as thick grout at 64 pieces. In the tray the white backing is wanted - a piece there
        // sits on white paper and needs an opaque body.
        if (!onBoard) pt.fillPath(pp, 0xFFFFFFFF.toInt())
        pt.clearShadow()
        pt.save()
        pt.clipPath(pp)
        playPhoto()?.let {
            pt.drawImage(it, cx - p.cx * scale, cy - p.cy * scale, PW * scale, PH * scale, 1f)
        }
        pt.restore()
        // bevel, as measured on the reference: every piece carries a light edge on its
        // top-left and a shadow on its bottom-right, so it reads as a real puzzle piece
        // instead of a flat tile. Both strokes are drawn inside the piece outline.
        pt.save()
        pt.clipPath(pp)
        // widths follow the piece size, so a piece reads the same on a 390pt preview and a
        // 1080px phone. Fixed pixel widths made the preview's bevel three times too heavy and
        // hid the real question (does the picture draw?)
        // On the board the seam has to stay quiet: the reference reads as a thin cut, not as a
        // white grout line. A piece in the tray keeps the stronger bevel, because there it is an
        // object sitting on white paper and needs the edge to read at all.
        val bw2 = (scale * (if (onBoard) 1.5f else 2.9f)).coerceIn(0.7f, 3.6f)
        val hi = if (onBoard) 0x2EFFFFFF else 0x78FFFFFF
        val lo = if (onBoard) 0x3322303A else 0x6622303A
        pt.save(); pt.translate(-bw2 * 0.55f, -bw2 * 0.55f)
        pt.strokePath(pp, hi, bw2)
        pt.restore()
        pt.save(); pt.translate(bw2 * 0.55f, bw2 * 0.55f)
        pt.strokePath(pp, lo, bw2)
        pt.restore()
        pt.restore()
        // a hairline on the outline itself keeps the seam crisp between two placed pieces.
        // on the board it is dark, as on the reference: the cut reads as a thin shadow line
        // with the light bevel sitting above it, not as white grout between the pieces
        val hair = (scale * (if (onBoard) 0.75f else 1.0f)).coerceIn(0.45f, 1.4f)
        pt.strokePath(pp, if (onBoard) 0x591F2A31 else 0x59FFFFFF, hair)
        if (!onBoard) pt.strokePath(pp, 0x5C22303A, hair * 1.4f)
        pt.restore()
    }

    /**
     * Strokes only the internal seams of a group: the stretch of each piece outline that runs
     * along the side shared with a neighbour in the same group. That is the edge that just
     * joined, so the flash reads as a seam lighting up rather than the piece going pale.
     */
    private fun drawSeams(pt: Painter, g: Group, k: Float, col: Int) {
        val cells = HashSet<Int>()
        for (p in g.pieces) cells.add(p.row * 1000 + p.col)
        // only the pieces that just joined light up; without this every lock re-lit the seams of
        // the whole group, which on a nearly finished board is the entire grid
        val lit = if (e.flashPieces.isEmpty()) null else e.flashPieces.map { it.id }.toHashSet()
        pt.save()
        for (p in g.pieces) {
            if (lit != null && !lit.contains(p.id)) continue
            val sides = ArrayList<Int>(4)
            if (cells.contains(p.row * 1000 + p.col - 1)) sides.add(0)
            if (cells.contains(p.row * 1000 + p.col + 1)) sides.add(1)
            if (cells.contains((p.row - 1) * 1000 + p.col)) sides.add(2)
            if (cells.contains((p.row + 1) * 1000 + p.col)) sides.add(3)
            if (sides.isEmpty()) continue
            val n = p.pts.size / 2
            for (side in sides) {
                var px = 0f; var py = 0f; var have = false
                for (i in 0 until n) {
                    val ix = p.pts[i * 2]
                    val iy = p.pts[i * 2 + 1]
                    val on = when (side) {
                        0 -> abs(ix - (p.cx - p.w / 2f)) < p.w * 0.16f
                        1 -> abs(ix - (p.cx + p.w / 2f)) < p.w * 0.16f
                        2 -> abs(iy - (p.cy - p.h / 2f)) < p.h * 0.16f
                        else -> abs(iy - (p.cy + p.h / 2f)) < p.h * 0.16f
                    }
                    if (on) {
                        val sx = e.board.x + ix * k
                        val sy = e.board.y + iy * k
                        if (have) pt.strokePath(floatArrayOf(px, py, sx, sy), col, 1.3f)
                        px = sx; py = sy; have = true
                    } else have = false
                }
            }
        }
        pt.restore()
    }

    private fun drawTray(pt: Painter) {
        val t = e.trayRect
        pt.fillRect(0f, t.y - 6f, e.vw, 6f, 0x0F000000)
        pt.fillRect(0f, t.y, e.vw, t.h, Col.WHITE)
        pt.fillRect(0f, t.y, e.vw, 1.2f, 0x1A5A6470)
        // measured: a lighter strip under the tray carries the wordmark, 91%..100% of the height
        val stripY = t.y + t.h
        pt.fillRect(0f, stripY, e.vw, e.vh - stripY, Col.STRIP)
        // the reference's strip carries a wordmark. The Arabic name at this size reads as
        // stray shapes, so the mark is set in spaced Latin capitals, like the reference's own
        run {
            // sized off the reference: its wordmark's capitals are about 4.3% of the screen
            // width, and the mark fills the middle of the strip
            val mark = "BAZL"
            val sz = e.vw * 0.058f
            val sp = sz * 0.20f
            var tw = -sp
            for (c in mark) tw += pt.measureText(c.toString(), sz, true) + sp
            var mx = e.vw / 2f - tw / 2f
            val my = stripY + (e.vh - stripY) * 0.5f + sz * 0.36f
            for (c in mark) {
                val cw = pt.measureText(c.toString(), sz, true)
                pt.text(c.toString(), mx + cw / 2f, my, sz, 0xFFB4B8BE.toInt(), ALIGN_CENTER, true)
                mx += cw + sp
            }
        }
        val list = e.trayView()
        val cy = t.y + t.h * 0.5f
        pt.save()
        pt.clipRoundRect(0f, t.y + 2f, e.vw, t.h - 2f, 0f)
        for (i in list.indices) {
            val c = e.trayItemCentre(i)
            if (c.x < -e.itemSize || c.x > e.vw + e.itemSize) continue
            // never show a piece sliced by the shuffle lane
            if (!e.trayItemVisible(i)) continue
            val p = list[i]
            // one scale for every piece, so all cells are the same size. A piece with tabs on
            // both sides stands ~20% taller than one without: forcing equal heights would need
            // either unequal cells or clipped tabs, and the reference's own tray varies too.
            val sc = e.trayScale
            drawPieceAt(pt, p, c.x, cy, sc, true, 1f)
            if (e.selected.contains(p)) {
                // outline follows the piece itself, plus a check badge: no UI box around a puzzle piece
                pt.strokePath(piecePath(p, c.x, cy, sc), Col.PURPLE, 2.4f)
                val bx = c.x + e.itemSize * 0.40f
                val by = cy - e.itemSize * 0.40f
                pt.fillRoundRect(bx - 9f, by - 9f, 18f, 18f, 9f, Col.PURPLE)
                pt.strokePath(floatArrayOf(bx - 4f, by, bx - 1f, by + 3.5f, bx + 4.5f, by - 4f), Col.WHITE, 2.0f)
            }
            if (e.hintPiece === p && System.currentTimeMillis() < e.hintUntil) {
                pt.strokeRoundRect(c.x - e.itemSize * 0.5f, cy - e.itemSize * 0.5f, e.itemSize, e.itemSize, e.itemSize * 0.5f, Col.LAV, 2.5f, null)
            }
        }
        pt.restore()
        // no "pieces remaining" counter: the toolbar already shows placed/total
        if (e.edgesOnly) {
            pt.text("${list.size} قطعة حواف من ${e.tray.size}", e.vw - 14f, t.y - 8f, 11f, 0xCC5A6470.toInt(), ALIGN_RIGHT, true)
        }
        val sb = e.shuffleBtn
        pt.save()
        pt.shadow(12f, 4f, 0x26000000)
        pt.fillRoundRect(sb.x, sb.y, sb.w, sb.h, 14f, Col.WHITE)
        pt.clearShadow()
        pt.restore()
        pt.strokeRoundRect(sb.x, sb.y, sb.w, sb.h, 14f, 0x1F5A6470, 1.2f, null)
        icon(pt, 6, sb.x + sb.w / 2f, sb.y + sb.h / 2f, Col.INK)
    }

    /** Height of a piece's outline in image space, tabs included. */
    private fun pieceBBoxHeight(p: Piece): Float {
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 1
        while (i < p.pts.size) {
            val y = p.pts[i]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            i += 2
        }
        return (maxY - minY).coerceAtLeast(1f)
    }

    private fun drawPreview(pt: Painter) {
        val b = e.board
        val k = e.k()
        pt.save()
        pt.globalAlpha(0.95f)
        pt.clipRoundRect(b.x, b.y, b.w, b.h, 0f)
        playPhoto()?.let { pt.drawImage(it, b.x, b.y, b.w, b.h, 1f) }
        pt.restore()
        // the eye also reveals the cut grid, as a guide you can turn off
        pt.save()
        pt.clipRoundRect(b.x, b.y, b.w, b.h, 0f)
        val lw = if (e.pieces.size > 150) 0.8f else 1.0f
        for (p in e.pieces) {
            if (p.group != null) continue
            pt.strokePath(piecePath(p, b.x + p.cx * k, b.y + p.cy * k, k), 0x4D1F2A31, lw)
        }
        pt.restore()
    }

    // ---------------- toolbar ----------------
    private fun icon(pt: Painter, kind: Int, cx: Float, cy: Float, color: Int, w: Float = 1.9f) {
        val s = 9f
        when (kind) {
            0 -> { // back arrow: a chevron with a tail, as on the reference
                pt.strokePath(floatArrayOf(cx + 4f, cy - 8f, cx - 5f, cy, cx + 4f, cy + 8f), color, w)
                pt.strokePath(floatArrayOf(cx - 5f, cy, cx + 8f, cy), color, w)
            }
            1 -> { // undo
                pt.strokePath(floatArrayOf(cx + 5f, cy - 6f, cx - 5f, cy - 6f, cx - 5f, cy + 1f), color, w)
                pt.strokePath(floatArrayOf(cx - 8f, cy - 3f, cx - 5f, cy - 6f, cx - 2f, cy - 3f), color, w)
                pt.strokePath(floatArrayOf(cx - 5f, cy + 1f, cx + 1f, cy + 6f, cx + 7f, cy + 2f), color, w)
            }
            2 -> { // hint bulb: glass, neck, base
                pt.strokeRoundRect(cx - 7f, cy - 10f, 14f, 14f, 7f, color, w, null)
                pt.strokePath(floatArrayOf(cx - 3.5f, cy + 4f, cx - 3.5f, cy + 7f), color, w)
                pt.strokePath(floatArrayOf(cx + 3.5f, cy + 4f, cx + 3.5f, cy + 7f), color, w)
                pt.strokePath(floatArrayOf(cx - 4.5f, cy + 9.5f, cx + 4.5f, cy + 9.5f), color, w)
            }
            3 -> { // edges: the dashed frame of the reference, no plus
                pt.strokeRoundRect(cx - 9f, cy - 9f, 18f, 18f, 2.5f, color, w, floatArrayOf(3.4f, 2.8f))
            }
            7 -> { // gift: present box with a ribbon and a bow
                pt.strokeRoundRect(cx - 8f, cy - 3f, 16f, 12f, 1.6f, color, w, null)
                pt.strokePath(floatArrayOf(cx - 9.5f, cy - 3f, cx + 9.5f, cy - 3f), color, w)
                pt.strokePath(floatArrayOf(cx, cy - 3f, cx, cy + 9f), color, w)
                pt.strokePath(floatArrayOf(cx, cy - 3f, cx - 5.5f, cy - 9f, cx - 1.5f, cy - 9.5f, cx, cy - 3f), color, w)
                pt.strokePath(floatArrayOf(cx, cy - 3f, cx + 5.5f, cy - 9f, cx + 1.5f, cy - 9.5f, cx, cy - 3f), color, w)
            }
            8 -> { // menu: three bars
                pt.strokePath(floatArrayOf(cx - 8f, cy - 6f, cx + 8f, cy - 6f), color, w)
                pt.strokePath(floatArrayOf(cx - 8f, cy, cx + 8f, cy), color, w)
                pt.strokePath(floatArrayOf(cx - 8f, cy + 6f, cx + 8f, cy + 6f), color, w)
            }
            5 -> { // sort tray: three bars of rising height (not a menu)
                pt.strokePath(floatArrayOf(cx - 7f, cy + 7f, cx + 7f, cy + 7f), color, 1.7f)
                pt.strokePath(floatArrayOf(cx - 5f, cy + 2f, cx - 5f, cy - 4f), color, 2.2f)
                pt.strokePath(floatArrayOf(cx, cy + 2f, cx, cy - 7f), color, 2.2f)
                pt.strokePath(floatArrayOf(cx + 5f, cy + 2f, cx + 5f, cy + 0f), color, 2.2f)
            }
            6 -> { // shuffle: two arrows crossing
                pt.strokePath(floatArrayOf(cx - 8f, cy - 6f, cx + 6f, cy + 6f), color, 1.9f)
                pt.strokePath(floatArrayOf(cx + 2f, cy + 6f, cx + 6f, cy + 6f, cx + 6f, cy + 2f), color, 1.9f)
                pt.strokePath(floatArrayOf(cx - 8f, cy + 6f, cx + 6f, cy - 6f), color, 1.9f)
                pt.strokePath(floatArrayOf(cx + 2f, cy - 6f, cx + 6f, cy - 6f, cx + 6f, cy - 2f), color, 1.9f)
            }
            4 -> { // eye
                pt.strokePath(floatArrayOf(cx - 10f, cy, cx - 5f, cy - 5f, cx, cy - 6f, cx + 5f, cy - 5f, cx + 10f, cy,
                    cx + 5f, cy + 5f, cx, cy + 6f, cx - 5f, cy + 5f, cx - 10f, cy), color, w)
                pt.fillRoundRect(cx - 2.6f, cy - 2.6f, 5.2f, 5.2f, 2.6f, color)
            }
        }
    }

    private fun drawToolbar(pt: Painter) {
        // measured on the reference: flat icons straight on the white band, no card and no
        // button boxes, seven evenly spaced slots with the timer in the middle one.
        // Slot order follows the reference: back, gift, menu, timer, hint, frame, eye.
        val cy = e.tbY
        val u = e.vw / 390f
        fun slot(i: Int, kind: Int, on: Boolean, badge: String? = null) {
            val cx = e.tbSlot(i)
            if (on) pt.fillRoundRect(cx - 26f * u, cy - 26f * u, 52f * u, 52f * u, 16f * u, Col.LAV)
            pt.save()
            pt.translate(cx, cy)
            pt.scale(1.2f * u, 1.2f * u)
            icon(pt, kind, 0f, 0f, if (on) Col.PURPLE else Col.INK, 1.7f)
            pt.restore()
            if (badge != null) {
                val bx = cx + 12f * u; val by = cy - 22f * u
                pt.fillRoundRect(bx, by, 20f * u, 20f * u, 10f * u, Col.PURPLE)
                pt.text(badge, bx + 10f * u, by + 14f * u, 11f * u, Col.WHITE, ALIGN_CENTER, true)
            }
        }
        slot(0, 0, false)                          // back
        slot(1, 7, false)                          // daily gift
        slot(2, 8, false)                          // menu
        if (e.showTime) pt.text(fmtTime(e.elapsedMs), e.tbSlot(3), cy + 8f * u, 15f * u, Col.PURPLE, ALIGN_CENTER, true)
        slot(4, 2, false, e.hints.toString())      // hint
        slot(5, 3, e.guideOn)                      // picture on the board
        slot(6, 4, e.previewOn)                    // eye
    }

    // ---------------- home / gallery / sheet ----------------
    /** Draws the square photo filling the rect (cover), clipped, never stretched. */
    private fun drawCover(pt: Painter, img: GameImage, x: Float, y: Float, w: Float, h: Float) {
        val side = max(w, h)
        val dx = x + (w - side) / 2f
        val dy = y + (h - side) / 2f
        pt.save()
        pt.clipRoundRect(x, y, w, h, 0f)
        pt.drawImage(img, dx, dy, side, side, 1f)
        pt.restore()
    }

    private fun drawHome(pt: Painter) {
        paper(pt)
        pt.text("بازل", e.vw - 22f, 62f, 26f, Col.INK, ALIGN_RIGHT, true)
        pt.fillRoundRect(18f, 30f, 104f, 42f, 21f, Col.LAV)
        gem(pt, 39f, 51f, 10f)
        pt.text(e.gems.toString(), 54f, 57f, 17f, Col.PURPLE_D, ALIGN_LEFT, true)
        pt.text("قطعة قطعة، بتصير الصورة", e.vw - 22f, 88f, 13f, Col.INK2, ALIGN_RIGHT, false)
        // daily card
        pt.save()
        pt.shadow(18f, 8f, 0x336B5539)
        pt.fillRoundRect(16f, 106f, e.vw - 32f, 190f, 20f, Col.CARD)
        pt.clearShadow()
        pt.clipRoundRect(16f, 106f, e.vw - 32f, 190f, 20f)
        photos.getOrNull(e.dailyIndex())?.let { drawCover(pt, it, 16f, 106f, e.vw - 32f, 190f) }
        pt.restore()
        pt.text("لوحة اليوم", e.vw - 32f, 132f, 13f, Col.WHITE, ALIGN_RIGHT, true)
        pt.text("كل اللوحات", e.vw - 22f, 330f, 14f, Col.INK2, ALIGN_RIGHT, true)

        // scrollable grid with every board except the daily one
        val gridTop = 348f
        val bottomBarH = 150f
        val availH = (e.vh - bottomBarH - gridTop - 16f).coerceAtLeast(80f)
        val cols = 2
        val gap = 12f
        val cw = (e.vw - 32f - gap) / cols
        val ch = cw
        val daily = e.dailyIndex()
        val grid = photos.indices.filter { it != daily }
        val rows = (grid.size + cols - 1) / cols
        e.homeMax = (rows * (ch + gap) - gap - availH).coerceAtLeast(0f)
        e.homeScroll = e.homeScroll.coerceIn(0f, e.homeMax)

        pt.save()
        pt.clipRoundRect(0f, gridTop - 6f, e.vw, availH + 6f, 0f)
        val cells = rows * cols
        for (gi in 0 until cells) {
            val cx = e.vw - 16f - cw - (gi % cols) * (cw + gap)
            val cy = gridTop + (gi / cols) * (ch + gap) - e.homeScroll
            if (cy > e.vh || cy + ch < gridTop - 6f) continue
            // uniform 3:4 cell; an empty slot keeps the same card colour so the grid stays even
            pt.fillRoundRect(cx, cy, cw, ch, 18f, Col.CARD)
            if (gi < grid.size) {
                pt.save()
                pt.clipRoundRect(cx, cy, cw, ch, 18f)
                photos[grid[gi]]?.let { pt.drawImage(it, cx, cy, cw, ch, 1f) }
                pt.restore()
            }
        }
        pt.restore()

        // bottom bar (fixed)
        pt.fillRect(0f, e.vh - bottomBarH, e.vw, bottomBarH, Col.PAPER)
        pt.fillRoundRect(18f, e.vh - 142f, e.vw - 36f, 40f, 20f, Col.WHITE)
        pt.text("الإعدادات", e.vw / 2f, e.vh - 116f, 12f, Col.INK2, ALIGN_CENTER, false)
        pt.fillRoundRect(18f, e.vh - 90f, e.vw - 36f, 58f, 18f, Col.PURPLE)
        pt.text("اختر لوحة", e.vw / 2f, e.vh - 52f, 16f, Col.WHITE, ALIGN_CENTER, true)
    }

    private fun drawGallery(pt: Painter) {
        paper(pt)
        pt.text("اختر لوحة", e.vw - 22f, 62f, 22f, Col.INK, ALIGN_RIGHT, true)

        // packs: one chip per category, "الكل" first
        val packs = e.packList()
        val labels = ArrayList<String>()
        labels.add("الكل")
        for (p in packs) labels.add(p.first)
        for (i in labels.indices) {
            if (i >= e.packChips.size) break
            val c = e.packChips[i]
            val on = i == e.packIdx
            pt.fillRoundRect(c.x, c.y, c.w, c.h, c.h / 2f, if (on) Col.PURPLE else Col.WHITE)
            pt.text(labels[i], c.x + c.w / 2f, c.y + c.h * 0.64f, 11.5f, if (on) Col.WHITE else Col.INK2, ALIGN_CENTER, on)
        }
        val shown = e.visibleBoards()
        val packName = if (e.packIdx == 0) "كل اللوحات" else packs.getOrNull(e.packIdx - 1)?.first ?: ""
        pt.text("$packName · ${shown.size} لوحة", e.vw - 18f, e.galleryGridTop() - 4f, 11f, 0xFF8A94A0.toInt(), ALIGN_RIGHT, false)

        val cols = 2
        val gap = 12f
        val cw = (e.vw - 32f - gap) / cols
        val ch = cw * 1.28f
        val top = e.galleryGridTop()
        pt.save()
        pt.clipRoundRect(0f, top - 2f, e.vw, e.vh - top + 2f, 0f)
        for ((gi, boardIdx) in shown.withIndex()) {
            val cx = e.vw - 16f - cw - (gi % cols) * (cw + gap)
            val cy = top + (gi / cols) * (ch + gap) - e.galleryScroll
            if (cy > e.vh || cy + ch < top - 2f) continue
            pt.fillRoundRect(cx, cy, cw, ch, 18f, Col.CARD)
            photos.getOrNull(boardIdx)?.let { pt.drawImage(it, cx, cy, cw, ch, 1f) }
            e.credits.getOrNull(boardIdx)?.let {
                pt.text(it.titleAr, cx + cw / 2f, cy + ch - 14f, 12f, Col.WHITE, ALIGN_CENTER, true)
            }
        }
        pt.restore()
        e.galleryMax = ((shown.size + 1) / 2 * (ch + gap) + top + 100f - e.vh).coerceAtLeast(0f)
    }

    /**
     * The piece-selection screen, drawn to the reference: a back button and a share button in the
     * header, a big card carrying the board's picture, the reward chip straddling the card's
     * bottom edge, and a white sheet with the three counts and the play button.
     */
    private fun drawSelect(pt: Painter) {
        paper(pt)
        val u = e.vw / 390f
        val img = photos.getOrNull(e.photoIndex)

        // header
        for (b in arrayOf(e.selBack, e.selShare)) {
            pt.save(); pt.shadow(8f * u, 3f * u, 0x1F2A2036); pt.clearShadow(); pt.restore()
            pt.fillRoundRect(b.x, b.y, b.w, b.h, b.w / 2f, Col.WHITE)
        }
        pt.save()
        pt.translate(e.selBack.x + e.selBack.w / 2f, e.selBack.y + e.selBack.h / 2f)
        pt.scale(1.15f * u, 1.15f * u)
        icon(pt, 0, 0f, 0f, Col.INK, 2.2f)
        pt.restore()
        pt.save()
        pt.translate(e.selShare.x + e.selShare.w / 2f, e.selShare.y + e.selShare.h / 2f)
        pt.scale(1.15f * u, 1.15f * u)
        // share: an arrow leaving a box
        pt.strokePath(floatArrayOf(-3f, -2f, -7f, -2f, -7f, 8f, 7f, 8f, 7f, 3f), Col.INK, 2.0f)
        pt.strokePath(floatArrayOf(0f, -9f, 0f, 3f), Col.INK, 2.0f)
        pt.strokePath(floatArrayOf(-4f, -5f, 0f, -9f, 4f, -5f), Col.INK, 2.0f)
        pt.restore()
        pt.text("اختيار القطع", e.vw / 2f, e.selBack.y + e.selBack.h * 0.66f, 20f * u, Col.INK, ALIGN_CENTER, true)

        // board card
        pt.save()
        pt.shadow(16f * u, 8f * u, 0x2E2A2036)
        pt.fillRoundRect(e.selCard.x, e.selCard.y, e.selCard.w, e.selCard.h, 20f * u, Col.WHITE)
        pt.clearShadow()
        pt.restore()
        pt.save()
        pt.clipRoundRect(e.selCard.x, e.selCard.y, e.selCard.w, e.selCard.h, 20f * u)
        img?.let { drawCover(pt, it, e.selCard.x, e.selCard.y, e.selCard.w, e.selCard.h) }
        // the cut grid the reference shows over the picture, at the count that is selected
        val gn = when (e.selCounts[e.selIdx]) { 64 -> 8; 100 -> 10; 144 -> 12; else -> 8 }
        val cw = e.selCard.w / gn
        val lw = (e.selCard.w / 500f).coerceIn(0.6f, 1.4f)
        for (i in 1 until gn) {
            pt.strokePath(floatArrayOf(e.selCard.x + i * cw, e.selCard.y, e.selCard.x + i * cw, e.selCard.b), 0x40FFFFFF, lw)
            pt.strokePath(floatArrayOf(e.selCard.x, e.selCard.y + i * cw, e.selCard.r, e.selCard.y + i * cw), 0x40FFFFFF, lw)
        }
        pt.restore()

        // reward chip, straddling the card's bottom edge
        pt.save()
        pt.shadow(10f * u, 4f * u, 0x2E2A2036)
        pt.fillRoundRect(e.selChip.x, e.selChip.y, e.selChip.w, e.selChip.h, e.selChip.h / 2f, Col.LAV2)
        pt.clearShadow()
        pt.restore()
        pt.strokeRoundRect(e.selChip.x, e.selChip.y, e.selChip.w, e.selChip.h, e.selChip.h / 2f, 0x335C3DA6, 1.4f * u, null)
        val chipCy = e.selChip.y + e.selChip.h / 2f
        val numSize = 17f * u
        val labSize = 15f * u
        val reward = Economy.rewardFor(e.selCounts[e.selIdx])
        val numW = pt.measureText(reward.toString(), numSize, true)
        val labW = pt.measureText("مكافأة:", labSize, true)
        val gemW = 20f * u
        val inner = numW + labW + gemW + 26f * u
        var x = e.selChip.x + (e.selChip.w - inner) / 2f
        // gem, then the amount, then the label, laid out right to left like the rest of the screen
        pt.fillPath(floatArrayOf(x + gemW / 2f, chipCy - 9f * u, x + gemW, chipCy, x + gemW / 2f, chipCy + 9f * u, x, chipCy), 0xFFB48CE8.toInt())
        pt.strokePath(floatArrayOf(x + gemW / 2f, chipCy - 9f * u, x + gemW, chipCy, x + gemW / 2f, chipCy + 9f * u, x, chipCy), 0xFF7B4FC4.toInt(), 1.4f * u)
        x += gemW + 8f * u
        pt.text(reward.toString(), x, chipCy + numSize * 0.36f, numSize, Col.PURPLE_D, ALIGN_LEFT, true)
        x += numW + 10f * u
        pt.text("مكافأة:", x, chipCy + labSize * 0.36f, labSize, Col.PURPLE_D, ALIGN_LEFT, true)

        // white sheet with the counts and the play button
        pt.fillRoundRect(e.selSheet.x, e.selSheet.y, e.selSheet.w, e.selSheet.h, 28f * u, Col.WHITE)
        pt.text("متوسط (مصري)", e.vw / 2f, e.selSheet.y + 40f * u, 14f * u, Col.INK2, ALIGN_CENTER, false)
        for (i in 0..2) {
            val c = e.selCells[i]
            val on = i == e.selIdx
            if (on) {
                val bw = c.w * 0.88f; val bh = c.h * 0.80f
                pt.fillRoundRect(c.x + (c.w - bw) / 2f, c.y + (c.h - bh) / 2f, bw, bh, 20f * u, Col.LAV)
            }
            val n = e.selCounts[i]
            val size = if (on) 40f * u else 29f * u
            pt.text(n.toString(), c.x + c.w / 2f, c.y + c.h * 0.52f, size, if (on) Col.PURPLE else 0xFFB9B6C0.toInt(), ALIGN_CENTER, true)
            if (on) pt.text("قطعة", c.x + c.w / 2f, c.y + c.h * 0.52f + 26f * u, 12f * u, Col.PURPLE, ALIGN_CENTER, false)
        }
        pt.save()
        pt.shadow(14f * u, 6f * u, 0x4D5C3DA6)
        pt.fillRoundRect(e.selPlay.x, e.selPlay.y, e.selPlay.w, e.selPlay.h, 10f * u, Col.PURPLE)
        pt.clearShadow()
        pt.restore()
        pt.text("لعب", e.vw / 2f, e.selPlay.y + e.selPlay.h * 0.66f, 19f * u, Col.WHITE, ALIGN_CENTER, true)
    }

    /** The in-game menu behind the third toolbar slot: undo, sort, another board, settings. */
    private fun drawMenu(pt: Painter) {
        val u = e.vw / 390f
        pt.fillRect(0f, 0f, e.vw, e.vh, 0x66000000.toInt())
        val top = e.menuRows[0].y - 40f * u
        pt.fillRoundRect(0f, top, e.vw, e.vh - top, 26f * u, Col.WHITE)
        pt.fillRoundRect(e.vw / 2f - 20f * u, top + 12f * u, 40f * u, 4f * u, 2f * u, 0x1F1F2A31)
        pt.text("خيارات", e.vw - 22f * u, top + 34f * u, 15f * u, Col.INK2, ALIGN_RIGHT, true)
        val labels = arrayOf("تراجع عن آخر قطعة", "ترتيب القطع", "لوحة تانية", "قطع الحواف فقط", "الإعدادات")
        for (i in 0..4) {
            val r = e.menuRows[i]
            pt.fillRoundRect(r.x, r.y, r.w, r.h - 10f * u, 16f * u, Col.PAPER)
            pt.text(labels[i], e.vw - r.x - 20f * u, r.y + r.h * 0.55f, 15f * u, Col.INK, ALIGN_RIGHT, true)
        }
    }

    private fun drawWin(pt: Painter) {
        pt.fillRect(0f, 0f, e.vw, e.vh, 0xB3000000.toInt())
        val w = e.vw - 56f
        val h = 340f
        val x = 28f
        val y = (e.vh - h) / 2f
        pt.shadow(24f, 12f, 0x55000000)
        pt.fillRoundRect(x, y, w, h, 26f, Col.WHITE)
        pt.clearShadow()
        pt.text("خلصت", e.vw / 2f, y + 62f, 26f, Col.INK, ALIGN_CENTER, true)
        e.credits.getOrNull(e.photoIndex)?.let {
            pt.text(it.titleAr, e.vw / 2f, y + 86f, 12.5f, Col.INK2, ALIGN_CENTER, false)
        }
        pt.text("${e.count} قطعة", e.vw / 2f, y + 102f, 11.5f, Col.INK2, ALIGN_CENTER, false)
        pt.fillRoundRect(x + 20f, y + 108f, (w - 52f) / 2f, 78f, 16f, Col.PAPER2)
        pt.fillRoundRect(x + 32f + (w - 52f) / 2f, y + 108f, (w - 52f) / 2f, 78f, 16f, Col.PAPER2)
        pt.text(fmtTime(e.elapsedMs), x + 20f + (w - 52f) / 4f, y + 148f, 22f, Col.PURPLE, ALIGN_CENTER, true)
        pt.text("وقتك", x + 20f + (w - 52f) / 4f, y + 172f, 11f, Col.INK2, ALIGN_CENTER, false)
        val firstWin = !e.hadBest
        val bx2 = x + 32f + (w - 52f) / 2f + (w - 52f) / 4f
        pt.text(if (firstWin) "—" else fmtTime(e.lastBest), bx2, y + 148f, 22f, Col.PURPLE, ALIGN_CENTER, true)
        val bestLabel = when { firstWin -> "أول مرة"; e.isNewBest -> "أفضل وقت جديد"; else -> "أفضل وقت" }
        pt.text(bestLabel, bx2, y + 172f, 11f, Col.INK2, ALIGN_CENTER, false)
        // what this board paid, and the balance it left
        val ry = y + 214f
        pt.fillRoundRect(x + 20f, ry - 22f, w - 40f, 44f, 14f, Col.LAV)
        gem(pt, x + w - 54f, ry, 10f)
        pt.text("+${e.lastReward}", x + w - 70f, ry + 6f, 17f, Col.PURPLE_D, ALIGN_RIGHT, true)
        pt.text("مجموعك: ${e.gems}", x + 36f, ry + 5f, 12f, Col.PURPLE_D, ALIGN_LEFT, true)
        pt.fillRoundRect(x + 20f, y + h - 82f, w - 40f, 52f, 16f, Col.PURPLE)
        pt.text("لوحة تانية", e.vw / 2f, y + h - 48f, 15f, Col.WHITE, ALIGN_CENTER, true)
        pt.text("الرئيسية", e.vw / 2f, y + h - 18f, 12f, Col.INK2, ALIGN_CENTER, false)
    }

    /** A faceted gem, the currency mark. */
    private fun gem(pt: Painter, cx: Float, cy: Float, r: Float, color: Int = 0xFFB48CE8.toInt()) {
        pt.fillPath(floatArrayOf(cx, cy - r, cx + r * 0.95f, cy - r * 0.15f, cx, cy + r, cx - r * 0.95f, cy - r * 0.15f), color)
        pt.strokePath(floatArrayOf(cx, cy - r, cx + r * 0.95f, cy - r * 0.15f, cx, cy + r, cx - r * 0.95f, cy - r * 0.15f), 0xFF7B4FC4.toInt(), 1.2f)
        pt.strokePath(floatArrayOf(cx - r * 0.95f, cy - r * 0.15f, cx + r * 0.95f, cy - r * 0.15f), 0xFF7B4FC4.toInt(), 1.2f)
    }

    /** The shop: the gem balance and three hint packs. */
    private fun drawShop(pt: Painter) {
        paper(pt)
        val u = e.vw / 390f
        pt.text("المتجر", e.vw - 22f * u, 60f * u, 22f * u, Col.INK, ALIGN_RIGHT, true)

        val bw = 104f * u; val bh = 42f * u
        val bx = 18f * u; val by = 32f * u
        pt.fillRoundRect(bx, by, bw, bh, bh / 2f, Col.LAV)
        gem(pt, bx + 21f * u, by + bh / 2f, 10f * u)
        pt.text(e.gems.toString(), bx + 36f * u, by + bh * 0.5f + 6f * u, 17f * u, Col.PURPLE_D, ALIGN_LEFT, true)

        pt.text("تلميحاتك: ${e.hints}", e.vw - 22f * u, 96f * u, 13f * u, Col.INK2, ALIGN_RIGHT, false)
        pt.text("كل تلميح بيفتح قطعة وحدة، والجواهر بتيجي من اللوحات اللي بتخلصها", e.vw - 22f * u, 118f * u, 11f * u, 0xFF8A94A0.toInt(), ALIGN_RIGHT, false)

        for (i in Economy.packs.indices) {
            val p = Economy.packs[i]
            val c = e.shopCells[i]
            val afford = e.gems >= p.price
            pt.save()
            pt.shadow(12f * u, 5f * u, 0x1F2A2036)
            pt.fillRoundRect(c.x, c.y, c.w, c.h, 18f * u, Col.WHITE)
            pt.clearShadow()
            pt.restore()
            val ink = if (afford) Col.INK else 0xFFB9B6C0.toInt()
            pt.save()
            pt.translate(c.x + c.w - 44f * u, c.y + c.h * 0.42f)
            pt.scale(1.45f * u, 1.45f * u)
            icon(pt, 2, 0f, 0f, if (afford) Col.PURPLE else 0xFFB9B6C0.toInt(), 1.8f)
            pt.restore()
            pt.text(p.label, c.x + c.w - 74f * u, c.y + c.h * 0.40f, 15f * u, ink, ALIGN_RIGHT, true)
            pt.text(p.note, c.x + c.w - 74f * u, c.y + c.h * 0.66f, 10.5f * u, Col.INK2, ALIGN_RIGHT, false)
            val pw = 84f * u; val ph = 36f * u
            val px = c.x + 14f * u; val py = c.y + (c.h - ph) / 2f
            pt.fillRoundRect(px, py, pw, ph, ph / 2f, if (afford) Col.PURPLE else 0xFFE4E2E6.toInt())
            gem(pt, px + 19f * u, py + ph / 2f, 9f * u, if (afford) 0xFFE7C9F9.toInt() else 0xFFB9B6C0.toInt())
            pt.text(p.price.toString(), px + 32f * u, py + ph * 0.5f + 6f * u, 15f * u,
                if (afford) Col.WHITE else 0xFF9A97A0.toInt(), ALIGN_LEFT, true)
        }
        val g = e.shopGift
        pt.save()
        pt.shadow(12f * u, 5f * u, 0x1F2A2036)
        pt.fillRoundRect(g.x, g.y, g.w, g.h, 18f * u, Col.LAV)
        pt.clearShadow()
        pt.restore()
        pt.save()
        pt.translate(g.x + g.w - 46f * u, g.y + g.h * 0.44f)
        pt.scale(1.5f * u, 1.5f * u)
        icon(pt, 7, 0f, 0f, Col.PURPLE, 1.8f)
        pt.restore()
        pt.text("مكافأة اليوم", g.x + g.w - 78f * u, g.y + g.h * 0.40f, 15f * u, Col.PURPLE_D, ALIGN_RIGHT, true)
        pt.text("جوهرة مجانية كل يوم", g.x + g.w - 78f * u, g.y + g.h * 0.66f, 10.5f * u, 0xFF7B6A93.toInt(), ALIGN_RIGHT, false)
        gem(pt, g.x + 54f * u, g.y + g.h / 2f, 10f * u)
        pt.text("+${Economy.GIFT_GEMS}", g.x + 70f * u, g.y + g.h * 0.5f + 6f * u, 16f * u, Col.PURPLE_D, ALIGN_LEFT, true)
        pt.fillRoundRect(e.shopBack.x, e.shopBack.y, e.shopBack.w, e.shopBack.h, 16f * u, Col.PURPLE)
        pt.text("رجوع", e.vw / 2f, e.shopBack.y + e.shopBack.h * 0.66f, 15f * u, Col.WHITE, ALIGN_CENTER, true)
    }

    private fun drawCredits(pt: Painter) {
        paper(pt)
        pt.text("المصادر والتراخيص", e.vw - 22f, 54f, 20f, Col.INK, ALIGN_RIGHT, true)
        pt.text("كل الصور من ويكيميديا كومنز، برخص تسمح بالاستخدام التجاري", e.vw - 22f, 78f, 11f, Col.INK2, ALIGN_RIGHT, false)
        val btnTop = e.vh - 72f
        val listBottom = btnTop - 16f
        val lineH = 94f
        var y = 100f - e.creditScroll
        for (c in e.credits) {
            if (y > -lineH && y < listBottom) {
                pt.fillRoundRect(14f, y, e.vw - 28f, lineH - 8f, 14f, Col.WHITE)
                pt.text(c.titleAr, e.vw - 28f, y + 22f, 14f, Col.INK, ALIGN_RIGHT, true)
                pt.text(c.cat, 28f, y + 22f, 11f, Col.PURPLE, ALIGN_LEFT, false)
                pt.text("${c.artist} · ${c.license}", e.vw - 28f, y + 43f, 10.5f, Col.INK2, ALIGN_RIGHT, false)
                pt.text(fit(pt, c.licenseUrl, e.vw - 60f, 9f), e.vw - 28f, y + 60f, 9f, Col.PURPLE, ALIGN_RIGHT, false)
                pt.text(fit(pt, c.source, e.vw - 60f, 9f), e.vw - 28f, y + 76f, 9f, 0xFF7C8791.toInt(), ALIGN_RIGHT, false)
            }
            y += lineH
        }
        e.creditMax = (e.credits.size * lineH + 40f + 88f - e.vh).coerceAtLeast(0f)
        pt.fillRoundRect(18f, btnTop, e.vw - 36f, 52f, 16f, Col.PURPLE)
        pt.text("رجوع", e.vw / 2f, e.vh - 38f, 15f, Col.WHITE, ALIGN_CENTER, true)
    }

    /** Truncates a long string (URLs) so it fits the given width. */
    private fun fit(pt: Painter, s: String, maxW: Float, size: Float): String {
        if (s.isEmpty()) return ""
        if (pt.measureText(s, size, false) <= maxW) return s
        var cut = s.length
        while (cut > 10 && pt.measureText(s.substring(0, cut) + "…", size, false) > maxW) cut--
        return s.substring(0, cut) + "…"
    }

    private fun drawSettings(pt: Painter) {
        paper(pt)
        pt.text("الإعدادات", e.vw - 22f, 62f, 22f, Col.INK, ALIGN_RIGHT, true)
        val top = 100f
        val rowH = 62f
        val rows = listOf(
            Triple("الصوت", e.soundOn, "أصوات القطع والتركيب"),
            Triple("الاهتزاز", e.vibrateOn, "اهتزاز خفيف عند التركيب"),
            Triple("المؤقّت", e.showTime, "إظهار الوقت أثناء اللعب"),
            Triple("المصادر والتراخيص", true, "مصور ورخصة كل صورة")
        )
        for ((i, r) in rows.withIndex()) {
            val y = top + i * rowH
            pt.fillRoundRect(14f, y, e.vw - 28f, rowH - 10f, 16f, Col.WHITE)
            pt.text(r.first, e.vw - 30f, y + 26f, 14f, Col.INK, ALIGN_RIGHT, true)
            pt.text(r.third, e.vw - 30f, y + 44f, 10.5f, Col.INK2, ALIGN_RIGHT, false)
            if (i < 3) {
                val on = r.second
                pt.fillRoundRect(28f, y + 16f, 46f, 26f, 13f, if (on) Col.PURPLE else 0xFFD9CFC0.toInt())
                pt.fillRoundRect(if (on) 52f else 32f, y + 19f, 20f, 20f, 10f, Col.WHITE)
            } else {
                pt.text("›", 40f, y + 34f, 18f, Col.INK2, ALIGN_LEFT, false)
            }
        }
        pt.fillRoundRect(18f, e.vh - 72f, e.vw - 36f, 52f, 16f, Col.PURPLE)
        pt.text("رجوع", e.vw / 2f, e.vh - 38f, 15f, Col.WHITE, ALIGN_CENTER, true)
    }

    private fun drawToast(pt: Painter, msg: String) {
        val w = min(e.vw - 40f, pt.measureText(msg, 13f, false) + 44f)
        val x = (e.vw - w) / 2f
        val y = e.vh - 210f
        pt.fillRoundRect(x, y, w, 44f, 22f, 0xE61F2A31.toInt())
        pt.text(msg, e.vw / 2f, y + 28f, 13f, Col.WHITE, ALIGN_CENTER, false)
    }
}
