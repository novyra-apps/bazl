package com.novyra.bazl

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Image space the piece outlines are built in (3:4 portrait). */
class Pt(val x: Float, val y: Float)

const val PW = 900f
const val PH = 900f

// Only perfect squares: the board is square, so square pieces need cols == rows. With a
// non-square count the cells came out 4:3 wide and every piece looked squashed on the device.
val COUNTS = intArrayOf(16, 36, 64, 100, 144, 256, 400)

/**
 * Gems: what a board pays and what a hint costs. The selection screen has been advertising a
 * reward chip since 1.3.0 with nothing behind it - this is the table that chip now reads.
 */
object Economy {
    /** Gems a hint costs when the free ones are gone. */
    const val HINT_PRICE = 20

    /** What finishing a board of this size pays. Bigger boards pay more, superlinearly. */
    fun rewardFor(count: Int): Int = when (count) {
        16 -> 10
        36 -> 12
        64 -> 15
        100 -> 20
        144 -> 25
        256 -> 40
        400 -> 60
        else -> max(10, (count * 0.22f).roundToInt())
    }

    /** A hint pack on the shop screen. */
    class Pack(val hints: Int, val price: Int, val label: String, val note: String)

    val packs = listOf(
        Pack(1, 20, "تلميح واحد", "يفتحلك قطعة وحدة"),
        Pack(3, 50, "3 تلميحات", "توفير 10 جواهر"),
        Pack(10, 150, "10 تلميحات", "توفير 50 جوهرة")
    )

    /** The daily gift. */
    const val GIFT_GEMS = 25
}
/**
 * Columns x rows for a piece count. The board is square (as the reference is), so the cells
 * are square too: pick the column count closest to sqrt(n) and derive the rows from it.
 */
fun gridFor(n: Int): IntArray {
    var best = 1
    var bestErr = Int.MAX_VALUE
    for (c in 1..n) {
        if (n % c != 0) continue
        val r = n / c
        val err = kotlin.math.abs(c - r)
        if (err < bestErr) { bestErr = err; best = c }
    }
    return intArrayOf(best, n / best)
}

class Group(val pieces: MutableList<Piece> = ArrayList()) {
    var ox = 0f
    var oy = 0f
    var animFromX = 0f
    var animFromY = 0f
    var animT0 = 0L
    var animDur = 0L

    /** ease-out cubic: fast start, soft landing, so a snap settles instead of stopping dead */
    private fun eased(now: Long): Float {
        val t = ((now - animT0).toFloat() / animDur).coerceIn(0f, 1f)
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    fun offsetX(now: Long): Float {
        if (animDur <= 0L) return ox
        val e = eased(now)
        return if (e >= 1f) ox else animFromX * (1f - e) + ox * e
    }

    fun offsetY(now: Long): Float {
        if (animDur <= 0L) return oy
        val e = eased(now)
        return if (e >= 1f) oy else animFromY * (1f - e) + oy * e
    }
}

class Piece(
    val id: Int, val row: Int, val col: Int,
    val cx: Float, val cy: Float, val w: Float, val h: Float,
    /** Flat outline in image coords: x0,y0,x1,y1,... */
    val pts: FloatArray,
    val edge: Boolean
) {
    var placed = false
    var inTray = true
    var group: Group? = null
    var x = cx          // current centre in board/image coords
    var y = cy
    var z = 0
}

class Rect(var x: Float = 0f, var y: Float = 0f, var w: Float = 0f, var h: Float = 0f) {
    val r get() = x + w
    val b get() = y + h
    fun contains(px: Float, py: Float) = px >= x && px <= r && py >= y && py <= b
}

private fun rnd(seedIn: Long): () -> Float {
    var s = seedIn % 2147483647L
    if (s <= 0) s += 2147483646L
    return {
        s = s * 16807L % 2147483647L
        (s - 1) / 2147483646f
    }
}

/** Builds the tab/blank outline from A to B. n is the outward normal, kind is +1/-1/0. */
private fun edgePts(A: Pt, B: Pt, n: Pt, kind: Int, len: Float, out: MutableList<Float>) {
    if (kind == 0) { out.add(B.x); out.add(B.y); return }
    val ux = (B.x - A.x) / len
    val uy = (B.y - A.y) / len
    val nx = n.x * kind
    val ny = n.y * kind
    // knob size measured on the reference: the tab reaches ~21% of the cell past the edge,
    // where our old 0.15/0.05 pair reached 31% and made every piece look bulbous
    val half = 0.100f * len
    val neckh = 0.035f * len
    val R = 0.100f * len
    val k = neckh + sqrt(max(R * R - half * half, 1e-6f))
    val mx = (A.x + B.x) / 2f
    val my = (A.y + B.y) / 2f
    val q1x = mx - ux * half + nx * neckh; val q1y = my - uy * half + ny * neckh
    val q2x = mx + ux * half + nx * neckh; val q2y = my + uy * half + ny * neckh
    val cx = mx + nx * k; val cy = my + ny * k
    val a1 = atan2(q1y - cy, q1x - cx)
    val a2 = atan2(q2y - cy, q2x - cx)
    val am = atan2(ny, nx)
    fun norm(a0: Float): Float { var a = a0; while (a > Math.PI) a -= (2 * Math.PI).toFloat(); while (a < -Math.PI) a += (2 * Math.PI).toFloat(); return a }
    var d = norm(a2 - a1)
    val t = norm(am - a1)
    val inside = if (d >= 0) (t >= 0 && t <= d) else (t <= 0 && t >= d)
    if (!inside) d -= (if (d > 0) 1 else -1) * (2 * Math.PI).toFloat()
    out.add(q1x); out.add(q1y)
    for (i in 1 until 18) {
        val a = a1 + d * i / 18f
        out.add(cx + R * cos(a)); out.add(cy + R * sin(a))
    }
    out.add(q2x); out.add(q2y)
    out.add(B.x); out.add(B.y)
}

fun buildPieces(cols: Int, rows: Int, seed: Long): MutableList<Piece> {
    val r = rnd(seed)
    val V = Array(rows + 1) { IntArray(cols + 1) }
    val H = Array(rows + 1) { IntArray(cols + 1) }
    for (i in 0 until rows) for (j in 1 until cols) V[i][j] = if (r() < 0.5f) 1 else -1
    for (i in 1 until rows) for (j in 0 until cols) H[i][j] = if (r() < 0.5f) 1 else -1
    val cw = PW / cols
    val ch = PH / rows
    val pieces = ArrayList<Piece>(cols * rows)
    for (i in 0 until rows) {
        for (j in 0 until cols) {
            val x0 = j * cw; val y0 = i * ch; val x1 = x0 + cw; val y1 = y0 + ch
            val ktop = if (i == 0) 0 else -H[i][j]
            val kright = if (j == cols - 1) 0 else V[i][j + 1]
            val kbot = if (i == rows - 1) 0 else H[i + 1][j]
            val kleft = if (j == 0) 0 else -V[i][j]
            val pts = ArrayList<Float>(160)
            pts.add(x0); pts.add(y0)
            edgePts(Pt(x0, y0), Pt(x1, y0), Pt(0f, -1f), ktop, cw, pts)
            edgePts(Pt(x1, y0), Pt(x1, y1), Pt(1f, 0f), kright, ch, pts)
            edgePts(Pt(x1, y1), Pt(x0, y1), Pt(0f, 1f), kbot, cw, pts)
            edgePts(Pt(x0, y1), Pt(x0, y0), Pt(-1f, 0f), kleft, ch, pts)
            pieces.add(
                Piece(
                    pieces.size, i, j, x0 + cw / 2, y0 + ch / 2, cw, ch, pts.toFloatArray(),
                    i == 0 || j == 0 || i == rows - 1 || j == cols - 1
                )
            )
        }
    }
    return pieces
}

fun pointInPoly(pts: FloatArray, px: Float, py: Float): Boolean {
    var inside = false
    var i = 0
    var j = pts.size - 2
    while (i < pts.size) {
        val xi = pts[i]; val yi = pts[i + 1]
        val xj = pts[j]; val yj = pts[j + 1]
        if (((yi > py) != (yj > py)) && (px < (xj - xi) * (py - yi) / (yj - yi) + xi)) inside = !inside
        i += 2; j = i - 2
    }
    return inside
}

data class Credit(
    val key: String, val titleAr: String, val cat: String,
    val license: String, val artist: String, val file: String, val source: String,
    val licenseUrl: String = ""
)

enum class Screen { HOME, GALLERY, SELECT, MENU, PLAY, SETTINGS, WIN, CREDITS, SHOP }

private enum class Press { NONE, TRAY, TRAY_SCROLL, PAN }

/**
 * All game state and interaction rules. Pure Kotlin: no android.* here, so the exact code the
 * View uses for touch handling runs on the JVM in tests.
 */
class Engine(var photos: List<String> = List(10) { "photo$it" }) {

