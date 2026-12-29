package com.novyra.bazl

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Every sound the game makes, synthesised here instead of shipped as audio files: no licensing,
 * a few kilobytes of code, and the same numbers can be checked on the JVM.
 *
 * House rules, from the reference and from what a puzzle player expects:
 *  - a lock is a tick, not a chime: it happens dozens of times a minute, so it stays under 60 ms
 *  - a closed row or column is the same tick, slightly brighter - never a fanfare
 *  - only the finished board earns a melody, and even that is three short notes
 *  - every sound starts and ends at zero, so nothing clicks
 *
 * PROVISIONAL: the frequencies and the decay are set from first principles (short, soft, low
 * peak). Which exact pitch feels right is a matter of taste and has to be confirmed by ear.
 */
object Sound {
    /** 44.1 kHz mono, 16-bit: what every Android device plays without resampling. */
    const val RATE = 44100

    private const val PEAK = 0.45f
    private const val ATTACK_MS = 1.5f

    /** Deterministic noise: the same tick on every device and in every test run. */
    private class Rng(seed: Long) {
        private var s = seed
        fun next(): Float {
            s = (s * 6364136223846793005L + 1442695040888963407L)
            return (((s ushr 33) and 0xFFFF).toFloat() / 32768f) - 1f
        }
    }

    private fun ms(v: Float): Int = (v * RATE / 1000f).toInt()

    /** A single damped tone: sine with a fast attack and an exponential decay. */
    private fun tone(out: FloatArray, startMs: Float, durMs: Float, freq: Float, decayMs: Float, gain: Float, noise: Float = 0f, seed: Long = 1L) {
        val s0 = ms(startMs)
        val n = ms(durMs)
        val rng = Rng(seed)
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val env = if (i < ms(ATTACK_MS)) i.toFloat() / ms(ATTACK_MS) else exp(-(i - ms(ATTACK_MS)).toFloat() / ms(decayMs))
            var v = sin(2.0 * PI * freq * t).toFloat()
            if (noise > 0f) v = v * (1f - noise) + rng.next() * noise
            val idx = s0 + i
            if (idx in out.indices) out[idx] += v * env * gain
        }
    }

    private fun toPcm(f: FloatArray): ShortArray {
        var peak = 0f
        for (v in f) { val a = kotlin.math.abs(v); if (a > peak) peak = a }
        val norm = if (peak > PEAK) PEAK / peak else 1f
        val out = ShortArray(f.size)
        for (i in f.indices) out[i] = (f[i] * norm * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        return out
    }

    /** A piece locking into its slot: a short wooden tick. */
    fun lockPcm(): ShortArray {
        val buf = FloatArray(ms(55f))
        tone(buf, 0f, 55f, 980f, 7f, 1f, noise = 0.35f, seed = 7L)
        tone(buf, 0f, 30f, 1960f, 4f, 0.35f)
        return toPcm(buf)
    }

    /** A row or a column closed: the same tick, a touch brighter and doubled. */
    fun linePcm(): ShortArray {
        val buf = FloatArray(ms(110f))
        tone(buf, 0f, 55f, 1180f, 6f, 1f, noise = 0.25f, seed = 11L)
        tone(buf, 34f, 60f, 1560f, 7f, 0.7f, noise = 0.15f, seed = 13L)
        return toPcm(buf)
    }

    /** The finished board: three short rising notes, soft edges. */
    fun winPcm(): ShortArray {
        val buf = FloatArray(ms(520f))
        val notes = floatArrayOf(659.3f, 880f, 1108.7f)
        for ((i, f) in notes.withIndex()) {
            tone(buf, i * 120f, 260f, f, 90f, if (i == 2) 1f else 0.8f)
        }
        return toPcm(buf)
    }

    /** A hint: a soft two-step pop, clearly not a lock. */
    fun hintPcm(): ShortArray {
        val buf = FloatArray(ms(180f))
        tone(buf, 0f, 80f, 620f, 22f, 0.8f)
        tone(buf, 60f, 120f, 930f, 26f, 0.7f)
        return toPcm(buf)
    }

    /** A purchase in the shop: a coin-ish pair, bright and short. */
    fun buyPcm(): ShortArray {
        val buf = FloatArray(ms(200f))
        tone(buf, 0f, 90f, 1320f, 20f, 0.7f)
        tone(buf, 70f, 130f, 1760f, 24f, 0.6f)
        return toPcm(buf)
    }

    /** Name to PCM, for the view and the tests. */
    fun pcm(kind: String): ShortArray = when (kind) {
        "line" -> linePcm()
        "win" -> winPcm()
        "hint" -> hintPcm()
        "buy" -> buyPcm()
        "gift" -> buyPcm()
        else -> lockPcm()
    }
}
