package ani.dantotsu.media.tmdb

import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import ani.dantotsu.R
import ani.dantotsu.snackString

/**
 * Reproductor interno simple para streams de TMDB / Stremio.
 * Usa Media3 ExoPlayer (ya en el proyecto). En Parte 3 se sustituye por LibVLC.
 */
class TmdbPlayerActivity : AppCompatActivity(), Player.Listener {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var progress: ProgressBar
    private lateinit var titleView: TextView
    private lateinit var errorView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_tmdb_player)

        playerView = findViewById(R.id.tmdbPlayerView)
        progress = findViewById(R.id.tmdbPlayerProgress)
        titleView = findViewById(R.id.tmdbPlayerTitle)
        errorView = findViewById(R.id.tmdbPlayerError)

        findViewById<ImageButton>(R.id.tmdbPlayerClose).setOnClickListener { finish() }

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>)
            ?: hashMapOf()

        titleView.text = title.ifBlank { getString(R.string.tmdb_streams) }

        if (url.isBlank()) {
            snackString(R.string.tmdb_open_stream_error_short, this)
            finish()
            return
        }

        hideSystemBars()
        initPlayer(url, headers)
    }

    private fun initPlayer(url: String, headers: Map<String, String>) {
        progress.visibility = View.VISIBLE
        errorView.visibility = View.GONE

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setUserAgent(headers["User-Agent"] ?: headers["user-agent"] ?: DEFAULT_UA)

        if (headers.isNotEmpty()) {
            httpFactory.setDefaultRequestProperties(headers)
        }

        val mediaSourceFactory = DefaultMediaSourceFactory(this).setDataSourceFactory(httpFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { exo ->
                playerView.player = exo
                exo.addListener(this)
                exo.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                exo.prepare()
                exo.playWhenReady = true
                exo.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> progress.visibility = View.VISIBLE
            Player.STATE_READY, Player.STATE_ENDED -> progress.visibility = View.GONE
            Player.STATE_IDLE -> {}
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        progress.visibility = View.GONE
        errorView.visibility = View.VISIBLE
        errorView.text = getString(R.string.tmdb_player_error, error.message ?: error.errorCodeName)
        snackString(getString(R.string.tmdb_player_error, error.message ?: ""), this)
    }

    override fun onStart() {
        super.onStart()
        player?.play()
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).let { c ->
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_HEADERS = "headers"
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