    var screen = Screen.HOME
    var credits: List<Credit> = emptyList()
    var creditScroll = 0f
    var soundOn = true
    var vibrateOn = true
    var showTime = true
    val best = HashMap<String, Long>()
    var lastBest = 0L
    var isNewBest = false
    var hadBest = false
    var onEvent: ((String) -> Unit)? = null
    var galleryScroll = 0f
    /** 0 = every board, 1..n = one of packList()'s packs */
    var packIdx = 0
    val packChips = ArrayList<Rect>()
    var galleryMax = 0f
    var homeScroll = 0f
    var homeMax = 0f
    var creditMax = 0f
    var photoIndex = 0
    var count = 64
    var cols = 6
    var rows = 8

    var pieces: MutableList<Piece> = ArrayList()
    val tray = ArrayList<Piece>()
    val groups = ArrayList<Group>()
    val loose = ArrayList<Piece>()
    val undo = ArrayList<Piece>()
    var placed = 0
    var elapsedMs = 0L
    var running = false
    var win = false
    var hints = 3
    /** gem balance: paid by finished boards, spent on hints */
    var gems = 0
    /** what the board that was just finished paid, for the win card */
    var lastReward = 0
    var shopFrom = Screen.PLAY
    val shopCells = arrayOf(Rect(), Rect(), Rect())
    val shopBack = Rect()
    val shopGift = Rect()
    var edgesOnly = false
    var previewOn = false
    /**
     * The picture sits faintly on the board under the pieces, on by default: an empty board
     * with no picture at all reads as "the game is broken", which is exactly what happened on
     * the device. The frame button in the toolbar turns it off.
     */
    var guideOn = true
    /** true while the player holds a finger down: peek at the picture */
    var peek = false

    // view geometry, in CSS pixels of the view
    var vw = 390f; var vh = 844f
    val base = Rect()
    val board = Rect()
    val trayRect = Rect()
    var itemSize = 78f
    var trayScale = 1f
    // measured: icons sit at 8.3% of the height inside a white band that ends at 12%,
    // seven evenly spaced slots with the timer in the middle one
    val tbBand: Float get() = vh * 0.12f
    val tbY: Float get() = vh * 0.0833f
    fun tbSlot(i: Int): Float = (i + 0.5f) * vw / 7f
    var gap = 6f
    var safeBottom = 18f
    var topBar = 78f

    var viewScale = 1f
    var viewX = 0f
    var viewY = 0f
    val shuffleBtn = Rect()

    // ---- piece-selection screen ("اختيار القطع") ----
    /** the three counts the selection screen offers, as on the reference */
    val selCounts = intArrayOf(64, 100, 144)
    var selIdx = 1
    var selectFrom = Screen.HOME
    /** day the daily reward was taken, so it pays once a day */
    var giftDay = -1
    val selBack = Rect(); val selShare = Rect()
    val selCard = Rect(); val selChip = Rect()
    val selSheet = Rect(); val selPlay = Rect()
    val selCells = arrayOf(Rect(), Rect(), Rect())
    val menuRows = arrayOf(Rect(), Rect(), Rect(), Rect(), Rect())
    var trayScroll = 0f
    var trayMax = 0f

    /** visual-only pull toward the slot while dragging inside snap range (board coords) */
    var magnetDX = 0f
    var magnetDY = 0f
    /** last snapped group + timing, for the brief highlight on the joined edge */
    var flashGroup: Group? = null
    var flashT0 = 0L
    var flashDur = 0L
    /** the pieces that were just joined, so only their seams light up (not the whole group) */
    var flashPieces: List<Piece> = emptyList()
    var hintPiece: Piece? = null
    var hintUntil = 0L
    /** tray pieces marked for a multi-piece drag */
    val selected = LinkedHashSet<Piece>()
    private class DragExtra(val g: Group, val sx: Float, val sy: Float)
    /** pieces merged by the drop being processed right now */
    private val joinedThisDrop = ArrayList<Piece>()
    private val dragExtras = ArrayList<DragExtra>()
    private var primaryStartX = 0f
    private var primaryStartY = 0f
    var dragPiece: Piece? = null
    var dragGroup: Group? = null
    var grabX = 0f
    var grabY = 0f
    var dragX = 0f; var dragY = 0f

