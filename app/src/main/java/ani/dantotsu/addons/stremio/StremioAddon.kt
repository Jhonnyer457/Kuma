package ani.dantotsu.addons.stremio

import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Addon de Stremio / Nuvio identificado por la URL de su `manifest.json`.
 * Se guarda como JSON en [PrefName.StremioAddons] (categoría General), por lo que
 * entra automáticamente en la copia de seguridad junto a los repos de extensiones.
 */
data class StremioAddon(
    val url: String,
    val name: String,
    val enabled: Boolean = true,
    val version: String = "",
    val description: String = "",
    val types: List<String> = emptyList(),
    val resources: List<String> = emptyList(),
)

sealed class AddonAddResult {
    data class Added(val addon: StremioAddon) : AddonAddResult()
    object InvalidUrl : AddonAddResult()
    object Duplicate : AddonAddResult()
    data class Unreachable(val reason: String) : AddonAddResult()
    object InvalidManifest : AddonAddResult()
}

object StremioAddonManager {

    // ---------- Persistencia ----------

    fun getAll(): List<StremioAddon> {
        val raw = PrefManager.getVal<String>(PrefName.StremioAddons)
        return parseList(raw)
    }

    fun getEnabled(): List<StremioAddon> = getAll().filter { it.enabled }

    private fun saveAll(list: List<StremioAddon>) {
        PrefManager.setVal(PrefName.StremioAddons, serializeList(list))
    }

    fun setEnabled(url: String, enabled: Boolean) {
        saveAll(getAll().map { if (it.url == url) it.copy(enabled = enabled) else it })
    }

    fun remove(url: String) {
        saveAll(getAll().filterNot { it.url == url })
    }

    // ---------- Alta de addons ----------

    /**
     * Normaliza lo que pega el usuario a una URL https de `manifest.json`.
     * Acepta `stremio://`, `https://…/manifest.json` y la URL base del addon.
     */
    fun normalizeUrl(input: String): String? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("stremio://", ignoreCase = true)) {
            s = "https://" + s.substring("stremio://".length)
        }
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
            return null
        }
        s = s.substringBefore('#')
        val query = if (s.contains('?')) "?" + s.substringAfter('?') else ""
        var base = s.substringBefore('?').trimEnd('/')
        if (!base.endsWith("/manifest.json", ignoreCase = true)) {
            base += "/manifest.json"
        }
        val full = base + query
        return try {
            val u = URL(full)
            if (u.host.isNullOrBlank()) null else full
        } catch (_: Exception) {
            null
        }
    }

    /** Descarga y valida el manifiesto; si es correcto lo guarda (activado). */
    suspend fun add(input: String): AddonAddResult {
        val url = normalizeUrl(input) ?: return AddonAddResult.InvalidUrl
        if (getAll().any { it.url.equals(url, ignoreCase = true) }) return AddonAddResult.Duplicate

        val body = try {
            withContext(Dispatchers.IO) { download(url) }
        } catch (e: Exception) {
            Logger.log("StremioAddonManager: no se pudo descargar $url: $e")
            return AddonAddResult.Unreachable(e.message ?: e.javaClass.simpleName)
        }

        val addon = try {
            val json = JSONObject(body)
            val id = json.optString("id")
            val name = json.optString("name")
            // Un manifiesto de Stremio siempre trae id, name y resources.
            if (id.isBlank() || name.isBlank() || !json.has("resources")) {
                return AddonAddResult.InvalidManifest
            }
            StremioAddon(
                url = url,
                name = name,
                enabled = true,
                version = json.optString("version"),
                description = json.optString("description"),
                types = json.optJSONArray("types").toStringList(),
                resources = json.optJSONArray("resources").resourceNames(),
            )
        } catch (e: Exception) {
            Logger.log("StremioAddonManager: manifiesto invalido en $url: $e")
            return AddonAddResult.InvalidManifest
        }

        saveAll(getAll() + addon)
        return AddonAddResult.Added(addon)
    }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty(
                "User-Agent",
                PrefManager.getVal<String>(PrefName.DefaultUserAgent)
            )
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- JSON ----------

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
    }

    /** `resources` puede ser ["stream"] o [{"name":"stream",...}]. */
    private fun JSONArray?.resourceNames(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            when (val v = opt(i)) {
                is String -> v
                is JSONObject -> v.optString("name")
                else -> null
            }?.takeIf { it.isNotBlank() }
        }.distinct()
    }

    fun serializeList(list: List<StremioAddon>): String {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject()
                    .put("url", a.url)
                    .put("name", a.name)
                    .put("enabled", a.enabled)
                    .put("version", a.version)
                    .put("description", a.description)
                    .put("types", JSONArray(a.types))
                    .put("resources", JSONArray(a.resources))
            )
        }
        return arr.toString()
    }

    fun parseList(raw: String?): List<StremioAddon> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url")
                if (url.isBlank()) return@mapNotNull null
                StremioAddon(
                    url = url,
                    name = o.optString("name").ifBlank { url },
                    enabled = o.optBoolean("enabled", true),
                    version = o.optString("version"),
                    description = o.optString("description"),
                    types = o.optJSONArray("types").toStringList(),
                    resources = o.optJSONArray("resources").toStringList(),
                )
            }
        } catch (e: Exception) {
            Logger.log("StremioAddonManager: JSON guardado ilegible: $e")
            emptyList()
        }
    }
}
