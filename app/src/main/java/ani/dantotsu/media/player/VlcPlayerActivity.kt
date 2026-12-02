package ani.dantotsu.media.player

import android.content.pm.ActivityInfo
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import ani.dantotsu.R
import ani.dantotsu.connections.anilist.Anilist
import ani.dantotsu.connections.updateProgress
import ani.dantotsu.download.DownloadsManager
import androidx.core.view.ViewCompat
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaDetailsViewModel
import ani.dantotsu.media.MediaNameAdapter
import ani.dantotsu.media.MediaType
import ani.dantotsu.media.anime.Episode
import ani.dantotsu.media.anime.getEpisode
import ani.dantotsu.media.anime.getEpisodeKey
import ani.dantotsu.parsers.AnimeSources
import ani.dantotsu.parsers.HAnimeSources
import ani.dantotsu.parsers.Subtitle
import ani.dantotsu.parsers.Video
import ani.dantotsu.parsers.VideoExtractor
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.snackString
import ani.dantotsu.toast
import ani.dantotsu.util.Logger
import ani.dantotsu.util.customAlertDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.Locale
import kotlin.math.max
import org.videolan.libvlc.Media as VlcMedia

/**
 * Motor único de reproducción de Kuma: LibVLC.
 *
 * Reproduce anime, películas y series:
 *  - Streams directos (TMDB / addons): EXTRA_URL + EXTRA_HEADERS + EXTRA_TITLE
 *  - Anime (flujo Kuma): lee [media] (el episodio/video seleccionado), con
 *    reanudar, progreso (AniList/MAL), episodio anterior/siguiente, cambio de
 *    servidor, pistas de audio y subtítulos, velocidad y aspecto.
 *
 * Sustituye por completo a ExoPlayer (ExoplayerView / TmdbPlayerActivity).
 */
class VlcPlayerActivity : AppCompatActivity(), MediaPlayer.EventListener {

    val model: MediaDetailsViewModel by viewModels()

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var openAfd: AssetFileDescriptor? = null

    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var controls: View
    private lateinit var progress: ProgressBar
    private lateinit var titleView: TextView
    private lateinit var timeView: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var playPause: ImageButton
    private lateinit var errorView: TextView
    private lateinit var speedView: TextView
    private lateinit var prevEpView: ImageButton
    private lateinit var nextEpView: ImageButton
    private lateinit var sourceView: ImageButton

    private val handler = Handler(Looper.getMainLooper())
    private var controlsVisible = true
    private var seeking = false
    private var playWhenReady = true
    private var interacted = false

    // --- Estado de anime ---
    private var animeMode = false
    private var episodes: MutableMap<String, Episode> = mutableMapOf()
    private var episodeArr: List<String> = emptyList()
    private var currentEpisodeIndex = 0
    private var episode: Episode? = null
    private var extractor: VideoExtractor? = null
    private var video: Video? = null
    private var epChanging = false
    private var changingServer = false

    // --- Estado por medio reproducido ---
    private var progressSaved = false
    private var lengthSaved = false
    private var settingsApplied = false
    private var ended = false
    private var currentVideoUrl = ""
    private var pendingSubtitles: List<Subtitle> = emptyList()
    private var currentHeaders: Map<String, String> = emptyMap()
    private var softwareDecoding = false
    private var softwareRetried = false
    private var voutCount = 0
    private var refererRetried = false

    private var speedIndex = 0
    private var resizeMode = 0

    private val speeds: Array<Float> by lazy {
        if (PrefManager.getVal<Boolean>(PrefName.CursedSpeeds)) {
            arrayOf(1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f, 5f, 10f, 25f, 50f)
        } else {
            arrayOf(0.25f, 0.33f, 0.5f, 0.66f, 0.75f, 1f, 1.15f, 1.25f, 1.33f, 1.5f, 1.66f, 1.75f, 2f)
        }
    }

    private val hideControls = Runnable {
        controls.visibility = View.GONE
        controlsVisible = false
        hideSystemBars()
    }

    private val rehideBars = Runnable { hideSystemBars() }