    private var press = Press.NONE
    private var pressPiece: Piece? = null
    private var pressX = 0f; private var pressY = 0f
    private var pressT = 0L
    private var pressScroll = 0f
    private var moved = false
    private var zTop = 1

    var toast: String? = null
    var toastUntil = 0L

    fun now() = System.currentTimeMillis()

    fun bestKey() = "$photoIndex:$count"

    fun dailyIndex(): Int {
        val cal = java.util.Calendar.getInstance()
        val doy = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val yr = cal.get(java.util.Calendar.YEAR)
        return if (photos.isEmpty()) 0 else ((doy + yr) % photos.size)
    }

    fun k(): Float = board.w / PW

    /**
     * The gallery used to be one flat list of 24 boards. They are grouped into packs by the
     * category each photo already carries in credits.json, with two spellings merged and the
     * single sea photo folded into nature so no pack is a pack of one.
     */
    fun packList(): List<Pair<String, List<Int>>> {
        val merged = LinkedHashMap<String, MutableList<Int>>()
        for ((i, c) in credits.withIndex()) {
            val name = when (c.cat) {
                "زهور" -> "أزهار"
                "بحر" -> "طبيعة"
                else -> c.cat.ifBlank { "لوحات" }
            }
            merged.getOrPut(name) { ArrayList() }.add(i)
        }
        return merged.map { it.key to it.value }
    }

    /** The boards the gallery shows right now. */
    fun visibleBoards(): List<Int> {
        val packs = packList()
        if (packIdx <= 0 || packIdx > packs.size) return photos.indices.toList()
        return packs[packIdx - 1].second
    }

    /** Two rows of chips, four per row, right to left. */
    private fun layoutPacks() {
        packChips.clear()
        val n = packList().size + 1
        val gap = 8f
        val w = (vw - 32f - 3 * gap) / 4f
        val h = 34f
        for (i in 0 until n) {
            val row = i / 4
            val col = i % 4
            val x = vw - 16f - w - col * (w + gap)
            val y = 96f + row * (h + 8f)
            packChips.add(Rect(x, y, w, h))
        }
    }

    /** where the gallery grid starts, under the chips */
    fun galleryGridTop(): Float = 96f + ((packList().size + 1 + 3) / 4) * 42f + 10f

    fun trayView(): List<Piece> = if (edgesOnly) tray.filter { it.edge } else tray

    fun startGame(index: Int, n: Int, seed: Long = 7L) {
        photoIndex = index
        count = n
        val g = gridFor(n)
        cols = g[0]; rows = g[1]
        pieces = buildPieces(cols, rows, seed + n * 31 + index * 7)
        tray.clear(); loose.clear(); groups.clear(); undo.clear(); groups.clear(); dragGroup = null
        pieces.forEach { it.group = null; it.placed = false; it.inTray = true }
        tray.addAll(pieces.shuffled())
        placed = 0; win = false; elapsedMs = 0; running = false
        viewScale = 1f; viewX = 0f; viewY = 0f; trayScroll = 0f
        // hints are bought now, so a new board keeps the ones the player paid for
        hintPiece = null; dragPiece = null; dragGroup = null; press = Press.NONE
        edgesOnly = false; previewOn = false; peek = false
        screen = Screen.PLAY
        layout()
    }

    /**
     * Proportions measured against Jigsawscapes on a 738x1600 screenshot:
     * board 88% of the width starting at 25% of the height, tray band 10% of the
     * height, tray piece 16.8% of the width with a 1.4% gap (5 pieces visible).
     */
    /**
     * Geometry of the piece-selection screen. Laid out bottom-up: the play button and the three
     * counts take what they need, and the board card gets whatever height is left, so the screen
     * holds together on a short phone as well as on a tall one.
     */
    private fun layoutSelect() {
        val u = vw / 390f
        val headerH = 96f * u
        selBack.x = 18f * u; selBack.y = 30f * u; selBack.w = 48f * u; selBack.h = 48f * u
        selShare.x = vw - 18f * u - 48f * u; selShare.y = 30f * u; selShare.w = 48f * u; selShare.h = 48f * u
        val playH = 62f * u
        val playY = vh - 44f * u - playH
        selPlay.x = vw * 0.09f; selPlay.y = playY; selPlay.w = vw * 0.82f; selPlay.h = playH
        val rowH = 150f * u
        val rowTop = playY - 36f * u - rowH
        val slotW = vw / 3f
        for (i in 0..2) { selCells[i].x = i * slotW; selCells[i].y = rowTop; selCells[i].w = slotW; selCells[i].h = rowH }
        val sheetTop = rowTop - 74f * u
        selSheet.x = 0f; selSheet.y = sheetTop; selSheet.w = vw; selSheet.h = vh - sheetTop
        val chipW = 216f * u; val chipH = 58f * u
        val cardTop = headerH + 8f * u
        val cardBottom = sheetTop - 26f * u
        var cardW = vw * 0.78f
        var cardH = cardW * 1.28f
        val avail = (cardBottom - cardTop).coerceAtLeast(120f * u)
        if (cardH > avail) { cardH = avail; cardW = min(cardW, cardH / 1.28f) }
        selCard.x = (vw - cardW) / 2f; selCard.y = cardTop; selCard.w = cardW; selCard.h = cardH
        selChip.x = (vw - chipW) / 2f; selChip.y = selCard.b - chipH * 0.5f; selChip.w = chipW; selChip.h = chipH
        // the in-game menu sheet: as tall as its rows, pinned to the bottom
        val mw = vw - 32f * u
        val mh = 74f * u
        val mTop = vh - (40f * u + 5 * mh + 26f * u)
        for (i in 0..4) { menuRows[i].x = 16f * u; menuRows[i].y = mTop + 40f * u + i * mh; menuRows[i].w = mw; menuRows[i].h = mh }
    }

    /** Opens the selection screen for a board, remembering where the player came from. */
    fun openSelect(index: Int, from: Screen) {
        photoIndex = index
        selectFrom = from
        count = selCounts[selIdx]
        screen = Screen.SELECT
        layout()
    }

