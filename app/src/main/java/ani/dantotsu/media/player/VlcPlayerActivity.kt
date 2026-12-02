package ani.dantotsu.media.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import ani.dantotsu.R
import ani.dantotsu.media.Media
import ani.dantotsu.media.anime.ExoplayerView
import ani.dantotsu.media.anime.getEpisode
import ani.dantotsu.snackString
import ani.dantotsu.util.Logger
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale
import org.videolan.libvlc.Media as VlcMedia

/**
 * Motor único de reproducción con LibVLC.
 * Soporta:
 *  - Streams directos (TMDB / Stremio): EXTRA_URL + EXTRA_HEADERS + EXTRA_TITLE
 *  - Anime (flujo Kuma): lee [ExoplayerView.media] y el episodio/video seleccionado
 *
 * Sustituye a ExoplayerView y a TmdbPlayerActivity.
 */
class VlcPlayerActivity : AppCompatActivity(), MediaPlayer.EventListener {

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null

    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var controls: View
    private lateinit var progress: ProgressBar
    private lateinit var titleView: TextView
    private lateinit var timeView: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPause: ImageButton
    private lateinit var errorView: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var controlsVisible = true
    private var seeking = false
    private var playWhenReady = true

    private val hideControls = Runnable {
        controls.visibility = View.GONE
        controlsVisible = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_vlc_player)

        videoLayout = findViewById(R.id.vlcVideoLayout)
        controls = findViewById(R.id.vlcControls)
        progress = findViewById(R.id.vlcProgress)
        titleView = findViewById(R.id.vlcTitle)
        timeView = findViewById(R.id.vlcTime)
        seekBar = findViewById(R.id.vlcSeek)
        playPause = findViewById(R.id.vlcPlayPause)
        errorView = findViewById(R.id.vlcError)

