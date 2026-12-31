package com.whopclips.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.whopclips.app.core.Moment
import com.whopclips.app.core.Moments
import com.whopclips.app.core.PostText
import com.whopclips.app.core.Rule
import com.whopclips.app.core.Rules
import com.whopclips.app.core.Word
import com.whopclips.app.core.Writer
import com.whopclips.app.core.sentences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.LinkedBlockingQueue

private const val LIMIT = 3L * 1024 * 1024 * 1024

/** Projects are JSON files. One job runs at a time; every finished step is on disk, so work continues after a stop. */
@OptIn(UnstableApi::class)
object Engine {
    private lateinit var ctx: Context
    private lateinit var dir: File
    private val lock = Any()
    private val all = LinkedHashMap<String, JSONObject>()
    private val queue = LinkedBlockingQueue<Pair<String, () -> Unit>>()
    @Volatile private var stopping = false
    @Volatile var active: String? = null; private set
    @Volatile var note = "Working"; private set

    fun start(c: Context) {
        synchronized(lock) {
            if (::ctx.isInitialized) return
            ctx = c.applicationContext; dir = File(ctx.filesDir, "projects").apply { mkdirs() }
            dir.listFiles()?.filter { it.isDirectory }?.mapNotNull { f -> runCatching { JSONObject(File(f, "project.json").readText()) }.getOrNull() }?.sortedBy { it.optLong("made") }?.forEach { p ->
                if (p.optString("status") == "working") { p.put("status", "stopped").put("message", "Stopped before it finished. Finished parts are saved."); clips(p).forEach { if (it.optString("state") in listOf("making", "waiting")) it.put("state", "waiting") } }
                all[p.getString("id")] = p
            }
        }
        Thread({ while (true) queue.take().let { (id, job) -> run(id, job) } }, "clips").start()
    }

    fun folder(id: String) = File(dir, id).apply { mkdirs() }
    fun get(id: String) = synchronized(lock) { all[id] }
    private fun clips(p: JSONObject) = p.optJSONArray("clips")?.let { a -> List(a.length()) { a.getJSONObject(it) } } ?: emptyList()
    private fun edit(id: String, f: (JSONObject) -> Unit) = synchronized(lock) { all[id]?.let { p -> f(p); val t = File(folder(id), "project.tmp"); t.writeText(p.toString()); t.renameTo(File(folder(id), "project.json")) } }

    fun state(): String = synchronized(lock) { JSONObject().put("active", active ?: "").put("projects", JSONArray(all.values.reversed())).put("modes", JSONObject(Moments.MODES as Map<*, *>)).toString() }

