package ani.dantotsu.connections.tmdb

import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Cliente TMDB (v3).
 * Credencial: clave API v3 o token de lectura v4 (Bearer). Guardada en Protected.
 */
object Tmdb {
    const val BASE_URL = "https://api.themoviedb.org/3"
    const val IMAGE_BASE = "https://image.tmdb.org/t/p"

    var apiKey: String
        get() = PrefManager.getVal<String>(PrefName.TmdbApiKey).trim()
        set(value) = PrefManager.setVal(PrefName.TmdbApiKey, value.trim())

    val isConfigured: Boolean get() = apiKey.isNotEmpty()

    fun isBearerToken(key: String = apiKey) = key.startsWith("eyJ")

    sealed class CheckResult {
        object Valid : CheckResult()
        object Rejected : CheckResult()
        data class Error(val reason: String) : CheckResult()
    }

    /** Comprueba la credencial contra /configuration. */
    suspend fun check(key: String): CheckResult = withContext(Dispatchers.IO) {
        val clean = key.trim()
        if (clean.isEmpty()) return@withContext CheckResult.Rejected
        try {
            val body = request("/configuration", key = clean)
            if (body != null) CheckResult.Valid else CheckResult.Rejected
        } catch (e: HttpException) {
            when (e.code) {
                401, 403 -> CheckResult.Rejected
                else -> CheckResult.Error("HTTP ${e.code}")
            }
        } catch (e: Exception) {
            CheckResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    // ---------- Catálogos ----------

    enum class MediaKind { MOVIE, TV }

    data class TmdbItem(
        val id: Int,
        val title: String,
        val overview: String,
        val posterPath: String?,
        val backdropPath: String?,
        val releaseDate: String?,
        val voteAverage: Double,
        val mediaType: MediaKind,
        val originalTitle: String = title,
        val imdbId: String? = null,
        val genres: List<String> = emptyList(),
        val runtime: Int? = null,          // minutos (películas)
        val numberOfSeasons: Int? = null,  // series
        val numberOfEpisodes: Int? = null,
        val status: String? = null,
    ) {
        fun posterUrl(size: String = "w500"): String? =
            posterPath?.let { "$IMAGE_BASE/$size$it" }

        fun backdropUrl(size: String = "w780"): String? =
            backdropPath?.let { "$IMAGE_BASE/$size$it" }
    }

    data class PageResult(
        val page: Int,
        val totalPages: Int,
        val results: List<TmdbItem>,
    )

    suspend fun trending(kind: MediaKind, page: Int = 1): PageResult =
        listEndpoint(
            path = when (kind) {
                MediaKind.MOVIE -> "/trending/movie/week"
                MediaKind.TV -> "/trending/tv/week"
            },
            kind = kind,
            page = page
        )

    suspend fun popular(kind: MediaKind, page: Int = 1): PageResult =
        listEndpoint(
            path = when (kind) {
                MediaKind.MOVIE -> "/movie/popular"
                MediaKind.TV -> "/tv/popular"
            },
            kind = kind,
            page = page
        )

    suspend fun topRated(kind: MediaKind, page: Int = 1): PageResult =
        listEndpoint(
            path = when (kind) {
                MediaKind.MOVIE -> "/movie/top_rated"
                MediaKind.TV -> "/tv/top_rated"
            },
            kind = kind,
            page = page
        )

    suspend fun nowPlayingMovies(page: Int = 1): PageResult =
        listEndpoint("/movie/now_playing", MediaKind.MOVIE, page)

    suspend fun onTheAirSeries(page: Int = 1): PageResult =
        listEndpoint("/tv/on_the_air", MediaKind.TV, page)

    suspend fun search(kind: MediaKind, query: String, page: Int = 1): PageResult {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val path = when (kind) {
            MediaKind.MOVIE -> "/search/movie"
            MediaKind.TV -> "/search/tv"
        }
        return listEndpoint("$path?query=$q", kind, page)
    }

    suspend fun details(kind: MediaKind, id: Int): TmdbItem? = withContext(Dispatchers.IO) {
        try {
            val path = when (kind) {
                MediaKind.MOVIE -> "/movie/$id?append_to_response=external_ids"
                MediaKind.TV -> "/tv/$id?append_to_response=external_ids"
            }
            val json = request(path) ?: return@withContext null
            parseItem(JSONObject(json), kind, detailed = true)
        } catch (e: Exception) {
            Logger.log("Tmdb.details: $e")
            null
        }
    }

    suspend fun genres(kind: MediaKind): List<Pair<Int, String>> = withContext(Dispatchers.IO) {
        try {
            val path = when (kind) {
                MediaKind.MOVIE -> "/genre/movie/list"
                MediaKind.TV -> "/genre/tv/list"
            }
            val json = request(path) ?: return@withContext emptyList()
            val arr = JSONObject(json).optJSONArray("genres") ?: return@withContext emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                o.optInt("id") to o.optString("name")
            }
        } catch (e: Exception) {
            Logger.log("Tmdb.genres: $e")
            emptyList()
        }
    }

    suspend fun discoverByGenre(kind: MediaKind, genreId: Int, page: Int = 1): PageResult {
        val path = when (kind) {
            MediaKind.MOVIE -> "/discover/movie?with_genres=$genreId&sort_by=popularity.desc"
            MediaKind.TV -> "/discover/tv?with_genres=$genreId&sort_by=popularity.desc"
        }
        return listEndpoint(path, kind, page)
    }

    // ---------- Internos ----------

    private suspend fun listEndpoint(path: String, kind: MediaKind, page: Int): PageResult =
        withContext(Dispatchers.IO) {
            try {
                val sep = if (path.contains('?')) '&' else '?'
                val json = request("$path${sep}page=$page") ?: return@withContext emptyPage(page)
                val root = JSONObject(json)
                val results = root.optJSONArray("results") ?: JSONArray()
                val items = (0 until results.length()).mapNotNull { i ->
                    results.optJSONObject(i)?.let { parseItem(it, kind) }
                }
                PageResult(
                    page = root.optInt("page", page),
                    totalPages = root.optInt("total_pages", 1).coerceAtLeast(1),
                    results = items
                )
            } catch (e: Exception) {
                Logger.log("Tmdb.listEndpoint($path): $e")
                emptyPage(page)
            }
        }

    private fun emptyPage(page: Int) = PageResult(page, 1, emptyList())

    private fun parseItem(o: JSONObject, kind: MediaKind, detailed: Boolean = false): TmdbItem {
        val title = when (kind) {
            MediaKind.MOVIE -> o.optString("title").ifBlank { o.optString("original_title") }
            MediaKind.TV -> o.optString("name").ifBlank { o.optString("original_name") }
        }
        val original = when (kind) {
            MediaKind.MOVIE -> o.optString("original_title").ifBlank { title }
            MediaKind.TV -> o.optString("original_name").ifBlank { title }
        }
        val date = when (kind) {
            MediaKind.MOVIE -> o.optString("release_date").takeIf { it.isNotBlank() }
            MediaKind.TV -> o.optString("first_air_date").takeIf { it.isNotBlank() }
        }
        var imdb: String? = null
        if (detailed) {
            val ext = o.optJSONObject("external_ids")
            imdb = ext?.optString("imdb_id")?.takeIf { it.isNotBlank() && it != "null" }
        }
        val genreNames = mutableListOf<String>()
        o.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { genreNames.add(it) }
            }
        }
        return TmdbItem(
            id = o.optInt("id"),
            title = title,
            overview = o.optString("overview"),
            posterPath = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" },
            backdropPath = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" },
            releaseDate = date,
            voteAverage = o.optDouble("vote_average", 0.0),
            mediaType = kind,
            originalTitle = original,
            imdbId = imdb,
            genres = genreNames,
            runtime = if (kind == MediaKind.MOVIE) o.optInt("runtime").takeIf { it > 0 } else null,
            numberOfSeasons = if (kind == MediaKind.TV) o.optInt("number_of_seasons").takeIf { it > 0 } else null,
            numberOfEpisodes = if (kind == MediaKind.TV) o.optInt("number_of_episodes").takeIf { it > 0 } else null,
            status = o.optString("status").takeIf { it.isNotBlank() },
        )
    }

    class HttpException(val code: Int) : Exception("HTTP $code")

    /**
     * GET a TMDB. path empieza por `/`. Añade api_key o Bearer según la credencial.
     * Devuelve el cuerpo o null si la respuesta no es 2xx (excepto que lance HttpException en 4xx/5xx controlados).
     */
    suspend fun request(path: String, key: String = apiKey): String? = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw IllegalStateException("TMDB no configurado")
        val hasQuery = path.contains('?')
        val urlStr = if (isBearerToken(key)) {
            "$BASE_URL$path"
        } else {
            val sep = if (hasQuery) '&' else '?'
            "$BASE_URL$path${sep}api_key=" + URLEncoder.encode(key, "UTF-8")
        }
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            if (isBearerToken(key)) {
                conn.setRequestProperty("Authorization", "Bearer $key")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw HttpException(code)
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
