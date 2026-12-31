package com.whopclips.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs the real job on a real (emulated) phone: speech, moments, rules, video, checks, gallery. */
@RunWith(AndroidJUnit4::class)
class WholeWorkflowTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext
    private fun asset(n: String) = File(ctx.filesDir, n).also { f -> ins.context.assets.open(n).use { i -> f.outputStream().use { i.copyTo(it) } } }
    private fun wait(id: String, min: Int = 40): JSONObject { val end = System.currentTimeMillis() + min * 60_000L; var last = ""; while (System.currentTimeMillis() < end) { val p = Engine.get(id)!!; val s = p.optString("stage") + " " + (p.optDouble("progress") * 100).toInt(); if (s != last) { last = s; android.util.Log.i("WhopTest", s) }; if (p.getString("status") != "working") return p; Thread.sleep(1000) }; throw AssertionError("timed out") }
    private fun shot(n: String) { ins.uiAutomation.takeScreenshot()?.let { b -> File(ctx.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } } }

    private fun tap(x: Int, y: Int) { ins.uiAutomation.executeShellCommand("input tap $x $y").close() }

    @Test fun fromVideoToGallery() {
        Engine.start(ctx); ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(4000); shot("1-start")
        val id = Engine.create(Uri.fromFile(asset("sample.mp4"))); Engine.logo(id, Uri.fromFile(asset("logo.png")))
        Engine.readRules(id, "Clips must be between 12 and 45 seconds\nLogo top right from 0:03 until the end\nCaptions required\nUse #alexshow\nAt least 50% US audience\nDon't mention \"gambling\"")
        assertEquals(12.0, Engine.get(id)!!.getDouble("min"), .01); assertEquals(45.0, Engine.get(id)!!.getDouble("max"), .01)
        Engine.set(id, JSONObject().put("count", 10).put("max", 40)); Engine.go(id, 0); Thread.sleep(6000); shot("2-working")
        val p = wait(id); assertEquals(p.toString().take(1500), "done", p.getString("status")); val c = p.getJSONArray("clips").let { a -> List(a.length()) { a.getJSONObject(it) } }
        android.util.Log.i("WhopTest", "clips: " + c.joinToString { "${it.getDouble("start")}-${it.getDouble("end")} ${it.getDouble("score")} ${it.getString("headline")} ${it.getString("state")} ${it.optString("error")}" })
        c.forEach { k -> Engine.file(id, k.getInt("n"))?.copyTo(File(ctx.getExternalFilesDir(null), "clip${k.getInt("n")}.mp4"), true) }
        assertTrue("found ${c.size}", c.size in 1..3); for (k in c) {
            assertEquals(k.toString().take(1500), "done", k.getString("state")); assertTrue(k.getDouble("length") in 12.0..40.1)
            val st = k.getJSONArray("checks").let { a -> List(a.length()) { a.getJSONObject(it) } }.associate { it.getString("label") to it.getString("status") }
            assertEquals(mapOf("Minimum duration" to "passed", "Maximum duration" to "passed", "Logo" to "passed", "Captions" to "passed", "Hashtags" to "passed", "Audience" to "manual", "Banned words" to "passed"), st)
        }
        assertTrue(p.getString("note").contains("asked for 10")); assertEquals(c.size, Engine.save(id, emptyList()))
        if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, MediaStore.Video.Media.RELATIVE_PATH + " LIKE '%Whop Clips%'", null, null)!!.use { assertTrue(it.count >= c.size) }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3000); tap(540, 1280); Thread.sleep(2500); shot("3-finished"); tap(540, 1500); Thread.sleep(2500); shot("4-clip")
        // a stop in the middle keeps what was done, and continuing finishes the rest
        Engine.remake(id, listOf(1)); Thread.sleep(3000); Engine.stop(id); assertEquals("stopped", wait(id).getString("status")); Engine.go(id, 0); assertEquals("done", wait(id).getString("status"))
    }
}