        findViewById<ImageButton>(R.id.vlcClose).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.vlcRewind).setOnClickListener { seekBy(-10_000) }
        findViewById<ImageButton>(R.id.vlcForward).setOnClickListener { seekBy(10_000) }
        playPause.setOnClickListener { togglePlayPause() }

        videoLayout.setOnClickListener { toggleControls() }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val length = mediaPlayer?.length ?: 0L
                    if (length > 0) {
                        timeView.text = "${formatTime(progress.toLong())} / ${formatTime(length)}"
                    }
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {
                seeking = true
                handler.removeCallbacks(hideControls)
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                mediaPlayer?.time = (sb?.progress ?: 0).toLong()
                scheduleHideControls()
            }
        })

        hideSystemBars()

        val streamUrl = intent.getStringExtra(EXTRA_URL)
        if (!streamUrl.isNullOrBlank()) {
            // Modo stream directo (películas / series / cualquier URL)
            val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
            @Suppress("UNCHECKED_CAST")
            val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>)
                ?: hashMapOf()
            titleView.text = title.ifBlank { getString(R.string.tmdb_streams) }
            startPlayback(streamUrl, headers)
        } else if (ExoplayerView.initialized) {
            // Modo anime (compatibilidad con el flujo existente)
            startAnimePlayback()
        } else {
            snackString(R.string.vlc_no_source, this)
            finish()
        }
    }

    private fun startAnimePlayback() {
        val media: Media = try {
            ExoplayerView.media
        } catch (e: Exception) {
            snackString(R.string.vlc_no_source, this)
            finish()
            return
        }
        val epKey = media.anime?.selectedEpisode
        val episode = media.anime?.episodes?.getEpisode(epKey)
            ?: media.anime?.episodes?.values?.firstOrNull()
        if (episode == null) {
            snackString(R.string.vlc_no_source, this)
            finish()
            return
        }
        titleView.text = buildString {
            append(media.userPreferredName)
            append(" · Ep ")
            append(episode.number)
            episode.title?.let { append(" — ").append(it) }
        }

        val extractor = episode.extractors?.find { it.server.name == episode.selectedExtractor }
            ?: episode.extractors?.firstOrNull()
        val video = extractor?.videos?.getOrNull(episode.selectedVideo)
            ?: extractor?.videos?.firstOrNull()
        val file = video?.file
        val url = file?.url
        if (url.isNullOrBlank()) {
            snackString(R.string.vlc_no_source, this)
            finish()
            return
        }
        val headers = LinkedHashMap<String, String>()
        file?.headers?.forEach { (k, v) -> headers[k] = v }
        // Algunos extractores ponen headers en el servidor
        extractor?.server?.embed?.headers?.forEach { (k, v) ->
            if (k !in headers) headers[k] = v
        }
        startPlayback(url, headers)
    }

    private fun startPlayback(url: String, headers: Map<String, String>) {
        progress.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        try {
            val options = arrayListOf(
                "--network-caching=2000",
                "--file-caching=2000",
                "--live-caching=1500",
                "--clock-jitter=0",
                "--clock-synchro=0",
                "--drop-late-frames",
                "--skip-frames",
                "--avcodec-hw=any",
                "--no-audio-time-stretch",
                "-vvv"
            )
            libVLC = LibVLC(this, options)
            mediaPlayer = MediaPlayer(libVLC).also { mp ->
                mp.attachViews(videoLayout, null, false, false)
                mp.setEventListener(this)
            }

            val vlcMedia = VlcMedia(libVLC, Uri.parse(url))
            // Headers HTTP para streams de addons
            val ua = headers["User-Agent"] ?: headers["user-agent"]
            if (!ua.isNullOrBlank()) {
                vlcMedia.addOption(":http-user-agent=$ua")
            } else {
                vlcMedia.addOption(":http-user-agent=$DEFAULT_UA")
            }
            val referer = headers["Referer"] ?: headers["referer"]
            if (!referer.isNullOrBlank()) {
                vlcMedia.addOption(":http-referrer=$referer")
            }
            // Resto de headers como :http-header
            headers.forEach { (k, v) ->
                val key = k.lowercase(Locale.US)
                if (key != "user-agent" && key != "referer") {
                    vlcMedia.addOption(":http-header=$k: $v")
                }
            }
            vlcMedia.setHWDecoderEnabled(true, true)
            mediaPlayer?.media = vlcMedia
            vlcMedia.release()
            if (playWhenReady) mediaPlayer?.play()
            scheduleHideControls()
        } catch (e: Exception) {
            Logger.log("VlcPlayer: $e")
            progress.visibility = View.GONE
            errorView.visibility = View.VISIBLE
            errorView.text = getString(R.string.vlc_init_error, e.message ?: "")
            snackString(getString(R.string.vlc_init_error, e.message ?: ""), this)
        }
    }

    override fun onEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Buffering -> {
                val buffering = event.buffering
                progress.visibility = if (buffering in 0f..99.9f) View.VISIBLE else View.GONE
            }
            MediaPlayer.Event.Playing -> {
                progress.visibility = View.GONE
                playPause.setImageResource(R.drawable.ic_round_pause_24)
                updateSeekBar()
            }
            MediaPlayer.Event.Paused -> {
                playPause.setImageResource(R.drawable.ic_round_play_arrow_24)
            }
            MediaPlayer.Event.EndReached -> {
                playPause.setImageResource(R.drawable.ic_round_play_arrow_24)
            }
            MediaPlayer.Event.EncounteredError -> {
                progress.visibility = View.GONE
                errorView.visibility = View.VISIBLE
                errorView.text = getString(R.string.vlc_playback_error)
            }
            MediaPlayer.Event.TimeChanged, MediaPlayer.Event.LengthChanged -> {
                if (!seeking) updateSeekBar()
            }
        }
    }

    private fun updateSeekBar() {
        val mp = mediaPlayer ?: return
        val length = mp.length.coerceAtLeast(0L)
        val time = mp.time.coerceAtLeast(0L)
        if (length > 0) {
            seekBar.max = length.toInt().coerceAtLeast(1)
            seekBar.progress = time.toInt().coerceIn(0, seekBar.max)
            timeView.text = "${formatTime(time)} / ${formatTime(length)}"
        }
    }

    private fun seekBy(deltaMs: Long) {
        val mp = mediaPlayer ?: return
        val length = mp.length
        if (length <= 0) return
        val target = (mp.time + deltaMs).coerceIn(0L, length)
        mp.time = target
        updateSeekBar()
        showControls()
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) mp.pause() else mp.play()
        showControls()
    }

    private fun toggleControls() {
        if (controlsVisible) {
            controls.visibility = View.GONE
            controlsVisible = false
            handler.removeCallbacks(hideControls)
        } else {
            showControls()
        }
    }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        controlsVisible = true
        scheduleHideControls()
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 3500)
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000).toInt().coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).let { c ->
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Mantener el surface al rotar
        mediaPlayer?.attachViews(videoLayout, null, false, false)
    }

    override fun onStart() {
        super.onStart()
        if (playWhenReady) mediaPlayer?.play()
    }

    override fun onStop() {
        playWhenReady = mediaPlayer?.isPlaying == true
        mediaPlayer?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mediaPlayer?.setEventListener(null)
        mediaPlayer?.stop()
        mediaPlayer?.detachViews()
        mediaPlayer?.release()
        mediaPlayer = null
        libVLC?.release()
        libVLC = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_HEADERS = "headers"
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