    /** Guarda posición y revisa el progreso cada 5 s mientras se reproduce. */
    private val progressTick = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            if (mp != null && mp.isPlaying && animeMode) {
                savePosition(mp.time)
                checkProgress(mp)
            }
            handler.postDelayed(this, 5000)
        }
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
        speedView = findViewById(R.id.vlcSpeed)
        prevEpView = findViewById(R.id.vlcPrevEp)
        nextEpView = findViewById(R.id.vlcNextEp)
        sourceView = findViewById(R.id.vlcSource)

        findViewById<ImageButton>(R.id.vlcClose).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.vlcRewind).setOnClickListener { seekBy(-seekStepMs()) }
        findViewById<ImageButton>(R.id.vlcForward).setOnClickListener { seekBy(seekStepMs()) }
        playPause.setOnClickListener { togglePlayPause() }
        findViewById<ImageButton>(R.id.vlcAudio).setOnClickListener { showAudioTracks() }
        findViewById<ImageButton>(R.id.vlcSubs).setOnClickListener { showSubtitleTracks() }
        findViewById<ImageButton>(R.id.vlcAspect).setOnClickListener { cycleResize() }
        speedView.setOnClickListener { showSpeedDialog() }
        prevEpView.setOnClickListener { previousEpisode() }
        nextEpView.setOnClickListener { nextEpisode() }
        sourceView.setOnClickListener { sourceClick() }

        // Toque simple: mostrar/ocultar controles. Doble toque: saltar atrás/adelante.
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleControls()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val half = videoLayout.width / 2f
                seekBy(if (e.x < half) -seekStepMs() else seekStepMs())
                return true
            }
        })
        videoLayout.setOnTouchListener { _, event ->
            interacted = true
            gestures.onTouchEvent(event)
            true
        }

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
                interacted = true
                scheduleHideControls()
            }
        })

        hideSystemBars()
        // Si las barras aparecen (gesto o dialogo), se vuelven a ocultar solas a los 2,5 s
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { v, insets ->
            handler.removeCallbacks(rehideBars)
            if (insets.isVisible(WindowInsetsCompat.Type.systemBars())) {
                handler.postDelayed(rehideBars, 2500)
            }
            ViewCompat.onApplyWindowInsets(v, insets)
        }

        val streamUrl = intent.getStringExtra(EXTRA_URL)
        if (!streamUrl.isNullOrBlank()) {
            // Modo stream directo (películas / series / cualquier URL)
            setEpisodeButtonsVisible(false)
            val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
            @Suppress("UNCHECKED_CAST", "DEPRECATION")
            val headers = (intent.getSerializableExtra(EXTRA_HEADERS) as? HashMap<String, String>)
                ?: hashMapOf()
            titleView.text = title.ifBlank { getString(R.string.tmdb_streams) }
            speedIndex = speeds.indexOf(1f).coerceAtLeast(0)
            speedView.text = speedLabel()
            startPlayback(streamUrl, headers)
        } else if (initialized && setupAnime()) {
            // Modo anime
            animeMode = true
            val selectedKey = media.anime?.selectedEpisode ?: episodeArr.firstOrNull()
            val initialEp = selectedKey?.let { episodes.getEpisode(it) } ?: episodes.values.firstOrNull()
            if (initialEp == null) {
                snackString(R.string.vlc_no_source, this)
                finish()
                return
            }
            speedIndex = PrefManager.getCustomVal("${media.id}_speed", PrefManager.getVal<Int>(PrefName.DefaultSpeed))
                .coerceIn(0, speeds.size - 1)
            speedView.text = speedLabel()
            resizeMode = PrefManager.getCustomVal(
                "${media.id}_fullscreenInt",
                PrefManager.getVal<Int>(PrefName.Resize)
            ).coerceIn(0, 2)
            askAutoUpdateThenPlay(initialEp)
        } else {
            snackString(R.string.vlc_no_source, this)
            finish()
            return
        }
        handler.postDelayed(progressTick, 5000)
    }

    // ------------------------------------------------------------------ Anime

    private fun setupAnime(): Boolean {
        val m = media
        val eps = m.anime?.episodes
        if (eps.isNullOrEmpty()) return false
        model.setMedia(m)
        model.watchSources = if (m.isAdult) HAnimeSources else AnimeSources
        episodes = eps.toMutableMap()
        episodeArr = episodes.keys.toList()
        val currentKey = episodes.getEpisodeKey(m.anime?.selectedEpisode)
            ?: episodeArr.firstOrNull() ?: return false
        m.anime!!.selectedEpisode = currentKey
        currentEpisodeIndex = max(0, episodeArr.indexOf(currentKey))

        model.epChanged.observe(this) { epChanging = !it }
        model.getEpisode().observe(this) { ep -> onObservedEpisodeChanged(ep) }
        updateEpisodeButtons()
        return true
    }

    /** Pregunta (una vez por anime) si se debe actualizar el progreso automáticamente. */
    private fun askAutoUpdateThenPlay(initialEp: Episode) {
        val incognito = PrefManager.getVal<Boolean>(PrefName.Incognito)
        val showProgressDialog = if (PrefManager.getVal(PrefName.AskIndividualPlayer)) {
            PrefManager.getCustomVal("${media.id}_progressDialog", true)
        } else {
            false
        }
        if (!incognito && showProgressDialog && Anilist.userid != null &&
            (if (media.isAdult) PrefManager.getVal(PrefName.UpdateForHPlayer) else true)
        ) {
            customAlertDialog().apply {
                setTitle(getString(R.string.auto_update, media.userPreferredName))
                setCancelable(false)
                setPosButton(R.string.yes) {
                    PrefManager.setCustomVal("${media.id}_progressDialog", false)
                    PrefManager.setCustomVal("${media.id}_save_progress", true)
                    playEpisode(initialEp, resolveResumePosition(initialEp))
                }
                setNegButton(R.string.no) {
                    PrefManager.setCustomVal("${media.id}_progressDialog", false)
                    PrefManager.setCustomVal("${media.id}_save_progress", false)
                    toast(getString(R.string.reset_auto_update))
                    playEpisode(initialEp, resolveResumePosition(initialEp))
                }
                show()
            }
        } else {
            playEpisode(initialEp, resolveResumePosition(initialEp))
        }
    }

    private fun onObservedEpisodeChanged(ep: Episode?) {
        if (ep == null || !animeMode) return
        if (epChanging && ep.extractors.isNullOrEmpty()) return
        epChanging = false
        val currentPos = mediaPlayer?.time
        media.selected = model.loadSelected(media)
        model.setMedia(media)
        val epKey = episodes.getEpisodeKey(ep.number)
            ?: episodeArr.find { episodes[it] == ep || episodes[it]?.number == ep.number }
            ?: episodeArr.firstOrNull()
        currentEpisodeIndex = if (epKey != null) max(0, episodeArr.indexOf(epKey)) else 0
        val resume = if (changingServer && currentPos != null && currentPos > 0L) {
            currentPos
        } else {
            resolveResumePosition(ep)
        }
        changingServer = false
        updateEpisodeButtons()
        playEpisode(ep, resume)
    }

    /** Posición guardada (o pedida desde un comentario) para reanudar un episodio. */
    private fun resolveResumePosition(ep: Episode): Long {
        val target = targetStartPosition
        if (target != null && target > 0L) {
            targetStartPosition = null
            return target
        }
        val key = episodeArr.getOrNull(currentEpisodeIndex) ?: ep.number
        val saved = PrefManager.getCustomVal("${media.id}_$key", 0L)
        if (saved > 0L) return saved
        val cleanEp = cleanEpisodeNumber(key)
        return cleanEp?.let { PrefManager.getCustomVal("${media.id}_$it", 0L) } ?: 0L
    }

    private fun playEpisode(ep: Episode, resumeMs: Long) {
        episode = ep
        val key = episodeArr.getOrNull(currentEpisodeIndex) ?: ep.number
        recordAnimeContinuation(key)

        // Notifica al extractor anterior que dejó de reproducirse
        val prevExtractor = extractor
        val prevVideo = video
        if (prevExtractor != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    prevExtractor.onVideoStopped(prevVideo)
                } catch (_: Exception) {
                }
            }
        }

        titleView.text = buildString {
            append(media.userPreferredName)
            append(" · Ep ")
            append(ep.number)
            ep.title?.let { append(" — ").append(it) }
        }

        val ext = ep.extractors?.find { it.server.name == ep.selectedExtractor }
            ?: ep.extractors?.firstOrNull()
        val vid = ext?.videos?.getOrNull(ep.selectedVideo) ?: ext?.videos?.firstOrNull()
        extractor = ext
        video = vid
        val file = vid?.file
        var url = file?.url
        if (url.isNullOrBlank() && ext?.server?.offline == true) {
            url = findDownloadedVideoUri(ext.server.extraData)
        }
        if (url.isNullOrBlank()) {
            snackString(R.string.vlc_no_source, this)
            if (mediaPlayer == null) finish()
            return
        }
        val headers = LinkedHashMap<String, String>()
        file?.headers?.forEach { (k, v) -> headers[k] = v }
        // Algunos extractores ponen headers en el servidor
        ext?.server?.embed?.headers?.forEach { (k, v) ->
            if (k !in headers) headers[k] = v
        }
        refererRetried = false
        softwareRetried = false
        startPlayback(url, headers, resumeMs, ext?.subtitles ?: emptyList())
    }

    /** Busca el archivo de video descargado del episodio (carpeta Kuma/Anime/<titulo>/<episodio>). */
    private fun findDownloadedVideoUri(extra: Map<String, String>?): String? {
        val title = extra?.get("title") ?: return null
        val epName = extra["episode"] ?: return null
        return try {
            val dir = DownloadsManager.findSubDirectory(this, MediaType.ANIME, title, epName)
                ?: DownloadsManager.getSubDirectory(this, MediaType.ANIME, false, title, epName)
            val videoExt = setOf("mp4", "mkv", "webm", "avi", "mov", "ts", "m4v", "flv")
            val files = dir?.listFiles()?.filter { f ->
                val n = f.name?.lowercase(Locale.ROOT) ?: return@filter false
                f.isFile && !n.contains("subtitle") &&
                    (f.type?.startsWith("video/") == true || n.substringAfterLast('.', "") in videoExt)
            }.orEmpty()
            val chosen = files.maxByOrNull { it.length() }
            Logger.log("VlcPlayer: descarga '$title' / '$epName' -> ${chosen?.uri}")
            chosen?.uri?.toString()
        } catch (e: Exception) {
            Logger.log("VlcPlayer: error buscando descarga: $e")
            null
        }
    }

    private fun recordAnimeContinuation(selEp: String) {
        media.anime?.selectedEpisode = selEp
        PrefManager.setCustomVal("${media.id}_current_ep", selEp)
        @Suppress("UNCHECKED_CAST")
        val list = (PrefManager.getNullableCustomVal("continueAnimeList", listOf<Int>(), List::class.java) as List<Int>).toMutableList()
        if (list.contains(media.id)) list.remove(media.id)
        list.add(media.id)
        PrefManager.setCustomVal("continueAnimeList", list)
    }

    private fun cleanEpisodeNumber(key: String): String? =
        MediaNameAdapter.findEpisodeNumber(key)?.let {
            if (it % 1 == 0f) it.toInt().toString() else it.toString()
        }

    private fun savePosition(timeMs: Long) {
        if (!animeMode) return
        val key = episodeArr.getOrNull(currentEpisodeIndex) ?: return
        PrefManager.setCustomVal("${media.id}_$key", timeMs)
        val clean = cleanEpisodeNumber(key)
        if (clean != null && clean != key) {
            PrefManager.setCustomVal("${media.id}_$clean", timeMs)
        }
    }

    private fun saveLength(lengthMs: Long) {
        if (!animeMode || lengthSaved || lengthMs <= 0L) return
        lengthSaved = true
        val key = episodeArr.getOrNull(currentEpisodeIndex) ?: return
        PrefManager.setCustomVal("${media.id}_${key}_max", lengthMs)
        val clean = cleanEpisodeNumber(key)
        if (clean != null && clean != key) {
            PrefManager.setCustomVal("${media.id}_${clean}_max", lengthMs)
        }
    }

    private fun checkProgress(mp: MediaPlayer) {
        val length = mp.length
        if (length <= 0L || progressSaved) return
        val ratio = mp.time.toFloat() / length.toFloat()
        if (ratio > PrefManager.getVal<Float>(PrefName.WatchPercentage)) {
            progressSaved = true
            updateAniProgress(false)
        }
    }

    /** Sincroniza el progreso con AniList/MAL (mismas reglas que el reproductor anterior). */
    private fun updateAniProgress(forceComplete: Boolean) {
        if (!animeMode) return
        val mp = mediaPlayer
        val length = mp?.length ?: 0L
        val time = mp?.time ?: 0L
        val incognito = PrefManager.getVal<Boolean>(PrefName.Incognito)
        val episodeEnd = forceComplete ||
                (length > 0L && time.toFloat() / length.toFloat() > PrefManager.getVal<Float>(PrefName.WatchPercentage))
        val episode0 = currentEpisodeIndex == 0 && PrefManager.getVal<Boolean>(PrefName.ChapterZeroPlayer)

        if (incognito || (!episodeEnd && !episode0) || Anilist.userid == null) return
        val saveAllowed = PrefManager.getCustomVal("${media.id}_save_progress", true)
        val adultAllowed = if (media.isAdult) PrefManager.getVal(PrefName.UpdateForHPlayer) else true
        if (!saveAllowed || !adultAllowed) return

        val epKey = episodeArr.getOrNull(currentEpisodeIndex)
        val number = if (episode0 && !episodeEnd) {
            "0"
        } else {
            epKey?.let { episodes[it]?.number } ?: epKey ?: media.anime?.selectedEpisode ?: "1"
        }
        updateProgress(media, number)
    }

    private fun findNextIndex(): Int? {
        var i = currentEpisodeIndex + 1
        while (i < episodeArr.size) {
            val filler = PrefManager.getVal<Boolean>(PrefName.AutoSkipFiller) &&
                    (episodes[episodeArr[i]]?.filler ?: false)
            if (!filler) return i
            i++
        }
        return null
    }

    private fun nextEpisode() {
        if (!animeMode) return
        val next = findNextIndex()
        if (next == null) {
            toast(getString(R.string.no_next_episode))
        } else {
            changeEpisode(next)
        }
    }

    private fun previousEpisode() {
        if (!animeMode) return
        if (currentEpisodeIndex > 0) {
            changeEpisode(currentEpisodeIndex - 1)
        } else {
            snackString(getString(R.string.first_episode), this)
        }
    }

    private fun changeEpisode(index: Int) {
        if (!animeMode || index !in episodeArr.indices || index == currentEpisodeIndex) return
        changingServer = false
        val mp = mediaPlayer
        if (mp != null && !ended) {
            savePosition(mp.time)
            updateAniProgress(false)
        }
        mp?.pause()
        val prevKey = episodeArr.getOrNull(currentEpisodeIndex)
        val newKey = episodeArr[index]
        val target = episodes[newKey] ?: return
        media.anime?.selectedEpisode = newKey
        model.setMedia(media)
        model.epChanged.postValue(false)
        model.setEpisode(target, "change")
        model.onEpisodeClick(media, newKey, supportFragmentManager, false, prevKey ?: "", false)
    }

    /** Abre el selector de servidores/fuentes del episodio actual. */
    private fun sourceClick() {
        if (!animeMode || isFinishing || isDestroyed || supportFragmentManager.isStateSaved) return
        changingServer = true
        media.selected?.server = null
        mediaPlayer?.let { mp ->
            savePosition(mp.time)
            mp.pause()
        }
        media.selected?.let { model.saveSelected(media.id, it) }
        val epNum = episode?.number ?: media.anime?.selectedEpisode ?: "1"
        model.onEpisodeClick(media, epNum, supportFragmentManager, launch = false)
    }

    private fun setEpisodeButtonsVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        prevEpView.visibility = v
        nextEpView.visibility = v
        sourceView.visibility = v
    }

    private fun updateEpisodeButtons() {
        setEpisodeButtonsVisible(animeMode || episodeArr.isNotEmpty())
        prevEpView.alpha = if (currentEpisodeIndex > 0) 1f else 0.4f
        nextEpView.alpha = if (currentEpisodeIndex < episodeArr.size - 1) 1f else 0.4f
    }

    // --------------------------------------------------------------- Reproducción

    private fun ensurePlayer(): MediaPlayer {
        mediaPlayer?.let { return it }
        val options = arrayListOf(
            "--network-caching=2000",
            "--file-caching=2000",
            "--live-caching=1500",
            "--clock-jitter=0",
            "--clock-synchro=0",
            "--drop-late-frames",
            "--skip-frames",
            "--no-audio-time-stretch"
        )
        val vlc = LibVLC(this, options)
        libVLC = vlc
        val mp = MediaPlayer(vlc)
        mp.attachViews(videoLayout, null, false, false)
        mp.setEventListener(this)
        mediaPlayer = mp
        return mp
    }

    private fun buildVlcMedia(vlc: LibVLC, url: String): VlcMedia {
        val uri = Uri.parse(url)
        return when {
            // Archivos descargados guardados vía SAF (content://): LibVLC necesita el descriptor.
            uri.scheme == "content" -> {
                val afd = try {
                    contentResolver.openAssetFileDescriptor(uri, "r")
                } catch (e: Exception) {
                    Logger.log("VlcPlayer: no se pudo abrir $url: $e")
                    null
                }
                if (afd != null) {
                    openAfd = afd
                    VlcMedia(vlc, afd)
                } else {
                    VlcMedia(vlc, uri)
                }
            }
            // Ruta de archivo sin esquema
            uri.scheme.isNullOrEmpty() && url.startsWith("/") -> VlcMedia(vlc, Uri.fromFile(File(url)))
            else -> VlcMedia(vlc, uri)
        }
    }

    private fun closeAfd() {
        try {
            openAfd?.close()
        } catch (_: Exception) {
        }
        openAfd = null
    }

    private fun startPlayback(
        url: String,
        headers: Map<String, String>,
        startMs: Long = 0L,
        subtitles: List<Subtitle> = emptyList()
    ) {
        progress.visibility = View.VISIBLE
        errorView.visibility = View.GONE
        ended = false
        progressSaved = false
        lengthSaved = false
        settingsApplied = false
        currentVideoUrl = url
        currentHeaders = headers
        pendingSubtitles = subtitles
        voutCount = 0
        try {
            val mp = ensurePlayer()
            val vlc = libVLC ?: return
            mp.stop()
            closeAfd()

            val vlcMedia = buildVlcMedia(vlc, url)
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
            // Reanudar: tiempo de inicio en segundos
            if (startMs > 1000L) {
                vlcMedia.addOption(":start-time=${String.format(Locale.US, "%.3f", startMs / 1000.0)}")
            }
            // Decodificador por hardware si es posible (sin forzarlo); software si falla
            vlcMedia.setHWDecoderEnabled(!softwareDecoding, false)
            mp.media = vlcMedia
            vlcMedia.release()
            if (playWhenReady) mp.play()
            scheduleHideControls()
            handler.removeCallbacks(voutWatchdog)
            handler.postDelayed(voutWatchdog, 8000)
        } catch (e: Exception) {
            Logger.log("VlcPlayer: $e")
            progress.visibility = View.GONE
            errorView.visibility = View.VISIBLE
            errorView.text = getString(R.string.vlc_init_error, e.message ?: "")
            snackString(getString(R.string.vlc_init_error, e.message ?: ""), this)
        }
    }

    /** Si tras 8 s suena pero no hay salida de video (pantalla negra), reintenta con decodificación por software. */
    private val voutWatchdog = Runnable {
        val mp = mediaPlayer ?: return@Runnable
        if (voutCount == 0 && mp.isPlaying && mp.hasMedia()) {
            Logger.log("VlcPlayer: sin salida de video tras 8 s, reintentando con software")
            retryWithSoftware()
        }
    }

    /** Algunos servidores (p. ej. mp4upload) rechazan el video sin Referer: reintenta con el del dominio. */
    private fun retryWithReferer(): Boolean {
        if (refererRetried || currentVideoUrl.isBlank()) return false
        if (currentHeaders.keys.any { it.equals("Referer", true) }) return false
        val host = Uri.parse(currentVideoUrl).host ?: return false
        val root = host.split('.').takeLast(2).joinToString(".")
        val referer = if (root == "mp4upload.com") "https://www.mp4upload.com/" else "https://$root/"
        refererRetried = true
        val pos = mediaPlayer?.time ?: 0L
        Logger.log("VlcPlayer: reintentando con Referer=$referer")
        startPlayback(currentVideoUrl, currentHeaders + ("Referer" to referer), pos, pendingSubtitles)
        return true
    }

    /** Pantalla negra tras adelantar: si la imagen no vuelve en 3 s, cambia a decodificacion por software. */
    private val voutRecheck = Runnable {
        val mp = mediaPlayer ?: return@Runnable
        if (voutCount == 0 && mp.isPlaying && mp.videoTrack >= 0 && !ended) {
            Logger.log("VlcPlayer: sin imagen tras mover la posicion, usando software")
            retryWithSoftware()
        }
    }

    private fun retryWithSoftware(): Boolean {
        if (softwareRetried || currentVideoUrl.isBlank()) return false
        softwareRetried = true
        softwareDecoding = true
        val pos = mediaPlayer?.time ?: 0L
        startPlayback(currentVideoUrl, currentHeaders, pos, pendingSubtitles)
        return true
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
                mediaPlayer?.let { applyPerMediaSettings(it) }
                updateSeekBar()
            }

            MediaPlayer.Event.Paused -> {
                playPause.setImageResource(R.drawable.ic_round_play_arrow_24)
            }

            MediaPlayer.Event.EndReached -> {
                playPause.setImageResource(R.drawable.ic_round_play_arrow_24)
                onEnded()
            }

            MediaPlayer.Event.Vout -> {
                voutCount = event.voutCount
                Logger.log("VlcPlayer: Vout=$voutCount")
                handler.removeCallbacks(voutRecheck)
                if (voutCount == 0) handler.postDelayed(voutRecheck, 3000)
            }

            MediaPlayer.Event.EncounteredError -> {
                Logger.log("VlcPlayer: EncounteredError url=$currentVideoUrl software=$softwareDecoding")
                if (retryWithReferer()) return
                if (retryWithSoftware()) return
                progress.visibility = View.GONE
                errorView.visibility = View.VISIBLE
                errorView.text = getString(R.string.vlc_playback_error)
            }

            MediaPlayer.Event.TimeChanged, MediaPlayer.Event.LengthChanged -> {
                if (!seeking) updateSeekBar()
            }
        }
    }

    /** Velocidad, aspecto y subtítulos externos: se aplican una vez por cada medio. */
    private fun applyPerMediaSettings(mp: MediaPlayer) {
        if (settingsApplied) return
        settingsApplied = true
        mp.setRate(speeds[speedIndex])
        applyResize(mp)
        addExternalSubtitles(mp)
    }

    private fun addExternalSubtitles(mp: MediaPlayer) {
        val subs = pendingSubtitles
        if (subs.isEmpty()) return
        val wantSubs = PrefManager.getVal<Boolean>(PrefName.Subtitles)
        val langIndex = PrefManager.getVal<Int>(PrefName.SubLanguage)
        val lang = SUBTITLE_LANGUAGES.getOrNull(langIndex) ?: "English"
        val chosen = subs.find { it.language.contains(lang, ignoreCase = true) } ?: subs.firstOrNull()
        subs.forEach { sub ->
            try {
                val resolved = SubtitleUrlResolver.resolveSubtitleUrl(sub.file.url, currentVideoUrl)
                // 0 = IMedia.Slave.Type.Subtitle
                mp.addSlave(0, Uri.parse(resolved), wantSubs && sub === chosen)
            } catch (e: Exception) {
                Logger.log("VlcPlayer: subtítulo externo: $e")
            }
        }
    }

    private fun onEnded() {
        if (!animeMode || ended) return
        ended = true
        savePosition(0L) // terminado: la próxima vez empieza desde el principio
        updateAniProgress(true)
        if (PrefManager.getVal<Boolean>(PrefName.AutoPlay)) {
            if (interacted) {
                findNextIndex()?.let { changeEpisode(it) }
            } else {
                toast(getString(R.string.autoplay_cancelled))
            }
        }
    }

    private fun updateSeekBar() {
        val mp = mediaPlayer ?: return
        val length = mp.length.coerceAtLeast(0L)
        val time = mp.time.coerceAtLeast(0L)
        if (length > 0) {
            saveLength(length)
            seekBar.max = length.toInt().coerceAtLeast(1)
            seekBar.progress = time.toInt().coerceIn(0, seekBar.max)
            timeView.text = "${formatTime(time)} / ${formatTime(length)}"
        }
    }

    private fun seekStepMs(): Long =
        (PrefManager.getVal<Int>(PrefName.SeekTime) * 1000L).takeIf { it > 0L } ?: 10_000L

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

    // ------------------------------------------------------- Pistas / velocidad / aspecto

    private fun showTrackDialog(
        titleRes: Int,
        tracks: Array<MediaPlayer.TrackDescription>?,
        currentId: Int,
        onPick: (Int) -> Unit
    ) {
        val list = tracks?.toList().orEmpty()
        if (list.isEmpty()) {
            snackString(getString(R.string.vlc_no_tracks), this)
            return
        }
        val names = list.map { it.name ?: getString(R.string.vlc_track_n, it.id) }.toTypedArray()
        val selected = list.indexOfFirst { it.id == currentId }
        customAlertDialog().apply {
            setTitle(titleRes)
            singleChoiceItems(names, selected) { i -> onPick(list[i].id) }
            show()
        }
        showControls()
    }

    private fun showAudioTracks() {
        val mp = mediaPlayer ?: return
        showTrackDialog(R.string.vlc_audio, mp.getAudioTracks(), mp.getAudioTrack()) { id ->
            mp.setAudioTrack(id)
        }
    }

    private fun showSubtitleTracks() {
        val mp = mediaPlayer ?: return
        showTrackDialog(R.string.subtitles, mp.getSpuTracks(), mp.getSpuTrack()) { id ->
            mp.setSpuTrack(id)
        }
    }

    private fun speedLabel(): String = "${speeds[speedIndex]}x"

    private fun showSpeedDialog() {
        val names = speeds.map { "${it}x" }.toTypedArray()
        customAlertDialog().apply {
            setTitle(R.string.speed)
            singleChoiceItems(names, speedIndex) { i ->
                speedIndex = i
                if (animeMode) PrefManager.setCustomVal("${media.id}_speed", i)
                mediaPlayer?.setRate(speeds[i])
                speedView.text = speedLabel()
            }
            show()
        }
        showControls()
    }

    private fun applyResize(mp: MediaPlayer) {
        mp.setVideoScale(
            when (resizeMode) {
                1 -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                2 -> MediaPlayer.ScaleType.SURFACE_FILL
                else -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            }
        )
    }

    private fun cycleResize() {
        val mp = mediaPlayer ?: return
        resizeMode = if (resizeMode < 2) resizeMode + 1 else 0
        applyResize(mp)
        snackString(
            getString(
                when (resizeMode) {
                    1 -> R.string.vlc_aspect_zoom
                    2 -> R.string.vlc_aspect_stretch
                    else -> R.string.vlc_aspect_fit
                }
            ),
            this
        )
        if (animeMode) PrefManager.setCustomVal("${media.id}_fullscreenInt", resizeMode)
        showControls()
    }

    // ------------------------------------------------------------------- UI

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

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).let { c ->
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Respaldo para Android 10 con navegacion de 3 botones
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    // ------------------------------------------------------------ Ciclo de vida

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        if (playWhenReady) mediaPlayer?.play()
    }

    override fun onStop() {
        playWhenReady = mediaPlayer?.isPlaying == true
        mediaPlayer?.let { mp ->
            if (animeMode && !ended) {
                savePosition(mp.time)
                updateAniProgress(false)
            }
            mp.pause()
        }
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (animeMode) {
            // (la posición y el progreso ya se guardaron en onStop)
            // Avisa al extractor y detiene el servidor de torrents si estaba en uso
            val stoppedExtractor = extractor
            val stoppedVideo = video
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    stoppedExtractor?.onVideoStopped(stoppedVideo)
                } catch (_: Exception) {
                }
                try {
                    val torrentManager = Injekt.get<ani.dantotsu.torrent.TorrentServerManager>()
                    if (torrentManager.isRunning()) {
                        torrentManager.pauseActiveTorrent()
                        torrentManager.pruneCache()
                        torrentManager.stop()
                    }
                } catch (_: Exception) {
                }
                try {
                    ani.dantotsu.addons.torrent.TorrentServerService.stop()
                } catch (_: Exception) {
                }
            }
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        try {
            mediaPlayer?.setEventListener(null)
            mediaPlayer?.stop()
            mediaPlayer?.detachViews()
            mediaPlayer?.release()
        } catch (e: Exception) {
            Logger.log("VlcPlayer release: $e")
        }
        mediaPlayer = null
        libVLC?.release()
        libVLC = null
        closeAfd()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_HEADERS = "headers"

        /** Estado compartido para el modo anime: lo rellena quien lanza el reproductor. */
        var initialized = false
        lateinit var media: Media

        /** Posición (ms) a la que saltar al abrir el episodio (p. ej. desde un comentario). */
        var targetStartPosition: Long? = null

        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        private val SUBTITLE_LANGUAGES = arrayOf(
            "Albanian", "Arabic", "Bosnian", "Bulgarian", "Chinese", "Croatian", "Czech", "Danish", "Dutch", "English",
            "Estonian", "Finnish", "French", "Georgian", "German", "Greek", "Hebrew", "Hindi", "Indonesian", "Irish",
            "Italian", "Japanese", "Korean", "Lithuanian", "Luxembourgish", "Macedonian", "Mongolian", "Norwegian",
            "Polish", "Portuguese", "Punjabi", "Romanian", "Russian", "Serbian", "Slovak", "Slovenian", "Spanish",
            "Turkish", "Ukrainian", "Urdu", "Vietnamese"
        )
    }
}
