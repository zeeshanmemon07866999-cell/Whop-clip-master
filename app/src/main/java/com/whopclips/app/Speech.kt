package com.whopclips.app

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.whopclips.app.core.Sound
import com.whopclips.app.core.Transcript
import com.whopclips.app.core.Word
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class Stopped : Exception()

/** Reads the whole sound track once: speech to words, plus loudness and laughter-like pulsing. Saves as it goes so a stop never loses finished parts. */
class Speech(private val ctx: Context, private val uri: Uri, private val save: File, private val stop: () -> Boolean, private val progress: (Double) -> Unit) {
    private val words = ArrayList<Word>(); private val loud = ArrayList<Double>(); private val pulse = ArrayList<Double>(); private val clip = ArrayList<Double>()
    private val sr = 16000

    fun run(durationSec: Double): Pair<List<Word>, Sound> {
        var from = 0.0
        if (save.exists()) runCatching {
            val j = JSONObject(save.readText()); val w = j.getJSONArray("w")
            for (i in 0 until w.length()) w.getJSONArray(i).let { words += Word(it.getString(0), it.getDouble(1), it.getDouble(2)) }
            fun rd(k: String, l: ArrayList<Double>) = j.getJSONArray(k).let { for (i in 0 until it.length()) l += it.getDouble(i) }
            rd("l", loud); rd("p", pulse); rd("c", clip); from = j.getDouble("t")
            if (j.optBoolean("done")) return words to sound()
        }.onFailure { words.clear(); loud.clear(); pulse.clear(); clip.clear(); from = 0.0 }
        listen(from, durationSec); write(durationSec, true)
        return words to sound()
    }

    private fun sound() = Sound(loud.toDoubleArray(), pulse.toDoubleArray(), clip.toDoubleArray())

    private fun write(t: Double, done: Boolean) {
        fun arr(l: List<Double>) = JSONArray().also { a -> l.forEach { a.put(Math.round(it * 1000) / 1000.0) } }
        val w = JSONArray(); words.forEach { w.put(JSONArray().put(it.text).put(it.start).put(it.end)) }
        val tmp = File(save.path + ".tmp"); tmp.writeText(JSONObject().put("w", w).put("l", arr(loud)).put("p", arr(pulse)).put("c", arr(clip)).put("t", t).put("done", done).toString()); tmp.renameTo(save)
    }