    /** The daily reward: three hints, once a day. */
    fun takeGift(): String {
        val cal = java.util.Calendar.getInstance()
        val day = cal.get(java.util.Calendar.YEAR) * 400 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        if (giftDay == day) return "مكافأة اليوم وصلت — بترجع بكرا"
        giftDay = day
        gems += Economy.GIFT_GEMS
        onEvent?.invoke("gift")
        return "مكافأة اليوم: ${Economy.GIFT_GEMS} جوهرة"
    }

    fun layout() {
        // the white band starts at 80% of the height (as measured) and runs to the bottom;
        // the pieces sit in its upper part
        // Measured on the reference (738x1600): white toolbar band 0..12% of the height,
        // white tray band 80..91%, wordmark strip 91..100%. Tray pieces are 123px tall in a
        // 172px band (71%), and a piece is about one board cell across.
        val trayH = vh * 0.11f
        val stripH = vh * 0.09f
        // the reference board runs almost edge to edge: only a thin margin each side
        var bw = vw * 0.94f
        var bh = bw                      // square board, as measured on the reference
        val topY = vh * 0.25f
        val bottomLimit = vh - trayH - stripH - safeBottom - 8f
        if (topY + bh > bottomLimit) { bh = bottomLimit - topY; bw = bh }
        base.x = (vw - bw) / 2f; base.y = topY
        base.w = bw; base.h = bh
        trayRect.x = 0f; trayRect.y = vh - trayH - stripH; trayRect.w = vw; trayRect.h = trayH
        // a piece's outline reaches 1.44x its cell (22% tab on each side)
        // the tallest / widest outline in the set, not the first piece: a piece whose tabs happen
        // to sit on all four sides is taller than one without, and sizing off pieces[0] let the
        // taller ones get clipped by the tray band
        val cellH = if (pieces.isEmpty()) vw * 0.25f else pieces.maxOf { it.h }
        val cellW = if (pieces.isEmpty()) vw * 0.25f else pieces.maxOf { it.w }
        // (board scale is no longer needed here: the tray size follows the measured band)
        // the tray shows pieces at the measured size: as tall as 77% of the white band, and
        // about 1.35x a board piece across, which is what the reference does (a 123px piece in
        // a 172px band, roughly 1.4x the 81px board cell). One scale for every piece, so all
        // cells stay the same size; the cap keeps a small count from spilling out of the band.
        // itemSize is the width the piece outline is actually drawn at (drawPieceAt scales the
        // outline by trayScale alone). Multiplying by 1.44 again here made every tray piece
        // render at 69% of its slot: small, floating in white space, reading as "no picture".
        trayScale = min(1.45f, 0.715f * trayH / cellH)
        itemSize = cellW * trayScale
        gap = (vw * 0.012f).coerceIn(3f, 10f)
        // the shuffle button sits in the free band above the tray, so no piece is ever covered
        shuffleBtn.w = 42f; shuffleBtn.h = 42f
        shuffleBtn.x = 10f
        shuffleBtn.y = trayRect.y - 54f
        layoutSelect()
        layoutShop()
        layoutPacks()
        applyView()
    }

    /** The shop: three hint packs stacked, a back button, nothing else. */
    private fun layoutShop() {
        val u = vw / 390f
        shopBack.x = 18f * u; shopBack.y = vh - 84f * u; shopBack.w = vw - 36f * u; shopBack.h = 52f * u
        val h = 92f * u
        val gap = 14f * u
        // centre the stack (three packs + the gift card) in the free area, so a tall phone does
        // not get a dead band at the bottom
        val blockH = 3 * h + 2 * gap + 22f * u + 84f * u
        val freeTop = 140f * u
        val freeBottom = shopBack.y - 24f * u
        val top = freeTop + ((freeBottom - freeTop - blockH) / 2f).coerceAtLeast(0f)
        for (i in 0..2) {
            shopCells[i].x = 18f * u
            shopCells[i].y = top + i * (h + gap)
            shopCells[i].w = vw - 36f * u
            shopCells[i].h = h
        }
        val giftTop = shopCells[2].b + 22f * u
        shopGift.x = 18f * u; shopGift.y = giftTop
        shopGift.w = vw - 36f * u; shopGift.h = 84f * u
    }

    fun openShop(from: Screen) {
        shopFrom = from
        screen = Screen.SHOP
        layout()
    }

    /** Spends gems on a hint pack. Returns true when the purchase went through. */
    fun buyPack(i: Int): Boolean {
        val p = Economy.packs.getOrNull(i) ?: return false
        if (gems < p.price) { showToast("بدك ${p.price} جوهرة — عندك $gems"); return false }
        gems -= p.price
        hints += p.hints
        showToast(if (p.hints == 1) "صار عندك ${hints} تلميح" else "صار عندك $hints تلميح")
        onEvent?.invoke("buy")
        return true
    }

    fun applyView() {
        val s = viewScale
        // keep the board from being dragged off screen: the pan range is exactly the
        // zoomed overflow on each axis
        val maxX = base.w * (s - 1f) / 2f
        val maxY = base.h * (s - 1f) / 2f
        viewX = viewX.coerceIn(-maxX, maxX)
        viewY = viewY.coerceIn(-maxY, maxY)
        board.x = base.x + base.w * (1 - s) / 2f + viewX
        board.y = base.y + base.h * (1 - s) / 2f + viewY
        board.w = base.w * s
        board.h = base.h * s
        val n = trayView().size
        trayMax = max(0f, n * (itemSize + gap) + gap - (vw - trayLane))
    }

    // ---------------- tray helpers ----------------
    /** the tray uses the full width: the shuffle button lives above it */
    val trayLane: Float get() = 0f

    fun trayItemCentre(i: Int): Pt {
        val x = vw - gap - trayScroll - i * (itemSize + gap) - itemSize / 2f
        return Pt(x, trayRect.y + trayRect.h * 0.5f)
    }

    /** true when this tray item has room to sit fully to the right of the shuffle lane */
    fun trayItemVisible(i: Int): Boolean = trayItemCentre(i).x + itemSize * 0.72f > trayLane

    fun trayIndexAt(sx: Float, sy: Float): Int {
        if (sy < trayRect.y - 10f) return -1
        val hw = max(itemSize * 0.55f, 24f)
        val list = trayView()
        for (i in list.indices) {
            if (abs(sx - trayItemCentre(i).x) < hw) return i
        }
        return -1
    }

