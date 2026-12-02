package ani.dantotsu.media.tmdb

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.R
import ani.dantotsu.addons.stremio.StremioStreamResolver
import ani.dantotsu.connections.tmdb.Tmdb
import ani.dantotsu.initActivity
import ani.dantotsu.media.player.VlcPlayerActivity
import ani.dantotsu.snackString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ficha de película o serie (TMDB) + lista de streams desde addons Stremio/Nuvio.
 * La reproducción real con LibVLC llega en la Parte 3; aquí se abre el stream
 * con el intent de video del sistema o se deja listo para el player interno.
 */
class TmdbDetailActivity : AppCompatActivity() {

    private var kind: Tmdb.MediaKind = Tmdb.MediaKind.MOVIE
    private var tmdbId: Int = 0
    private var item: Tmdb.TmdbItem? = null

    private lateinit var poster: ImageView
    private lateinit var backdrop: ImageView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var overview: TextView
    private lateinit var streamsList: RecyclerView
    private lateinit var streamsEmpty: TextView
    private lateinit var progress: ProgressBar
    private lateinit var streamsProgress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initActivity(this)
        setContentView(R.layout.activity_tmdb_detail)

        kind = when (intent.getStringExtra(EXTRA_KIND)) {
            "tv" -> Tmdb.MediaKind.TV
            else -> Tmdb.MediaKind.MOVIE
        }
        tmdbId = intent.getIntExtra(EXTRA_ID, 0)
        if (tmdbId == 0) {
            finish()
            return
        }

        poster = findViewById(R.id.tmdbDetailPoster)
        backdrop = findViewById(R.id.tmdbDetailBackdrop)
        title = findViewById(R.id.tmdbDetailTitle)
        meta = findViewById(R.id.tmdbDetailMeta)
        overview = findViewById(R.id.tmdbDetailOverview)
        streamsList = findViewById(R.id.tmdbStreamsList)
        streamsEmpty = findViewById(R.id.tmdbStreamsEmpty)
        progress = findViewById(R.id.tmdbDetailProgress)
        streamsProgress = findViewById(R.id.tmdbStreamsProgress)

        findViewById<View>(R.id.tmdbDetailBack).setOnClickListener { finish() }

        streamsList.layoutManager = LinearLayoutManager(this)

        loadDetails()
    }

    private fun loadDetails() {
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val details = withContext(Dispatchers.IO) { Tmdb.details(kind, tmdbId) }
            progress.visibility = View.GONE
            if (details == null) {
                snackString(R.string.tmdb_load_error_short, this@TmdbDetailActivity)
                finish()
                return@launch
            }
            item = details
            bind(details)
            loadStreams(details)
        }
    }

    private fun bind(d: Tmdb.TmdbItem) {
        title.text = d.title
        val bits = mutableListOf<String>()
        d.releaseDate?.take(4)?.let { bits += it }
        d.runtime?.let { bits += "${it} min" }
        d.numberOfSeasons?.let { bits += getString(R.string.tmdb_seasons, it) }
        if (d.voteAverage > 0) bits += String.format("%.1f ★", d.voteAverage)
        if (d.genres.isNotEmpty()) bits += d.genres.take(3).joinToString(", ")
        meta.text = bits.joinToString(" · ")
        overview.text = d.overview.ifBlank { getString(R.string.tmdb_no_overview) }
        val posterUrl = d.posterUrl("w500")
        if (posterUrl != null) {
            com.bumptech.glide.Glide.with(poster).load(posterUrl)
                .transition(com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade())
                .centerCrop().into(poster)
        }
        val backdropUrl = d.backdropUrl("w780")
        if (backdropUrl != null) {
            com.bumptech.glide.Glide.with(backdrop).load(backdropUrl)
                .transition(com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade())
                .centerCrop().into(backdrop)
        }
    }

    private fun loadStreams(d: Tmdb.TmdbItem) {
        streamsProgress.visibility = View.VISIBLE
        streamsEmpty.visibility = View.GONE
        lifecycleScope.launch {
            val streams = withContext(Dispatchers.IO) {
                StremioStreamResolver.resolve(
                    kind = kind,
                    tmdbId = d.id,
                    imdbId = d.imdbId,
                )
            }
            streamsProgress.visibility = View.GONE
            if (streams.isEmpty()) {
                streamsEmpty.visibility = View.VISIBLE
                streamsEmpty.setText(
                    if (ani.dantotsu.addons.stremio.StremioAddonManager.getEnabled().isEmpty())
                        R.string.tmdb_no_addons
                    else
                        R.string.tmdb_no_streams
                )
                streamsList.adapter = null
            } else {
                streamsList.adapter = TmdbStreamsAdapter(streams) { stream ->
                    try {
                        val intent = Intent(this@TmdbDetailActivity, VlcPlayerActivity::class.java).apply {
                            putExtra(VlcPlayerActivity.EXTRA_URL, stream.url)
                            putExtra(
                                VlcPlayerActivity.EXTRA_TITLE,
                                stream.name.ifBlank { stream.title }.ifBlank { item?.title.orEmpty() }
                            )
                            putExtra(
                                VlcPlayerActivity.EXTRA_HEADERS,
                                HashMap(stream.headers)
                            )
                        }
                        startActivity(intent)
                    } catch (e: Exception) {
                        snackString(getString(R.string.tmdb_open_stream_error, e.message ?: ""), this@TmdbDetailActivity)
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        const val EXTRA_ID = "id"
    }
}
