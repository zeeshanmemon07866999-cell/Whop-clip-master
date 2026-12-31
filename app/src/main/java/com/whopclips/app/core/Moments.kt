package com.whopclips.app.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import com.whopclips.app.core.Lexicon as L

class Word(val text: String, val start: Double, val end: Double)
class Sentence(val start: Double, val end: Double, val text: String)
/** Sound measured twice per second over the whole video. */
class Sound(val loud: DoubleArray, val pulse: DoubleArray, val clip: DoubleArray)

data class Moment(val first: Int, val last: Int, val start: Double, val end: Double, val score: Double, val category: String, val parts: Map<String, Int>, val reason: String, val text: String)
class Skipped(var overlap: Int = 0, var repeat: Int = 0, var weak: Int = 0)

private val END = Regex("""[.?!…。？！]+["'”’)]*$""")
private val ABBREV = Regex("""^(mr|mrs|ms|dr|st|vs|e\.g|i\.e|no|\w)\.$""")

fun sentences(w: List<Word>): List<Sentence> {
    val out = ArrayList<Sentence>(); var cur = 0
    for (k in w.indices) {
        val n = k - cur + 1; val gap = if (k + 1 < w.size) w[k + 1].start - w[k].end else 9.0
        val stop = END.containsMatchIn(w[k].text) && !ABBREV.containsMatchIn(w[k].text.lowercase())
        if (k + 1 == w.size || stop || (gap > .9 && n >= 3) || gap > 2.2 || (n >= 38 && (w[k].text.endsWith(",") || gap > .25)) || n >= 60) {
            out += Sentence(w[cur].start, w[k].end, w.subList(cur, k + 1).joinToString(" ") { it.text }); cur = k + 1
        }
    }
    return out
}

/** Finds moments that work as stand-alone short videos. Same method as the computer version. */
class Moments(val s: List<Sentence>, snd: Sound, val duration: Double) {
    companion object {
        const val HZ = 2
        const val PICTURE = .45                      // the picture is not judged on the phone yet, so it counts as average for every moment
        val WEIGHTS = linkedMapOf("hook" to .25, "engagement" to .20, "emotion" to .15, "story" to .15, "value" to .10, "visual" to .10, "audio" to .05)
        val MODES = linkedMapOf("best" to "Best overall", "viral" to "Most viral", "funny" to "Funny", "emotional" to "Emotional", "debate" to "Debate", "educational" to "Educational", "gaming" to "Gaming", "story" to "Stories")
        private fun sat(x: Double, k: Double) = 1 - exp(-max(0.0, x) / k)
        fun calibrate(x: Double) = (100 / (1 + exp(-(x - .47) * 9.5))).coerceIn(1.0, 98.0)

        fun hook(text: String): Double {
            val n = L.tokens(text).size
            if (n < 3) return if (n > 0 && text.trim().lastOrNull()?.let { it in "!?" } == true) .3 else .08
            var s = 1.0
            for ((rx, w) in L.HOOKS) if (L.has(rx, text)) s *= 1 - .62 * w
            s = 1 - s
            if (text.trimEnd().endsWith("?")) s = 1 - (1 - s) * .72
            if (L.has(L.NUMBER, text)) s = 1 - (1 - s) * .82
            s = 1 - (1 - s) * (1 - .10 * min(3.0, L.hits(L.EMOTION, text)))
            s = .16 + .84 * s
            if (n > 24) s *= max(.62, 1 - (n - 24) * .015)
            for ((rx, w) in L.WEAK) if (L.has(rx, text)) s *= 1 - .75 * w
            if (L.has(L.PROMO, text)) s *= .3
            return min(1.0, s)
        }
    }

    val n = s.size
    private fun c(rx: Regex) = DoubleArray(n) { L.hits(rx, s[it].text) }
    val hook = DoubleArray(n) { hook(s[it].text) }
    private val words = DoubleArray(n) { L.tokens(s[it].text).size.toDouble() }
    private val emo = c(L.EMOTION); private val story = c(L.STORY); private val pay = c(L.PAYOFF); private val info = c(L.INFO); private val debate = c(L.DEBATE)
    private val funny = c(L.FUNNY); private val game = c(L.GAMING); private val num = c(L.NUMBER); private val promo = c(L.PROMO)
    private val weak = DoubleArray(n) { i -> L.WEAK.filter { L.has(it.first, s[i].text) }.maxOfOrNull { it.second } ?: 0.0 }
    private val q = DoubleArray(n) { if (s[it].text.trimEnd().endsWith("?") || L.has(L.ASKS, s[it].text)) 1.0 else 0.0 }
    private val closed = DoubleArray(n) { if (s[it].text.trimEnd().takeLast(2).any { c -> c in ".?!…。？！" }) 1.0 else 0.0 }
    private val gap = DoubleArray(n) { if (it + 1 < n) s[it + 1].start - s[it].end else max(0.0, duration - s[it].end) + 1 }
    private val dep = DoubleArray(n) { if (L.has(L.HARD_DEPENDENT, s[it].text)) 1.0 else if (L.has(L.DEPENDENT, s[it].text)) .55 else 0.0 }
    private val cont = BooleanArray(n + 1) { it < n && L.has(L.CONTINUES, s[it].text) }
    private val vocab = List(n) { L.content(s[it].text).toSet() - L.VAGUE }
    private val topic = topics()
    private val loud = snd.loud; private val clipping = snd.clip
    private val speech = BooleanArray(loud.size)
    private val floor: Double; private val level: Double
    private val arousal: DoubleArray; private val laugh: DoubleArray; private val laughTrack: BooleanArray
    private val cue: BooleanArray
    private var hi = 60.0

