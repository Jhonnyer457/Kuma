package ani.dantotsu.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.R
import ani.dantotsu.connections.anilist.Anilist
import ani.dantotsu.connections.mal.MAL
import ani.dantotsu.connections.tmdb.Tmdb
import ani.dantotsu.loadImage
import ani.dantotsu.setSafeOnClickListener
import ani.dantotsu.settings.SettingsDialogFragment
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.statusBarHeight
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout

/**
 * Adapter estilo Kuma para catálogo TMDB (Películas / Series).
 *
 * Etapa UI.1: Secciones + carruseles de carátulas.
 * Etapa UI.2: Header con buscar + avatar, hero de tendencia y accesos rápidos.
 */
class TmdbCatalogAdapter(
    private val onClick: (Tmdb.TmdbItem) -> Unit,
    private val onHeaderClick: ((String) -> Unit)? = null,
    private val onSearchClick: (() -> Unit)? = null,
    private val onQuickAction: ((QuickAction) -> Unit)? = null,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    enum class QuickAction { GENRES, TOP_RATED, POPULAR, EXTRA }

    private val sections = mutableListOf<TmdbCatalogFragment.Section>()
    private var heroItem: Tmdb.TmdbItem? = null
    private var isMovie: Boolean = true
    private var headerBound = false

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_SECTION = 1
    }

    fun submit(
        newSections: List<TmdbCatalogFragment.Section>,
        hero: Tmdb.TmdbItem? = null,
        movie: Boolean = true
    ) {
        sections.clear()
        sections.addAll(newSections)
        heroItem = hero
        isMovie = movie
        headerBound = false
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = 1 + sections.size  // header + sections

    override fun getItemViewType(position: Int): Int =
        if (position == 0) TYPE_HEADER else TYPE_SECTION

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            TYPE_HEADER -> {
                val view = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_tmdb_page_header, parent, false)
                HeaderVH(view)
            }
            else -> {
                val view = LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_tmdb_section, parent, false)
                SectionVH(view)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is HeaderVH -> holder.bind()
            is SectionVH -> holder.bind(sections[position - 1])
        }
    }

    // ---------- Header (buscar + avatar + hero + quick) ----------
    inner class HeaderVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val titleContainer: View = itemView.findViewById(R.id.tmdbTitleContainer)
        private val searchBar: TextInputLayout = itemView.findViewById(R.id.tmdbSearchBar)
        private val searchText: View = itemView.findViewById(R.id.tmdbSearchBarText)
        private val avatarContainer: MaterialCardView = itemView.findViewById(R.id.tmdbUserAvatarContainer)
        private val avatar: ImageView = itemView.findViewById(R.id.tmdbUserAvatar)

        private val heroCard: View = itemView.findViewById(R.id.tmdbHeroCard)
        private val heroImage: ImageView = itemView.findViewById(R.id.tmdbHeroImage)
        private val heroTitle: TextView = itemView.findViewById(R.id.tmdbHeroTitle)
        private val heroScore: TextView = itemView.findViewById(R.id.tmdbHeroScore)
        private val heroMeta: TextView = itemView.findViewById(R.id.tmdbHeroMeta)
        private val heroOverview: TextView = itemView.findViewById(R.id.tmdbHeroOverview)

        private val quickGenres: View = itemView.findViewById(R.id.tmdbQuickGenres)
        private val quickTop: View = itemView.findViewById(R.id.tmdbQuickTopRated)
        private val quickPopular: View = itemView.findViewById(R.id.tmdbQuickPopular)
        private val quickExtra: View = itemView.findViewById(R.id.tmdbQuickExtra)
        private val quickExtraLabel: TextView = itemView.findViewById(R.id.tmdbQuickExtraLabel)

        fun bind() {
            // Padding superior para status bar (solo una vez visualmente)
            titleContainer.updatePadding(top = statusBarHeight + 8)

            // Estilo semitransparente como en Anime
            val color = itemView.context.getThemeColor(android.R.attr.windowBackground)
            searchBar.boxBackgroundColor = (color and 0x00FFFFFF) or 0x28000000
            avatarContainer.setCardBackgroundColor((color and 0x00FFFFFF) or 0x28000000)

            searchBar.hint = itemView.context.getString(R.string.search)
            searchText.setOnClickListener { onSearchClick?.invoke() }

            // Avatar: AniList / MAL o icono settings
            val rescueMode: Boolean = PrefManager.getVal(PrefName.RescueMode)
            val avatarUrl = if (rescueMode) MAL.avatar else Anilist.avatar
            if (avatarUrl != null) {
                avatar.loadImage(avatarUrl)
                avatar.imageTintList = null
            } else {
                avatar.setImageResource(R.drawable.ic_round_settings_24)
            }
            avatar.setSafeOnClickListener {
                val dialog = SettingsDialogFragment.newInstance(SettingsDialogFragment.Companion.PageType.ANIME)
                dialog.show((it.context as AppCompatActivity).supportFragmentManager, "dialog")
            }

            // Hero
            val hero = heroItem
            if (hero != null) {
                heroCard.visibility = View.VISIBLE
                heroTitle.text = hero.title
                if (hero.voteAverage > 0) {
                    heroScore.text = String.format("%.1f★", hero.voteAverage)
                    heroScore.visibility = View.VISIBLE
                } else {
                    heroScore.visibility = View.GONE
                }

                val year = hero.releaseDate?.take(4).orEmpty()
                val genres = hero.genres.take(3).joinToString(", ")
                val status = hero.status.orEmpty()
                val metaParts = listOfNotNull(
                    year.takeIf { it.isNotBlank() },
                    genres.takeIf { it.isNotBlank() },
                    status.takeIf { it.isNotBlank() }
                )
                heroMeta.text = metaParts.joinToString(" · ")
                heroMeta.visibility = if (metaParts.isEmpty()) View.GONE else View.VISIBLE

                val overview = hero.overview.trim()
                if (overview.isNotBlank()) {
                    heroOverview.text = overview
                    heroOverview.visibility = View.VISIBLE
                } else {
                    heroOverview.visibility = View.GONE
                }

                val url = hero.backdropUrl("w780") ?: hero.posterUrl("w500")
                if (url != null) {
                    Glide.with(heroImage)
                        .load(url)
                        .transition(withCrossFade())
                        .centerCrop()
                        .into(heroImage)
                } else {
                    heroImage.setImageResource(R.drawable.ic_round_movie_filter_24)
                }

                heroCard.setOnClickListener { onClick(hero) }
            } else {
                heroCard.visibility = View.GONE
            }

            // Quick access labels
            quickExtraLabel.text = if (isMovie) {
                itemView.context.getString(R.string.tmdb_now_playing)
            } else {
                itemView.context.getString(R.string.tmdb_on_the_air)
            }

            quickGenres.setOnClickListener { onQuickAction?.invoke(QuickAction.GENRES) }
            quickTop.setOnClickListener { onQuickAction?.invoke(QuickAction.TOP_RATED) }
            quickPopular.setOnClickListener { onQuickAction?.invoke(QuickAction.POPULAR) }
            quickExtra.setOnClickListener { onQuickAction?.invoke(QuickAction.EXTRA) }
        }
    }

    // ---------- Sección (encabezado + carrusel) ----------
    inner class SectionVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val headerTitle: TextView = itemView.findViewById(R.id.tmdbHeaderTitle)
        private val headerArrow: View = itemView.findViewById(R.id.tmdbHeaderArrow)
        private val carousel: RecyclerView = itemView.findViewById(R.id.tmdbCarousel)

        init {
            carousel.layoutManager = LinearLayoutManager(
                itemView.context, LinearLayoutManager.HORIZONTAL, false
            )
            carousel.isNestedScrollingEnabled = false
        }

        fun bind(section: TmdbCatalogFragment.Section) {
            headerTitle.text = section.title
            headerArrow.setOnClickListener { onHeaderClick?.invoke(section.title) }
            headerTitle.setOnClickListener { onHeaderClick?.invoke(section.title) }

            val posterAdapter = PosterAdapter(section.items, onClick)
            carousel.adapter = posterAdapter
        }
    }

    /** Adapter interno para las carátulas de un carrusel. */
    private class PosterAdapter(
        private val items: List<Tmdb.TmdbItem>,
        private val onClick: (Tmdb.TmdbItem) -> Unit
    ) : RecyclerView.Adapter<PosterAdapter.PosterVH>() {

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PosterVH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_tmdb_poster, parent, false)
            return PosterVH(v)
        }

        override fun onBindViewHolder(holder: PosterVH, position: Int) {
            holder.bind(items[position])
        }

        inner class PosterVH(v: View) : RecyclerView.ViewHolder(v) {
            private val poster: ImageView = v.findViewById(R.id.tmdbPoster)
            private val title: TextView = v.findViewById(R.id.tmdbTitle)
            private val rating: TextView = v.findViewById(R.id.tmdbRating)
            private val scoreContainer: View = v.findViewById(R.id.tmdbScoreContainer)
            private val statusDot: View = v.findViewById(R.id.tmdbStatusDot)

            fun bind(item: Tmdb.TmdbItem) {
                title.text = item.title

                if (item.voteAverage > 0) {
                    rating.text = String.format("%.1f★", item.voteAverage)
                    scoreContainer.visibility = View.VISIBLE
                } else {
                    scoreContainer.visibility = View.GONE
                }

                statusDot.visibility = if (!item.status.isNullOrBlank()) View.VISIBLE else View.GONE

                val url = item.posterUrl("w342")
                if (url != null) {
                    Glide.with(poster)
                        .load(url)
                        .transition(withCrossFade())
                        .centerCrop()
                        .into(poster)
                } else {
                    poster.setImageResource(R.drawable.ic_round_movie_filter_24)
                }

                itemView.setOnClickListener { onClick(item) }
            }
        }
    }
}

/** Extensión local para color de tema (evita dependencia extra). */
private fun android.content.Context.getThemeColor(attr: Int): Int {
    val a = obtainStyledAttributes(intArrayOf(attr))
    val color = a.getColor(0, 0)
    a.recycle()
    return color
}
