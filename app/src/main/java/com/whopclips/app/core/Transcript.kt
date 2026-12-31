package com.whopclips.app.core

/** Turns the recognizer's word pieces into words with times, and closes sentences where the speaker stopped. */
object Transcript {
    private val ASK = Regex("""^(how|what|why|who|where|when) (can|could|do|does|did|is|are|was|were|would|will)\b|^(do|did|does|are|is|was|can|would|could|have|will) (you|we|they|it|that|he|she|i)\b""", RegexOption.IGNORE_CASE)
    private val STOP = Regex("""[.?!]$""")

    /** offset: where the audio given to the recognizer starts in the video. speechEnd: where the voice stops. full: the piece was cut for length, not silence. */
    fun words(tokens: Array<String>, times: FloatArray, offset: Double, speechEnd: Double, full: Boolean): List<Word> {
        class W(var t: String, val a: Double, var b: Double)
        val w = ArrayList<W>()
        for (i in tokens.indices) {
            val t = offset + times[i]; val k = tokens[i]
            if (w.isEmpty() || k.startsWith(" ") || k.startsWith("▁")) w += W(k.trim(' ', '▁'), t, t + .08) else { w.last().t += k; w.last().b = t + .08 }
        }
        w.removeAll { x -> x.t.none { it.isLetterOrDigit() } }
        if (w.isEmpty()) return emptyList()
        val z = w.last(); z.b = maxOf(z.b, minOf(speechEnd, z.b + .3))
        if (!full && !STOP.containsMatchIn(z.t)) {
            val from = w.dropLast(1).indexOfLast { STOP.containsMatchIn(it.t) } + 1
            z.t = z.t.trimEnd(',') + if (ASK.containsMatchIn(w.drop(from).joinToString(" ") { it.t })) "?" else "."
        }
        return w.mapIndexed { i, x -> Word(x.t, x.a, if (i + 1 < w.size) minOf(maxOf(x.b, x.a + .06), maxOf(w[i + 1].a, x.a + .02)) else x.b) }
    }
}
