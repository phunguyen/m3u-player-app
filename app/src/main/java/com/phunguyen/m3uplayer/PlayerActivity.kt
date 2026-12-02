package com.phunguyen.m3uplayer

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import java.util.concurrent.Executors

/**
 * Full-screen playback of one match. Left/Right switches commentator.
 * When a stream fails (links carry expiring tokens) the playlist is downloaded again
 * and playback resumes with the fresh link of the same match and commentator.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_KEY = "key"
        const val EXTRA_PLAYLIST_URL = "playlistUrl"
        const val EXTRA_STREAMS = "streams"
        const val EXTRA_INDEX = "index"

        private const val MAX_FAILURES = 4
        private const val RETRY_DELAY_MS = 1500L
        private const val INFO_MS = 4000L
    }

    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var playerView: PlayerView
    private lateinit var loadingView: ProgressBar
    private lateinit var infoView: TextView

    private var player: ExoPlayer? = null
    private var title = ""
    private var matchKey = ""
    private var playlistUrl: String? = null
    private var streams: List<Stream> = emptyList()
    private var index = 0
    private var failures = 0

    private val hideInfo = Runnable { infoView.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.player)
        loadingView = findViewById(R.id.loading)
        infoView = findViewById(R.id.info)

        title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        matchKey = intent.getStringExtra(EXTRA_KEY) ?: ""
        playlistUrl = intent.getStringExtra(EXTRA_PLAYLIST_URL)
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        streams = (intent.getSerializableExtra(EXTRA_STREAMS) as? ArrayList<Stream>) ?: emptyList()
        index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, maxOf(0, streams.size - 1))
        if (streams.isEmpty()) finish()
    }

    override fun onStart() {
        super.onStart()
        if (streams.isEmpty()) return
        val exo = ExoPlayer.Builder(this).build()
        exo.addListener(listener)
        playerView.player = exo
        player = exo
        failures = 0
        playCurrent()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        playerView.player = null
        player?.release()
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            loadingView.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
            if (state == Player.STATE_READY) failures = 0
        }

        override fun onPlayerError(error: PlaybackException) {
            val exo = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                exo.seekToDefaultPosition()
                exo.prepare()
                return
            }
            failures++
            if (failures > MAX_FAILURES) {
                loadingView.visibility = View.GONE
                showInfo("Không phát được luồng này.\nBấm Trái/Phải để đổi BLV, Back để quay lại.", keep = true)
                return
            }
            loadingView.visibility = View.VISIBLE
            showInfo("Đang kết nối lại…", keep = true)
            handler.postDelayed({ refreshThenPlay() }, RETRY_DELAY_MS)
        }
    }

    private fun playCurrent() {
        val exo = player ?: return
        val stream = streams[index]

        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        stream.userAgent?.let { http.setUserAgent(it) }
        stream.referer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }

        val item = MediaItem.Builder().setUri(stream.url)
        if (stream.url.contains(".m3u8", ignoreCase = true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)

        val source = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(DefaultDataSource.Factory(this, http))
            .createMediaSource(item.build())

        exo.setMediaSource(source)
        exo.prepare()
        exo.playWhenReady = true
        showCurrentInfo()
    }

    /** Re-downloads the playlist to pick up fresh tokens, then plays the same commentator again. */
    private fun refreshThenPlay() {
        val url = playlistUrl
        if (url == null) {
            playCurrent()
            return
        }
        val wantedLabel = streams[index].label
        io.execute {
            val fresh = runCatching { M3u.parse(Net.fetch(url)).firstOrNull { it.key == matchKey } }.getOrNull()
            runOnUiThread {
                if (player == null) return@runOnUiThread
                if (fresh != null && fresh.streams.isNotEmpty()) {
                    streams = ArrayList(fresh.streams)
                    val same = streams.indexOfFirst { it.label == wantedLabel }
                    index = if (same >= 0) same else index.coerceIn(0, streams.size - 1)
                }
                playCurrent()
            }
        }
    }

    private fun switchStream(delta: Int) {
        if (streams.size < 2) {
            showCurrentInfo()
            return
        }
        handler.removeCallbacksAndMessages(null)
        index = (index + delta + streams.size) % streams.size
        failures = 0
        playCurrent()
    }

    private fun showCurrentInfo() {
        val stream = streams[index]
        val text = StringBuilder(title).append('\n').append(stream.label)
        if (streams.size > 1) {
            text.append("  (").append(index + 1).append('/').append(streams.size).append(")")
            text.append("  ·  Trái/Phải: đổi BLV")
        }
        showInfo(text.toString(), keep = false)
    }

    private fun showInfo(text: String, keep: Boolean) {
        handler.removeCallbacks(hideInfo)
        infoView.text = text
        infoView.visibility = View.VISIBLE
        if (!keep) handler.postDelayed(hideInfo, INFO_MS)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> switchStream(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> switchStream(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> showCurrentInfo()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }
}