    // ---------------- touch ----------------
    fun onDown(sx: Float, sy: Float) {
        if (screen != Screen.PLAY) return
        pressX = sx; pressY = sy; pressT = now(); moved = false; pressScroll = trayScroll
        if (!running && !win) { running = true }
        if (shuffleBtn.contains(sx, sy)) { shuffleTray(); press = Press.NONE; return }
        if (sy >= trayRect.y) {
            val ti = trayIndexAt(sx, sy)
            if (ti >= 0) { press = Press.TRAY; pressPiece = trayView()[ti] } else { press = Press.TRAY_SCROLL; pressPiece = null }
            return
        }
        val bp = boardPoint(sx, sy)
        val hit = hitGroup(bp.x, bp.y)
        if (hit != null) {
            dragGroup = hit
            grabX = bp.x - hit.offsetX(now())
            grabY = bp.y - hit.offsetY(now())
            hit.animDur = 0
            zTop++
            groups.remove(hit); groups.add(hit)
            press = Press.NONE
            onEvent?.invoke("pick")
            return
        }
        press = Press.PAN
    }

    fun onMove(sx: Float, sy: Float) {
        if (screen == Screen.HOME) { homeScroll = (homeScroll - (sy - pressY)).coerceIn(0f, homeMax); pressY = sy; return }
        if (screen == Screen.GALLERY) { galleryScroll = (galleryScroll - (sy - pressY)).coerceIn(0f, galleryMax); pressY = sy; return }
        if (screen == Screen.CREDITS) { creditScroll = (creditScroll - (sy - pressY)).coerceIn(0f, creditMax); pressY = sy; return }
        if (screen != Screen.PLAY) return
        val dg = dragGroup
        if (dg != null) {
            val bp = boardPoint(sx, sy)
            dg.ox = bp.x - grabX; dg.oy = bp.y - grabY
            dg.animDur = 0
            if (dragExtras.isNotEmpty()) {
                val dx = dg.ox - primaryStartX
                val dy = dg.oy - primaryStartY
                for (ex in dragExtras) { ex.g.ox = ex.sx + dx; ex.g.oy = ex.sy + dy; ex.g.animDur = 0 }
            }
            dragX = sx; dragY = sy
            updateMagnet(dg)
            return
        }
        when (press) {
            Press.PAN -> {
                if (viewScale <= 1.01f) return
                viewX = viewX + (sx - pressX); viewY = viewY + (sy - pressY)
                pressX = sx; pressY = sy
                applyView()
            }
            Press.TRAY_SCROLL -> {
                val dy = sy - pressY
                if (dy < -16f && pressPiece != null) { liftFromTray(pressPiece!!, sx, sy); return }
                trayScroll = (pressScroll - (sx - pressX)).coerceIn(0f, trayMax)
            }
            Press.TRAY -> {
                val dx = sx - pressX; val dy = sy - pressY
                if (!moved && now() - pressT > 420 && abs(dx) < 10f && abs(dy) < 10f) {
                    // long press marks the piece for a multi-piece drag
                    val pp = pressPiece
                    if (pp != null) {
                        if (!selected.add(pp)) selected.remove(pp)
                        showToast(if (selected.isEmpty()) "انلغى التحديد" else "محدّد: ${selected.size}")
                        moved = true
                        return
                    }
                }
                if (!moved) {
                    // lift as soon as the finger really goes up: a thumb dragging a piece out of
                    // the tray is never perfectly vertical, and the old rule let a little
                    // sideways drift turn the whole gesture into a tray scroll
                    val sideways = abs(dx) > 14f && abs(dy) < 6f && abs(dx) > abs(dy) * 2.2f
                    val up = dy < -9f || (dy < -4f && abs(dy) >= abs(dx) * 0.8f) ||
                        (now() - pressT > 200 && abs(dy) > 3f && abs(dy) >= abs(dx))
                    if (up) { liftFromTray(pressPiece ?: return, sx, sy); moved = true; return }
                    if (sideways) { press = Press.TRAY_SCROLL; pressX = sx; pressY = sy; pressScroll = trayScroll }
                }
            }
            Press.NONE -> Unit
        }
    }

    fun onUp(sx: Float, sy: Float) {
        if (screen != Screen.PLAY) return
        val g = dragGroup
        if (g != null) {
            val bp = boardPoint(sx, sy)
            val kk = k()
            val ref = g.pieces.maxByOrNull { it.w } ?: g.pieces[0]
            val tol = max(ref.w * 0.45f, 26f / kk)
            val dist = hypot(g.ox, g.oy)
            val insideBoard = bp.x > -ref.w && bp.x < PW + ref.w && bp.y > -ref.h && bp.y < PH + ref.h
            if (g.pieces.size == 1 && !insideBoard) {
                // dropped outside the board: back to the tray
                val p = g.pieces[0]
                groups.remove(g); p.group = null; p.inTray = true
                tray.add(0, p); trayScroll = 0f; applyView()
                onEvent?.invoke("drop")
            } else {
                dropGroup(g)
            }
            for (ex in dragExtras) {
                val exg = ex.g
                val exref = exg.pieces.maxByOrNull { it.w } ?: continue
                val inside = bp.x > -exref.w && bp.x < PW + exref.w && bp.y > -exref.h && bp.y < PH + exref.h
                if (exg.pieces.size == 1 && !inside) {
                    val p = exg.pieces[0]
                    groups.remove(exg); p.group = null; p.inTray = true
                    tray.add(0, p)
                } else {
                    dropGroup(exg)
                }
            }
            dragExtras.clear()
            dragGroup = null
            press = Press.NONE
            return
        }
        if (press == Press.PAN && now() - pressT < 320 && abs(sx - pressX) + abs(sy - pressY) < 12f) {
            zoomToggleAt(sx, sy)
            press = Press.NONE
            return
        }
        if (press == Press.TRAY && !moved && pressPiece != null && selected.isNotEmpty()) {
            val pp = pressPiece!!
            if (!selected.add(pp)) selected.remove(pp)
            press = Press.NONE
            return
        }
        press = Press.NONE
    }