    init {
        for (x in s) for (k in (x.start * HZ).toInt()..(x.end * HZ).toInt()) if (k in speech.indices) speech[k] = true
        val sp = loud.filterIndexed { i, _ -> speech[i] }.ifEmpty { loud.toList() }; val quiet = loud.filterIndexed { i, _ -> !speech[i] }
        floor = if (quiet.size > 10) pct(quiet, 40.0) else pct(loud.toList(), 2.0)
        level = pct(sp, 50.0)
        val mean = sp.average(); val std = max(2.0, sqrt(sp.sumOf { (it - mean) * (it - mean) } / max(1, sp.size)))
        val rate = DoubleArray(n) { words[it] / max(.4, s[it].end - s[it].start) }; val med = pct(rate.toList(), 50.0); val rm = rate.average()
        val rs = sqrt(rate.sumOf { (it - rm) * (it - rm) } / max(1, n)) + .3
        arousal = DoubleArray(n) { i -> val z = slice(loud, s[i].start, s[i].end).map { (it - level) / std }; .7 * (if (z.isEmpty()) 0.0 else pct(z, 80.0)) + .3 * ((rate[i] - med) / rs).coerceIn(-2.0, 2.5) }
        laughTrack = BooleanArray(loud.size) { !speech[it] && loud[it] > floor + 9 && loud[it] > level - 14 && snd.pulse[it] > .42 }
        laugh = DoubleArray(n) { i -> ((s[i].start * HZ).toInt()..((s[i].end + 2) * HZ).toInt()).count { it in laughTrack.indices && laughTrack[it] } / HZ.toDouble() }
        cue = BooleanArray(n) { hook[it] > .35 || pay[it] + debate[it] + funny[it] + emo[it] + num[it] > 0 || story[it] > 1 || laugh[it] > .4 }
    }

    private fun pct(v: List<Double>, p: Double): Double {
        if (v.isEmpty()) return 0.0
        val a = v.sorted(); val x = p / 100 * (a.size - 1); val i = x.toInt()
        return if (i + 1 < a.size) a[i] + (a[i + 1] - a[i]) * (x - i) else a[i]
    }
    private fun slice(a: DoubleArray, b: Double, e: Double): List<Double> { val i = (b * HZ).toInt(); return if (i >= a.size) emptyList() else a.slice(i until min(a.size, max(i + 1, (e * HZ).toInt()))) }
    private fun mean(a: DoubleArray, b: Double, e: Double) = slice(a, b, e).let { if (it.isEmpty()) 0.0 else it.average() }

    /** How much the vocabulary changes between each sentence and the next. */
    private fun topics(width: Int = 6): DoubleArray {
        val t = List(n) { L.content(s[it].text) }; val df = HashMap<String, Int>()
        t.forEach { x -> x.toSet().forEach { df.merge(it, 1, Int::plus) } }
        fun vec(r: IntRange) = HashMap<String, Double>().also { v -> for (j in r) for (w in t[j]) v.merge(w, ln(1 + n.toDouble() / df[w]!!), Double::plus) }
        return DoubleArray(n) { i ->
            if (i == n - 1) 1.0 else {
                val a = vec(max(0, i - width + 1)..i); val b = vec(i + 1..min(n - 1, i + width))
                val dot = a.entries.sumOf { it.value * (b[it.key] ?: 0.0) }; val na = sqrt(a.values.sumOf { it * it }); val nb = sqrt(b.values.sumOf { it * it })
                if (na > 0 && nb > 0) 1 - dot / (na * nb) else .5
            }
        }
    }

    private class Scored(val raw: Double, val parts: Map<String, Double>, val cats: Map<String, Double>)

