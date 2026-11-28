package com.ytlite

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import kotlin.math.abs

class PlayerActivity : Activity() {
    private class Track(val id: String?, val name: String, val type: AudioTrackType?, val lang: String?, val best: AudioStream)

    private var player: ExoPlayer? = null
    private lateinit var pv: PlayerView
    private lateinit var root: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var listView: ListView
    private lateinit var audioBtn: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val sp by lazy { getSharedPreferences("yt", MODE_PRIVATE) }

    private var shorts = false
    private var maxQ = 480
    private var queue = JSONArray()
    private var idx = 0
    private var gen = 0
    private var related: List<StreamInfoItem> = emptyList()
    private var curSi: StreamInfo? = null
    private var curUrl = ""
    private var curTitle: String? = null
    private var trackId: String? = null
    private var errCount = 0

    private val pf by lazy {
        ProgressiveMediaSource.Factory(
            DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8000)
                .setReadTimeoutMs(8000)
        ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(10))
    }

    // if the player sits in "buffering" for 7s, nudge it (same as you skipping a few seconds)
    private val stall = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (p.playbackState == Player.STATE_BUFFERING && p.playWhenReady && p.mediaItemCount > 0) {
                p.seekTo(p.currentPosition + 1000)
                handler.postDelayed(this, 7000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }

        shorts = intent.getBooleanExtra("shorts", false)
        maxQ = intent.getIntExtra("q", 480)
        if (shorts) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        val lc = DefaultLoadControl.Builder().setBufferDurationsMs(20000, 60000, 1500, 3000).build()
        val p = ExoPlayer.Builder(this).setLoadControl(lc).build()
        p.playWhenReady = true
        if (shorts) p.repeatMode = Player.REPEAT_MODE_ONE
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                handler.removeCallbacks(stall)
                if (state == Player.STATE_BUFFERING) handler.postDelayed(stall, 7000)
                if (state == Player.STATE_READY) errCount = 0
            }
            override fun onPlayerError(error: PlaybackException) {
                errCount++
                val pl = player ?: return
                if (errCount <= 2) {
                    pl.prepare()
                } else {
                    // stream URL probably expired: get a fresh one and continue from here
                    errCount = 0
                    Ex.invalidate(curUrl)
                    load(curUrl, curTitle, pl.currentPosition, true)
                }
            }
        })
        player = p

        pv = PlayerView(this)
        pv.setBackgroundColor(Color.BLACK)
        pv.player = p

        audioBtn = TextView(this).apply {
            text = "Audio"
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            setPadding(24, 12, 24, 12)
            visibility = View.GONE
            setOnClickListener { pickAudio() }
        }
        pv.overlayFrameLayout?.addView(
            audioBtn,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                .apply { setMargins(0, 24, 24, 0) }
        )

        titleTv = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; setPadding(24, 16, 24, 16); maxLines = 2
        }
        listView = ListView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(pv)
            addView(titleTv)
            addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        if (shorts) {
            pv.useController = false
            val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    player?.let { it.playWhenReady = !it.playWhenReady }
                    return true
                }
                override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                    if (abs(vy) > abs(vx) && abs(vy) > 800) { step(if (vy < 0) 1 else -1); return true }
                    return false
                }
            })
            pv.setOnTouchListener { _, ev -> gd.onTouchEvent(ev) }
        } else {
            pv.setFullscreenButtonClickListener { fs ->
                requestedOrientation = if (fs) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
            listView.setOnItemClickListener { _, _, pos, _ ->
                val r = related[pos]
                load(r.url, r.name)
            }
        }
        layoutFor()

        if (shorts) {
            queue = JSONArray(intent.getStringExtra("queue") ?: "[]")
            idx = intent.getIntExtra("index", 0)
            val o = queue.getJSONObject(idx)
            load(o.getString("url"), o.optString("title"))
        } else {
            load(intent.getStringExtra("url") ?: return finish(), intent.getStringExtra("title"))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layoutFor()
    }

    private fun layoutFor() {
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val w = resources.displayMetrics.widthPixels
        val mp = ViewGroup.LayoutParams.MATCH_PARENT
        val full = shorts || land
        pv.layoutParams = when {
            shorts -> LinearLayout.LayoutParams(mp, 0, 1f)
            land -> LinearLayout.LayoutParams(mp, mp)
            else -> LinearLayout.LayoutParams(mp, w * 9 / 16)
        }
        titleTv.visibility = if (land && !shorts) View.GONE else View.VISIBLE
        listView.visibility = if (full) View.GONE else View.VISIBLE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (full) (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            ) else View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun step(d: Int) {
        val n = idx + d
        if (n < 0 || n >= queue.length()) return
        idx = n
        val o = queue.getJSONObject(n)
        load(o.getString("url"), o.optString("title"))
    }

    // ---------- audio tracks ----------
    private fun bestOf(l: List<AudioStream>): AudioStream? =
        l.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
            ?: l.maxByOrNull { it.averageBitrate }

    private fun tracksOf(si: StreamInfo): List<Track> =
        si.audioStreams.groupBy { it.audioTrackId }.mapNotNull { (id, l) ->
            val b = bestOf(l) ?: return@mapNotNull null
            Track(id, b.audioTrackName ?: b.audioLocale?.displayLanguage ?: "Default", b.audioTrackType, b.audioLocale?.language, b)
        }

    private fun chooseTrack(ts: List<Track>): Track? {
        if (ts.isEmpty()) return null
        trackId?.let { id -> ts.firstOrNull { it.id == id }?.let { return it } }
        val lang = sp.getString("alang", null)
        if (lang != null) ts.firstOrNull { it.lang == lang }?.let { return it }
        return ts.firstOrNull { it.type == AudioTrackType.ORIGINAL } ?: ts.first()
    }

    private fun label(t: Track): String = t.name + when (t.type) {
        AudioTrackType.ORIGINAL -> " (original)"
        AudioTrackType.DUBBED -> " (dubbed)"
        AudioTrackType.DESCRIPTIVE -> " (description)"
        else -> ""
    }

    private fun pickAudio() {
        val si = curSi ?: return
        val ts = tracksOf(si)
        if (ts.size < 2) return
        val cur = chooseTrack(ts)
        AlertDialog.Builder(this)
            .setTitle("Audio track")
            .setSingleChoiceItems(ts.map { label(it) }.toTypedArray(), ts.indexOf(cur)) { d, which ->
                val t = ts[which]
                trackId = t.id
                t.lang?.let { sp.edit().putString("alang", it).apply() }
                d.dismiss()
                audioBtn.text = "Audio: " + t.name.take(14)
                val my = gen
                Thread {
                    try {
                        val src = buildSource(si)
                        runOnUiThread {
                            if (my != gen) return@runOnUiThread
                            player?.let {
                                val pos = it.currentPosition
                                it.setMediaSource(src, pos); it.prepare(); it.playWhenReady = true
                            }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }.start()
            }
            .show()
    }

    // ---------- loading ----------
    private fun buildSource(si: StreamInfo): MediaSource {
        val vid = si.videoOnlyStreams
            .filter { it.format == MediaFormat.MPEG_4 && it.codec?.startsWith("avc1") == true && it.height <= maxQ }
            .maxByOrNull { it.height }
        val aud = chooseTrack(tracksOf(si))?.best ?: bestOf(si.audioStreams)
        if (vid != null && aud != null) {
            return MergingMediaSource(
                pf.createMediaSource(MediaItem.fromUri(vid.content)),
                pf.createMediaSource(MediaItem.fromUri(aud.content))
            )
        }
        val prog = si.videoStreams.filter { it.height <= maxQ }.maxByOrNull { it.height }
            ?: si.videoStreams.firstOrNull()
            ?: throw Exception("No playable stream found")
        return pf.createMediaSource(MediaItem.fromUri(prog.content))
    }

    private fun load(url: String, title: String?, startMs: Long = 0, keepTrack: Boolean = false) {
        val my = ++gen
        curUrl = url
        curTitle = title
        if (!keepTrack) trackId = null
        titleTv.text = title ?: "Loading..."
        player?.pause()
        Thread {
            try {
                val si = Ex.streamInfo(url)
                if (my != gen) return@Thread
                val src = buildSource(si)
                val rel = si.relatedItems.filterIsInstance<StreamInfoItem>().take(25)
                val ts = tracksOf(si)
                runOnUiThread {
                    if (my != gen) return@runOnUiThread
                    curSi = si
                    titleTv.text = si.name
                    audioBtn.visibility = if (ts.size > 1) View.VISIBLE else View.GONE
                    audioBtn.text = "Audio: " + (chooseTrack(ts)?.name ?: "").take(14)
                    player?.let { it.setMediaSource(src, startMs); it.prepare(); it.playWhenReady = true }
                    if (!shorts) showRelated(rel)
                }
                if (shorts && idx + 1 < queue.length()) {
                    try { Ex.streamInfo(queue.getJSONObject(idx + 1).getString("url")) } catch (_: Exception) { }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun showRelated(rel: List<StreamInfoItem>) {
        related = rel
        listView.adapter = ArrayAdapter(
            this, android.R.layout.simple_list_item_1,
            rel.map { it.name + "\n" + (it.uploaderName ?: "") }
        )
        listView.setSelection(0)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(stall)
        player?.release()
        player = null
    }
}