    /** Pinch around the point between the two fingers, so the piece you grabbed stays under them. */
    fun onPinch(scaleFactor: Float, startScale: Float, fx: Float = vw / 2f, fy: Float = vh / 2f) {
        val old = viewScale
        val ns = (startScale * scaleFactor).coerceIn(Feel.PINCH_MIN, Feel.PINCH_MAX)
        if (ns <= 1.02f) { viewScale = 1f; viewX = 0f; viewY = 0f; applyView(); return }
        // board-local coordinate currently under the fingers
        val bx = if (old > 0f) (fx - board.x) / old else 0f
        val by = if (old > 0f) (fy - board.y) / old else 0f
        viewScale = ns
        // place the board so that same local point lands back under the fingers
        viewX = fx - bx * ns - (base.x + base.w * (1 - ns) / 2f)
        viewY = fy - by * ns - (base.y + base.h * (1 - ns) / 2f)
        applyView()
    }

    fun zoomToggleAt(sx: Float, sy: Float) {
        if (viewScale > 1.01f) { viewScale = 1f; viewX = 0f; viewY = 0f } else {
            val s = 2.6f
            val fx = ((sx - base.x) / base.w).coerceIn(0f, 1f)
            val fy = ((sy - base.y) / base.h).coerceIn(0f, 1f)
            viewScale = s
            viewX = base.w * (1 - s) * (fx - 0.5f)
            viewY = base.h * (1 - s) * (fy - 0.5f)
        }
        applyView()
    }

    fun boardPoint(sx: Float, sy: Float): Pt {
        val kk = k()
        return Pt((sx - board.x) / kk, (sy - board.y) / kk)
    }

    /** Topmost group whose pieces contain this board point. */
    fun hitGroup(bx: Float, by: Float): Group? {
        for (i in groups.indices.reversed()) {
            val g = groups[i]
            val ox = g.offsetX(now()); val oy = g.offsetY(now())
            for (p in g.pieces) {
                if (pointInPoly(p.pts, bx - ox, by - oy)) return g
            }
        }
        return null
    }

    private fun liftFromTray(p: Piece, sx: Float, sy: Float) {
        val i = tray.indexOf(p)
        if (i < 0) return
        if (selected.isNotEmpty() && selected.contains(p)) { liftSelection(p, sx, sy); return }
        selected.clear()
        tray.removeAt(i)
        press = Press.NONE
        p.inTray = false
        val g = Group(arrayListOf(p))
        val bp = boardPoint(sx, sy)
        g.ox = bp.x - p.cx; g.oy = bp.y - p.cy - Feel.DRAG_LIFT_PX / k()
        p.group = g
        groups.add(g)
        dragGroup = g
        grabX = p.cx; grabY = p.cy
        dragX = sx; dragY = sy - 26f
        applyView()
        onEvent?.invoke("pick")
    }

    /** Lifts every marked tray piece as one drag: the anchor sits under the finger, the rest fan out. */
    private fun liftSelection(anchor: Piece, sx: Float, sy: Float) {
        val list = ArrayList(selected)
        selected.clear()
        val bp = boardPoint(sx, sy)
        val kk = k()
        val g0 = Group(arrayListOf(anchor))
        g0.ox = bp.x - anchor.cx
        g0.oy = bp.y - anchor.cy - Feel.DRAG_LIFT_PX / kk
        anchor.inTray = false
        anchor.group = g0
        tray.remove(anchor)
        groups.add(g0)
        dragGroup = g0
        grabX = anchor.cx; grabY = anchor.cy
        primaryStartX = g0.ox; primaryStartY = g0.oy
        dragX = sx; dragY = sy - 26f
        dragExtras.clear()
        var i = 0
        for (p in list) {
            if (p === anchor) continue
            i++
            val g = Group(arrayListOf(p))
            g.ox = g0.ox + i * (anchor.w * 0.92f)
            g.oy = g0.oy - (i % 2) * anchor.h * 0.18f
            p.inTray = false
            p.group = g
            tray.remove(p)
            groups.add(g)
            dragExtras.add(DragExtra(g, g.ox, g.oy))
        }
        applyView()
        onEvent?.invoke("pick")
    }

    /**
     * While a group is dragged inside snap range, show a small pull toward where it would land:
     * up to 10 screen px, growing as it gets closer. Visual only - the drop test still decides,
     * so the snap threshold itself does not change.
     */
    private fun updateMagnet(g: Group) {
        magnetDX = 0f; magnetDY = 0f
        val ref = g.pieces.maxByOrNull { it.w } ?: return
        val kk = k()
        val range = Feel.snapReachPx(min(ref.w, ref.h) * kk) / kk
        var bestD = Float.MAX_VALUE
        var tx = 0f; var ty = 0f
        val homeD = hypot(g.ox, g.oy)
        if (homeD < range) { bestD = homeD; tx = -g.ox; ty = -g.oy }
        for (other in groups) {
            if (other === g || !adjacent(g, other)) continue
            val dx = other.ox - g.ox
            val dy = other.oy - g.oy
            val d = hypot(dx, dy)
            if (d < range && d < bestD) { bestD = d; tx = dx; ty = dy }
        }
        if (bestD == Float.MAX_VALUE) return
        val len = hypot(tx, ty)
        if (len < 0.0001f) return
        val strength = 1f - (bestD / range).coerceIn(0f, 1f)
        val mag = (10f / kk) * strength
        magnetDX = tx / len * mag
        magnetDY = ty / len * mag
    }

    /** True when two groups sit close enough that their pieces would interlock. */
    private fun offsetsMatch(a: Group, b: Group, tol: Float): Boolean =
        abs(a.ox - b.ox) < tol && abs(a.oy - b.oy) < tol

    private fun adjacent(a: Group, b: Group): Boolean {
        val cells = HashSet<Int>()
        for (p in b.pieces) cells.add(p.row * 1000 + p.col)
        for (p in a.pieces) {
            if (cells.contains(p.row * 1000 + p.col - 1)) return true
            if (cells.contains(p.row * 1000 + p.col + 1)) return true
            if (cells.contains((p.row - 1) * 1000 + p.col)) return true
            if (cells.contains((p.row + 1) * 1000 + p.col)) return true
        }
        return false
    }

    private fun mergeInto(target: Group, other: Group) {
        val taken = ArrayList(other.pieces)
        joinedThisDrop.addAll(taken)
        other.pieces.clear()
        for (q in taken) q.group = target
        target.pieces.addAll(taken)
        groups.remove(other)
    }

