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
        Thread { try { Ex.init() } catch (_: Exception) { } }.start()  // warm up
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

        private fun addHistory(item: JSONObject) {
            val h = JSONArray(sp.getString("hist", "[]"))
            val out = JSONArray().put(item)
            for (i in 0 until h.length()) {
                if (out.length() >= 100) break
                if (h.getJSONObject(i).optString("url") != item.optString("url")) out.put(h.get(i))
            }
            sp.edit().putString("hist", out.toString()).apply()
        }

        private fun quality() = sp.getString("q", "480")!!.toIntOrNull() ?: 480

        @JavascriptInterface
        fun search(id: String, q: String) = async(id) { Ex.search(q) }

        @JavascriptInterface
        fun shorts(id: String, q: String) = async(id) { Ex.shorts(q) }

        @JavascriptInterface
        fun suggest(id: String, q: String) = async(id) { Ex.suggest(q) }

        @JavascriptInterface
        fun play(itemJson: String) {
            val item = JSONObject(itemJson)
            addHistory(item)
            runOnUiThread {
                startActivity(
                    Intent(this@MainActivity, PlayerActivity::class.java)
                        .putExtra("url", item.getString("url"))
                        .putExtra("title", item.optString("title"))
                        .putExtra("q", quality())
                )
            }
        }

        @JavascriptInterface
        fun playShorts(listJson: String, index: Int) {
            val arr = JSONArray(listJson)
            if (index in 0 until arr.length()) addHistory(arr.getJSONObject(index))
            runOnUiThread {
                startActivity(
                    Intent(this@MainActivity, PlayerActivity::class.java)
                        .putExtra("shorts", true)
                        .putExtra("queue", listJson)
                        .putExtra("index", index)
                        .putExtra("q", minOf(quality(), 720))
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
