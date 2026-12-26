package com.keyora.ime.features

import kotlin.math.hypot

/**
 * Glide typing: turns the path a finger drew across the letters into likely words.
 * Each candidate word has an ideal path through its key centres; the closest paths win, helped by how common
 * the word is. Distances are measured in key widths so the result does not depend on screen size.
 */
object GlideDecoder {
    class Pt(val x: Float, val y: Float)

    /** [lexicon] gives words starting with a lowercase letter and their frequency (about 0..255, higher is commoner). */
    fun decode(
        path: List<Pt>,
        keys: Map<Char, Pt>,
        keyWidth: Float,
        lexicon: (Char) -> List<Pair<String, Int>>,
        max: Int = 5
    ): List<String> {
        if (path.size < 2 || keys.isEmpty() || keyWidth <= 0f) return emptyList()
        val starts = near(path.first(), keys, keyWidth)
        val ends = near(path.last(), keys, keyWidth).toSet()
        val gesture = resample(path, SAMPLES)
        val gestureLen = length(path) / keyWidth

        val scored = ArrayList<Pair<String, Float>>()
        for (first in starts) {
            for ((word, freq) in lexicon(first)) {
                val low = Letters.lower(word)
                // An accented letter without its own key is swiped over the plain one
                val letters = if (low.all { it in keys }) low else low.map { if (it in keys) it.toString() else Letters.fold(it.toString()) }.joinToString("").filter { it in keys }
                if (letters.length < 2 || letters.last() !in ends) continue
                val ideal = idealPath(letters, keys) ?: continue
                val idealLen = length(ideal) / keyWidth
                // A long word can't come from a short swipe, and the other way round
                if (gestureLen < idealLen * 0.45f - 0.6f || gestureLen > idealLen * 2.2f + 1.5f) continue
                val miss = coverage(path, ideal, keyWidth) ?: continue
                val shape = meanDistance(gesture, resample(ideal, SAMPLES)) / keyWidth
                // The ends of a swipe are the most deliberate part: starting or ending off the word's keys costs extra
                val ends2 = (dist(path.first(), ideal.first()) + dist(path.last(), ideal.last())) / keyWidth
                val score = shape * 3f + miss * 1.5f + ends2 * 1.5f - freq.coerceIn(0, 255) / 255f * FREQ_WEIGHT
                scored += word to score
            }
        }
        return scored.sortedBy { it.second }.map { it.first }.distinct().take(max)
    }

    /** Keys within reach of a point, nearest first; the first and last letters are usually close to the ends. */
    private fun near(p: Pt, keys: Map<Char, Pt>, kw: Float): List<Char> =
        keys.entries.map { it.key to hypot(it.value.x - p.x, it.value.y - p.y) }
            .filter { it.second <= kw * 1.1f }.sortedBy { it.second }.take(4).map { it.first }
            .ifEmpty { listOf(keys.minByOrNull { hypot(it.value.x - p.x, it.value.y - p.y) }!!.key) }

    private fun idealPath(letters: String, keys: Map<Char, Pt>): List<Pt>? {
        val out = ArrayList<Pt>()
        var last = ' '
        for (c in letters) {
            if (c == last) continue // a doubled letter is one stop on the same key
            out += keys[c] ?: return null
            last = c
        }
        return if (out.size == 1) listOf(out[0], out[0]) else out
    }

    /**
     * The finger has to pass every letter in order. Returns the average miss in key widths,
     * or null when some letter was clearly skipped.
     */
    private fun coverage(path: List<Pt>, ideal: List<Pt>, kw: Float): Float? {
        var from = 0
        var total = 0f
        for (target in ideal) {
            var best = Float.MAX_VALUE
            var bestAt = from
            for (i in from until path.size) {
                val d = hypot(path[i].x - target.x, path[i].y - target.y)
                if (d < best) { best = d; bestAt = i }
                // Take the first pass by this key, not a later visit ("where" passes e twice)
                else if (best <= kw * MAX_MISS && d > best + kw * 0.8f) break
            }
            if (best > kw * MAX_MISS) return null
            total += best / kw
            from = bestAt
        }
        return total / ideal.size
    }

    private fun length(p: List<Pt>): Float {
        var sum = 0f
        for (i in 1 until p.size) sum += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return sum
    }

    /** [n] points spread evenly along the path. */
    fun resample(p: List<Pt>, n: Int): List<Pt> {
        val total = length(p)
        if (total == 0f) return List(n) { p.first() }
        val step = total / (n - 1)
        val out = ArrayList<Pt>(n).apply { add(p.first()) }
        var carried = 0f
        var prev = p.first()
        var i = 1
        while (i < p.size && out.size < n) {
            val cur = p[i]
            val seg = hypot(cur.x - prev.x, cur.y - prev.y)
            if (carried + seg >= step && seg > 0f) {
                val t = (step - carried) / seg
                val q = Pt(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out += q
                prev = q
                carried = 0f
            } else {
                carried += seg
                prev = cur
                i++
            }
        }
        while (out.size < n) out += p.last()
        return out
    }

    private fun meanDistance(a: List<Pt>, b: List<Pt>): Float {
        var sum = 0f
        for (i in a.indices) sum += hypot(a[i].x - b[i].x, a[i].y - b[i].y)
        return sum / a.size
    }

    private fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

    private const val FREQ_WEIGHT = 4f
    private const val SAMPLES = 40
    private const val MAX_MISS = 1.05f
}
