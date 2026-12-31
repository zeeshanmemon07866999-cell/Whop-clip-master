package com.whopclips.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import com.whopclips.app.core.Word
import kotlin.math.max
import kotlin.math.min

class Style(val w: Int, val h: Int, val captions: Boolean, val captionSize: Float, val captionPos: Float, val highlight: Int, val upper: Boolean, val headline: Boolean, val box: Boolean,
            val logo: String?, val logoPos: String, val logoSize: Float, val logoStart: Double, val logoEnd: Double?)

/** Draws headline, captions and logo. Works out every position once, and keeps text off the logo. */
class Look(ctx: Context, private val st: Style, headline: String, words: List<Word>, val duration: Double) {
    class Card(val words: List<Word>, val lines: List<Int>, val a: Double, val b: Double, val y: Float)
    private val k = min(st.w, if (st.h > st.w) st.h * 9 / 16 else st.h) / 1080f
    private val capFace = Typeface.createFromAsset(ctx.assets, "fonts/Montserrat-ExtraBold.ttf"); private val headFace = Typeface.createFromAsset(ctx.assets, "fonts/Anton-Regular.ttf")
    private fun paint(f: Typeface, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = f; textSize = size; textAlign = Paint.Align.LEFT; strokeJoin = Paint.Join.ROUND }
    private val cap = paint(capFace, st.captionSize * k); private val gap = cap.measureText(" ") * 1.6f; private val safe = st.w * .86f
    private val logo: Bitmap? = st.logo?.let { BitmapFactory.decodeFile(it) }
    val logoBox: RectF? = logo?.let { b ->
        var lw = st.w * st.logoSize / 100; var lh = lw * b.height / b.width; if (lh > st.h * .3f) { lw *= st.h * .3f / lh; lh = st.h * .3f }
        val m = st.w * .04f; val (v, hz) = if (st.logoPos == "center") listOf("center", "center") else st.logoPos.split("-")
        val x = when (hz) { "left" -> m; "right" -> st.w - lw - m; else -> (st.w - lw) / 2 }; val y = when (v) { "top" -> m * 1.6f; "bottom" -> st.h - lh - m * 1.6f; else -> (st.h - lh) / 2 }
        RectF(x, y, x + lw, y + lh)
    }
    private val head: Paint; private val headRows: List<String>; private var headTop = st.h * .09f; private val headLine: Float
    val cards: List<Card>
    val captionZone: RectF

    init {
        val ws = headline.split(" ").filter { it.isNotEmpty() }; var size = 100f * k; var rows: List<String>
        while (true) { val p = paint(headFace, size); rows = wrap(ws.map { it to p.measureText(it) }, p.measureText(" "), safe, 4).let { c -> var i = 0; c.map { n -> ws.subList(i, i + n).joinToString(" ").also { i += n } } }
            if (rows.size <= 2 || rows.size <= 3 && size < 80f * k || size < 45f * k) break; size *= .92f }
        head = paint(headFace, size); headRows = if (st.headline) rows else emptyList(); headLine = size * if (st.box) 1.32f else 1.16f
        val hw = headRows.maxOfOrNull { head.measureText(it) } ?: 0f; val hh = headLine * headRows.size
        logoBox?.let { b -> if (headRows.isNotEmpty() && (st.w + hw) / 2 + 20 * k > b.left && (st.w - hw) / 2 - 20 * k < b.right && headTop < b.bottom && headTop + hh > b.top) headTop = if (b.top < st.h / 2) b.bottom + st.h * .012f else b.top - hh - st.h * .012f }
        val headBottom = if (headRows.isEmpty()) 0f else headTop + hh
        // caption cards
        val ups = words.map { Word(if (st.upper) it.text.uppercase() else it.text, it.start, it.end) }; val g = ArrayList<List<Word>>(); var cur = ArrayList<Word>()
        fun lines(l: List<Word>) = wrap(l.map { it.text to cap.measureText(it.text) }, gap, safe / 1.08f, 3)
        for ((i, w) in ups.withIndex()) {
            if (cur.isNotEmpty() && lines(cur + w).size > 2) { g += cur; cur = ArrayList() }
            cur += w; val nx = ups.getOrNull(i + 1)
            if (nx == null || cur.size >= 6 || w.text.last() in ".?!" || nx.start - w.end > .6 || cur.size >= 4 && w.text.last() == ',') { g += cur; cur = ArrayList() }
        }
        val lh = cap.textSize * 1.22f
        cards = if (!st.captions) emptyList() else g.mapIndexed { i, c ->
            val ls = lines(c); val ch = lh * ls.size; var y = min(st.h * st.captionPos / 100, st.h * .9f - ch / 2)
            logoBox?.let { b -> if (b.top < y + ch / 2 + 20 * k && b.bottom > y - ch / 2 - 20 * k) y = if (b.top > st.h * .35f) b.top - ch / 2 - st.h * .015f else b.bottom + ch / 2 + st.h * .015f }
            if (y - ch / 2 < headBottom) y = headBottom + ch / 2 + st.h * .02f
            val nx = g.getOrNull(i + 1)?.first()?.start ?: duration; var e = min(c.last().end + .35, nx); if (nx - e < .12) e = nx
            Card(c, ls, c.first().start, min(duration, max(e, c.first().start + .1)), y - ch / 2)
        }
        captionZone = if (cards.isEmpty()) RectF() else RectF(st.w * .07f, cards.minOf { it.y }, st.w * .93f, cards.maxOf { it.y + lh * it.lines.size })
    }

