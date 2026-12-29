import com.novyra.bazl.*
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

var pass = 0
var fail = 0
fun check(name: String, ok: Boolean, extra: String = "") {
    if (ok) { pass++; println("PASS  $name  $extra") } else { fail++; println("FAIL  $name  $extra") }
}

fun newEngine(n: Int = 0, vw: Float = 390f, vh: Float = 844f): Engine {
    val e = Engine()
    e.photos = List(24) { "p$it" }
    e.vw = vw; e.vh = vh
    e.layout()
    if (n > 0) e.startGame(0, n, 7)
    return e
}

fun drag(e: Engine, fx: Float, fy: Float, tx: Float, ty: Float, steps: Int = 12, jitter: Float = 13f) {
    e.onDown(fx, fy)
    for (i in 1..steps) {
        val t = i / steps.toFloat()
        var x = fx + (tx - fx) * t
        var y = fy + (ty - fy) * t
        if (i == 1) { x = fx + jitter; y = fy + 2f }
        e.onMove(x, y)
    }
    e.onUp(tx, ty)
}

fun slotX(e: Engine, i: Int) = e.tbSlot(i)

var imgs: List<GameImage?> = emptyList()

fun renderFrame(e: Engine, scale: Int = 2): BufferedImage {
    val img = BufferedImage((e.vw * scale).toInt(), (e.vh * scale).toInt(), BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.scale(scale.toDouble(), scale.toDouble())
    val r = Renderer(e, imgs)
    r.fullPhoto = imgs.getOrNull(e.photoIndex)
    AwtPainter(g).let { r.draw(it) }
    g.dispose()
    return img
}

fun regionStats(img: BufferedImage, x0: Int, y0: Int, x1: Int, y1: Int, flat: Int): Triple<Int, Int, Int> {
    val seen = HashSet<Int>()
    var total = 0
    var flatCount = 0
    for (y in y0 until y1) for (x in x0 until x1) {
        val c = img.getRGB(x, y) and 0xFFFFFF
        seen.add(c); total++
        if (c == flat) flatCount++
    }
    return Triple(seen.size, flatCount, total)
}

val root: String get() = System.getProperty("bazl.root") ?: "/workspace/bazl"

fun main() {
    val t0 = System.currentTimeMillis()
    val photoDir = File(root, "app/src/main/assets/photos")
    imgs = photoDir.listFiles()?.filter { it.name.endsWith("-c.jpg") }?.sortedBy { it.name }?.map { AwtImage(ImageIO.read(it)) } ?: emptyList()
    println("photos loaded for rendering: ${imgs.size}")
    println("=== A. the four bugs Ahmad reported on 1.3.0 ===")

    // A1 empty board: with the guide on, the board must carry the picture; off, it must be flat grey
    run {
        val e = newEngine(64)
        val scale = 2
        val img = renderFrame(e, scale)
        val b = e.board
        val st = regionStats(img, (b.x * scale).toInt() + 4, (b.y * scale).toInt() + 4,
            ((b.x + b.w) * scale).toInt() - 4, ((b.y + b.h) * scale).toInt() - 4, 0xCACACC)
        val greyShare = st.second.toDouble() / st.third
        check("A1 empty board is not a dead grey rectangle (guide on)", st.first > 200 && greyShare < 0.5,
            "colours=${st.first} flatGrey=${"%.1f".format(greyShare * 100)}%")
        e.guideOn = false
        val img2 = renderFrame(e, scale)
        val st2 = regionStats(img2, (b.x * scale).toInt() + 4, (b.y * scale).toInt() + 4,
            ((b.x + b.w) * scale).toInt() - 4, ((b.y + b.h) * scale).toInt() - 4, 0xCACACC)
        check("A1b guide off gives exactly the flat #CACACC board", st2.first == 1 && st2.second == st2.third,
            "colours=${st2.first}")
    }

    // A2 tray pieces: size must be the drawn size, not 69% of it
    run {
        for (n in intArrayOf(64, 400)) {
            val e = newEngine(n)
            val cellW = e.pieces.maxOf { it.w }
            val ratio = e.itemSize / (cellW * e.trayScale)
            val bandRatio = e.trayScale * e.pieces.maxOf { it.h } / e.trayRect.h
            check("A2 tray piece size at $n pieces", Math.abs(ratio - 1f) < 0.001f && e.trayScale <= 1.45f,
                "itemSize/cell*scale=${"%.3f".format(ratio)} trayScale=${"%.3f".format(e.trayScale)} band=${"%.2f".format(bandRatio)}")
        }
        val e = newEngine(64)
        val scale = 2
        val img = renderFrame(e, scale)
        val t = e.trayRect
        val st = regionStats(img, 0, ((t.y + 4) * scale).toInt(), (e.vw * scale).toInt(), ((t.y + t.h - 4) * scale).toInt(), 0xFFFFFF)
        check("A2b tray band carries photo colours, not white space", st.first > 300, "colours=${st.first}")
    }

    // A3 timer must not restart on touch
    run {
        val e = newEngine(64)
        e.elapsedMs = 5000
        e.onDown(100f, 400f); e.onUp(100f, 400f)
        e.onDown(120f, 410f); e.onUp(120f, 410f)
        e.onDown(150f, 300f); e.onUp(150f, 300f)
        check("A3 timer keeps its value across touches", e.elapsedMs == 5000L, "elapsed=${e.elapsedMs}")
        val view = File(root, "app/src/main/kotlin/com/novyra/bazl/JigsawView.kt").readText()
        val touch = view.substringAfter("override fun onTouchEvent").substringBefore("fun tick()")
        val touchAnchors = Regex("startedAt\\s*=").findAll(touch).count()
        val drawBlock = view.substringAfter("override fun onDraw").substringBefore("private var startedAt")
        val drawAnchors = Regex("startedAt\\s*=\\s*System\\.currentTimeMillis\\(\\)").findAll(drawBlock).count()
        check("A3b no clock anchor inside the touch handler", touchAnchors == 0 && drawAnchors == 1,
            "touch=$touchAnchors onDraw=$drawAnchors")
    }

    // A4 a piece dragged out of the tray must lift, not scroll the tray
    run {
        val e = newEngine(400)
        val p = e.trayView()[0]
        val from = e.trayItemCentre(0)
        val k = e.k()
        val scrollBefore = e.trayScroll
        // sideways drift first (20px right), then up and onto the slot: the old rule scrolled here
        e.onDown(from.x, from.y)
        e.onMove(from.x + 20f, from.y + 1f)
        e.onMove(from.x + 24f, from.y - 14f)
        e.onMove(from.x + 10f, from.y - 60f)
        val lifted = e.dragGroup != null
        e.onMove(e.board.x + p.cx * k, e.board.y + p.cy * k)
        e.onUp(e.board.x + p.cx * k, e.board.y + p.cy * k)
        check("A4 sideways-then-up drag lifts the piece", lifted, "lifted=$lifted")
        check("A4b and it lands on its slot", e.placed == 1, "placed=${e.placed} tray=${e.tray.size}")
        check("A4c the tray did not scroll during the lift", e.trayScroll == scrollBefore, "scroll=${e.trayScroll}")
        // a real horizontal swipe must still scroll
        val e2 = newEngine(400)
        val before = e2.trayScroll
        e2.onDown(300f, e2.trayRect.y + e2.trayRect.h / 2f)
        for (i in 1..10) e2.onMove(300f - i * 12f, e2.trayRect.y + e2.trayRect.h / 2f)
        e2.onUp(180f, e2.trayRect.y + e2.trayRect.h / 2f)
        check("A4d a horizontal swipe still scrolls the tray", e2.trayScroll > before, "scroll=${"%.0f".format(e2.trayScroll)}")
    }

    println()
    println("=== B. 400 pieces: build, place, hit, draw ===")
    run {
        val tb = System.currentTimeMillis()
        val e = newEngine(400)
        val buildMs = System.currentTimeMillis() - tb
        check("B1 400 pieces build", e.pieces.size == 400 && e.cols == 20 && e.rows == 20, "build=${buildMs}ms grid=${e.cols}x${e.rows}")

        val memBefore = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        val tp = System.currentTimeMillis()
        var drags = 0
        val k = e.k()
        while (e.tray.isNotEmpty() && drags < 500) {
            val list = e.trayView()
            if (list.isEmpty()) break
            val p = list[0]
            val from = e.trayItemCentre(0)
            drag(e, from.x, from.y, e.board.x + p.cx * k, e.board.y + p.cy * k, 10, 11f)
            drags++
        }
        val placeMs = System.currentTimeMillis() - tp
        check("B2 every one of 400 pieces placed by dragging", e.placed == 400 && e.win, "placed=${e.placed} drags=$drags win=${e.win}")
        println("      placement: ${placeMs}ms total, ${"%.1f".format(placeMs.toDouble() / drags)}ms per drag")

        // hit accuracy on the finished board
        var hits = 0
        val sample = e.pieces.shuffled().take(40)
        for (p in sample) {
            val gx = e.board.x + p.cx * k
            val gy = e.board.y + p.cy * k
            if (e.hitGroup((gx - e.board.x) / k, (gy - e.board.y) / k) != null) hits++
        }
        check("B3 picking a piece off the board hits it", hits == sample.size, "hits=$hits/${sample.size}")

        // draw cost with a full 400-piece board
        val td = System.currentTimeMillis()
        repeat(3) { renderFrame(e, 2) }
        val drawMs = (System.currentTimeMillis() - td) / 3
        val memAfter = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
        check("B4 a 400-piece frame draws", drawMs < 4000, "draw=${drawMs}ms heap=${(memAfter - memBefore) / 1048576}MB")

        // and the same with 1000 random hit-tests (a player's finger)
        val th = System.nanoTime()
        repeat(1000) { e.hitGroup((Math.random() * PW).toFloat(), (Math.random() * PH).toFloat()) }
        val hitMs = (System.nanoTime() - th) / 1_000_000
        println("      hit-test: 1000 probes in ${hitMs}ms")
    }

    println()
    println("=== C. paths that were never tested ===")
    run {
        // piece count selection
        for (i in 0..2) {
            val e = newEngine(0)
            e.screen = Screen.HOME
            e.openSelect(0, Screen.HOME)
            val c = e.selCells[i]
            e.tapUI(c.x + c.w / 2f, c.y + c.h / 2f)
            val chosen = e.count
            val want = e.selCounts[i]
            e.tapUI(e.selPlay.x + e.selPlay.w / 2f, e.selPlay.y + e.selPlay.h / 2f)
            check("C1 count ${want} selected and played", chosen == want && e.screen == Screen.PLAY && e.pieces.size == want,
                "count=$chosen pieces=${e.pieces.size} screen=${e.screen}")
        }
        // back from the selection screen
        run {
            val e = newEngine(0)
            e.openSelect(3, Screen.GALLERY)
            e.tapUI(e.selBack.x + 5f, e.selBack.y + 5f)
            check("C2 back from selection returns to where it came from", e.screen == Screen.GALLERY, "screen=${e.screen}")
        }
        // win screen: does it exist at all?
        run {
            val e = newEngine(12)
            val k = e.k()
            while (e.tray.isNotEmpty()) {
                val p = e.trayView()[0]
                val from = e.trayItemCentre(0)
                drag(e, from.x, from.y, e.board.x + p.cx * k, e.board.y + p.cy * k, 10, 11f)
            }
            check("C3 finishing the board sets win", e.win && e.placed == 12, "win=${e.win} placed=${e.placed}")
            check("C4 the win dialog is shown", e.screen == Screen.WIN, "screen=${e.screen}")
            val best = e.lastBest
            e.tapUI(e.vw / 2f, e.vh / 2f + 40f)
            check("C5 win dialog: another board", e.screen == Screen.GALLERY, "screen=${e.screen}")
            val e2 = newEngine(12)
            while (e2.tray.isNotEmpty()) {
                val p = e2.trayView()[0]
                val from = e2.trayItemCentre(0)
                drag(e2, from.x, from.y, e2.board.x + p.cx * e2.k(), e2.board.y + p.cy * e2.k(), 10, 11f)
            }
            e2.tapUI(e2.vw / 2f, e2.vh / 2f - 10f)
            check("C6 win dialog: play the same board again", e2.screen == Screen.PLAY && e2.placed == 0 && e2.win.not(),
                "screen=${e2.screen} placed=${e2.placed}")
            println("      best time recorded: ${best}ms")
        }
        // back to the menu and the in-game menu rows
        run {
            val e = newEngine(64)
            e.tapUI(slotX(e, 0), e.tbY)
            check("C7 toolbar back goes home", e.screen == Screen.HOME, "screen=${e.screen}")
            val e2 = newEngine(64)
            val p = e2.trayView()[0]
            drag(e2, e2.trayItemCentre(0).x, e2.trayItemCentre(0).y, e2.board.x + p.cx * e2.k(), e2.board.y + p.cy * e2.k(), 10, 11f)
            val placedBefore = e2.placed
            e2.tapUI(slotX(e2, 2), e2.tbY)
            check("C8 menu button opens the menu", e2.screen == Screen.MENU, "screen=${e2.screen} placed=$placedBefore")
            val r0 = e2.menuRows[0]
            e2.tapUI(r0.x + r0.w / 2f, r0.y + r0.h / 2f)
            check("C9 menu row 1 undoes the last piece", e2.placed == placedBefore - 1 && e2.screen == Screen.PLAY,
                "placed $placedBefore -> ${e2.placed} screen=${e2.screen}")
            e2.tapUI(slotX(e2, 2), e2.tbY)
            val r2 = e2.menuRows[2]
            e2.tapUI(r2.x + r2.w / 2f, r2.y + r2.h / 2f)
            check("C10 menu row 3 opens the board picker", e2.screen == Screen.SELECT, "screen=${e2.screen}")
            val e3 = newEngine(64)
            e3.tapUI(slotX(e3, 2), e3.tbY)
            val r3 = e3.menuRows[3]
            e3.tapUI(r3.x + r3.w / 2f, r3.y + r3.h / 2f)
            check("C11 menu row 4 filters to edge pieces", e3.edgesOnly, "edgesOnly=${e3.edgesOnly} tray=${e3.tray.size} shown=${e3.trayView().size}")
            val e4 = newEngine(64)
            e4.tapUI(slotX(e4, 2), e4.tbY)
            val r4 = e4.menuRows[4]
            e4.tapUI(r4.x + r4.w / 2f, r4.y + r4.h / 2f)
            check("C12 menu row 5 opens settings", e4.screen == Screen.SETTINGS, "screen=${e4.screen}")
            e4.tapUI(e4.vw / 2f, e4.vh - 40f)
            check("C13 settings back returns home", e4.screen == Screen.HOME, "screen=${e4.screen}")
        }
        // persistence round trip
        run {
            val e = newEngine(64)
            val p = e.trayView()[0]
            drag(e, e.trayItemCentre(0).x, e.trayItemCentre(0).y, e.board.x + p.cx * e.k(), e.board.y + p.cy * e.k(), 10, 11f)
            val data = e.serialize()
            val e2 = Engine()
            e2.photos = List(24) { "p$it" }
            e2.vw = 390f; e2.vh = 844f
            val ok = e2.restore(data)
            check("C14 saved game restores", ok && e2.placed == e.placed && e2.count == 64, "placed=${e2.placed}/${e.placed}")
        }
        // hint path
        run {
            val e = newEngine(64)
            val before = e.hints
            e.tapUI(slotX(e, 4), e.tbY)
            check("C15 hint button spends a hint and marks a piece", e.hints == before - 1 && e.hintPiece != null,
                "hints=${e.hints}")
            e.hints = 0
            e.tapUI(slotX(e, 4), e.tbY)
            check("C16 hint button with no hints left says so", e.toast != null && e.hints == 0, "toast=${e.toast}")
        }
    }

    println()
    println("=== D. gems: what a board pays, what a hint costs ===")
    run {
        check("D1 the reward table matches the chip", Economy.rewardFor(64) == 15 && Economy.rewardFor(100) == 20 && Economy.rewardFor(144) == 25,
            "64=${Economy.rewardFor(64)} 100=${Economy.rewardFor(100)} 144=${Economy.rewardFor(144)} 400=${Economy.rewardFor(400)}")
        val e = newEngine(12)
        val before = e.gems
        while (e.tray.isNotEmpty()) {
            val p = e.trayView()[0]
            drag(e, e.trayItemCentre(0).x, e.trayItemCentre(0).y, e.board.x + p.cx * e.k(), e.board.y + p.cy * e.k(), 10, 11f)
        }
        check("D2 finishing a board pays gems", e.gems == before + Economy.rewardFor(12) && e.lastReward == Economy.rewardFor(12),
            "gems=$before -> ${e.gems} reward=${e.lastReward}")

        val e2 = newEngine(64)
        e2.gems = 60
        e2.hints = 0
        val bought = e2.buyPack(1)   // 3 hints for 50
        check("D3 buying a pack spends gems and adds hints", bought && e2.gems == 10 && e2.hints == 3,
            "gems=${e2.gems} hints=${e2.hints}")
        val poor = e2.buyPack(2)     // 10 hints for 150, only 10 gems left
        check("D4 a pack you cannot afford changes nothing", !poor && e2.gems == 10 && e2.hints == 3,
            "gems=${e2.gems} hints=${e2.hints} toast=${e2.toast}")

        val e3 = newEngine(64)
        e3.hints = 0
        e3.tapUI(slotX(e3, 4), e3.tbY)
        check("D5 the hint button with no hints opens the shop", e3.screen == Screen.SHOP, "screen=${e3.screen}")
        e3.tapUI(e3.shopBack.x + 5f, e3.shopBack.y + 5f)
        check("D6 shop back returns to the board", e3.screen == Screen.PLAY, "screen=${e3.screen}")

        val e4 = newEngine(64)
        e4.hints = 2
        e4.startGame(1, 100, 7)
        check("D7 bought hints survive a new board", e4.hints == 2, "hints=${e4.hints}")

        val e5 = newEngine(64)
        e5.giftDay = -1
        e5.gems = 0
        e5.takeGift()
        val afterFirst = e5.gems
        e5.takeGift()
        check("D8 the daily gift pays once a day", afterFirst == Economy.GIFT_GEMS && e5.gems == afterFirst,
            "gems=${e5.gems}")

        val e6 = newEngine(64)
        e6.gems = 55
        e6.openShop(Screen.HOME)
        e6.tapUI(e6.shopCells[0].x + 40f, e6.shopCells[0].y + 20f)
        check("D9 tapping a pack in the shop buys it", e6.gems == 35 && e6.hints == 4, "gems=${e6.gems} hints=${e6.hints}")
    }

    println()
    println("=== E. baked board: the same pixels with less work ===")
    run {
        val e = newEngine(400)
        var placedNow = 0
        while (e.tray.isNotEmpty() && placedNow < 300) {
            val p = e.trayView()[0]
            drag(e, e.trayItemCentre(0).x, e.trayItemCentre(0).y, e.board.x + p.cx * e.k(), e.board.y + p.cy * e.k(), 10, 11f)
            placedNow++
        }
        val scale = 2
        fun painterOn(img: BufferedImage): AwtPainter {
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.scale(scale.toDouble(), scale.toDouble())
            return AwtPainter(g)
        }
        fun blank() = BufferedImage((e.vw * scale).toInt(), (e.vh * scale).toInt(), BufferedImage.TYPE_INT_RGB)

        fun timeFrames(cache: Boolean): Long {
            val r = Renderer(e, imgs)
            r.fullPhoto = imgs.getOrNull(e.photoIndex)
            r.cacheEnabled = cache
            painterOn(blank()).let { r.draw(it) }      // warm up: the bake, and the JIT
            painterOn(blank()).let { r.draw(it) }
            var best = Long.MAX_VALUE
            repeat(3) {
                val ms = System.nanoTime()
                painterOn(blank()).let { r.draw(it) }
                best = minOf(best, (System.nanoTime() - ms) / 1_000_000)
            }
            return best
        }
        // pixels: one frame each, same state
        val rc = Renderer(e, imgs); rc.fullPhoto = imgs.getOrNull(e.photoIndex); rc.cacheEnabled = true
        painterOn(blank()).let { rc.draw(it) }
        val cachedImg = blank(); painterOn(cachedImg).let { rc.draw(it) }
        val rp = Renderer(e, imgs); rp.fullPhoto = imgs.getOrNull(e.photoIndex); rp.cacheEnabled = false
        val plainImg = blank(); painterOn(plainImg).let { rp.draw(it) }
        val tCached = timeFrames(true)
        val tPlain = timeFrames(false)
        println("      at 400 pieces / 300 placed: baked=${tCached}ms drawn=${tPlain}ms (Java2D blit is the floor here)")

        check("E1 the board is baked once, not every frame", rc.cacheBuilt == 1, "built=${rc.cacheBuilt} frames=2")
        var diffSum = 0L
        var bigDiff = 0L
        val total = cachedImg.width.toLong() * cachedImg.height
        for (y in 0 until cachedImg.height) for (x in 0 until cachedImg.width) {
            val a = cachedImg.getRGB(x, y); val b = plainImg.getRGB(x, y)
            var d = 0
            d += Math.abs(((a shr 16) and 255) - ((b shr 16) and 255))
            d += Math.abs(((a shr 8) and 255) - ((b shr 8) and 255))
            d += Math.abs((a and 255) - (b and 255))
            diffSum += d
            if (d > 24) bigDiff++
        }
        val mean = diffSum.toDouble() / (total * 3)
        val share = bigDiff.toDouble() / total
        check("E2 the baked board looks the same as the drawn one", mean < 3.0 && share < 0.005,
            "meanDiff=${"%.2f".format(mean)} bigDiffPixels=${"%.2f".format(share * 100)}%")
        // the common case while playing: a mid-size board with most pieces still in the tray
        val em = newEngine(64)
        var pm = 0
        while (em.tray.isNotEmpty() && pm < 60) {
            val q = em.trayView()[0]
            drag(em, em.trayItemCentre(0).x, em.trayItemCentre(0).y, em.board.x + q.cx * em.k(), em.board.y + q.cy * em.k(), 10, 11f)
            pm++
        }
        fun timeOn(engine: Engine, cache: Boolean): Long {
            val r = Renderer(engine, imgs)
            r.fullPhoto = imgs.getOrNull(engine.photoIndex)
            r.cacheEnabled = cache
            fun once(): Long {
                val img = BufferedImage((engine.vw * scale).toInt(), (engine.vh * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = img.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.scale(scale.toDouble(), scale.toDouble())
                val t = System.nanoTime()
                AwtPainter(g).let { r.draw(it) }
                val ms = (System.nanoTime() - t) / 1_000_000
                g.dispose()
                return ms
            }
            once(); once()
            return (1..3).map { once() }.min()
        }
        val midCached = timeOn(em, true)
        val midDrawn = timeOn(em, false)
        // Java2D's scaled blit is slow, so the harness cannot show the win the phone should get
        // from one bitmap instead of 300 clipped photo draws. What it can catch is a gross
        // regression: the bake must never cost much more than drawing every piece.
        check("E3 the bake does not cost more than a quarter extra on the JVM", midCached <= midDrawn * 1.25,
            "64 pieces / 60 placed: baked=${midCached}ms drawn=${midDrawn}ms - the device decides")

        val p = e.trayView()[0]
        drag(e, e.trayItemCentre(0).x, e.trayItemCentre(0).y, e.board.x + p.cx * e.k(), e.board.y + p.cy * e.k(), 10, 11f)
        painterOn(blank()).let { rc.draw(it) }
        check("E4 placing another piece rebuilds the bake", rc.cacheBuilt == 2, "built=${rc.cacheBuilt}")
    }

    println()
    println("=== F. feel: the snap reach has to be a finger-sized target at every count ===")
    run {
        val reaches = ArrayList<String>()
        var allInBand = true
        for (n in intArrayOf(16, 36, 64, 100, 144, 256, 400)) {
            val e = newEngine(n)
            val sidePx = e.pieces.maxOf { it.w } * e.k()
            val reach = Feel.snapReachPx(sidePx)
            reaches.add("$n:${"%.1f".format(sidePx)}px->${"%.1f".format(reach)}px")
            if (reach < Feel.SNAP_MIN_PX - 0.001f || reach > Feel.SNAP_MAX_PX + 0.001f) allInBand = false
        }
        check("F1 the snap reach stays a finger-sized target at every count", allInBand, reaches.joinToString(" "))

        val e = newEngine(400)
        val p = e.trayView()[0]
        val k = e.k()
        val side = p.w * k
        drag(e, e.trayItemCentre(0).x, e.trayItemCentre(0).y,
            e.board.x + p.cx * k + side * 1.2f, e.board.y + p.cy * k, 10, 11f)
        check("F2 a piece 1.2 piece-widths away is not grabbed at 400 pieces", e.placed == 0 && e.movingPieces().size == 1,
            "placed=${e.placed} side=${"%.1f".format(side)}px")

        val loose = e.movingPieces()[0]
        val go = loose.group!!
        val from = Pt(e.board.x + (loose.cx + go.ox) * k, e.board.y + (loose.cy + go.oy) * k)
        drag(e, from.x, from.y, e.board.x + loose.cx * k, e.board.y + loose.cy * k, 10, 11f)
        check("F3 the same piece snaps when it is put back on its slot", e.placed == 1, "placed=${e.placed}")

        val e2 = newEngine(64)
        val q = e2.trayView()[0]
        val k2 = e2.k()
        val off = Feel.snapReachPx(q.w * k2) * 0.6f
        drag(e2, e2.trayItemCentre(0).x, e2.trayItemCentre(0).y,
            e2.board.x + q.cx * k2 + off, e2.board.y + q.cy * k2, 10, 11f)
        check("F4 a drop inside the reach snaps", e2.placed == 1, "off=${"%.1f".format(off)}px placed=${e2.placed}")
    }

    println()
    println("=== G. sound: synthesised, short, and it never clips ===")
    run {
        val kinds = listOf("lock", "line", "win", "hint", "buy")
        val all: MutableMap<String, ShortArray> = LinkedHashMap()
        for (k in kinds) all[k] = Sound.pcm(k)
        val dur = all.mapValues { it.value.size * 1000 / Sound.RATE }
        check("G1 every sound is short", dur.values.all { it in 30..600 },
            dur.entries.joinToString(" ") { "${it.key}=${it.value}ms" })
        var inRange = true
        var noClip = true
        for ((_, pcm) in all) {
            var peak = 0
            for (v in pcm) { val a = Math.abs(v.toInt()); if (a > peak) peak = a }
            if (peak > 32767 || peak < 8000) inRange = false
            if (pcm.any { it == Short.MAX_VALUE || it == Short.MIN_VALUE }) noClip = false
        }
        check("G2 every sound has a healthy peak and never clips", inRange && noClip)
        var distinct = true
        for (i in kinds.indices) for (j in i + 1 until kinds.size) {
            val a = all[kinds[i]]!!; val b = all[kinds[j]]!!
            val n = minOf(a.size, b.size)
            var same = 0
            for (t in 0 until n) if (a[t] == b[t]) same++
            if (same.toDouble() / n > 0.9) distinct = false
        }
        check("G3 the five sounds are different sounds", distinct)
        var clean = true
        for ((_, pcm) in all) {
            if (Math.abs(pcm[0].toInt()) > 200) clean = false
            if (Math.abs(pcm[pcm.size - 1].toInt()) > 400) clean = false
        }
        check("G4 every sound starts and ends near silence", clean)
        val lock = all["lock"]!!
        var tail = 0.0
        for (i in lock.size * 3 / 4 until lock.size) tail += Math.abs(lock[i].toInt())
        val head = (0 until lock.size / 4).sumOf { Math.abs(lock[it].toInt()).toDouble() }
        check("G5 the lock decays instead of stopping dead", tail < head * 0.35, "tail/head=${"%.2f".format(tail / head)}")
    }

    println()
    println("RESULT: $pass passed, $fail failed  (${System.currentTimeMillis() - t0}ms)")
}
