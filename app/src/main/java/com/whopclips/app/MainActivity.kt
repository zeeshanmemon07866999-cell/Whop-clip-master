package com.whopclips.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

private const val HOME = "https://app.local/"

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var logoFor = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Engine.start(this); web = WebView(this); web.setBackgroundColor(0xFF1D1E21.toInt())
        val box = FrameLayout(this).apply { addView(web) }; setContentView(box)
        ViewCompat.setOnApplyWindowInsetsListener(box) { v, i -> val s = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout()); v.setPadding(s.left, s.top, s.right, s.bottom); WindowInsetsCompat.CONSUMED }
        web.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false }
        // the page only ever loads from inside the app; nothing is fetched from the internet
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                val none = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0))); val u = r.url; if (u.host != "app.local") return none; val path = u.path!!.trimStart('/').ifEmpty { "index.html" }
                val type = when (path.substringAfterLast('.')) { "html" -> "text/html"; "css" -> "text/css"; "js" -> "text/javascript"; "png" -> "image/png"; "jpg" -> "image/jpeg"; "woff2" -> "font/woff2"; "ttf" -> "font/ttf"; else -> return none }
                return runCatching { if (path.startsWith("p/")) { val root = File(filesDir, "projects").canonicalFile; val f = File(root, path.drop(2)).canonicalFile; if (!f.path.startsWith(root.path + "/")) none else WebResourceResponse(type, null, f.inputStream()) } else WebResourceResponse(type, "utf-8", assets.open(path)) }.getOrDefault(none)
            }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = !r.url.toString().startsWith(HOME)
        }
        web.addJavascriptInterface(Bridge(), "phone"); web.loadUrl(HOME)
        val ask = ArrayList<String>(); if (Build.VERSION.SDK_INT >= 33) ask += Manifest.permission.POST_NOTIFICATIONS; if (Build.VERSION.SDK_INT <= 28) ask += Manifest.permission.WRITE_EXTERNAL_STORAGE; if (ask.isNotEmpty()) requestPermissions(ask.toTypedArray(), 9)
    }

    private fun js(f: String, vararg a: Any) = runOnUiThread { web.evaluateJavascript("$f(${a.joinToString(",") { JSONObject.quote(it.toString()) }})", null) }
    private fun away(f: () -> Unit) = Thread { try { f() } catch (e: Problem) { js("say", e.message!!, "bad") } catch (e: Exception) { js("say", "That did not work: ${e.message}", "bad") } }.start()

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val u = data?.data; if (result != RESULT_OK || u == null) return
        when (code) {
            1 -> { js("busy", "Opening the video"); away { runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; try { js("openProject", Engine.create(u)) } finally { js("busy", "") } } }
            2 -> away { Engine.logo(logoFor, u); js("refresh") }
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = web.evaluateJavascript("goBack()") { if (it != "true") finish() }

    inner class Bridge {
        @JavascriptInterface fun state() = Engine.state()
        @JavascriptInterface fun pickVideo() = runOnUiThread { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 1) }
        @JavascriptInterface fun pickLogo(id: String) { logoFor = id; runOnUiThread { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 2) } }
        @JavascriptInterface fun set(id: String, j: String) { Engine.set(id, JSONObject(j)) }
        @JavascriptInterface fun readRules(id: String, t: String) { Engine.readRules(id, t) }
        @JavascriptInterface fun rule(id: String, i: Int, j: String) { Engine.rule(id, i, JSONObject(j)) }
        @JavascriptInterface fun go(id: String, more: Int) = Engine.go(id, more)
        @JavascriptInterface fun stop(id: String) = Engine.stop(id)
        @JavascriptInterface fun remake(id: String, which: String) = Engine.remake(id, JSONArray(which).let { a -> List(a.length()) { a.getInt(it) } })
        @JavascriptInterface fun clip(id: String, n: Int, j: String) { Engine.clip(id, n, JSONObject(j)) }
        @JavascriptInterface fun drop(id: String, n: Int) { Engine.drop(id, n) }
        @JavascriptInterface fun remove(id: String) = Engine.remove(id)
        @JavascriptInterface fun play(id: String, n: Int) = runOnUiThread { startActivity(Intent(this@MainActivity, PlayerActivity::class.java).putExtra("id", id).putExtra("n", n)) }
        @JavascriptInterface fun save(id: String, n: Int) = away { val k = Engine.save(id, if (n > 0) listOf(n) else emptyList()); js("say", if (k == 1) "Saved to your gallery, in Movies/Whop Clips" else "$k clips saved to your gallery, in Movies/Whop Clips"); js("refresh") }
        @JavascriptInterface fun share(id: String, n: Int) { val f = Engine.file(id, n) ?: return; val u = FileProvider.getUriForFile(this@MainActivity, "com.whopclips.app.files", f); runOnUiThread { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", u) }, "Share clip")) } }
        @JavascriptInterface fun copy(t: String) = runOnUiThread { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Post text", t)) }
    }
}