    /** Called when a dragged group is released: join neighbours it lines up with, then snap home if close. */
    fun dropGroup(g: Group) {
        joinedThisDrop.clear()
        val ref = g.pieces.maxByOrNull { it.w } ?: return
        val tol = Feel.MERGE_FRACTION * min(ref.w, ref.h)
        var merged = true
        while (merged) {
            merged = false
            for (other in ArrayList(groups)) {
                if (other === g || !offsetsMatch(g, other, tol) || !adjacent(g, other)) continue
                mergeInto(g, other)
                merged = true
            }
        }
        // feel: snap inside Feel.SNAP_FRACTION of the piece side, never past the ceiling
        val reach = Feel.snapReachPx(min(ref.w, ref.h) * k()) / k()
        if (hypot(g.ox, g.oy) < reach) {
            snapGroup(g)
        } else {
            onEvent?.invoke("drop")
        }
    }

    /** Number of board rows and columns that are completely placed right now. */
    fun completedLines(): Int {
        if (pieces.isEmpty()) return 0
        val maxRow = pieces.maxOf { it.row }
        val maxCol = pieces.maxOf { it.col }
        var n = 0
        for (r in 0..maxRow) {
            val row = pieces.filter { it.row == r }
            if (row.isNotEmpty() && row.all { it.group != null }) n++
        }
        for (c in 0..maxCol) {
            val col = pieces.filter { it.col == c }
            if (col.isNotEmpty() && col.all { it.group != null }) n++
        }
        return n
    }

    fun snapGroup(g: Group) {
        g.animFromX = g.ox; g.animFromY = g.oy
        g.animT0 = now(); g.animDur = Feel.LOCK_MS
        g.ox = 0f; g.oy = 0f
        magnetDX = 0f; magnetDY = 0f
        flashGroup = g; flashT0 = now(); flashDur = Feel.SEAM_FLASH_MS
        flashPieces = ArrayList(joinedThisDrop)
        val before = completedLines()
        recalcPlaced()
        val after = completedLines()
        onEvent?.invoke(if (after > before) "line" else "snap")
        if (placed == pieces.size) {
            win = true; running = false
            // the dialog used to never open: nothing ever switched the screen, so the win
            // branch in tapUI and drawWin were unreachable code
            screen = Screen.WIN
            val key = bestKey()
            val prev = best[key]
            hadBest = prev != null
            isNewBest = prev != null && elapsedMs < prev
            if (prev == null || elapsedMs < prev) best[key] = elapsedMs
            lastBest = best[key] ?: elapsedMs
            lastReward = Economy.rewardFor(count)
            gems += lastReward
            onEvent?.invoke("win")
        }
    }

    private fun isSnapped(g: Group): Boolean = abs(g.ox) < 0.5f && abs(g.oy) < 0.5f

    fun recalcPlaced() {
        placed = 0
        for (g in groups) {
            val s = isSnapped(g)
            for (p in g.pieces) { p.placed = s; if (s) placed++ }
        }
    }

    fun undoPlace(): Boolean {
        val g = groups.lastOrNull { isSnapped(it) && it.pieces.isNotEmpty() } ?: return false
        val p = g.pieces.maxByOrNull { it.id } ?: return false
        g.pieces.remove(p); p.group = null; p.inTray = true
        if (g.pieces.isEmpty()) groups.remove(g)
        tray.add(0, p); trayScroll = 0f
        rebuildSnappedGroups()
        recalcPlaced()
        applyView()
        return true
    }

    private fun rebuildSnappedGroups() {
        val flat = groups.filter { isSnapped(it) }.flatMap { it.pieces }
        groups.removeAll { isSnapped(it) }
        for (p in flat) p.group = null
        for (p in flat) { val g = Group(arrayListOf(p)); p.group = g; groups.add(g) }
        var i = 0
        while (i < groups.size) {
            val g = groups[i]
            if (isSnapped(g)) dropGroup(g)
            i++
        }
    }

    /** Mixes the pieces left in the tray so a stuck player gets a fresh look. */
    fun shuffleTray() {
        if (tray.size < 2) return
        val mixed = ArrayList(tray)
        mixed.shuffle()
        tray.clear()
        tray.addAll(mixed)
        trayScroll = 0f
        applyView()
        showToast("انخلطت القطع")
    }

    fun sortTray() {
        tray.sortWith(compareByDescending<Piece> { it.edge }.thenBy { it.row }.thenBy { it.col })
        trayScroll = 0f
        applyView()
        showToast("ترتّبت القطع")
    }

    fun useHint(): Piece? {
        if (hints <= 0) return null
        val un = pieces.filter { !it.placed }
        if (un.isEmpty()) return null
        val p = un.random()
        hints--
        hintPiece = p; hintUntil = now() + 3200
        onEvent?.invoke("hint")
        if (edgesOnly && !p.edge) { edgesOnly = false; applyView() }
        val idx = trayView().indexOf(p)
        if (idx >= 0) trayScroll = (idx * (itemSize + gap) - vw / 2f + itemSize / 2f).coerceIn(0f, trayMax)
        return p
    }

    fun toggleEdges() { edgesOnly = !edgesOnly; trayScroll = 0f; applyView() }

    /** Pieces currently off their slot (loose singles or dragged groups). */
    fun movingPieces(): List<Piece> = groups.filter { !isSnapped(it) }.flatMap { it.pieces }

    fun isAnimating(): Boolean = groups.any { it.animDur > 0L && now() - it.animT0 < it.animDur }

    /** Used by previews and tests: put every piece home in one group. */
    fun forceSolve() {
        groups.clear()
        tray.clear()
        undo.clear()
        val g = Group(ArrayList(pieces))
        pieces.forEach { it.group = g; it.placed = true; it.inTray = false }
        groups.add(g)
        placed = pieces.size
    }

    fun showToast(msg: String) { toast = msg; toastUntil = now() + 1900 }

