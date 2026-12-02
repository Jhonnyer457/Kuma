package ani.dantotsu.home

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.updatePaddingRelative
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import ani.dantotsu.R
import ani.dantotsu.connections.tmdb.Tmdb
import ani.dantotsu.media.tmdb.TmdbDetailActivity
import ani.dantotsu.navBarHeight
import ani.dantotsu.px
import ani.dantotsu.snackString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Catálogo de Películas o Series desde TMDB — rediseño visual estilo Kuma (Anime/Manga).
 *
 * Etapa UI.1:
 * - Carruseles horizontales por sección (en lugar de grid 2 columnas).
 * - Carátulas con esquinas redondeadas + badge de puntuación rosa + punto de estado.
 * - Encabezados de sección con flecha →.
 * - Datos 100% TMDB (nunca AniList).
 */
class TmdbCatalogFragment : Fragment() {

    private var kind: Tmdb.MediaKind = Tmdb.MediaKind.MOVIE
    private var recycler: RecyclerView? = null
    private var refresh: SwipeRefreshLayout? = null
    private var emptyView: TextView? = null
    private var progress: ProgressBar? = null
    private val sections = mutableListOf<Section>()
    private var adapter: TmdbCatalogAdapter? = null
    private var loaded = false

    data class Section(val title: String, val items: List<Tmdb.TmdbItem>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = when (arguments?.getString(ARG_KIND)) {
            "tv" -> Tmdb.MediaKind.TV
            else -> Tmdb.MediaKind.MOVIE
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = inflater.inflate(R.layout.fragment_tmdb_catalog, container, false)
        recycler = root.findViewById(R.id.tmdbRecycler)
        refresh = root.findViewById(R.id.tmdbRefresh)
        emptyView = root.findViewById(R.id.tmdbEmpty)
        progress = root.findViewById(R.id.tmdbProgress)

        // Vertical list of horizontal carousels (estilo Kuma)
        recycler?.layoutManager = LinearLayoutManager(requireContext())
        adapter = TmdbCatalogAdapter(
            onClick = { item ->
                startActivity(
                    Intent(requireContext(), TmdbDetailActivity::class.java).apply {
                        putExtra(
                            TmdbDetailActivity.EXTRA_KIND,
                            if (kind == Tmdb.MediaKind.MOVIE) "movie" else "tv"
                        )
                        putExtra(TmdbDetailActivity.EXTRA_ID, item.id)
                    }
                )
            },
            onHeaderClick = { /* TODO: abrir lista completa de la sección */ }
        )
        recycler?.adapter = adapter
        recycler?.updatePaddingRelative(bottom = navBarHeight + 80f.px)
        recycler?.clipToPadding = false

        refresh?.setOnRefreshListener { load(force = true) }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        load(force = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recycler = null
        refresh = null
        emptyView = null
        progress = null
        adapter = null
    }

    private fun load(force: Boolean) {
        if (!Tmdb.isConfigured) {
            progress?.visibility = View.GONE
            refresh?.isRefreshing = false
            emptyView?.visibility = View.VISIBLE
            emptyView?.setText(R.string.tmdb_not_configured_catalog)
            adapter?.submit(emptyList())
            return
        }
        if (!force && loaded && sections.isNotEmpty()) {
            progress?.visibility = View.GONE
            return
        }
        progress?.visibility = if (!loaded) View.VISIBLE else View.GONE
        emptyView?.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val trending = withContext(Dispatchers.IO) { Tmdb.trending(kind) }
                val popular = withContext(Dispatchers.IO) { Tmdb.popular(kind) }
                val top = withContext(Dispatchers.IO) { Tmdb.topRated(kind) }
                val extra = withContext(Dispatchers.IO) {
                    when (kind) {
                        Tmdb.MediaKind.MOVIE -> Tmdb.nowPlayingMovies()
                        Tmdb.MediaKind.TV -> Tmdb.onTheAirSeries()
                    }
                }

                sections.clear()
                if (trending.results.isNotEmpty()) {
                    sections += Section(getString(R.string.tmdb_trending), trending.results.take(14))
                }
                if (extra.results.isNotEmpty()) {
                    val title = when (kind) {
                        Tmdb.MediaKind.MOVIE -> getString(R.string.tmdb_now_playing)
                        Tmdb.MediaKind.TV -> getString(R.string.tmdb_on_the_air)
                    }
                    sections += Section(title, extra.results.take(14))
                }
                if (popular.results.isNotEmpty()) {
                    sections += Section(getString(R.string.tmdb_popular), popular.results.take(14))
                }
                if (top.results.isNotEmpty()) {
                    sections += Section(getString(R.string.tmdb_top_rated), top.results.take(14))
                }

                adapter?.submit(sections.toList())
                loaded = true
                emptyView?.visibility = if (sections.isEmpty()) View.VISIBLE else View.GONE
                if (sections.isEmpty()) emptyView?.setText(R.string.tmdb_empty)
            } catch (e: Exception) {
                snackString(
                    getString(R.string.tmdb_load_error, e.message ?: ""),
                    requireActivity()
                )
                emptyView?.visibility = View.VISIBLE
                emptyView?.setText(R.string.tmdb_load_error_short)
            } finally {
                progress?.visibility = View.GONE
                refresh?.isRefreshing = false
            }
        }
    }

    companion object {
        private const val ARG_KIND = "kind"

        fun movies(): TmdbCatalogFragment = TmdbCatalogFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, "movie") }
        }

        fun series(): TmdbCatalogFragment = TmdbCatalogFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, "tv") }
        }
    }
}
