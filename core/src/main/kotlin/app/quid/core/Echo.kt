package app.quid.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A Fourier transform of [size] points, which has to be a power of two. */
internal class Fourier(val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2 * PI * it / size).toFloat() }
    private val swaps = IntArray(size).also { for (i in 1 until size) it[i] = (it[i shr 1] shr 1) or (if (i and 1 == 1) size shr 1 else 0) }

    fun forward(re: FloatArray, im: FloatArray) = turn(re, im, 1)

    fun back(re: FloatArray, im: FloatArray) {
        turn(re, im, -1)
        for (i in 0 until size) { re[i] /= size; im[i] /= size }
    }

    private fun turn(re: FloatArray, im: FloatArray, sign: Int) {
        for (i in 0 until size) {
            val j = swaps[i]
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var half = 1
        while (half < size) {
            val step = size / (half * 2)
            for (start in 0 until size step half * 2) for (k in 0 until half) {
                val c = cosines[k * step]
                val s = -sign * sines[k * step]
                val a = start + k
                val b = a + half
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x; im[b] = im[a] - y
                re[a] += x; im[a] += y
            }
            half *= 2
        }
    }
}

/**
 * Takes what's coming out of the speaker away from what's going into the microphone, so that Quid can hear a player over
 * its own voice.
 *
 * It learns how the speaker sounds from where the microphone is, as a filter in [PARTS] parts, and goes on learning. This is
 * a Kalman filter: it keeps track of how sure it is of each part, and of how much it can't explain. A player talking over it
 * is something that it can't explain, so it learns nothing from that, and doesn't forget what it knew. What a filter can't
 * remove, such as the rattle of a small speaker, is judged from how loud Quid is at that moment.
 */
class Echo {
    private val fourier = Fourier(BLOCK * 2)
    private val bins = BLOCK + 1

    /** The last second or so from the speaker, newest first from [newest]. */
    private val pastRe = Array(KEPT) { FloatArray(bins) }
    private val pastIm = Array(KEPT) { FloatArray(bins) }
    private var newest = 0
    private var before = FloatArray(BLOCK)

    private val filterRe = Array(PARTS) { FloatArray(bins) }
    private val filterIm = Array(PARTS) { FloatArray(bins) }
    /** How far out each part of the filter could still be. */
    private val doubt = Array(PARTS) { FloatArray(bins) { FIRST_DOUBT } }
    /** What the filter hasn't been able to explain lately: the player, the room and the rattle. */
    private val other = FloatArray(bins) { 1e-2f }

    // Where the echo turns up, found by lining up how loud each side is.
    private val spokeLoud = FloatArray(HISTORY)
    private val heardLoud = FloatArray(HISTORY)
    private var count = 0L
    /** How many samples late the echo is, or nothing while that isn't known. */
    var delay = 0
        private set
    private var sure = 0
    /** Where the filter starts looking, in blocks. */
    private var shift = 0

    /** In each band, how much of the speaker is usually left after the filter has done what it can. */
    private val left = FloatArray(BANDS) { 0.3f }
    private val hush = FloatArray(BANDS) { 1e-6f }
    private val ringing = FloatArray(BANDS)
    private val smooth = FloatArray(BANDS)
    private val soft = FloatArray(BLOCK * 2) { (0.5 - 0.5 * cos(2 * PI * it / (BLOCK * 2))).toFloat() }
    private var last = FloatArray(BLOCK)
    private var streak = 0
    private var quiet = 0
    /** How much it has learnt about [left], which goes quickly at first. */
    private var learnt = 0

    /** Whether somebody seems to be talking over it. It takes about a tenth of a second to be sure. */
    val talkedOver: Boolean get() = streak >= HOLD
    /** The same, for twice as long. */
    val certain: Boolean get() = streak >= HOLD * 2

    /** Call this when Quid starts to say something new. Whatever was said before that isn't talking over it. */
    fun starting() { streak = 0 }

    /** Call this after a false alarm. It expects more of its own voice to get through from now on. */
    fun wasMe() {
        for (b in 0 until BANDS) left[b] = min(left[b] * 2.5f, 3f)
        streak = 0
    }

    private val re = FloatArray(BLOCK * 2)
    private val im = FloatArray(BLOCK * 2)
    private val sumRe = FloatArray(bins)
    private val sumIm = FloatArray(bins)