    /** Balanced lines that fit; returns how many words go on each line. */
    private fun wrap(w: List<Pair<String, Float>>, sp: Float, maxW: Float, per: Int): List<Int> {
        if (w.isEmpty()) return emptyList()
        for (n in max(1, (w.size + per - 1) / per)..w.size) {
            var best: List<Int>? = null; var bw = Float.MAX_VALUE
            fun go(i: Int, left: Int, acc: List<Int>, m: Float) {
                if (left == 1) { val x = max(m, w.subList(i, w.size).sumOf { it.second.toDouble() }.toFloat() + sp * (w.size - i - 1)); if (x < bw) { bw = x; best = acc + (w.size - i) }; return }
                var x = 0f; for (j in i until w.size - left + 1) { x += w[j].second + if (j > i) sp else 0f; go(j + 1, left - 1, acc + (j - i + 1), max(m, x)) }
            }
            go(0, n, emptyList(), 0f); if (bw <= maxW || n == w.size) return best!!
        }
        return listOf(w.size)
    }

    /** A number that changes only when the picture of the text changes, so frames in between cost nothing. */
    fun key(t: Double): Int { val c = cards.indexOfFirst { t >= it.a && t < it.b }; val w = if (c < 0) 0 else cards[c].words.indexOfLast { it.start <= t }.coerceAtLeast(0); return (c + 1) * 1000 + w * 2 + if (logoOn(t)) 1 else 0 }
    fun logoOn(t: Double) = logo != null && t >= st.logoStart && (st.logoEnd == null || t < st.logoEnd)

    private fun text(c: Canvas, s: String, x: Float, y: Float, p: Paint, fill: Int, stroke: Float) {
        if (stroke > 0) { p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 2; p.color = Color.BLACK; c.drawText(s, x, y, p) }
        p.style = Paint.Style.FILL; p.color = fill; c.drawText(s, x, y, p)
    }

    fun draw(b: Bitmap, t: Double) {
        val c = Canvas(b); c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR); val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFE600") }
        headRows.forEachIndexed { i, r ->
            val w = head.measureText(r); val x = (st.w - w) / 2; val mid = headTop + headLine * (i + .5f); val base = mid - (head.ascent() + head.descent()) / 2
            if (st.box) c.drawRoundRect(x - 26 * k, mid - headLine / 2, x + w + 26 * k, mid + headLine / 2 + 1, 12 * k, 12 * k, bar)
            text(c, r, x, base, head, if (st.box) Color.parseColor("#111111") else Color.WHITE, if (st.box) 0f else 7 * k)
        }
        cards.firstOrNull { t >= it.a && t < it.b }?.let { cd ->
            val on = cd.words.indexOfLast { it.start <= t }.coerceAtLeast(0); var i = 0; val lh = cap.textSize * 1.22f
            cd.lines.forEachIndexed { li, n ->
                val row = cd.words.subList(i, i + n); var x = (st.w - row.sumOf { cap.measureText(it.text).toDouble() }.toFloat() - gap * (n - 1)) / 2; val base = cd.y + lh * (li + .5f) - (cap.ascent() + cap.descent()) / 2
                row.forEachIndexed { q, w -> val ww = cap.measureText(w.text); val hot = i + q == on
                    if (hot) { c.save(); c.scale(1.07f, 1.07f, x + ww / 2, base - cap.textSize * .35f) }
                    text(c, w.text, x, base, cap, if (hot) st.highlight else Color.WHITE, 7 * k); if (hot) c.restore(); x += ww + gap }
                i += n
            }
        }
        if (logoOn(t)) c.drawBitmap(logo!!, null, logoBox!!, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
}