    private fun listen(from: Double, total: Double) {
        val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
        val vad = Vad(ctx.assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = "vad.onnx", minSilenceDuration = .35f, minSpeechDuration = .2f, maxSpeechDuration = 20f), sampleRate = sr, numThreads = 1))
        val rec = OfflineRecognizer(ctx.assets, OfflineRecognizerConfig(modelConfig = OfflineModelConfig(nemo = OfflineNemoEncDecCtcModelConfig(model = "model.onnx"), tokens = "tokens.txt", numThreads = threads)))
        // the last 40 seconds of sound, so each piece can start a little before the voice does
        val ring = FloatArray(sr * 40); var fed = 0L; var saved = from
        val block = FloatArray(512); var bn = 0; val half = FloatArray(sr / 2); var hn = 0; var before = FloatArray(0)
        fun measure() {
            var e = 0.0; var c = 0; for (x in half) { e += x * x; if (abs(x) > .985f) c++ }
            loud += 10 * log10(e / half.size + 1e-9); clip += c.toDouble() / half.size
            val wide = before + half; val env = DoubleArray(wide.size / 160) { k -> var s = 0.0; for (q in 0 until 160) s += abs(wide[k * 160 + q]); s / 160 }; val m = env.average()
            var band = 0.0; var all = 1e-9; val n = env.size
            for (k in 1..n / 2) { val f = k * 100.0 / n; if (f <= .5) continue; var re = 0.0; var im = 0.0
                for (q in 0 until n) { val v = (env[q] - m) * (.5 - .5 * cos(2 * Math.PI * q / (n - 1))); re += v * cos(2 * Math.PI * k * q / n); im -= v * sin(2 * Math.PI * k * q / n) }
                val p = re * re + im * im; all += p; if (f > 3.5 && f < 7) band += p }
            pulse += band / all; before = half.copyOfRange(sr / 4, sr / 2)
        }
        fun drain() {
            while (!vad.empty()) {
                if (stop()) throw Stopped()
                val g = vad.front(); vad.pop(); val start = g.start.toLong(); val len = g.samples.size
                val a = max(max(0L, start - 4800), fed - ring.size); val b = min(fed, start + len + 3200)
                val x = FloatArray((b - a).toInt()) { ring[((a + it) % ring.size).toInt()] }
                val s = rec.createStream(); s.acceptWaveform(x, sr); rec.decode(s); val r = rec.getResult(s); s.release()
                words += Transcript.words(r.tokens, r.timestamps, from + a / sr.toDouble(), from + (start + len) / sr.toDouble(), len >= 19 * sr)
                val at = from + (start + len) / sr.toDouble()
                if (at - saved > 60) {                                       // safe point: everything before `at` is finished
                    val keep = kotlin.math.ceil(at * 2).toInt(); val l = loud.size
                    if (keep <= l) { saved = at; val cut = listOf(loud, pulse, clip).map { z -> z.subList(keep, l).toList().also { z.subList(keep, l).clear() } }; write(keep / 2.0, false); loud += cut[0]; pulse += cut[1]; clip += cut[2] }
                }
            }
        }
        try {
            decode(from) { v ->
                ring[(fed % ring.size).toInt()] = v; fed++
                block[bn++] = v; half[hn++] = v
                if (hn == half.size) { measure(); hn = 0 }
                if (bn == block.size) { vad.acceptWaveform(block.copyOf()); bn = 0; drain(); if (fed % (sr * 4L) < 512) { if (stop()) throw Stopped(); progress(((from + fed / sr.toDouble()) / total).coerceIn(0.0, 1.0)) } }
            }
            vad.flush(); drain()
        } finally { vad.release(); rec.release() }
    }

    /** Decodes to 16 kHz mono, one sample at a time, never holding more than one buffer in memory. */
    private fun decode(from: Double, out: (Float) -> Unit) {
        val ex = MediaExtractor(); ex.setDataSource(ctx, uri, null)
        val tr = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: throw Problem("This video has no sound. The phone version finds moments by listening, so it needs speech.")
        ex.selectTrack(tr); val f = ex.getTrackFormat(tr); if (from > 0) ex.seekTo((from * 1e6).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!); dec.configure(f, null, null, 0); dec.start()
        var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
        val info = MediaCodec.BufferInfo(); var eof = false
        var acc = 0.0; var cnt = 0; var produced = 0L; var consumed = 0L                      // simple averaging resampler
        fun push(v: Float) { acc += v; cnt++; consumed++; while (consumed * sr >= (produced + 1) * rate) { out((acc / max(1, cnt)).toFloat()); produced++; if (rate >= sr) { acc = 0.0; cnt = 0 } else { acc = v.toDouble(); cnt = 1 } } }
        try {
            while (true) {
                if (!eof) { val i = dec.dequeueInputBuffer(10000); if (i >= 0) { val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0); if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); eof = true } else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() } } }
                val o = dec.dequeueOutputBuffer(info, 10000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) dec.outputFormat.let { rate = it.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = it.getInteger(MediaFormat.KEY_CHANNEL_COUNT); float = it.containsKey(MediaFormat.KEY_PCM_ENCODING) && it.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }
                if (o < 0) continue
                if (info.size > 0) {
                    val b = dec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size)
                    val t = info.presentationTimeUs / 1e6 - from; val frames = info.size / (if (float) 4 else 2) / ch
                    val here = consumed / rate.toDouble()
                    if (t - here > .06) repeat(((t - here) * rate).toInt()) { push(0f) }                  // a hole in the track: keep words in time with the picture
                    val skip = if (here - t > .06) ((here - t) * rate).toInt() else 0
                    for (k in 0 until frames) { var s = 0f; for (c in 0 until ch) s += if (float) b.float else b.short / 32768f; if (k >= skip) push(s / ch) }
                }
                dec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally { runCatching { dec.stop() }; dec.release(); ex.release() }
    }
}

/** A problem worth showing to the user as it is. */
class Problem(m: String) : Exception(m)
