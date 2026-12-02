package ani.dantotsu.media.tmdb

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import ani.dantotsu.R
import ani.dantotsu.addons.stremio.StremioStreamResolver

class TmdbStreamsAdapter(
    private val streams: List<StremioStreamResolver.Stream>,
    private val onClick: (StremioStreamResolver.Stream) -> Unit
) : RecyclerView.Adapter<TmdbStreamsAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.streamName)
        val meta: TextView = v.findViewById(R.id.streamMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tmdb_stream, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = streams.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val s = streams[position]
        holder.name.text = s.name.ifBlank { s.title }.ifBlank { "Stream" }
        val bits = mutableListOf<String>()
        if (s.quality.isNotBlank()) bits += s.quality
        if (s.addonName.isNotBlank()) bits += s.addonName
        if (s.description.isNotBlank()) bits += s.description.take(60)
        holder.meta.text = bits.joinToString(" · ")
        holder.itemView.setOnClickListener { onClick(s) }
    }
}