    private fun score(i: Int, j: Int): Scored {
        val r = i..j; val s0 = s[i].start; val s1 = s[j].end; val mins = (s1 - s0) / 60 + .15
        fun DoubleArray.sum(): Double { var x = 0.0; for (k in r) x += this[k]; return x }
        val wc = max(1.0, words.sum())
        var h = hook[i]; var k = i
        for (m in 1..2) if (i + m <= j) {
            val keep = if (dep[i + m] > 0) (if (m == 1) .92 else .85) else if (m == 1) .74 else .6
            if (s[i + m].start - s0 < 4 && hook[i + m] * keep > h) { h = hook[i + m] * keep; k = i + m }
        }
        h = min(1.0, h + .12 * max(0.0, arousal[k])); if (dep[i] >= 1) h *= .55
        val peak = r.maxOf { arousal[it] }; val lg = laugh.sum()
        val e = 1 - (1 - .75 * sat(emo.sum() / mins, 7.0)) * (1 - .45 * sat(max(0.0, peak - .4), 1.0)) * (1 - .55 * sat(lg, 1.5))
        var end = .35 * closed[j] + .25 * min(1.0, gap[j]) + (if (topic[j] > .8) .30 * topic[j] else 0.0)
        end += .25 * min(1.0, (max(i, j - 2)..j).sumOf { pay[it] }) + .2 * min(1.0, laugh[j])
        if (q[j] > 0) end *= .35
        val continues = cont[j + 1] && gap[j] < 1.2; if (continues) end *= .55
        end = min(1.0, end)
        val shift = if (j > i) (i until j).maxOf { topic[it] } else 0.0
        val coherent = 1 - .5 * max(0.0, (shift - .88) / .12)
        val arc = sat(story.sum() / mins, 5.0) * .5 + min(1.0, pay.sum() / 2) * .5
        val st = coherent * (.5 * end + .3 * (1 - .8 * dep[i]) + .2) * (.72 + .28 * arc) + .12 * arc
        val inf = sat((info.sum() + 1.5 * num.sum()) / mins, 13.0)
        val fun_ = 1 - (1 - .65 * sat(funny.sum() / mins, 4.0)) * (1 - .8 * sat(lg, 1.2))
        val gm = .7 * sat(game.sum() / mins, 5.0)
        val value = maxOf(inf, fun_, .9 * gm)
        val deb = .8 * sat(debate.sum() / mins, 2.5)
        val live0 = HashSet<String>(); for (m in r) live0 += vocab[m]
        val top3 = r.map { hook[it] }.sorted().takeLast(3).average()
        val eng = 1 - (1 - .30 * sat(q.sum() / mins, 2.0)) * (1 - .35 * deb) * (1 - .30 * sat(num.sum() / mins, 4.0)) * (1 - .40 * top3) *
            (1 - .25 * sat(max(0.0, r.map { arousal[it] }.average() + .3), .8)) * (1 - .4 * min(1.0, live0.size / wc / .5))
        val aud = ((mean(loud, s0, s1) - floor - 4) / 24).coerceIn(0.0, 1.0) * (1 - min(.7, 20 * mean(clipping, s0, s1)))
        val parts = linkedMapOf("hook" to h, "engagement" to eng, "emotion" to e, "story" to min(1.0, st), "value" to value, "visual" to PICTURE, "audio" to aud)
        var t = WEIGHTS.entries.sumOf { it.value * parts[it.key]!! }
        val quiet = 1 - r.sumOf { s[it].end - s[it].start } / max(.1, s1 - s0); if (quiet > .4) t *= 1 - .6 * (quiet - .4) / .6
        val p = r.sumOf { min(1.0, promo[it]) }; if (p > 0) t *= max(.3, 1 - .35 * p)
        t *= 1 - .22 * r.sumOf { weak[it] * words[it] } / wc
        t *= 1 - .25 * weak[i]
        // drifting on after the moment is over loses viewers
        val live = HashSet(vocab[i]); var dead = 0.0; var last = i
        for (m in i + 1..j) if (cue[m] || vocab[m].any { it in live }) { live += vocab[m]; last = m } else dead += s[m].end - s[m].start
        t *= 1 - min(.75, .55 * dead / (s1 - s0) + .5 * (s[j].end - s[last].end) / (s1 - s0))
        // never walk away from an unfinished story, an open question or a payoff that is still coming
        if (continues) t *= .86
        if (q[j] > 0) t *= .84
        for (m in j + 1 until min(n, j + 5)) {
            if (topic[m - 1] > .97 && gap[m - 1] > .8 || s[m].end - s0 > hi) break
            if (pay[m] > 0 || story[m] > 0 && story.sum() > 0) { t *= .87; break }
        }
        val cats = linkedMapOf("funny" to fun_, "emotional" to .95 * e, "story" to .3 * arc + .75 * sat(story.sum() / mins, 6.0), "educational" to .92 * inf,
            "debate" to if (debate.sum() > 0) deb else 0.0, "gaming" to if (game.sum() >= 2) gm else 0.0, "hook" to .55 * h)
        return Scored(t, parts, cats)
    }

