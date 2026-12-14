package pl.okty.panelenergii.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** Ustawienia, układ kafelków i ostatnie wartości – zapisywane w pamięci prywatnej aplikacji. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("panel", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            refreshMinutes = p.getInt("refreshMinutes", d.refreshMinutes),
            columns = p.getInt("columns", d.columns),
            tvColumns = p.getInt("tvColumns", d.tvColumns),
            seEnabled = p.getBoolean("seEnabled", d.seEnabled),
            seApiKey = p.getString("seApiKey", d.seApiKey) ?: "",
            seSiteId = p.getString("seSiteId", d.seSiteId) ?: "",
            tuyaEnabled = p.getBoolean("tuyaEnabled", d.tuyaEnabled),
            tuyaEndpoint = p.getString("tuyaEndpoint", d.tuyaEndpoint) ?: d.tuyaEndpoint,
            tuyaAccessId = p.getString("tuyaAccessId", d.tuyaAccessId) ?: "",
            tuyaSecret = p.getString("tuyaSecret", d.tuyaSecret) ?: "",
            tuyaDeviceIds = p.getString("tuyaDeviceIds", d.tuyaDeviceIds) ?: "",
            energaEnabled = p.getBoolean("energaEnabled", d.energaEnabled),
            energaUser = p.getString("energaUser", d.energaUser) ?: "",
            energaPass = p.getString("energaPass", d.energaPass) ?: "",
        )
    }

    fun saveSettings(s: AppSettings) {
        p.edit()
            .putInt("refreshMinutes", s.refreshMinutes)
            .putInt("columns", s.columns)
            .putInt("tvColumns", s.tvColumns)
            .putBoolean("seEnabled", s.seEnabled)
            .putString("seApiKey", s.seApiKey.trim())
            .putString("seSiteId", s.seSiteId.trim())
            .putBoolean("tuyaEnabled", s.tuyaEnabled)
            .putString("tuyaEndpoint", s.tuyaEndpoint)
            .putString("tuyaAccessId", s.tuyaAccessId.trim())
            .putString("tuyaSecret", s.tuyaSecret.trim())
            .putString("tuyaDeviceIds", s.tuyaDeviceIds.trim())
            .putBoolean("energaEnabled", s.energaEnabled)
            .putString("energaUser", s.energaUser.trim())
            .putString("energaPass", s.energaPass)
            .apply()
    }

    /** Stały, losowy identyfikator "urządzenia" wymagany przez API Energi. */
    fun energaDeviceToken(): String {
        p.getString("energaToken", null)?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val hex = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString("energaToken", hex).apply()
        return hex
    }

    fun loadLayout(): List<TileConfig> = try {
        val a = JSONArray(p.getString("layout", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            TileConfig(o.getString("id"), o.optInt("span", 1))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun saveLayout(layout: List<TileConfig>) {
        val a = JSONArray()
        layout.forEach { a.put(JSONObject().put("id", it.metricId).put("span", it.span)) }
        p.edit().putString("layout", a.toString()).apply()
    }

    fun suggestedAdded(source: Source): Boolean = p.getBoolean("suggested_${source.name}", false)
    fun setSuggestedAdded(source: Source) = p.edit().putBoolean("suggested_${source.name}", true).apply()

    fun loadMetrics(): List<Metric> = try {
        val a = JSONArray(p.getString("metrics", "[]"))
        List(a.length()) { Metric.fromJson(a.getJSONObject(it)) }.filterNotNull()
    } catch (e: Exception) {
        emptyList()
    }

    fun saveMetrics(metrics: Collection<Metric>) {
        val a = JSONArray()
        metrics.forEach { a.put(it.toJson()) }
        p.edit().putString("metrics", a.toString()).apply()
    }
}
