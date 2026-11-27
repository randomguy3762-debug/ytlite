package com.ytlite

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo

class PlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private lateinit var pv: PlayerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pv = PlayerView(this)
        pv.setBackgroundColor(Color.BLACK)
        setContentView(pv)

        val url = intent.getStringExtra("url") ?: return finish()
        val maxQ = intent.getIntExtra("q", 480)

        Thread {
            try {
                Ex.init()
                val si = StreamInfo.getInfo(ServiceList.YouTube, url)

                // Best H.264 video-only stream <= chosen quality + best m4a audio
                val vid = si.videoOnlyStreams
                    .filter { it.format == MediaFormat.MPEG_4 && it.codec?.startsWith("avc1") == true && it.height <= maxQ }
                    .maxByOrNull { it.height }
                val aud = si.audioStreams
                    .filter { it.format == MediaFormat.M4A }
                    .maxByOrNull { it.averageBitrate }
                    ?: si.audioStreams.maxByOrNull { it.averageBitrate }

                val dsf = DefaultHttpDataSource.Factory()
                    .setUserAgent(UA)
                    .setAllowCrossProtocolRedirects(true)
                val pf = ProgressiveMediaSource.Factory(dsf)

                val source = if (vid != null && aud != null) {
                    MergingMediaSource(
                        pf.createMediaSource(MediaItem.fromUri(vid.content)),
                        pf.createMediaSource(MediaItem.fromUri(aud.content))
                    )
                } else {
                    // fallback: progressive (video+audio together, usually 360p)
                    val prog = si.videoStreams.filter { it.height <= maxQ }.maxByOrNull { it.height }
                        ?: si.videoStreams.firstOrNull()
                        ?: throw Exception("No playable stream found")
                    pf.createMediaSource(MediaItem.fromUri(prog.content))
                }

                runOnUiThread {
                    val p = ExoPlayer.Builder(this).build()
                    player = p
                    pv.player = p
                    p.setMediaSource(source)
                    p.prepare()
                    p.playWhenReady = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }.start()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
