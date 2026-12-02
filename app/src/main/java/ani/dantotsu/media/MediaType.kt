package ani.dantotsu.media

interface Type {
    fun asText(): String
}

enum class MediaType : Type {
    ANIME,
    MANGA,
    NOVEL,
    MOVIE,
    SERIES;

    override fun asText(): String {
        return when (this) {
            ANIME -> "Anime"
            MANGA -> "Manga"
            NOVEL -> "Novel"
            MOVIE -> "Movie"
            SERIES -> "Series"
        }
    }

    companion object {
        fun fromText(string: String): MediaType? {
            return when (string) {
                "Anime" -> ANIME
                "Manga" -> MANGA
                "Novel" -> NOVEL
                "Movie", "Movies", "Películas", "Peliculas" -> MOVIE
                "Series", "TV", "Serie" -> SERIES
                else -> null
            }
        }
    }
}

enum class AddonType : Type {
    TORRENT,
    DOWNLOAD;

    override fun asText(): String {
        return when (this) {
            TORRENT -> "Torrent"
            DOWNLOAD -> "Download"
        }
    }

    companion object {
        fun fromText(string: String): AddonType? {
            return when (string) {
                "Torrent" -> TORRENT
                "Download" -> DOWNLOAD
                else -> null
            }
        }
    }
}
