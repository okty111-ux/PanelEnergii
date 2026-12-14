package pl.okty.panelenergii.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class Source(val label: String, val color: Long) {
    SOLAREDGE("SolarEdge", 0xFFFF8F00),
    TUYA("Tuya", 0xFF1E88E5),
    ENERGA("Energa", 0xFF43A047),
}

/** Jedna wartość, którą można pokazać na kafelku. */
data class Metric(
    val id: String,
    val source: Source,
    val title: String,
    val value: String,
    val unit: String = "",
    val subtitle: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /** Opcjonalny mini-wykres (np. moc w ciągu dnia, pobór godzinowy). */
    val series: List<Float>? = null,
    /** Dodawany automatycznie przy pierwszym uruchomieniu. */
    val suggested: Boolean = false,
    /** Dla przełączników Tuya: aktualny stan (kliknięcie kafelka go odwraca). null = tylko odczyt. */
    val toggle: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("source", source.name); put("title", title)
        put("value", value); put("unit", unit); put("subtitle", subtitle)
        put("updatedAt", updatedAt); put("suggested", suggested)
        toggle?.let { put("toggle", it) }
        series?.let { s -> put("series", JSONArray().apply { s.forEach { put(it.toDouble()) } }) }
    }

    companion object {
        fun fromJson(o: JSONObject): Metric? = try {
            val arr = o.optJSONArray("series")
            Metric(
                id = o.getString("id"),
                source = Source.valueOf(o.getString("source")),
                title = o.optString("title"),
                value = o.optString("value"),
                unit = o.optString("unit"),
                subtitle = o.optString("subtitle"),
                updatedAt = o.optLong("updatedAt"),
                series = arr?.let { a -> List(a.length()) { a.optDouble(it, 0.0).toFloat() } },
                suggested = o.optBoolean("suggested"),
                toggle = if (o.has("toggle")) o.optBoolean("toggle") else null,
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** Pozycja kafelka na pulpicie. span = ile kolumn zajmuje. */
data class TileConfig(val metricId: String, val span: Int = 1)

data class AppSettings(
    val refreshMinutes: Int = 5,
    val columns: Int = 2,
    /** Liczba kolumn, gdy aplikacja działa na telewizorze. */
    val tvColumns: Int = 4,

    val seEnabled: Boolean = false,
    val seApiKey: String = "",
    val seSiteId: String = "",

    val tuyaEnabled: Boolean = false,
    val tuyaEndpoint: String = "https://openapi.tuyaeu.com",
    val tuyaAccessId: String = "",
    val tuyaSecret: String = "",
    /** Opcjonalnie: ID urządzeń po przecinku. Puste = wszystkie z połączonego konta aplikacji. */
    val tuyaDeviceIds: String = "",

    val energaEnabled: Boolean = false,
    val energaUser: String = "",
    val energaPass: String = "",
)

/** Zapis ustawień do JSON – używany przy przesyłaniu ustawień z telefonu na telewizor. */
fun AppSettings.toJson(): JSONObject = JSONObject().apply {
    put("refreshMinutes", refreshMinutes); put("columns", columns); put("tvColumns", tvColumns)
    put("seEnabled", seEnabled); put("seApiKey", seApiKey); put("seSiteId", seSiteId)
    put("tuyaEnabled", tuyaEnabled); put("tuyaEndpoint", tuyaEndpoint)
    put("tuyaAccessId", tuyaAccessId); put("tuyaSecret", tuyaSecret); put("tuyaDeviceIds", tuyaDeviceIds)
    put("energaEnabled", energaEnabled); put("energaUser", energaUser); put("energaPass", energaPass)
}

fun appSettingsFromJson(o: JSONObject, keep: AppSettings): AppSettings = AppSettings(
    refreshMinutes = o.optInt("refreshMinutes", keep.refreshMinutes),
    columns = o.optInt("columns", keep.columns),
    tvColumns = o.optInt("tvColumns", keep.tvColumns),
    seEnabled = o.optBoolean("seEnabled", keep.seEnabled),
    seApiKey = o.optString("seApiKey", keep.seApiKey),
    seSiteId = o.optString("seSiteId", keep.seSiteId),
    tuyaEnabled = o.optBoolean("tuyaEnabled", keep.tuyaEnabled),
    tuyaEndpoint = o.optString("tuyaEndpoint", keep.tuyaEndpoint),
    tuyaAccessId = o.optString("tuyaAccessId", keep.tuyaAccessId),
    tuyaSecret = o.optString("tuyaSecret", keep.tuyaSecret),
    tuyaDeviceIds = o.optString("tuyaDeviceIds", keep.tuyaDeviceIds),
    energaEnabled = o.optBoolean("energaEnabled", keep.energaEnabled),
    energaUser = o.optString("energaUser", keep.energaUser),
    energaPass = o.optString("energaPass", keep.energaPass),
)

// ---------- formatowanie ----------

private val PL: Locale = Locale.forLanguageTag("pl-PL")

fun fmt(v: Double, decimals: Int): String = String.format(PL, "%.${decimals}f", v)

/** W -> "850 W" albo "3,45 kW" */
fun fmtPower(w: Double?): Pair<String, String> = when {
    w == null || w.isNaN() -> "—" to ""
    kotlin.math.abs(w) >= 1000 -> fmt(w / 1000.0, 2) to "kW"
    else -> fmt(w, 0) to "W"
}

/** Wh -> kWh / MWh */
fun fmtEnergyWh(wh: Double?): Pair<String, String> = when {
    wh == null || wh.isNaN() -> "—" to ""
    wh >= 1_000_000 -> fmt(wh / 1_000_000.0, 2) to "MWh"
    wh >= 100_000 -> fmt(wh / 1000.0, 0) to "kWh"
    else -> fmt(wh / 1000.0, 2) to "kWh"
}
