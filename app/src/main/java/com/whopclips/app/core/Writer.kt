package com.whopclips.app.core

import kotlin.math.max
import com.whopclips.app.core.Lexicon as L

data class PostText(val headline: String, val headlines: List<String>, val title: String, val description: String, val hashtags: List<String>)

/** Headlines and post text lifted from the speaker's own words, so nothing is claimed that was not said. */
object Writer {
    private val FILL = Regex("""^(?:(?:um|uh|so|and|but|well|like|you know|i mean|okay|ok|yeah|now|look|listen|actually|honestly|basically|because|then)[, ]+)+""", RegexOption.IGNORE_CASE)
    private val BAD = "a an the to of in on at for with and or but so my your his her our their is are was were be been that this who which i you we he she they it as by from into than if not no very most more do does did have has had can could will would just".split(" ").toSet()
    private val SPLIT = Regex("""[.;:!?—]+\s*|,(?!\d{3})\s*|\s+(?=(?:and|but|because|so|which|when) \w+ )""")

    private fun clauses(t: String): List<String> {
        val p = t.split(SPLIT).filter { it.isNotBlank() }; val ask = t.trimEnd().endsWith("?")
        return p.mapIndexedNotNull { i, x -> FILL.replace(x.trim(' ', '"', '\'', '-'), "").takeIf { it.isNotBlank() }?.let { if (ask && i == p.size - 1) "$it?" else it } }
    }
    fun caps(t: String) = t.trim(' ', '.', ',', ';', ':', '"', '“', '”').replace(Regex("\\s+"), " ").uppercase()

    fun headlines(s: List<Sentence>, k: Int = 4): List<String> {
        val c = ArrayList<Pair<Double, String>>()
        s.forEachIndexed { pos, x ->
            for (cl in clauses(x.text)) {
                val all = cl.split(" "); if (all.size !in 2..14) continue
                var w = all; var cut = false
                if (all.size > 7) { if (all.last().endsWith("?")) continue; w = all.take(7); while (w.size > 2 && w.last().filter { it.isLetterOrDigit() }.lowercase() in BAD) w = w.dropLast(1); cut = all[w.size].lowercase() !in setOf("is", "was", "are", "were", "makes", "make") }
                val h = w.joinToString(" "); val t = L.tokens(h)
                if (t.size < 2 || t.last() in BAD || L.has(L.PROMO, h) || L.content(h).isEmpty() && !L.has(L.HOOKS[0].first, h)) continue
                val sc = Moments.hook(h) + (if (pos == 0) .18 else if (pos == 1) .08 else 0.0) - (if (L.has(L.DEPENDENT, h)) .22 else 0.0) - (if (cut) .34 else 0.0) +
                    (if (t.size in 3..6) .06 else 0.0) + .05 * L.EMOTION.findAll(h).count() + (if (L.has(L.NUMBER, h)) .05 else 0.0)
                c += sc to h
            }
        }
        val out = ArrayList<String>()
        for ((_, h) in c.sortedByDescending { it.first }) { val t = L.tokens(h); if (out.all { o -> t.toSet().intersect(L.tokens(o).toSet()).size < .6 * t.size }) out += h; if (out.size >= k) break }
        if (out.isEmpty() && s.isNotEmpty()) out += s[0].text.split(" ").take(6).joinToString(" ")
        return out.map(::caps)
    }

    fun write(m: Moment, all: List<Sentence>, rules: List<Rule>, used: MutableSet<String>): PostText {
        val s = all.subList(m.first, m.last + 1); var heads = headlines(s)
        rules.filter { it.on && it.type == "headline" && it.list.isNotEmpty() }.forEach { heads = it.list.map(::caps) + heads }
        val head = heads.firstOrNull { it !in used } ?: heads.first(); used += head
        val lead = s.take(3).maxByOrNull { Moments.hook(it.text) + if (it === s[0]) .2 else 0.0 }!!.text
        var title = FILL.replace(lead, "").trim(); if (title.length > 90) title = clauses(title).firstOrNull() ?: title
        title = title.replaceFirstChar { it.uppercase() }.trimEnd('.', ',', ';').take(100)
        var desc = s.take(2).joinToString(" ") { it.text }; if (desc.length > 200) desc = desc.take(197).substringBeforeLast(" ") + "…"
        val f = HashMap<String, Int>(); L.tokens(m.text).filter { it !in L.STOP && it !in L.VAGUE && it.length > 3 }.forEach { f.merge(it, 1, Int::plus) }
        val cat = mapOf("funny" to "funny", "emotional" to "emotional", "story" to "storytime", "gaming" to "gaming", "educational" to "learnontiktok", "debate" to "debate")[m.category] ?: "podcast"
        var tags = (listOf(cat, "shorts") + f.entries.sortedByDescending { it.value }.take(3).map { it.key.filter { c -> c.isLetterOrDigit() } }).distinct()
        for (r in rules.filter { it.on && it.kind != "note" }) {
            val no = r.kind == "prohibited"
            when (r.type) {
                "hashtags" -> { val low = r.list.map { it.lowercase() }; tags = (if (no) emptyList() else r.list) + tags.filter { it.lowercase() !in low } }
                "mentions" -> if (!no) r.list.filter { "@$it".lowercase() !in desc.lowercase() }.forEach { desc += " @$it" }
                "title" -> if (!no) r.list.filter { it.lowercase() !in title.lowercase() }.forEach { title = title.take(max(0, 98 - it.length)).trimEnd() + " | " + it }
                "description" -> if (!no) r.list.filter { it.lowercase() !in desc.lowercase() }.forEach { desc += " $it" }
            }
        }
        return PostText(head, (listOf(head) + heads).distinct(), title, desc.trim(), tags)
    }
}