    // ---------------------------------------------------------------- making and changing projects
    fun create(uri: Uri): String {
        var name = "Video"; var size = 0L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { q -> if (q.moveToFirst()) { q.getColumnIndex(OpenableColumns.DISPLAY_NAME).let { if (it >= 0) name = q.getString(it) ?: name }; q.getColumnIndex(OpenableColumns.SIZE).let { if (it >= 0) size = q.getLong(it) } } }
        if (uri.scheme == "file") File(uri.path!!).let { name = it.name; size = it.length() }
        if (size > LIMIT) throw Problem("This video is %.2f GB. The largest you can import is 3 GB.".format(size / 1024.0 / 1024 / 1024))
        val s = Video.probe(ctx, uri); if (s.duration < 10) throw Problem("This video is too short to cut clips from."); if (!s.hasAudio) throw Problem("This video has no sound. The phone version finds moments by listening, so it needs speech.")
        val id = java.lang.Long.toString(System.currentTimeMillis(), 36)
        val p = JSONObject().put("id", id).put("made", System.currentTimeMillis()).put("name", name.substringBeforeLast(".")).put("uri", uri.toString()).put("size", size).put("duration", s.duration).put("width", s.width).put("height", s.height)
            .put("status", "new").put("rulesText", "").put("rules", JSONArray()).put("count", 10).put("mode", "best").put("min", 20).put("max", 60).put("bar", 42).put("clips", JSONArray())
            .put("captions", true).put("capSize", 84).put("capPos", 68).put("color", "#FFE600").put("upper", true).put("headline", true).put("box", false).put("framing", "auto").put("logo", "").put("logoPos", "top-right").put("logoSize", 18).put("logoStart", 0).put("logoEnd", JSONObject.NULL)
        synchronized(lock) { all[id] = p }; edit(id) {}
        runCatching { val m = android.media.MediaMetadataRetriever(); m.setDataSource(ctx, uri); m.getScaledFrameAtTime((s.duration * .2e6).toLong(), android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480 * s.height / s.width)?.let { b -> File(folder(id), "source.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) } }; m.release() }
        return id
    }

    private val open = setOf("name", "rulesText", "count", "mode", "min", "max", "bar", "captions", "capSize", "capPos", "color", "upper", "headline", "box", "framing", "logoPos", "logoSize", "logoStart", "logoEnd")
    fun set(id: String, change: JSONObject) = edit(id) { p -> change.keys().forEach { if (it in open) p.put(it, change.get(it)) } }
    fun logo(id: String, uri: Uri) {
        val b = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw Problem("That picture could not be opened. Use a PNG, JPG or WEBP file.")
        val k = minOf(1f, 1200f / maxOf(b.width, b.height)); val f = File(folder(id), "logo${System.currentTimeMillis()}.png"); folder(id).listFiles()?.filter { it.name.startsWith("logo") }?.forEach { it.delete() }
        f.outputStream().use { o -> android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) }
        edit(id) { it.put("logo", f.name) }
    }
    fun readRules(id: String, text: String) = edit(id) { p -> p.put("rulesText", text).put("rules", JSONArray().also { a -> Rules.understand(text).forEach { a.put(json(it)) } }); lengths(p) }

    /** Campaign limits on clip length, as (shortest, longest). */
    private fun limits(p: JSONObject): Pair<Double?, Double?> { val on = rules(p).filter { it.on && it.kind in listOf("mandatory", "prohibited") && it.question.isEmpty() }; return on.filter { it.type == "min_duration" }.maxOfOrNull { it.num!! } to on.filter { it.type == "max_duration" }.minOfOrNull { it.num!! } }
    /** Fill in the campaign's lengths once. The user can still change them inside those limits. */
    private fun lengths(p: JSONObject) { val (lo, hi) = limits(p); lo?.let { p.put("min", it) }; hi?.let { p.put("max", it) }; if (p.getDouble("min") >= p.getDouble("max")) { if (hi != null && lo == null) p.put("min", Math.floor(hi / 2)) else if (hi == null) p.put("max", p.getDouble("min") + 30) } }
    fun rule(id: String, i: Int, change: JSONObject) = edit(id) { p -> p.getJSONArray("rules").getJSONObject(i).let { r -> change.keys().forEach { k -> r.put(k, change.get(k)) } }; lengths(p) }
    fun remove(id: String) { if (active == id) stop(id); synchronized(lock) { all.remove(id) }; File(dir, id).deleteRecursively() }

    private fun json(r: Rule) = JSONObject().put("type", r.type).put("label", r.label).put("text", r.text).put("kind", r.kind).put("num", r.num ?: JSONObject.NULL).put("list", JSONArray(r.list)).put("position", r.position ?: "").put("start", r.start ?: JSONObject.NULL).put("end", r.end ?: JSONObject.NULL).put("hasTime", r.hasTime).put("question", r.question).put("check", r.check).put("on", r.on)
    private fun JSONObject.num(k: String) = if (isNull(k)) null else getDouble(k)
    private fun strings(a: JSONArray?) = a?.let { x -> List(x.length()) { x.getString(it) } } ?: emptyList()
    private fun rules(p: JSONObject) = p.getJSONArray("rules").let { a -> List(a.length()) { a.getJSONObject(it) } }.map { r -> Rule(r.getString("type"), r.getString("label"), r.getString("text"), r.getString("kind"), r.num("num"), strings(r.optJSONArray("list")), r.optString("position").ifEmpty { null }, r.num("start"), r.num("end"), r.optBoolean("hasTime"), r.optString("question"), r.optString("check"), r.optBoolean("on", true)) }

    /** Project choices with the campaign's requirements on top. */
    private class Plan(val lo: Double, val hi: Double, val st: Style)
    private fun plan(p: JSONObject): Plan {
        val on = rules(p).filter { it.on && it.kind in listOf("mandatory", "prohibited") && it.question.isEmpty() }; fun t(k: String) = on.filter { it.type == k }
        val (rl, rh) = limits(p); var lo = maxOf(p.getDouble("min"), rl ?: 0.0); var hi = minOf(p.getDouble("max"), rh ?: 1e9)
        if (lo >= hi) { if (rh != null && rl == null) lo = hi / 2 else hi = minOf(rh ?: 1e9, lo + 30) }
        var w = 1080; var h = 1920; t("aspect").firstOrNull()?.list?.firstOrNull()?.let { a -> when (a) { "16:9" -> { w = 1920; h = 1080 }; "1:1" -> h = 1080; "4:5" -> h = 1350 } }
        var pos = p.getString("logoPos"); var s = p.getDouble("logoStart"); var e = p.num("logoEnd")
        t("logo").forEach { r -> r.position?.let { pos = it }; if (r.hasTime) { s = r.start ?: 0.0; e = r.end }; r.num?.let { m -> e?.let { x -> if (x - s < m) e = s + m } } }
        val lg = p.optString("logo").ifEmpty { null }?.let { File(folder(p.getString("id")), it) }?.takeIf { it.exists() }?.path
        return Plan(lo, hi, Style(w, h, if (t("no_captions").isNotEmpty()) false else p.getBoolean("captions") || t("captions").isNotEmpty(), p.getDouble("capSize").toFloat(), p.getDouble("capPos").toFloat(), Color.parseColor(p.getString("color")), p.getBoolean("upper"), p.getBoolean("headline") || t("headline").isNotEmpty(), p.getBoolean("box"), lg, pos, p.getDouble("logoSize").toFloat(), s, e))
    }

    // ---------------------------------------------------------------- jobs
    private fun add(id: String, job: () -> Unit) {
        val p = get(id) ?: return; if (p.optString("status") == "working") return
        edit(id) { it.put("status", "working").put("error", "").put("message", "").put("stage", "Waiting").put("progress", 0) }
        queue.put(id to job); val i = Intent(ctx, WorkService::class.java); if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
    }

    private fun run(id: String, job: () -> Unit) {
        if (get(id) == null) return
        active = id; stopping = false
        try { job(); edit(id) { it.put("status", "done").put("stage", "").put("progress", 1) } }
        catch (e: Stopped) { edit(id) { p -> p.put("status", "stopped").put("stage", "").put("message", "Stopped. Finished parts are saved."); clips(p).forEach { if (it.optString("state") == "making") it.put("state", "waiting") } } }
        catch (e: Throwable) { android.util.Log.e("WhopClips", "job failed", e); edit(id) { it.put("status", "error").put("stage", "").put("error", explain(e)) } }
        finally { active = null }
    }
    private fun explain(e: Throwable): String = when (e) { is Problem -> e.message!!; is OutOfMemoryError -> "The phone ran out of memory. Close other apps and try again."; is SecurityException, is java.io.FileNotFoundException -> "The video is no longer where it was. Import it again."; else -> (e.message ?: e.javaClass.simpleName).take(300) + (e.cause?.message?.let { " ($it)" } ?: "").take(200) }
    fun stop(id: String) { if (active == id) stopping = true else { queue.removeIf { it.first == id }; edit(id) { it.put("status", "stopped").put("stage", "") } } }
    fun idle() = active == null && queue.isEmpty()
    private var told = 0L
    private fun tell(id: String, stage: String, f: Double) { val now = System.currentTimeMillis(); if (now - told < 700 && f < 1 && get(id)?.optString("stage") == stage) return; told = now; note = "$stage ${(f * 100).toInt()}%"; synchronized(lock) { get(id)?.put("stage", stage)?.put("progress", f) } }

    fun go(id: String, more: Int = 0) = add(id) {
        val p = get(id)!!; val uri = Uri.parse(p.getString("uri")); val total = p.getDouble("duration"); if (dir.usableSpace < 600L * 1024 * 1024) throw Problem("There is too little free space. Free at least 1 GB and continue.")
        val pend = clips(p).filter { it.optString("state") in listOf("waiting", "failed") }
        if (more == 0 && pend.isNotEmpty()) { make(id, pend.map { it.getInt("n") }); return@add }
        val (words, sound) = Speech(ctx, uri, File(folder(id), "speech.json"), { stopping }) { tell(id, "Listening to the video", it) }.run(total)
        if (words.size < 25) throw Problem("Almost no English speech was found in this video, so there is nothing to choose clips from.")
        tell(id, "Choosing the best moments", .5)
        val s = sentences(words); val m = Moments(s, sound, total); val pl = plan(p); val rs = rules(p); val kept = clips(p); val want = if (more > 0) more else (p.getInt("count") - kept.size).coerceAtLeast(0)
        val (pick, sk) = m.select(m.find(pl.lo, pl.hi, p.getString("mode")), want, p.getDouble("bar"), kept.map { Moment(it.getInt("first"), it.getInt("last"), it.getDouble("start"), it.getDouble("end"), 0.0, "", emptyMap(), "", "") })
        val used = kept.map { it.getString("headline") }.toMutableSet(); var n = kept.maxOfOrNull { it.getInt("n") } ?: 0; val fresh = ArrayList<Int>()
        edit(id) { q -> val a = q.getJSONArray("clips")
            for (x in pick) { val t = Writer.write(x, s, rs, used); n++; fresh += n
                a.put(JSONObject().put("n", n).put("first", x.first).put("last", x.last).put("start", x.start).put("end", x.end).put("score", x.score).put("category", x.category).put("parts", JSONObject(x.parts)).put("reason", x.reason).put("text", x.text).put("headline", t.headline).put("headlines", JSONArray(t.headlines)).put("title", t.title).put("description", t.description).put("hashtags", JSONArray(t.hashtags)).put("state", "waiting")) }
            q.put("analysed", true).put("note", if (pick.size >= want) "" else "You asked for $want, but ${if (pick.isEmpty()) "no" else "only ${pick.size}"} ${if (more > 0) "more " else ""}moment${if (pick.size == 1) " is" else "s are"} strong enough" + (if (sk.weak > 0) ". ${sk.weak} others scored below your quality bar" else "") + ". Lower the quality bar or change the clip length to get more.") }
        make(id, fresh)
    }

    fun remake(id: String, which: List<Int>) = add(id) { make(id, which) }

    private fun make(id: String, which: List<Int>) {
        edit(id) { p -> clips(p).filter { it.getInt("n") in which }.forEach { it.put("state", "waiting") } }
        val p = get(id)!!; val uri = Uri.parse(p.getString("uri")); val src = Source(p.getDouble("duration"), p.getInt("width"), p.getInt("height"), true); val pl = plan(p); val st = pl.st; val rs = rules(p); val (words, _) = Speech(ctx, uri, File(folder(id), "speech.json"), { stopping }) {}.run(src.duration)
        which.forEachIndexed { i, n ->
            if (stopping) throw Stopped(); val c = clips(get(id)!!).first { it.getInt("n") == n }; val stage = "Making clip ${i + 1} of ${which.size}"
            fun up(f: Double) { tell(id, stage, (i + f) / which.size) }
            up(0.0); edit(id) { c.put("state", "making").put("error", "") }
            val a = c.getDouble("start"); val b = c.getDouble("end"); val out = File(folder(id), "clip%03d.mp4".format(n)); val tmp = File(folder(id), "making.mp4"); val thumb = File(folder(id), "clip%03d.jpg".format(n))
            val inside = words.filter { (it.start + it.end) / 2 in a..b }.map { Word(it.text, (it.start - a).coerceAtLeast(0.0), (it.end - a).coerceAtMost(b - a)) }
            val ratio = st.w.toDouble() / st.h; val share = src.height * ratio / src.width
            try {
                val path = if (share >= .97 || p.getString("framing") == "whole") null else if (p.getString("framing") == "center") listOf(0.0 to .5) else Video.faces(ctx, uri, src, a, b, share) { stopping }
                up(.12); val look = Look(ctx, st, c.getString("headline"), inside, b - a); var fault: Exception? = null; var bad: List<String> = emptyList()
                for (turn in 0..1) { fault = null
                    try { Video.make(ctx, uri, src, a, b, st, look, path, tmp, { stopping }) { up(.12 + .8 * it) } } catch (e: Stopped) { throw e } catch (e: Exception) { fault = e; android.util.Log.e("WhopClips", "export", e); continue }
                    val (facts, faults) = Video.inspect(tmp, st, look, b - a, thumb); bad = faults
                    val post = PostText(c.getString("headline"), emptyList(), c.getString("title"), c.getString("description"), strings(c.getJSONArray("hashtags"))); val ch = Rules.check(rs, c.getString("text"), post, facts)
                    edit(id) { c.put("checks", JSONArray().also { j -> ch.forEach { x -> j.put(JSONObject().put("label", x.label).put("text", x.text).put("kind", x.kind).put("status", x.status).put("detail", x.detail)) } }).put("length", facts.duration) }
                    if (faults.isEmpty()) break }
                fault?.let { throw it }; if (bad.isNotEmpty()) throw Problem("This clip did not pass its check: " + bad.joinToString("; ") + ".")
                out.delete(); tmp.renameTo(out); edit(id) { c.put("state", "done").put("file", out.name).put("thumb", thumb.name).put("bytes", out.length()).put("version", System.currentTimeMillis()).put("saved", false).put("stale", false) }
            } catch (e: Stopped) { tmp.delete(); throw e } catch (e: Exception) { tmp.delete(); android.util.Log.e("WhopClips", "clip $n", e); edit(id) { c.put("state", "failed").put("error", explain(e)) } }
        }
    }

    fun clip(id: String, n: Int, change: JSONObject) = edit(id) { p -> clips(p).firstOrNull { it.getInt("n") == n }?.let { c -> change.keys().forEach { k -> if (k in setOf("headline", "title", "description")) { c.put(k, if (k == "headline") Writer.caps(change.getString(k)) else change.getString(k)); if (k == "headline") c.put("stale", true) } } } }
    fun drop(id: String, n: Int) = edit(id) { p -> p.put("clips", JSONArray(clips(p).filter { it.getInt("n") != n })); folder(id).listFiles()?.filter { it.name.startsWith("clip%03d.".format(n)) }?.forEach { it.delete() } }
    fun file(id: String, n: Int): File? = get(id)?.let { p -> clips(p).firstOrNull { it.getInt("n") == n }?.optString("file")?.ifEmpty { null }?.let { File(folder(id), it) }?.takeIf { it.exists() } }

    /** Copies finished clips to the phone's gallery, in Movies/Whop Clips. */
    fun save(id: String, which: List<Int>): Int {
        var k = 0; val p = get(id) ?: return 0
        for (c in clips(p).filter { it.getInt("n") in which || which.isEmpty() && it.optString("state") == "done" }) {
            val f = file(id, c.getInt("n")) ?: continue; val name = "%03d %s".format(c.getInt("n"), c.getString("headline").lowercase().replaceFirstChar { it.uppercase() }).replace(Regex("[^\\p{L}\\p{N} _-]"), "").take(60) + ".mp4"
            if (Build.VERSION.SDK_INT >= 29) {
                val r = ctx.contentResolver; val v = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Whop Clips"); put(MediaStore.Video.Media.IS_PENDING, 1) }
                val u = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: throw Problem("The gallery did not accept the clip."); r.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }; r.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } else { val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Whop Clips").apply { mkdirs() }; f.copyTo(File(d, name), true); android.media.MediaScannerConnection.scanFile(ctx, arrayOf(File(d, name).path), null, null) }
            edit(id) { c.put("saved", true) }; k++
        }
        return k
    }
}
