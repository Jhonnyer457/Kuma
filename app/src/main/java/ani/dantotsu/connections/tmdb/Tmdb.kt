package ani.dantotsu.connections.tmdb

import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Credencial de TMDB. Admite la clave API v3 (32 caracteres hex) o el
 * "Token de acceso de lectura" v4 (JWT que empieza por "eyJ").
 * Se guarda en la categoría Protected (misma que AniList/MAL), así que viaja
 * cifrada en la copia de seguridad.
 */
object Tmdb {
    const val BASE_URL = "https://api.themoviedb.org/3"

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

    /** Comprueba la credencial contra /configuration (endpoint ligero y sin efectos). */
    suspend fun check(key: String): CheckResult = withContext(Dispatchers.IO) {
        val clean = key.trim()
        if (clean.isEmpty()) return@withContext CheckResult.Rejected
        try {
            val url = if (isBearerToken(clean)) {
                "$BASE_URL/configuration"
            } else {
                "$BASE_URL/configuration?api_key=" + URLEncoder.encode(clean, "UTF-8")
            }
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Accept", "application/json")
                if (isBearerToken(clean)) {
                    conn.setRequestProperty("Authorization", "Bearer $clean")
                }
                when (val code = conn.responseCode) {
                    in 200..299 -> CheckResult.Valid
                    401, 403 -> CheckResult.Rejected
                    else -> CheckResult.Error("HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            CheckResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }
}
