package com.whopclips.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.android.gms.tasks.Tasks
import com.google.common.collect.ImmutableList
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.whopclips.app.core.Facts
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class Source(val duration: Double, val width: Int, val height: Int, val hasAudio: Boolean)

@UnstableApi
object Video {
    fun probe(ctx: Context, uri: Uri): Source = MediaMetadataRetriever().let { m ->
        try {
            m.setDataSource(ctx, uri); fun n(k: Int) = m.extractMetadata(k)?.toDoubleOrNull() ?: 0.0
            var w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); var h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(); if (n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt() % 180 != 0) { val t = w; w = h; h = t }
            if (w == 0 || h == 0) throw Problem("This file has no video picture the phone can read.")
            Source(n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000, w, h, m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null)
        } catch (e: Problem) { throw e } catch (e: Exception) { throw Problem("This phone cannot open that video. Try an MP4 file.") } finally { m.release() }
    }

    /** Where the crop should look over time (0 = left edge, 1 = right edge), or null when no face leads the shot. */
    fun faces(ctx: Context, uri: Uri, s: Source, a: Double, b: Double, share: Double, stop: () -> Boolean): List<Pair<Double, Double>>? {
        val det = FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(.06f).build()); val m = MediaMetadataRetriever(); m.setDataSource(ctx, uri)
        val seen = ArrayList<Pair<Double, Double?>>(); var last: Double? = null; var missed = 0
        try {
            var t = a + .3
            while (t < b) {
                if (stop()) throw Stopped()
                val f = m.getScaledFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 640, 640 * s.height / s.width)
                val fs = f?.let { runCatching { Tasks.await(det.process(InputImage.fromBitmap(it, 0)), 20, TimeUnit.SECONDS) }.getOrNull() } ?: emptyList()
                fun x(i: Int) = fs[i].boundingBox.exactCenterX() / f!!.width.toDouble()
                val big = fs.indices.maxByOrNull { fs[it].boundingBox.width() }; val near = last?.let { l -> fs.indices.minByOrNull { abs(x(it) - l) }?.takeIf { i -> abs(x(i) - l) < share * .6 } }
                val pick = near ?: if (last == null || missed >= 1) big else null
                if (pick == null) { missed++; seen += (t - a) to null } else { missed = 0; last = x(pick); seen += (t - a) to last }
                t += 1.0
            }
        } finally { m.release(); det.close() }
        val ok = seen.filter { it.second != null }; if (ok.size < seen.size * .4 || ok.isEmpty()) return null
        // hold still, glide for small moves, cut for big ones
        var cam = ok.take(3).map { it.second!! }.sorted()[minOf(ok.size, 3) / 2]; val path = arrayListOf(0.0 to cam)
        for ((t, x) in ok) { val d = abs(x!! - cam); if (d > share * .6) { path += (t - .5).coerceAtLeast(path.last().first) to cam; path += (t - .499).coerceAtLeast(path.last().first) to x; cam = x } else if (d > share * .16) { path += (t - .5).coerceAtLeast(path.last().first) to cam; path += (t + .3) to x; cam = x } }
        return path
    }

    /** Tall window that slides over a wide picture. */
    private class Follow(private val target: Double, private val path: List<Pair<Double, Double>>) : MatrixTransformation {
        private var share = 1.0
        override fun configure(w: Int, h: Int): Size { share = (h * target / w).coerceAtMost(1.0); return Size((w * share).toInt() / 2 * 2, h) }
        override fun getMatrix(us: Long): Matrix {
            val t = us / 1e6; val i = path.indexOfLast { it.first <= t }.coerceAtLeast(0); val p = path[i]; val q = path.getOrNull(i + 1)
            val x = if (q == null || q.first <= p.first) p.second else p.second + (q.second - p.second) * ((t - p.first) / (q.first - p.first)).coerceIn(0.0, 1.0)
            return Matrix().apply { postTranslate((-(x.coerceIn(share / 2, 1 - share / 2) * 2 - 1)).toFloat(), 0f); postScale((1 / share).toFloat(), 1f) }
        }
    }

    private class Text(private val look: Look, w: Int, h: Int) : BitmapOverlay() {
        private val two = Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }; private var on = 0; private var last = -1
        override fun getBitmap(us: Long): Bitmap { val t = us / 1e6; val k = look.key(t); if (k != last) { last = k; on = 1 - on; look.draw(two[on], t) }; return two[on] }
    }

    fun make(ctx: Context, uri: Uri, s: Source, a: Double, b: Double, st: Style, look: Look, path: List<Pair<Double, Double>>?, out: File, stop: () -> Boolean, progress: (Double) -> Unit) {
        val target = st.w.toDouble() / st.h; val wide = s.width.toDouble() / s.height > target * 1.03
        val fx = ArrayList<Effect>(); if (wide && path != null) fx += Follow(target, path)
        fx += Presentation.createForWidthAndHeight(st.w, st.h, Presentation.LAYOUT_SCALE_TO_FIT); fx += OverlayEffect(ImmutableList.of<TextureOverlay>(Text(look, st.w, st.h)))
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs((a * 1000).toLong()).setEndPositionMs((b * 1000).toLong()).build()).build()
        val comp = Composition.Builder(EditedMediaItemSequence(EditedMediaItem.Builder(item).setEffects(Effects(ImmutableList.of(), fx)).build())).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
        val th = HandlerThread("export").apply { start() }; val h = Handler(th.looper); val done = CountDownLatch(1); var err: Exception? = null; lateinit var tr: Transformer; val pr = ProgressHolder(); var at = 0
        h.post {
            runCatching {
                tr = Transformer.Builder(ctx).setLooper(th.looper).setPortraitEncodingEnabled(true).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(9_000_000).build()).setEnableFallback(true).build())
                    .addListener(object : Transformer.Listener { override fun onCompleted(c: Composition, r: ExportResult) = done.countDown(); override fun onError(c: Composition, r: ExportResult, e: ExportException) { err = e; done.countDown() } }).build()
                tr.start(comp, out.path)
            }.onFailure { err = Exception(it); done.countDown() }
        }
        try {
            while (!done.await(500, TimeUnit.MILLISECONDS)) {
                if (stop()) { val c = CountDownLatch(1); h.post { runCatching { tr.cancel() }; c.countDown() }; c.await(5, TimeUnit.SECONDS); out.delete(); throw Stopped() }
                h.post { runCatching { if (tr.getProgress(pr) == Transformer.PROGRESS_STATE_AVAILABLE) at = pr.progress } }; progress(at / 100.0)
            }
        } finally { th.quitSafely() }
        err?.let { out.delete(); throw it }
    }

    private fun close(c: Int, o: Int, tol: Int) = abs(Color.red(c) - Color.red(o)) < tol && abs(Color.green(c) - Color.green(o)) < tol && abs(Color.blue(c) - Color.blue(o)) < tol

    /** Opens the finished file and measures it. Returns the facts and any faults. */
    fun inspect(file: File, st: Style, look: Look, expect: Double, thumb: File): Pair<Facts, List<String>> {
        val bad = ArrayList<String>(); val ex = MediaExtractor(); var codec = ""; var w = 0; var h = 0; var sound = false; var va = 0L; var aa = 0L
        ex.setDataSource(file.path); for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); val mime = f.getString(MediaFormat.KEY_MIME)!!
            if (mime.startsWith("video/")) { codec = if (mime == "video/avc") "H.264" else mime.drop(6); w = f.getInteger(MediaFormat.KEY_WIDTH); h = f.getInteger(MediaFormat.KEY_HEIGHT); if (f.containsKey(MediaFormat.KEY_ROTATION) && f.getInteger(MediaFormat.KEY_ROTATION) % 180 != 0) { val t = w; w = h; h = t }; va = f.getLong(MediaFormat.KEY_DURATION) }
            else if (mime.startsWith("audio/")) { sound = true; aa = f.getLong(MediaFormat.KEY_DURATION) } }; ex.release()
        val m = MediaMetadataRetriever(); m.setDataSource(file.path); val d = (m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDouble() ?: 0.0) / 1000
        if (w != st.w || h != st.h) bad += "size is $w × $h instead of ${st.w} × ${st.h}"; if (!sound) bad += "sound is missing"; if (abs(d - expect) > .35) bad += "length is %.1f s instead of %.1f s".format(d, expect); if (sound && abs(va - aa) > 350_000) bad += "sound and picture have different lengths"
        fun frame(t: Double) = m.getFrameAtTime((t.coerceIn(0.0, d - .1) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)?.let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        var capHit = 0; var capTried = 0; var black = 0; val pick = look.cards.let { c -> if (c.isEmpty()) emptyList() else List(4) { c[(c.size - 1) * it / 3] } }
        for (c in pick) { val f = frame((c.a + c.b) / 2) ?: continue; capTried++; var n = 0; var tot = 0; val z = look.captionZone
            for (y in z.top.toInt() until z.bottom.toInt().coerceAtMost(f.height) step 4) for (x in z.left.toInt() until z.right.toInt() step 4) { tot++; if (close(f.getPixel(x, y), st.highlight, 60)) n++ }
            if (tot > 0 && n.toDouble() / tot > .002) capHit++ }
        for (q in listOf(.1, .5, .9)) frame(d * q)?.let { f -> var s = 0L; var n = 0; for (y in f.height / 3 until f.height * 2 / 3 step 40) for (x in 0 until f.width step 40) { val p = f.getPixel(x, y); s += Color.red(p) + Color.green(p) + Color.blue(p); n++ }; if (n > 0 && s / n < 12) black++; if (q == .5) thumb.outputStream().use { o -> Bitmap.createScaledBitmap(f, 360, 360 * f.height / f.width, true).compress(Bitmap.CompressFormat.JPEG, 84, o) } }
        if (black == 3) bad += "the picture is black"
        var logoOk: Boolean? = null; var logoWhy = ""
        look.logoBox?.let { box ->
            val s = st.logoStart; val e = minOf(d, st.logoEnd ?: d); if (e - s < .4) { logoOk = false; logoWhy = "The logo starts at $s s, but the clip is only %.1f s long".format(d) } else {
                val lw = box.width().toInt(); val lh = box.height().toInt(); val ref = Bitmap.createScaledBitmap(BitmapFactory.decodeFile(st.logo), lw, lh, true); var hit = 0; val ts = listOf(s + .3, s + (e - s) * .5, e - .4)
                for (t in ts) { val f = frame(t) ?: continue; var err = 0L; var n = 0
                    for (y in 0 until lh step 3) for (x in 0 until lw step 3) { val r = ref.getPixel(x, y); if (Color.alpha(r) < 230) continue; val g = f.getPixel((box.left + x).toInt().coerceIn(0, f.width - 1), (box.top + y).toInt().coerceIn(0, f.height - 1)); err += (abs(Color.red(r) - Color.red(g)) + abs(Color.green(r) - Color.green(g)) + abs(Color.blue(r) - Color.blue(g))) / 3; n++ }
                    if (n > 10 && err / n < 38) hit++ }
                logoOk = hit == ts.size; logoWhy = "Seen in $hit of ${ts.size} checked frames from ${com.whopclips.app.core.Rules.fmt(s)} s ${if (st.logoEnd == null) "to the end" else "to ${com.whopclips.app.core.Rules.fmt(e)} s"}" } }
        m.release(); val seen = capTried > 0 && capHit * 2 >= capTried
        if (st.captions && capTried > 0 && !seen) bad += "captions are not visible"; if (logoOk == false) bad += "logo check failed: $logoWhy"
        return Facts(d, w, h, codec, seen, logoOk, logoWhy, st.logo != null, st.captions) to bad
    }
}