    /** Toolbar / screen taps. Returns true when the UI consumed the touch. */
    fun tapUI(x: Float, y: Float): Boolean {
        when (screen) {
            Screen.PLAY -> {
                if (y < tbBand) {
                    // slots, as on the reference: back, gift, menu, timer, hint, frame, eye
                    val slot = (x / (vw / 7f)).toInt().coerceIn(0, 6)
                    if (abs(x - tbSlot(slot)) < vw / 14f) {
                        when (slot) {
                            0 -> { screen = Screen.HOME; return true }
                            1 -> { showToast(takeGift()); return true }
                            2 -> { screen = Screen.MENU; return true }
                            4 -> {
                                if (hints <= 0) { openShop(Screen.PLAY); showToast("ما بقي تلميحات — اشتري من المتجر") }
                                else if (useHint() == null) showToast("ما في قطع ضايعة")
                                return true
                            }
                            5 -> { guideOn = !guideOn; showToast(if (guideOn) "الصورة ظاهرة على اللوح" else "اللوح فاضي"); return true }
                            6 -> { previewOn = !previewOn; return true }
                        }
                    }
                }
                return false
            }
            Screen.HOME -> {
                // the gem chip in the header opens the shop
                if (y in 30f..76f && x < 130f) { openShop(Screen.HOME); return true }
                if (y > vh - 90f) { screen = Screen.GALLERY; return true }
                if (y > vh - 142f && y <= vh - 96f) { screen = Screen.SETTINGS; return true }
                if (y in 106f..296f) { openSelect(dailyIndex(), Screen.HOME); return true }
                if (y in 340f..vh - 150f) {
                    val gap = 12f
                    val cw = (vw - 32f - gap) / 2f
                    val ch = cw * 1.28f
                    val row = ((y + homeScroll - 348f) / (ch + gap)).toInt()
                    val col = ((vw - 16f - x) / (cw + gap)).toInt()
                    val idx = row * 2 + col
                    if (idx in photos.indices) { openSelect(idx, Screen.HOME); return true }
                }
                return false
            }
            Screen.GALLERY -> {
                for (i in packChips.indices) if (packChips[i].contains(x, y)) {
                    packIdx = i
                    galleryScroll = 0f
                    return true
                }
                val gap = 12f
                val cw = (vw - 32f - gap) / 2f
                val ch = cw * 1.28f
                val top = galleryGridTop()
                if (y > top) {
                    val list = visibleBoards()
                    val yy = y + galleryScroll
                    val row = ((yy - top) / (ch + gap)).toInt()
                    val col = ((vw - 16f - x) / (cw + gap)).toInt()
                    val idx = row * 2 + col
                    if (idx in list.indices) { openSelect(list[idx], Screen.GALLERY); return true }
                }
                return false
            }
            Screen.SELECT -> {
                if (selBack.contains(x, y)) { screen = selectFrom; return true }
                if (selShare.contains(x, y)) { onEvent?.invoke("share"); return true }
                for (i in 0..2) if (selCells[i].contains(x, y)) { selIdx = i; count = selCounts[i]; return true }
                if (selPlay.contains(x, y)) { startGame(photoIndex, selCounts[selIdx], 7); return true }
                return false
            }
            Screen.MENU -> {
                for (i in 0..4) if (menuRows[i].contains(x, y)) {
                    screen = Screen.PLAY
                    when (i) {
                        0 -> if (!undoPlace()) showToast("ما في شي للتراجع عنه")
                        1 -> sortTray()
                        2 -> { screen = Screen.SELECT; selectFrom = Screen.PLAY }
                        3 -> toggleEdges()
                        4 -> screen = Screen.SETTINGS
                    }
                    return true
                }
                screen = Screen.PLAY
                return true
            }
            Screen.WIN -> {
                if (y > vh / 2f + 30f) { screen = Screen.GALLERY; return true }
                if (y > vh / 2f - 30f) { startGame(photoIndex, count, 7); return true }
                return false
            }
            Screen.SETTINGS -> {
                val top = 100f
                val rowH = 62f
                if (y > vh - 80f) { screen = Screen.HOME; return true }
                val row = ((y - top) / rowH).toInt()
                if (y >= top) when (row) {
                    0 -> { soundOn = !soundOn; return true }
                    1 -> { vibrateOn = !vibrateOn; return true }
                    2 -> { showTime = !showTime; return true }
                    3 -> { screen = Screen.CREDITS; creditScroll = 0f; return true }
                }
                return false
            }
            Screen.SHOP -> {
                if (shopBack.contains(x, y)) { screen = shopFrom; return true }
                for (i in 0..2) if (shopCells[i].contains(x, y)) { buyPack(i); return true }
                if (shopGift.contains(x, y)) { showToast(takeGift()); return true }
                return false
            }
            Screen.CREDITS -> { if (y > vh - 80f) { screen = Screen.HOME; return true }; return false }
            else -> return false
        }
    }

    // ---------------- persistence ----------------
    fun serialize(): String {
        val sb = StringBuilder()
        sb.append(photoIndex).append('|').append(count).append('|').append(placed).append('|').append(elapsedMs).append('|')
        sb.append(pieces.filter { it.placed }.joinToString(",") { it.id.toString() }).append('|')
        val looseStr = groups.filter { !isSnapped(it) }.joinToString(";") { g ->
            g.pieces.joinToString(",") { it.id.toString() } + ":" + g.ox.roundToInt() + ":" + g.oy.roundToInt()
        }
        sb.append(looseStr).append('|')
        sb.append(tray.joinToString(",") { it.id.toString() })
        return sb.toString()
    }

    fun restore(data: String): Boolean {
        val f = data.split('|')
        if (f.size < 7) return false
        val idx = f[0].toIntOrNull() ?: return false
        val n = f[1].toIntOrNull() ?: return false
        startGame(idx, n)
        val byId = pieces.associateBy { it.id }
        f[3].toLongOrNull()?.let { elapsedMs = it }
        tray.clear(); loose.clear()
        f[5].split(';').filter { it.isNotBlank() }.forEach {
            val parts = it.split(':')
            if (parts.size < 3) return@forEach
            val ids = parts[0].split(',').mapNotNull { v -> v.toIntOrNull() }.mapNotNull { byId[it] }
            if (ids.isEmpty()) return@forEach
            val g = Group(ArrayList(ids))
            g.ox = parts[1].toFloatOrNull() ?: 0f
            g.oy = parts[2].toFloatOrNull() ?: 0f
            ids.forEach { p -> p.group = g; p.inTray = false }
            groups.add(g)
        }
        f[6].split(',').filter { it.isNotBlank() }.forEach { val p = byId[it.toIntOrNull() ?: return@forEach] ?: return@forEach; p.inTray = true; tray.add(p) }
        f[4].split(',').filter { it.isNotBlank() }.forEach { v ->
            val p = byId[v.toIntOrNull() ?: return@forEach] ?: return@forEach
            p.placed = true; p.inTray = false
            if (p.group == null) { val g = Group(arrayListOf(p)); p.group = g; groups.add(g) }
        }
        rebuildSnappedGroups()
        recalcPlaced()
        running = true
        applyView()
        return true
    }
}