    /** What's left of [mic] once [speaker] has been taken out of it. Both are [BLOCK] samples. */
    fun clean(mic: FloatArray, speaker: FloatArray): FloatArray {
        quiet = if (energy(speaker) > 0f) 0 else min(quiet + 1, KEPT + 1)
        line(mic, speaker)
        hear(speaker)
        if (quiet > KEPT) return mic.copyOf().also(::judge)
        guess()
        var out = FloatArray(BLOCK) { mic[it] - re[BLOCK + it] }
        learn(out)
        repeat(GOES - 1) { guess(); out = FloatArray(BLOCK) { mic[it] - re[BLOCK + it] }; learn(out) }
        val safe = if (energy(out) <= energy(mic)) out else mic.copyOf()
        judge(safe)
        return safe
    }

    // --- Lining the two up ---

    private fun line(mic: FloatArray, now: FloatArray) {
        val at = (count % HISTORY).toInt()
        spokeLoud[at] = sqrt(energy(now))
        heardLoud[at] = sqrt(energy(mic))
        count++
        if (count % 16 == 0L && count >= WINDOW + LONGEST) find()
    }

    private fun find() {
        fun loud(of: FloatArray, back: Int) = of[((count - 1 - back + HISTORY * 4L) % HISTORY).toInt()]
        var meanMic = 0f
        for (k in 0 until WINDOW) meanMic += loud(heardLoud, k) / WINDOW
        var best = 0f
        var bestAt = -1
        var here = 0f
        for (lag in 0 until LONGEST) {
            var mean = 0f
            for (k in 0 until WINDOW) mean += loud(spokeLoud, k + lag) / WINDOW
            if (mean < 0.004f) continue
            var both = 0f
            var a = 1e-9f
            var b = 1e-9f
            for (k in 0 until WINDOW) {
                val x = loud(spokeLoud, k + lag) - mean
                val y = loud(heardLoud, k) - meanMic
                both += x * y; a += x * x; b += y * y
            }
            val score = both / sqrt(a * b)
            if (score > best) { best = score; bestAt = lag }
            if (kotlin.math.abs(lag - delay / BLOCK) <= 1) here = max(here, score)
        }
        if (best < 0.6f || bestAt < 0) return
        val found = bestAt * BLOCK
        // Somewhere new has to be seen a few times before it's believed.
        if (delay > 0 && kotlin.math.abs(found - delay) > BLOCK && (best < 0.8f || best < here + 0.2f || ++sure < 4)) return
        sure = 0
        delay = max(found, 1)
        if (bestAt - shift in 0..REACH) return
        move(max(0, bestAt - LEAD))
    }

    /** Slides the filter along to where the echo is, keeping whatever it knows that still fits. */
    private fun move(to: Int) {
        val by = to - shift
        for (p in if (by > 0) 0 until PARTS else PARTS - 1 downTo 0) {
            val from = p + by
            if (from in 0 until PARTS) { filterRe[from].copyInto(filterRe[p]); filterIm[from].copyInto(filterIm[p]); doubt[from].copyInto(doubt[p]) }
            else { filterRe[p].fill(0f); filterIm[p].fill(0f); doubt[p].fill(FIRST_DOUBT) }
        }
        shift = to
    }

    // --- The filter ---

    private fun hear(now: FloatArray) {
        newest = (newest + KEPT - 1) % KEPT
        before.copyInto(re, 0)
        now.copyInto(re, BLOCK)
        im.fill(0f)
        fourier.forward(re, im)
        before = now.copyOf()
        re.copyInto(pastRe[newest], 0, 0, bins)
        im.copyInto(pastIm[newest], 0, 0, bins)
    }

    /** What the microphone should be hearing if nobody's talking, in the second half of [re]. */
    private fun guess() {
        sumRe.fill(0f); sumIm.fill(0f)
        for (p in 0 until PARTS) {
            val xr = pastRe[(newest + shift + p) % KEPT]; val xi = pastIm[(newest + shift + p) % KEPT]
            val hr = filterRe[p]; val hi = filterIm[p]
            for (k in 0 until bins) {
                sumRe[k] += xr[k] * hr[k] - xi[k] * hi[k]
                sumIm[k] += xr[k] * hi[k] + xi[k] * hr[k]
            }
        }
        whole(sumRe, sumIm)
    }

    /** Back from half a spectrum to the sound, in [re]. */
    private fun whole(a: FloatArray, b: FloatArray) {
        for (k in 0 until bins) { re[k] = a[k]; im[k] = b[k] }
        for (k in 1 until BLOCK) { re[BLOCK * 2 - k] = a[k]; im[BLOCK * 2 - k] = -b[k] }
        fourier.back(re, im)
    }

