package ani.dantotsu.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.R
import ani.dantotsu.connections.tmdb.Tmdb
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade

/**
 * Adapter estilo Kuma para catálogo TMDB (Películas / Series).
 * - Secciones verticales con encabezado + carrusel horizontal de carátulas redondeadas.
 * - Badges de puntuación y punto de estado como en Anime/Manga.
 */
class TmdbCatalogAdapter(
    private val onClick: (Tmdb.TmdbItem) -> Unit,
    private val onHeaderClick: ((String) -> Unit)? = null
) : RecyclerView.Adapter<TmdbCatalogAdapter.SectionVH>() {

    private val sections = mutableListOf<TmdbCatalogFragment.Section>()

    fun submit(newSections: List<TmdbCatalogFragment.Section>) {
        sections.clear()
        sections.addAll(newSections)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = sections.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SectionVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_tmdb_section, parent, false)
        return SectionVH(view)
    }

    override fun onBindViewHolder(holder: SectionVH, position: Int) {
        holder.bind(sections[position])
    }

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

                // Punto verde si tiene status "Released" / "Returning Series" etc.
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
