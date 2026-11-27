package com.ytlite

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("window.goBack&&window.goBack()") { r ->
            if (r != "true") super.onBackPressed()
        }
    }

    inner class Bridge {
        private val sp = getSharedPreferences("yt", MODE_PRIVATE)

        private fun async(id: String, f: () -> String) {
            Thread {
                val out = try { f() } catch (e: Exception) {
                    JSONObject().put("error", e.message ?: e.toString()).toString()
                }
                runOnUiThread {
                    web.evaluateJavascript(
                        "window.cb(${JSONObject.quote(id)},${JSONObject.quote(out)})", null
                    )
                }
            }.start()
        }

        @JavascriptInterface
        fun search(id: String, q: String) = async(id) { Ex.search(q) }

        @JavascriptInterface
        fun play(itemJson: String) {
            val item = JSONObject(itemJson)
            val h = JSONArray(sp.getString("hist", "[]"))
            val out = JSONArray().put(item)
            for (i in 0 until h.length()) {
                if (out.length() >= 100) break
                if (h.getJSONObject(i).optString("url") != item.optString("url")) out.put(h.get(i))
            }
            sp.edit().putString("hist", out.toString()).apply()
            val q = sp.getString("q", "480")!!.toIntOrNull() ?: 480
            runOnUiThread {
                startActivity(
                    Intent(this@MainActivity, PlayerActivity::class.java)
                        .putExtra("url", item.getString("url"))
                        .putExtra("q", q)
                )
            }
        }

        @JavascriptInterface
        fun history(): String = sp.getString("hist", "[]")!!

        @JavascriptInterface
        fun clearHistory() { sp.edit().remove("hist").apply() }

        @JavascriptInterface
        fun get(k: String, def: String): String = sp.getString("s_$k", def)!!

        @JavascriptInterface
        fun set(k: String, v: String) {
            sp.edit().putString("s_$k", v).apply()
            if (k == "q") sp.edit().putString("q", v).apply()
        }
    }
}
