import com.novyra.bazl.Engine
import kotlin.math.abs
import com.novyra.bazl.Screen
import com.novyra.bazl.Pt
import com.novyra.bazl.gridFor

private var pass = 0
private var fail = 0
fun check(name: String, ok: Boolean, extra: String = "") {
    if (ok) { pass++; println("PASS  $name $extra") } else { fail++; println("FAIL  $name $extra") }
}

fun drag(e: Engine, fx: Float, fy: Float, tx: Float, ty: Float, steps: Int = 16, jitter: Float = 13f) {
    e.onDown(fx, fy)
    for (i in 1..steps) {
        val t = i / steps.toFloat()
        var x = fx + (tx - fx) * t
        var y = fy + (ty - fy) * t
        if (i == 1) { x = fx + jitter; y = fy + 2f }   // thumb jitter, the case that used to fail
        e.onMove(x, y)
    }
    e.onUp(tx, ty)
}

fun trayPoint(e: Engine, index: Int = 0): Pt {
    val c = e.trayItemCentre(index)
    return c
}

fun pieceScreen(e: Engine, px: Float, py: Float): Pt {
    val k = e.k()
    return Pt(e.board.x + px * k, e.board.y + py * k)
}

fun main() {
    // 1. place a piece from the tray with sideways jitter
    val e = Engine()
    e.vw = 390f; e.vh = 844f; e.topBar = 78f
    e.startGame(0, 12, 7)
    val p0 = e.trayView()[0]
    val from = trayPoint(e)
    val to = pieceScreen(e, p0.cx, p0.cy)
    drag(e, from.x, from.y, to.x, to.y)
    check("tray drag with jitter places the piece", e.placed == 1, "placed=${e.placed} tray=${e.tray.size}")

    // 2. the reported bug: drop wrong, then move that same piece to its slot
    val e2 = Engine(); e2.vw = 390f; e2.vh = 844f; e2.startGame(0, 12, 7)
    val q = e2.trayView()[0]
    // drop it in the corner OPPOSITE its own slot, so the case stays valid for any tray order
    val fx = if (q.cx < 450f) 0.88f else 0.12f
    val fy = if (q.cy < 600f) 0.88f else 0.12f
    val wrong = Pt(e2.board.x + e2.board.w * fx, e2.board.y + e2.board.h * fy)
    val f2 = trayPoint(e2)
    drag(e2, f2.x, f2.y, wrong.x, wrong.y)
    val looseList = e2.movingPieces()
    check("dropping off-slot keeps the piece loose", looseList.size == 1 && e2.placed == 0, "moving=${looseList.size}")
    val looseP = looseList[0]
    val g2o = looseP.group
    val grab = pieceScreen(e2, looseP.cx + (g2o?.ox ?: 0f), looseP.cy + (g2o?.oy ?: 0f))
    val target = pieceScreen(e2, looseP.cx, looseP.cy)
    drag(e2, grab.x, grab.y, target.x, target.y)
    check("loose piece can be picked up again and snapped", e2.placed == 1 && e2.movingPieces().isEmpty(), "placed=${e2.placed}")

    // 3. move a loose piece twice
    val e3 = Engine(); e3.vw = 390f; e3.vh = 844f; e3.startGame(0, 12, 7)
    val r = e3.trayView()[0]; val f3 = trayPoint(e3)
    val fx3 = if (r.cx < 450f) 0.88f else 0.12f
    val fy3 = if (r.cy < 600f) 0.88f else 0.12f
    drag(e3, f3.x, f3.y, e3.board.x + e3.board.w * fx3, e3.board.y + e3.board.h * fy3)
    val lp = e3.movingPieces()[0]
    val a = pieceScreen(e3, lp.cx + (lp.group?.ox ?: 0f), lp.cy + (lp.group?.oy ?: 0f))
    drag(e3, a.x, a.y, a.x + 50f, a.y + 70f)
    val mp = e3.movingPieces()[0]
    val b = pieceScreen(e3, mp.cx + (mp.group?.ox ?: 0f), mp.cy + (mp.group?.oy ?: 0f))
    check("loose piece moves a second time", Math.abs(b.x - (a.x + 50f)) < 4f && Math.abs(b.y - (a.y + 70f)) < 4f,
        "dx=${b.x - a.x} dy=${b.y - a.y}")

    // 4. undo
    e.undoPlace()
    check("undo returns the piece", e.placed == 0 && e.tray.size == 12, "placed=${e.placed} tray=${e.tray.size}")


    // 6. pinch keeps the point under the fingers, and pan cannot drag the board away
    run {
        val e6 = Engine(); e6.vw = 390f; e6.vh = 844f; e6.startGame(0, 48, 7)
        val fx = e6.vw * 0.3f; val fy = e6.vh * 0.45f
        val before = e6.boardPoint(fx, fy)
        e6.onPinch(2f, 1f, fx, fy)
        val after = e6.boardPoint(fx, fy)
        check("pinch zooms around the focal point",
            Math.abs(before.x - after.x) < 1.5f && Math.abs(before.y - after.y) < 1.5f,
            "dx=${after.x - before.x} dy=${after.y - before.y} scale=${e6.viewScale}")
        check("pinch raised the zoom level", e6.viewScale > 1.9f, "scale=${e6.viewScale}")

        // drag the empty board far to one side: the pan must clamp to the zoom overflow
        e6.onDown(e6.vw * 0.5f, e6.board.y + e6.board.h * 0.5f)
        e6.onMove(e6.vw * 0.5f + 4000f, e6.board.y + e6.board.h * 0.5f)
        e6.onUp(e6.vw * 0.5f + 4000f, e6.board.y + e6.board.h * 0.5f)
        val maxX = e6.base.w * (e6.viewScale - 1f) / 2f
        check("pan clamps to the zoom overflow",
            Math.abs(e6.viewX) <= maxX + 1f && e6.board.x <= e6.base.x + 1f,
            "viewX=${e6.viewX} maxX=$maxX boardX=${e6.board.x} baseX=${e6.base.x}")
    }

    // 5. edges only
    val e4 = Engine(); e4.vw = 390f; e4.vh = 844f; e4.startGame(0, 400, 7)
    val edgeCount = e4.trayView().count { it.edge }
    e4.toggleEdges()
    val g4 = gridFor(400)
    val expectEdges = 2 * (g4[0] + g4[1]) - 4          // ring of a cols x rows grid
    check("edges-only filter", e4.edgesOnly && e4.trayView().size == edgeCount && edgeCount == expectEdges,
        "view=${e4.trayView().size} of ${e4.tray.size}")
    // lift an edge piece while filtered
    val ep = e4.trayView()[0]
    val f4 = trayPoint(e4)
    val t4 = pieceScreen(e4, ep.cx, ep.cy)
    drag(e4, f4.x, f4.y, t4.x, t4.y)
    check("edge piece places while filtered", e4.placed == 1, "placed=${e4.placed}")
    e4.toggleEdges()
    check("filter off restores the full tray", e4.trayView().size == e4.tray.size)

    // 6. double tap zoom
    val e5 = Engine(); e5.vw = 390f; e5.vh = 844f; e5.startGame(0, 12, 7)
    val c = Pt(e5.board.x + e5.board.w / 2, e5.board.y + e5.board.h / 2)
    e5.onDown(c.x, c.y); e5.onUp(c.x, c.y)
    check("double tap zooms in", e5.viewScale > 2f, "scale=${e5.viewScale}")
    e5.onDown(c.x, c.y); e5.onUp(c.x, c.y)
    check("double tap zooms back out", e5.viewScale == 1f, "scale=${e5.viewScale}")

    // 7. tray scroll from empty strip
    val e6 = Engine(); e6.vw = 390f; e6.vh = 844f; e6.startGame(0, 400, 7)
    val sy = e6.trayRect.y + 40f
    e6.onDown(12f, sy)
    for (i in 1..10) e6.onMove(12f + i * 24f, sy + 2f)
    e6.onUp(250f, sy + 2f)
    check("tray scrolls on touch", e6.trayScroll > 100f, "scroll=${e6.trayScroll}")

    // 8. 400 pieces performance
    val t0 = System.currentTimeMillis()
    val e7 = Engine(); e7.vw = 390f; e7.vh = 844f; e7.startGame(0, 400, 7)
    val buildMs = System.currentTimeMillis() - t0
    val t1 = System.currentTimeMillis()
    repeat(20) {
        val pp = e7.trayView()[0]
        val f = trayPoint(e7); val t = pieceScreen(e7, pp.cx, pp.cy)
        drag(e7, f.x, f.y, t.x, t.y)
    }
    val placeMs = (System.currentTimeMillis() - t1) / 20
    check("400 pieces: build + 20 placements", e7.placed == 20 && buildMs < 1500,
        "build=${buildMs}ms avgPlace=${placeMs}ms")

    // 9. save/restore round trip
    val saved = e7.serialize()
    val e8 = Engine(); e8.vw = 390f; e8.vh = 844f
    val ok = e8.restore(saved)
    check("save/restore round trip", ok && e8.placed == 20 && e8.screen == Screen.PLAY, "placed=${e8.placed}")

    // 10. adjacent pieces merge into a group and move together
    val e9 = Engine(); e9.vw = 390f; e9.vh = 844f; e9.startGame(0, 12, 7)
    fun pieceAt(r: Int, c: Int) = e9.pieces.first { it.row == r && it.col == c }
    val a1 = pieceAt(0, 0); val a2 = pieceAt(0, 1)
    for (pc in listOf(a1, a2)) {
        val idx = e9.trayView().indexOf(pc)
        val f = trayPoint(e9, idx)
        val t = pieceScreen(e9, pc.cx, pc.cy)
        drag(e9, f.x, f.y, t.x, t.y)
    }
    val group = a1.group
    check("two adjacent pieces merge into one group", e9.placed == 2 && group != null && group === a2.group && group!!.pieces.size == 2,
        "placed=${e9.placed} size=${group?.pieces?.size}")
    val grabPt = pieceScreen(e9, a1.cx, a1.cy)
    drag(e9, grabPt.x, grabPt.y, grabPt.x + 45f, grabPt.y + 60f)
    val moved = a1.group
    check("dragging one piece moves the whole group", moved != null && moved.pieces.size == 2 && abs(moved.ox) > 10f && abs(moved.oy) > 10f,
        "ox=${moved?.ox} oy=${moved?.oy} size=${moved?.pieces?.size}")
    // dropping the group back near its place re-snaps and re-merges
    val back = pieceScreen(e9, a1.cx + (moved!!.ox), a1.cy + moved.oy)
    val home = pieceScreen(e9, a1.cx, a1.cy)
    drag(e9, back.x, back.y, home.x, home.y)
    check("group snaps back home", e9.placed == 2 && (a1.group?.ox ?: 1f) == 0f, "placed=${e9.placed}")

    // 20. shuffle keeps every piece, just in a new order
    val e10 = Engine(); e10.vw = 390f; e10.vh = 844f; e10.startGame(0, 12, 7)
    val before = e10.tray.map { it.id }.sorted()
    e10.shuffleTray()
    val after = e10.tray.map { it.id }.sorted()
    check("shuffle keeps every tray piece", e10.tray.size == 12 && before == after, "n=${e10.tray.size}")

    // 21. two marked tray pieces lift and drop together
    val e11 = Engine(); e11.vw = 390f; e11.vh = 844f; e11.startGame(0, 12, 7)
    val m1 = e11.trayView()[0]
    val m2 = e11.trayView()[1]
    e11.selected.add(m1); e11.selected.add(m2)
    val fm = trayPoint(e11)
    drag(e11, fm.x, fm.y, e11.board.x + e11.board.w * 0.35f, e11.board.y + e11.board.h * 0.30f)
    check("two marked pieces lift together", e11.movingPieces().size == 2 && e11.tray.size == 10,
        "moving=${e11.movingPieces().size} tray=${e11.tray.size}")

    println("\n$pass passed, $fail failed")
    if (fail > 0) System.exit(1)
}
