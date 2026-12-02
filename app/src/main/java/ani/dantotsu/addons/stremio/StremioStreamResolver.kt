package ani.dantotsu.addons.stremio

import ani.dantotsu.connections.tmdb.Tmdb
import ani.dantotsu.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resuelve streams de películas/series consultando los addons Stremio/Nuvio activos.
 *
 * Convención Stremio:
 *   GET {base}/stream/{type}/{id}.json
 *   type = "movie" | "series"
 *   id   = preferiblemente "ttXXXXXXX" (IMDB); muchos addons también aceptan "tmdb:ID"
 */
object StremioStreamResolver {

    data class Stream(
        val url: String,
        val name: String,
        val title: String = "",
        val description: String = "",
        val quality: String = "",
        val addonName: String = "",
        val headers: Map<String, String> = emptyMap(),
        val behaviorHints: Map<String, String> = emptyMap(),
    )

    /**
     * Busca streams en todos los addons habilitados que declaren el recurso "stream"
     * y el tipo movie/series (si el manifiesto lo indica).
     */
    suspend fun resolve(
        kind: Tmdb.MediaKind,
        tmdbId: Int,
        imdbId: String?,
        season: Int? = null,
        episode: Int? = null,
    ): List<Stream> = withContext(Dispatchers.IO) {
        val type = when (kind) {
            Tmdb.MediaKind.MOVIE -> "movie"
            Tmdb.MediaKind.TV -> "series"
        }
        val ids = buildList {
            if (!imdbId.isNullOrBlank()) {
                if (kind == Tmdb.MediaKind.TV && season != null && episode != null) {
                    add("$imdbId:$season:$episode")
                } else {
                    add(imdbId)
                }
            }
            // Fallback que algunos addons entienden
            if (kind == Tmdb.MediaKind.TV && season != null && episode != null) {
                add("tmdb:$tmdbId:$season:$episode")
            } else {
                add("tmdb:$tmdbId")
            }
        }.distinct()

        val addons = StremioAddonManager.getEnabled()
            .filter { addon ->
                val resources = addon.resources.map { it.lowercase() }
                resources.isEmpty() || "stream" in resources
            }

        if (addons.isEmpty()) return@withContext emptyList()

        coroutineScope {
            addons.flatMap { addon ->
                ids.map { id ->
                    async {
                        try {
                            fetchStreams(addon, type, id)
                        } catch (e: Exception) {
                            Logger.log("StremioStreamResolver ${addon.name} $type/$id: $e")
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
                .distinctBy { it.url }
                .sortedByDescending { qualityScore(it.quality.ifBlank { it.name }) }
        }
    }

    private fun qualityScore(q: String): Int {
        val s = q.lowercase()
        return when {
            "4k" in s || "2160" in s -> 400
            "1080" in s || "fhd" in s || "full hd" in s -> 300
            "720" in s || "hd" in s -> 200
            "480" in s || "sd" in s -> 100
            else -> 50
        }
    }

    private fun fetchStreams(addon: StremioAddon, type: String, id: String): List<Stream> {
        val base = addon.url
            .removeSuffix("/")
            .removeSuffix("/manifest.json")
            .removeSuffix("/")
        val urlStr = "$base/stream/$type/$id.json"
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 12_000
            conn.readTimeout = 18_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Kuma/Stremio")
            val code = conn.responseCode
            if (code !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val streams = root.optJSONArray("streams") ?: return emptyList()
            return (0 until streams.length()).mapNotNull { i ->
                parseStream(streams.optJSONObject(i) ?: return@mapNotNull null, addon.name)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseStream(o: JSONObject, addonName: String): Stream? {
        // url directa o infoHash (torrent) — de momento solo http(s)
        val url = o.optString("url").takeIf { it.startsWith("http") }
            ?: o.optJSONObject("behaviorHints")?.optString("bingeGroup") // no
            ?: return null

        val name = o.optString("name").ifBlank { o.optString("title") }.ifBlank { "Stream" }
        val title = o.optString("title")
        val desc = o.optString("description")

        val headers = mutableMapOf<String, String>()
        o.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")?.let { req ->
            req.keys().forEach { k -> headers[k] = req.optString(k) }
        }
        // Algunos addons ponen headers en la raíz
        o.optJSONObject("headers")?.let { h ->
            h.keys().forEach { k -> headers[k] = h.optString(k) }
        }

        val quality = extractQuality(name, title, desc)

        return Stream(
            url = url,
            name = name,
            title = title,
            description = desc,
            quality = quality,
            addonName = addonName,
            headers = headers,
        )
    }

    private fun extractQuality(vararg texts: String): String {
        val joined = texts.joinToString(" ")
        val patterns = listOf("4K", "2160p", "1080p", "720p", "480p", "360p", "HD", "SD")
        for (p in patterns) {
            if (joined.contains(p, ignoreCase = true)) return p
        }
        return ""
    }
}