    private class Cand(val raw: Double, val i: Int, val j: Int, val parts: Map<String, Double>, val cat: String)

    fun find(lo: Double, hiSec: Double, mode: String, limit: Int = 300): List<Moment> {
        hi = hiSec; val ideal = min(hi, max(lo, 38.0)); val all = ArrayList<Cand>()
        for (i in 0 until n) {
            if (dep[i] >= 1 && hook[i] < .6 || words[i] < 2 && hook[i] < .3) continue
            var best: Cand? = null
            for (j in i until n) {
                val d = s[j].end - s[i].start + .6; if (d > hi) break; if (d < lo) continue
                val x = score(i, j); var raw = x.raw; var cat = x.cats.maxByOrNull { it.value }!!.key
                if (mode == "viral") raw = raw * .85 + .15 * max(x.cats["hook"]!! / .55, x.cats["emotional"]!!)
                else x.cats[mode]?.let { v -> raw *= .62 + .5 * v; if (v < .3) raw *= .6 else if (v >= x.cats[cat]!! * .8) cat = mode }
                raw *= 1 - .06 * min(1.0, abs(d - ideal) / 40)
                if (best == null || raw > best.raw) best = Cand(raw, i, j, x.parts, cat)
            }
            best?.let { all += it }
        }
        all.sortByDescending { it.raw }; val kept = ArrayList<Cand>()
        for (c in all) {
            if (kept.all { k -> min(s[c.j].end, s[k.j].end) - max(s[c.i].start, s[k.i].start) < .5 * min(s[c.j].end - s[c.i].start, s[k.j].end - s[k.i].start) }) kept += c
            if (kept.size >= limit) break
        }
        return kept.map(::describe)
    }

    private fun describe(c: Cand): Moment {
        val before = if (c.i > 0) s[c.i - 1].end else 0.0
        val a = if (s[c.i].start - before > .05) max(before + .02, s[c.i].start - .18) else s[c.i].start
        val next = if (c.j + 1 < n) s[c.j + 1].start else duration; val e = s[c.j].end; var tail = .45
        for (k in (e * HZ).toInt() + 1 until (min(next, e + 2.5) * HZ).toInt()) if (k in laughTrack.indices && laughTrack[k]) tail = max(tail, (k + 1.0) / HZ - e)
        var b = minOf(e + tail, max(e + .03, next - .04), duration); if (b - a > hi) b = max(e, a + hi - .01)
        val score = calibrate(c.raw); val parts = c.parts.mapValues { (it.value.coerceIn(0.0, 1.0) * 100).toInt() }
        val line = s[c.i].text.split(" ").take(11).joinToString(" ").trimEnd(' ', ',', '.')
        val say = mapOf("engagement" to "keeps tension with questions, details or back-and-forth", "emotion" to "carries real feeling", "story" to "has a clear beginning and a landed ending", "value" to "gives the viewer something useful or fun")
        val rank = say.keys.sortedByDescending { parts[it] }
        val why = if (score < 50) "Opens with “$line”. Held back by weak ${rank[3]} and ${rank[2]}." else "Opens with “$line”. It ${say[rank[0]]}."
        return Moment(c.i, c.j, a, b, Math.round(score * 10) / 10.0, c.cat, parts, why, (c.i..c.j).joinToString(" ") { s[it].text })
    }

    /** Strongest first, skipping overlaps and near-repeats. Never pads with weak clips. */
    fun select(cands: List<Moment>, count: Int, bar: Double, taken: List<Moment> = emptyList()): Pair<List<Moment>, Skipped> {
        val out = ArrayList<Moment>(); val sk = Skipped()
        fun words(m: Moment) = HashSet<String>().also { v -> for (k in m.first..m.last) v += vocab[k] }
        for (c in cands.sortedByDescending { it.score }) {
            if (out.size >= count) break
            if (c.score < bar) { sk.weak++; continue }
            val v = words(c); var ok = true
            for (o in taken + out) {
                if (min(c.end, o.end) - max(c.start, o.start) > .1 * min(c.end - c.start, o.end - o.start)) { sk.overlap++; ok = false; break }
                val u = words(o); if (v.count { it in u } / max(1.0, min(v.size, u.size).toDouble()) > .62) { sk.repeat++; ok = false; break }
            }
            if (ok) out += c
        }
        return out to sk
    }
}
