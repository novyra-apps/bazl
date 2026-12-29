package com.novyra.bazl

/**
 * Every number the player feels, in one place, so a measurement can change it without
 * touching game logic.
 *
 * PROVISIONAL: none of these has been measured on the reference app yet. They are the
 * starting values agreed while we wait for a gameplay recording; when it arrives, only
 * this file changes.
 */
object Feel {

    // ---------------- snap: the pull that decides a piece lands ----------------

    /** How close the piece must be, as a fraction of its smaller side, before it snaps home. */
    const val SNAP_FRACTION = 0.25f

    /** Hard ceiling: past this fraction of the piece side nothing snaps, however near the slot. */
    const val SNAP_MAX_FRACTION = 0.40f

    /** Two loose pieces this close to each other join into one group when released. */
    const val MERGE_FRACTION = 0.35f

    /** The visual pull toward the slot starts at the same distance the drop test uses. */
    val SNAP_REACH_FRACTION: Float get() = minOf(SNAP_FRACTION, SNAP_MAX_FRACTION)

    /**
     * The reach a finger actually feels, in screen px. The fraction above is in piece units, so on
     * a 400-piece board a quarter of a piece is 4 px - far too tight to hit - while the old fixed
     * 24 px floor let a small piece snap from 1.3 piece-widths away, which reads as the board
     * grabbing pieces that are clearly somewhere else. Clamped at both ends instead.
     * PROVISIONAL: the two bounds are the part a player has to confirm by feel.
     */
    const val SNAP_MIN_PX = 7f
    const val SNAP_MAX_PX = 22f

    /** Snap reach for a piece whose smaller side is this many screen px. */
    fun snapReachPx(pieceSidePx: Float): Float = (pieceSidePx * SNAP_FRACTION).coerceIn(SNAP_MIN_PX, SNAP_MAX_PX)

    // ---------------- lock animation ----------------

    /** How long a piece takes to slide the last few pixels into its slot. */
    const val LOCK_MS = 140L

    /** Turning or tilting the piece while it locks. Off, as agreed; kept for a measured value. */
    const val LOCK_ROTATION = false

    /** How long the seam that just closed stays lit. */
    const val SEAM_FLASH_MS = 110L

    // ---------------- touch ----------------

    /** A dragged piece rides this many px above the finger, so the finger never hides it. */
    const val DRAG_LIFT_PX = 30f

    /** Nearest zoom the pinch allows (1.0 = the whole board fits). */
    const val PINCH_MIN = 1.0f

    /** Furthest zoom the pinch allows. */
    const val PINCH_MAX = 3.0f

    // ---------------- feedback at a lock ----------------
    // One short tone and one light tick per lock, never a rising sequence.

    /** Length of the lock tone in milliseconds. */
    const val SNAP_TONE_MS = 55

    /** A completed row or column uses the same short tone, only the seam lights up. */
    const val LINE_TONE_MS = 55

    /** The last piece of the board gets its own longer tone. */
    const val WIN_TONE_MS = 220
}
