package ani.dantotsu.media.player

import ani.dantotsu.util.Logger
import java.net.URI
import java.net.URLDecoder

/**
 * Utilidades de URL de subtítulos (independientes del motor de video).
 * Antes vivían en PlayerSubtitleManager (ExoPlayer); se conservan idénticas
 * porque las usan el descargador y los parsers de Aniyomi.
 */
object SubtitleUrlResolver {
    private val LOOPBACK = setOf("127.0.0.1", "localhost", "::1", "[::1]", "0.0.0.0")
    private fun String.isHttp() = startsWith("http://", true) || startsWith("https://", true)

    private fun decodeParam(raw: String): String? {
        val once = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
        if (once.isHttp()) return once
        return runCatching { URLDecoder.decode(once, "UTF-8") }.getOrNull()?.takeIf { it.isHttp() }
    }

    fun unwrapProxyUrl(url: String): String {
        var current = url
        repeat(5) {
            val uri = runCatching { URI(current) }.getOrNull() ?: return current
            if (uri.host !in LOOPBACK) return current
            current = uri.rawQuery.orEmpty().split('&')
                .mapNotNull { it.substringAfter('=', "").takeIf(String::isNotEmpty) }
                .firstNotNullOfOrNull { decodeParam(it) } ?: return current
        }
        return current
    }

    fun resolveSubtitleUrl(subtitleUrl: String, vararg baseUrls: String): String {
        val unwrapped = unwrapProxyUrl(subtitleUrl)
        val subtitleUri = runCatching { URI(unwrapped) }.getOrElse {
            Logger.log("Failed to parse subtitle URL '$unwrapped': ${it.message}")
            return unwrapped
        }
        if (subtitleUri.isAbsolute) return unwrapProxyUrl(subtitleUri.toString())

        baseUrls.forEach { baseUrl ->
            val resolved = runCatching {
                if (baseUrl.isBlank()) null else URI(baseUrl).resolve(subtitleUri).takeIf { it.isAbsolute }?.toString()
            }.getOrNull()
            if (!resolved.isNullOrBlank()) return unwrapProxyUrl(resolved)
        }
        return unwrapped
    }
}
