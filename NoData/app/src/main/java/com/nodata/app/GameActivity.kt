package com.nodata.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * Runs one game package inside a WebView. The page is the app-owned runtime (assets/runtime/host.html);
 * the game script is read through the `nodata` bridge, never from the network.
 */
class GameActivity : Activity(), Lan.Listener {
    private lateinit var web: WebView
    private var glView: GlGameView? = null
    private lateinit var info: GameInfo
    private lateinit var dict: Dict
    private var mode = "bot"
    private var ready = false
    private val queued = ArrayList<String>()

    companion object {
        fun launch(c: Context, gameId: String, mode: String) {
            c.startActivity(Intent(c, GameActivity::class.java).putExtra("game", gameId).putExtra("mode", mode))
        }
    }

    override fun attachBaseContext(base: Context) {
        Prefs.init(base)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(Locale(Prefs.lang))
        cfg.setLayoutDirection(Locale(Prefs.lang))
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDict.init(this)
        val g = intent.getStringExtra("game") ?: ""
        mode = intent.getStringExtra("mode") ?: "bot"
        val gi = GameStore.get(this, g)
        if (gi == null) { finish(); return }
        info = gi
        dict = try {
            Dict(JSONObject(GameStore.read(info, info.dictionary)?.toString(Charsets.UTF_8) ?: "{}"))
        } catch (e: Exception) { Dict(JSONObject()) }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Colors.BG) }
        val bar = row(
            label("NoData", 20f, Colors.ACCENT, true).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) },
            label(info.title(Prefs.lang), 14f, Colors.MUTED).apply { setPadding(0, 0, dp(12), 0) },
            button(AppDict.t("exit"), false) { finish() }
        ).apply { setBackgroundColor(Colors.BAR); setPadding(dp(16), dp(8), dp(12), dp(8)) }
        root.addView(bar)

        if (info.engine == "gl") {
            try {
                val gv = GlGameView(this, Bridge(), info)
                glView = gv
                root.addView(gv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            } catch (t: Throwable) {
                Log.e("NoData", "GL engine unavailable: $t"); finish(); return
            }
        } else {
            web = WebView(this)
            web.setBackgroundColor(Colors.BG)
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = true
                allowContentAccess = false
                @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mediaPlaybackRequiresUserGesture = false
            }
            web.webViewClient = object : WebViewClient() {
                // Games are offline packages: anything that is not a local file is answered with an empty response.
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val u = request?.url ?: return null
                    return if (u.scheme == "file" || u.scheme == "data") null
                    else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
            }
            web.addJavascriptInterface(Bridge(), "nodata")
            root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        if (mode == "lan") Lan.addListener(this)
        if (info.engine != "gl") web.loadUrl("file:///android_asset/runtime/host.html")
    }

    override fun onDestroy() {
        Lan.removeListener(this)
        if (isFinishing && mode == "lan") Lan.leave()
        glView?.shutdown()
        if (::web.isInitialized) { web.removeJavascriptInterface("nodata"); web.destroy() }
        super.onDestroy()
    }

    // ---- network events -> game ----
    override fun onPause() { super.onPause(); glView?.onPause() }
    override fun onResume() { super.onResume(); glView?.onResume() }

    private fun js(code: String) {
        glView?.let { it.emit(code); return }
        if (!ready) { queued.add(code); return }
        web.evaluateJavascript(code, null)
    }

    override fun onMessage(kind: String, seat: Int, data: String) =
        js("NoData._emit('message',${JSONObject.quote(kind)},$seat,${JSONObject.quote(data)})")

    override fun onPlayers() = js("NoData._emit('players',${JSONObject.quote(playersJson())})")
    override fun onClosed(reason: String) = js("NoData._emit('closed',${JSONObject.quote(reason)})")

    private fun playersJson(): String {
        val a = JSONArray()
        Lan.players.forEach { a.put(JSONObject().put("seat", it.seat).put("id", it.id).put("name", it.name)) }
        return a.toString()
    }

    /** The `nodata` object that game code reaches through NoData.* in the runtime page. */
    inner class Bridge {
        @JavascriptInterface
        fun getSession(): String {
            val lan = mode == "lan"
            val players = if (lan) JSONArray(playersJson()) else JSONArray()
                .put(JSONObject().put("seat", 0).put("id", Prefs.id).put("name", Prefs.name))
                .put(JSONObject().put("seat", 1).put("id", "bot").put("name", "Bot"))
            return JSONObject()
                .put("gameId", info.id).put("entry", info.entry).put("mode", if (lan) "lan" else "bot")
                .put("playerId", Prefs.id).put("name", Prefs.name)
                .put("seat", if (lan) Lan.mySeat else 0)
                .put("isHost", !lan || Lan.role == Lan.Role.HOST)
                .put("players", players).put("maxPlayers", info.maxPlayers)
                .put("lang", Prefs.lang).put("rtl", Prefs.lang == "ar").toString()
        }

        @JavascriptInterface
        fun loadFileAsString(path: String): String =
            GameStore.read(info, path)?.toString(Charsets.UTF_8) ?: ""

        @JavascriptInterface
        fun loadFileAsDataUrl(path: String): String {
            val b = GameStore.read(info, path) ?: return ""
            val ext = path.substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"
                "svg" -> "image/svg+xml"; "mp3" -> "audio/mpeg"; "ogg" -> "audio/ogg"; "wav" -> "audio/wav"
                else -> "application/octet-stream"
            }
            return "data:$mime;base64," + Base64.encodeToString(b, Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun translate(key: String): String {
            if (dict.has(key)) return dict.t(key)
            return AppDict.t(key)
        }

        @JavascriptInterface fun sendMove(json: String) { if (mode == "lan") Lan.send("move", json) }
        @JavascriptInterface fun socketSend(json: String) { if (mode == "lan") Lan.send("sock", json) }

        @JavascriptInterface
        fun finish(resultJson: String) { Log.i("NoData", "game ${info.id} finished: $resultJson") }

        @JavascriptInterface fun log(msg: String) { Log.d("NoData-game", msg) }
        @JavascriptInterface fun exit() { runOnUiThread { this@GameActivity.finish() } }

        @JavascriptInterface
        fun ready() {
            runOnUiThread {
                ready = true
                queued.forEach { web.evaluateJavascript(it, null) }
                queued.clear()
            }
        }
    }
}
