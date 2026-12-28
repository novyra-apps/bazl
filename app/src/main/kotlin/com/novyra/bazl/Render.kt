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
            Screen.SHEET -> { drawHome(pt); drawSheet(pt) }
            Screen.WIN -> { drawPlay(pt); drawWin(pt) }
            Screen.SETTINGS -> drawSettings(pt)
            Screen.CREDITS -> drawCredits(pt)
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
        for (g in e.groups) {
            val gx = g.offsetX(now); val gy = g.offsetY(now)
            val locked = abs(gx) < 0.5f && abs(gy) < 0.5f && g.animDur == 0L
            if (!locked) { moving.add(g); continue }
            for (p in g.pieces) drawPieceAt(pt, p, e.board.x + p.cx * k, e.board.y + p.cy * k, k, false, 1f, true)
        }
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
                val a = (fade * 0.62f * 255f).toInt().coerceIn(0, 255)
                drawSeams(pt, fg, k, (a shl 24) or 0xFFFFFF)
            }
        }
        drawTray(pt)
        if (e.previewOn || e.peek) drawPreview(pt)
        drawToolbar(pt)
    }

    private fun drawBoard(pt: Painter) {
        // Measured on the reference: a plain rectangle, sharp corners, no shadow, no border
        // line. The picture is revealed piece by piece, so an empty board is just flat gray.
        val b = e.board
        pt.fillRect(b.x, b.y, b.w, b.h, Col.BOARD)
    }

    private fun drawPieceAt(pt: Painter, p: Piece, cx: Float, cy: Float, scale: Float, shadowed: Boolean, alpha: Float, onBoard: Boolean = false) {
        pt.save()
        if (alpha < 1f) pt.globalAlpha(alpha)
        if (shadowed) pt.shadow(7f, 4f, 0x4A2A3540)
        val pp = piecePath(p, cx, cy, scale)
        pt.fillPath(pp, 0xFFFFFFFF.toInt())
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
        val bw2 = if (scale < 0.35f) 2.0f else 3.2f
        pt.save(); pt.translate(-bw2 * 0.55f, -bw2 * 0.55f)
        pt.strokePath(pp, 0x78FFFFFF.toInt(), bw2)
        pt.restore()
        pt.save(); pt.translate(bw2 * 0.55f, bw2 * 0.55f)
        pt.strokePath(pp, 0x6622303A, bw2)
        pt.restore()
        pt.restore()
        // a hairline on the outline itself keeps the seam crisp between two placed pieces.
        // on the board it is dark, as on the reference: the cut reads as a thin shadow line
        // with the light bevel sitting above it, not as white grout between the pieces
        pt.strokePath(pp, if (onBoard) 0x591F2A31 else 0x59FFFFFF, if (scale < 0.35f) 0.7f else 1.0f)
        if (!onBoard) pt.strokePath(pp, 0x5C22303A, if (scale < 0.35f) 1.0f else 1.4f)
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
        pt.save()
        for (p in g.pieces) {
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
                        if (have) pt.strokePath(floatArrayOf(px, py, sx, sy), col, 2.0f)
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
                pt.strokePath(piecePath(p, c.x, cy, sc), Col.TEAL, 2.4f)
                val bx = c.x + e.itemSize * 0.40f
                val by = cy - e.itemSize * 0.40f
                pt.fillRoundRect(bx - 9f, by - 9f, 18f, 18f, 9f, Col.TEAL)
                pt.strokePath(floatArrayOf(bx - 4f, by, bx - 1f, by + 3.5f, bx + 4.5f, by - 4f), Col.WHITE, 2.0f)
            }
            if (e.hintPiece === p && System.currentTimeMillis() < e.hintUntil) {
                pt.strokeRoundRect(c.x - e.itemSize * 0.5f, cy - e.itemSize * 0.5f, e.itemSize, e.itemSize, e.itemSize * 0.5f, Col.SAFF, 2.5f, null)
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
            0 -> { // back chevron, pointing left as in the reference toolbar
                pt.strokePath(floatArrayOf(cx + 3f, cy - 8f, cx - 5f, cy, cx + 3f, cy + 8f), color, 2.4f)
            }
            1 -> { // undo
                pt.strokePath(floatArrayOf(cx + 5f, cy - 6f, cx - 5f, cy - 6f, cx - 5f, cy + 1f), color, w)
                pt.strokePath(floatArrayOf(cx - 8f, cy - 3f, cx - 5f, cy - 6f, cx - 2f, cy - 3f), color, w)
                pt.strokePath(floatArrayOf(cx - 5f, cy + 1f, cx + 1f, cy + 6f, cx + 7f, cy + 2f), color, w)
            }
            2 -> { // hint bulb
                pt.strokeRoundRect(cx - 6f, cy - 9f, 12f, 12f, 6f, color, w, null)
                pt.strokePath(floatArrayOf(cx - 3f, cy + 5f, cx + 3f, cy + 5f), color, w)
                pt.strokePath(floatArrayOf(cx - 2f, cy + 9f, cx + 2f, cy + 9f), color, w)
            }
            3 -> { // edges: dashed square + plus
                pt.strokeRoundRect(cx - 9f, cy - 9f, 18f, 18f, 3f, color, 1.7f, floatArrayOf(3.2f, 2.6f))
                pt.strokePath(floatArrayOf(cx, cy - 5f, cx, cy + 5f), color, 1.7f)
                pt.strokePath(floatArrayOf(cx - 5f, cy, cx + 5f, cy), color, 1.7f)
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
        // button boxes, seven evenly spaced slots with the timer in the middle one
        val cy = e.tbY
        fun slot(i: Int, kind: Int, on: Boolean, badge: String? = null) {
            val cx = e.tbSlot(i)
            if (on) pt.fillRoundRect(cx - 23f, cy - 23f, 46f, 46f, 15f, Col.PAPER2)
            pt.save()
            pt.translate(cx, cy)
            pt.scale(1.5f, 1.5f)
            icon(pt, kind, 0f, 0f, if (on) Col.TEAL else Col.INK)
            pt.restore()
            if (badge != null) {
                pt.fillRoundRect(cx + 9f, cy - 19f, 18f, 18f, 9f, Col.TERRA)
                pt.text(badge, cx + 18f, cy - 5f, 11f, Col.WHITE, ALIGN_CENTER, true)
            }
        }
        slot(0, 0, false)                          // back
        slot(1, 1, false)                          // undo
        slot(2, 5, false)                          // sort tray
        if (e.showTime) pt.text(fmtTime(e.elapsedMs), e.tbSlot(3), cy + 8f, 22f, Col.TERRA, ALIGN_CENTER, true)
        slot(4, 2, false, e.hints.toString())      // hint
        slot(5, 3, e.edgesOnly)                    // edges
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
        pt.fillRoundRect(18f, e.vh - 90f, e.vw - 36f, 58f, 18f, Col.TERRA)
        pt.text("اختر لوحة", e.vw / 2f, e.vh - 52f, 16f, Col.WHITE, ALIGN_CENTER, true)
    }

    private fun drawGallery(pt: Painter) {
        paper(pt)
        pt.text("اختر لوحة", e.vw - 22f, 62f, 22f, Col.INK, ALIGN_RIGHT, true)
        val cols = 2
        val gap = 12f
        val cw = (e.vw - 32f - gap) / cols
        val ch = cw * 1.28f
        pt.save()
        pt.clipRoundRect(0f, 86f, e.vw, e.vh - 86f, 0f)
        for (i in photos.indices) {
            val cx = e.vw - 16f - cw - (i % cols) * (cw + gap)
            val cy = 90f + (i / cols) * (ch + gap) - e.galleryScroll
            if (cy > e.vh || cy + ch < 86f) continue
            pt.fillRoundRect(cx, cy, cw, ch, 18f, Col.CARD)
            photos[i]?.let { pt.drawImage(it, cx, cy, cw, ch, 1f) }
            e.credits.getOrNull(i)?.let { pt.text(it.titleAr, cx + cw / 2f, cy + ch - 14f, 12f, Col.WHITE, ALIGN_CENTER, true) }
        }
        pt.restore()
        e.galleryMax = ((photos.size + 1) / 2 * (ch + gap) + 100f - e.vh).coerceAtLeast(0f)
    }

    private fun drawSheet(pt: Painter) {
        pt.fillRect(0f, 0f, e.vw, e.vh, 0x66000000.toInt())
        val sh = e.vh * 0.44f
        val y = e.vh - sh
        pt.fillRoundRect(0f, y, e.vw, sh, 26f, Col.WHITE)
        // grab handle
        pt.fillRoundRect(e.vw / 2f - 20f, y + 10f, 40f, 4f, 2f, 0x1F1F2A31)

        // header: thumbnail + name + category + best time
        val tw = 78f; val th = 78f
        val tx = e.vw - 22f - tw
        val ty = y + 30f
        pt.save()
        pt.clipRoundRect(tx, ty, tw, th, 12f)
        photos.getOrNull(e.photoIndex)?.let { drawCover(pt, it, tx, ty, tw, th) }
        pt.restore()
        pt.strokeRoundRect(tx, ty, tw, th, 12f, 0x1F1F2A31, 1.2f, null)
        val credit = e.credits.getOrNull(e.photoIndex)
        val textRight = tx - 14f
        pt.text(fit(pt, credit?.titleAr ?: "", textRight - 22f, 16f), textRight, ty + 22f, 16f, Col.INK, ALIGN_RIGHT, true)
        pt.text(credit?.cat ?: "", textRight, ty + 42f, 11.5f, Col.TEAL2, ALIGN_RIGHT, false)
        val best = e.best[e.bestKey()]
        pt.text(if (best == null) "ما في أفضل وقت" else "أفضل وقت ${fmtTime(best)}", textRight, ty + 62f, 11.5f, Col.INK2, ALIGN_RIGHT, false)

        // difficulty bar: where this count sits between the easiest and the hardest
        val barX = 22f; val barW = e.vw - 44f; val barY = y + 132f
        val idx = COUNTS.indexOf(e.count).coerceAtLeast(0)
        val frac = (idx + 1f) / COUNTS.size
        pt.fillRoundRect(barX, barY, barW, 8f, 4f, 0xFFE7E1D6.toInt())
        pt.fillRoundRect(barX, barY, barW * frac, 8f, 4f, Col.TEAL)
        pt.fillRoundRect(barX + barW * frac - 3f, barY - 3f, 6f, 14f, 3f, Col.WHITE)
        pt.strokeRoundRect(barX + barW * frac - 3f, barY - 3f, 6f, 14f, 3f, Col.TEAL, 1.4f, null)
        pt.text("سهل", barX, barY + 24f, 10.5f, Col.INK2, ALIGN_LEFT, false)
        pt.text("خبير", barX + barW, barY + 24f, 10.5f, Col.INK2, ALIGN_RIGHT, false)

        // count pills, 4 per row
        val cols = 4
        val pad = 16f; val gap = 8f
        val cw = (e.vw - pad * 2 - gap * (cols - 1)) / cols
        val ch = 40f
        val pillsTop = y + 168f
        COUNTS.forEachIndexed { i, n ->
            val cx = e.vw - pad - cw - (i % cols) * (cw + gap)
            val cy = pillsTop + (i / cols) * (ch + gap)
            val on = n == e.count
            pt.fillRoundRect(cx, cy, cw, ch, 14f, if (on) Col.TEAL else Col.PAPER2)
            if (!on) pt.strokeRoundRect(cx, cy, cw, ch, 14f, 0x1A1F2A31, 1.1f, null)
            pt.text(n.toString(), cx + cw / 2f, cy + ch * 0.62f, 15f, if (on) Col.WHITE else Col.INK, ALIGN_CENTER, true)
        }

        pt.fillRoundRect(18f, e.vh - 76f, e.vw - 36f, 56f, 18f, Col.TERRA)
        pt.text("ابدأ التركيب", e.vw / 2f, e.vh - 40f, 16f, Col.WHITE, ALIGN_CENTER, true)
    }

    private fun drawWin(pt: Painter) {
        pt.fillRect(0f, 0f, e.vw, e.vh, 0xB3000000.toInt())
        val w = e.vw - 56f
        val h = 300f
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
        pt.text(fmtTime(e.elapsedMs), x + 20f + (w - 52f) / 4f, y + 148f, 22f, Col.TEAL, ALIGN_CENTER, true)
        pt.text("وقتك", x + 20f + (w - 52f) / 4f, y + 172f, 11f, Col.INK2, ALIGN_CENTER, false)
        val firstWin = !e.hadBest
        val bx2 = x + 32f + (w - 52f) / 2f + (w - 52f) / 4f
        pt.text(if (firstWin) "—" else fmtTime(e.lastBest), bx2, y + 148f, 22f, Col.TERRA, ALIGN_CENTER, true)
        val bestLabel = when { firstWin -> "أول مرة"; e.isNewBest -> "أفضل وقت جديد"; else -> "أفضل وقت" }
        pt.text(bestLabel, bx2, y + 172f, 11f, Col.INK2, ALIGN_CENTER, false)
        pt.fillRoundRect(x + 20f, y + h - 82f, w - 40f, 52f, 16f, Col.TERRA)
        pt.text("لوحة تانية", e.vw / 2f, y + h - 48f, 15f, Col.WHITE, ALIGN_CENTER, true)
        pt.text("الرئيسية", e.vw / 2f, y + h - 18f, 12f, Col.INK2, ALIGN_CENTER, false)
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
                pt.text(c.cat, 28f, y + 22f, 11f, Col.TEAL2, ALIGN_LEFT, false)
                pt.text("${c.artist} · ${c.license}", e.vw - 28f, y + 43f, 10.5f, Col.INK2, ALIGN_RIGHT, false)
                pt.text(fit(pt, c.licenseUrl, e.vw - 60f, 9f), e.vw - 28f, y + 60f, 9f, Col.TEAL, ALIGN_RIGHT, false)
                pt.text(fit(pt, c.source, e.vw - 60f, 9f), e.vw - 28f, y + 76f, 9f, 0xFF7C8791.toInt(), ALIGN_RIGHT, false)
            }
            y += lineH
        }
        e.creditMax = (e.credits.size * lineH + 40f + 88f - e.vh).coerceAtLeast(0f)
        pt.fillRoundRect(18f, btnTop, e.vw - 36f, 52f, 16f, Col.TEAL)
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
                pt.fillRoundRect(28f, y + 16f, 46f, 26f, 13f, if (on) Col.TEAL2 else 0xFFD9CFC0.toInt())
                pt.fillRoundRect(if (on) 52f else 32f, y + 19f, 20f, 20f, 10f, Col.WHITE)
            } else {
                pt.text("›", 40f, y + 34f, 18f, Col.INK2, ALIGN_LEFT, false)
            }
        }
        pt.fillRoundRect(18f, e.vh - 72f, e.vw - 36f, 52f, 16f, Col.TEAL)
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