    private fun learn(error: FloatArray) {
        re.fill(0f, 0, BLOCK)
        error.copyInto(re, BLOCK)
        im.fill(0f)
        fourier.forward(re, im)
        val er = re.copyOf(bins)
        val ei = im.copyOf(bins)
        val share = FloatArray(bins)
        for (k in 0 until bins) {
            var unsure = 0f
            for (p in 0 until PARTS) { val i = (newest + shift + p) % KEPT; unsure += doubt[p][k] * (pastRe[i][k] * pastRe[i][k] + pastIm[i][k] * pastIm[i][k]) }
            val now = er[k] * er[k] + ei[k] * ei[k]
            other[k] = SLOW * other[k] + (1 - SLOW) * now
            share[k] = 1f / (0.5f * unsure + other[k] + 1e-6f)
        }
        for (p in 0 until PARTS) {
            val i = (newest + shift + p) % KEPT
            val xr = pastRe[i]; val xi = pastIm[i]
            val hr = filterRe[p]; val hi = filterIm[p]; val d = doubt[p]
            for (k in 0 until bins) {
                val gain = d[k] * share[k]
                hr[k] += gain * (xr[k] * er[k] + xi[k] * ei[k])
                hi[k] += gain * (xr[k] * ei[k] - xi[k] * er[k])
                d[k] *= (1f - 0.5f * gain * (xr[k] * xr[k] + xi[k] * xi[k])).coerceIn(0f, 1f)
            }
            // Each part should only reach as far as the next.
            whole(hr, hi)
            re.fill(0f, BLOCK, BLOCK * 2)
            im.fill(0f)
            fourier.forward(re, im)
            re.copyInto(hr, 0, 0, bins)
            im.copyInto(hi, 0, 0, bins)
            // Phones get moved, so it's never quite certain.
            for (k in 0 until bins) d[k] = STEADY * d[k] + (1 - STEADY) * (hr[k] * hr[k] + hi[k] * hi[k]) + 1e-9f
        }
    }

    // --- Telling a player from what's left of the echo ---

    private fun judge(out: FloatArray) {
        for (i in 0 until BLOCK) { re[i] = last[i] * soft[i]; re[BLOCK + i] = out[i] * soft[BLOCK + i] }
        last = out
        im.fill(0f)
        fourier.forward(re, im)
        var above = 0f
        for (b in 0 until BANDS) {
            var heard = 0f
            for (k in EDGES[b] until EDGES[b + 1]) heard += re[k] * re[k] + im[k] * im[k]
            // The loudest of three, because it's never quite certain how late the echo is.
            var mine = 0f
            for (near in -1..1) {
                val i = (newest + max(0, max(shift, delay / BLOCK) + near)) % KEPT
                var sum = 0f
                for (k in EDGES[b] until EDGES[b + 1]) sum += pastRe[i][k] * pastRe[i][k] + pastIm[i][k] * pastIm[i][k]
                mine = max(mine, sum)
            }
            smooth[b] = 0.5f * smooth[b] + 0.5f * heard
            // A room goes on ringing for a while after it has stopped.
            ringing[b] = max(mine, ringing[b] * 0.94f)
            hush[b] = if (smooth[b] < hush[b]) 0.8f * hush[b] + 0.2f * smooth[b] else min(hush[b] * 1.004f + 1e-9f, smooth[b])
            // What's usual is what it stays under seven times in ten. It only learns that while Quid is really talking and
            // nobody else seems to be, or a player would teach it to ignore them.
            if (mine > 0.02f && mine > ringing[b] * 0.1f && streak < HOLD) left[b] = (left[b] * exp((if (smooth[b] / ringing[b] > left[b]) 0.7f else -0.3f) * if (learnt < 1_500) 0.15f else 0.04f)).coerceIn(1e-6f, 3f).also { learnt++ }
            val expected = left[b] * ringing[b] + 3 * hush[b] + FLOOR
            above += (ln(max(smooth[b], 1e-12f) / expected) / LN2).coerceIn(-2f, 4f)
        }
        streak = if (above > 0) min(streak + 1, HOLD * 2) else max(0, streak - 1)
    }

    private fun energy(x: FloatArray): Float { var s = 0f; for (v in x) s += v * v; return s / x.size }

    companion object {
        const val RATE = 16_000
        const val BLOCK = 256
        private const val PARTS = 18
        private const val FIRST_DOUBT = 0.05f
        private const val STEADY = 0.9985f
        private const val GOES = 2
        private const val SLOW = 0.9f
        private const val LEAD = 2
        private const val REACH = 8
        /** In blocks: how far back it remembers, how much it compares, and the latest that an echo could be. */
        private const val HISTORY = 256
        private const val WINDOW = 90
        private const val LONGEST = 50
        private const val KEPT = 72
        private const val BANDS = 8
        // From 250 Hz to 5 kHz, which is where speech is.
        private val EDGES = intArrayOf(8, 16, 24, 34, 46, 62, 84, 114, 160)
        private const val HOLD = 9
        private const val FLOOR = 2e-3f
        private const val LN2 = 0.6931472f
    }
}
