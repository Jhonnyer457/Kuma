package ani.dantotsu.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.R
import ani.dantotsu.connections.tmdb.Tmdb
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade

class TmdbCatalogAdapter(
    private val onClick: (Tmdb.TmdbItem) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val rows = mutableListOf<Row>()

    sealed class Row {
        data class Header(val title: String) : Row()
        data class Item(val item: Tmdb.TmdbItem) : Row()
    }

    fun submit(sections: List<TmdbCatalogFragment.Section>) {
        rows.clear()
        sections.forEach { sec ->
            rows += Row.Header(sec.title)
            sec.items.forEach { rows += Row.Item(it) }
        }
        notifyDataSetChanged()
    }

    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is Row.Header

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is Row.Header) TYPE_HEADER else TYPE_ITEM

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(inflater.inflate(R.layout.item_tmdb_header, parent, false))
        } else {
            ItemVH(inflater.inflate(R.layout.item_tmdb_poster, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderVH).bind(row.title)
            is Row.Item -> (holder as ItemVH).bind(row.item)
        }
    }

    inner class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        private val title: TextView = v.findViewById(R.id.tmdbHeaderTitle)
        fun bind(text: String) {
            title.text = text
        }
    }

    inner class ItemVH(v: View) : RecyclerView.ViewHolder(v) {
        private val poster: ImageView = v.findViewById(R.id.tmdbPoster)
        private val name: TextView = v.findViewById(R.id.tmdbTitle)
        private val rating: TextView = v.findViewById(R.id.tmdbRating)

        fun bind(item: Tmdb.TmdbItem) {
            name.text = item.title
            rating.text = if (item.voteAverage > 0) String.format("%.1f", item.voteAverage) else ""
            val url = item.posterUrl("w342")
            if (url != null) {
                Glide.with(poster).load(url).transition(withCrossFade()).centerCrop().into(poster)
            } else {
                poster.setImageResource(R.drawable.ic_round_movie_filter_24)
            }
            itemView.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ITEM = 1
    }
}
