package pl.okty.panelenergii.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import pl.okty.panelenergii.data.Metric
import pl.okty.panelenergii.data.Source
import pl.okty.panelenergii.data.fmt
import java.io.IOException
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/**
 * Tuya Cloud OpenAPI (projekt w iot.tuya.com: Access ID + Access Secret).
 * Podpis HMAC-SHA256 wg dokumentacji Tuya (ten sam algorytm co tuya-connector-python).
 */
class TuyaSource(
    endpoint: String,
    private val accessId: String,
    private val secret: String,
    private val deviceIds: List<String>,
) {
    private val base = endpoint.trimEnd('/')
    private var token: String = ""
    private var tokenExpiry = 0L

    private data class Spec(val type: String, val unit: String, val scale: Int, val writable: Boolean = false)

    private val specCache = mutableMapOf<String, Map<String, Spec>>()

    private fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun hmac(msg: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        return mac.doFinal(msg.toByteArray()).joinToString("") { "%02X".format(it) }
    }

    private fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        retry: Boolean = true,
        body: String? = null,
    ): JSONObject {
        val isTokenCall = path.startsWith("/v1.0/token")
        val tok = if (isTokenCall) "" else ensureToken()
        val q = query.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
        val urlPath = if (q.isEmpty()) path else "$path?$q"
        val t = System.currentTimeMillis().toString()
        val method = if (body != null) "POST" else "GET"
        val stringToSign = "$method\n${sha256Hex(body ?: "")}\n\n$urlPath"
        val sign = hmac(accessId + tok + t + stringToSign)

        val req = Request.Builder().url(base + urlPath)
            .header("client_id", accessId)
            .header("sign", sign)
            .header("t", t)
            .header("sign_method", "HMAC-SHA256")
            .apply { if (tok.isNotEmpty()) header("access_token", tok) }
            .apply {
                if (body != null) post(body.toRequestBody("application/json".toMediaType())) else get()
            }
            .build()

        val json = Http.client.getJson(req)
        if (!json.optBoolean("success")) {
            val code = json.optInt("code")
            // 1010 / 1011 = token nieważny lub wygasł
            if (!isTokenCall && retry && (code == 1010 || code == 1011)) {
                token = ""; tokenExpiry = 0
                return request(path, query, retry = false, body = body)
            }
            val hint = when (code) {
                1004 -> " – zły Access Secret albo zegar telefonu"
                1106 -> " – brak uprawnień (połącz konto aplikacji w projekcie)"
                28841105 -> " – wygasła subskrypcja IoT Core w projekcie Tuya"
                else -> ""
            }
            throw IOException("Tuya: ${json.optString("msg")} (kod $code)$hint")
        }
        return json
    }

    private fun ensureToken(): String {
        if (token.isNotEmpty() && System.currentTimeMillis() < tokenExpiry - 60_000) return token
        val r = request("/v1.0/token", mapOf("grant_type" to "1")).getJSONObject("result")
        token = r.getString("access_token")
        tokenExpiry = System.currentTimeMillis() + r.optLong("expire_time", 7200) * 1000
        return token
    }

    private fun specsFor(deviceId: String): Map<String, Spec> = specCache.getOrPut(deviceId) {
        try {
            val r = request("/v1.0/devices/$deviceId/specifications").getJSONObject("result")
            val writable = mutableSetOf<String>()
            r.optJSONArray("functions")?.let { f ->
                for (i in 0 until f.length()) writable += f.getJSONObject(i).optString("code")
            }
            val st = r.optJSONArray("status") ?: JSONArray()
            (0 until st.length()).associate { i ->
                val o = st.getJSONObject(i)
                val values = try {
                    JSONObject(o.optString("values", "{}"))
                } catch (e: Exception) {
                    JSONObject()
                }
                val code = o.getString("code")
                code to Spec(o.optString("type"), values.optString("unit"), values.optInt("scale", 0), code in writable)
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /** Wysyła komendę do urządzenia, np. włącz/wyłącz przełącznik. */
    suspend fun sendCommand(deviceId: String, code: String, value: Boolean) = withContext(Dispatchers.IO) {
        val body = JSONObject().put(
            "commands",
            JSONArray().put(JSONObject().put("code", code).put("value", value)),
        ).toString()
        request("/v1.0/devices/$deviceId/commands", body = body)
        Unit
    }

    private fun loadDevices(): List<JSONObject> {
        if (deviceIds.isNotEmpty()) {
            return deviceIds.map { request("/v1.0/devices/$it").getJSONObject("result") }
        }
        // wszystkie urządzenia z kont aplikacji (Smart Life / Tuya) połączonych z projektem
        val out = mutableListOf<JSONObject>()
        var lastRowKey: String? = null
        repeat(10) {
            val q = mutableMapOf("size" to "100")
            lastRowKey?.let { q["last_row_key"] = it }
            val r = request("/v1.0/iot-01/associated-users/devices", q).getJSONObject("result")
            val devs = r.optJSONArray("devices") ?: JSONArray()
            for (i in 0 until devs.length()) out += devs.getJSONObject(i)
            if (!r.optBoolean("has_more")) return out
            lastRowKey = r.optString("last_row_key")
        }
        return out
    }

    suspend fun fetch(): List<Metric> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val out = mutableListOf<Metric>()
        for (dev in loadDevices()) {
            val id = dev.optString("id")
            val name = dev.optString("name", id)
            val online = dev.optBoolean("online", true)
            val status = dev.optJSONArray("status") ?: continue
            val specs = specsFor(id)
            for (i in 0 until status.length()) {
                val s = status.getJSONObject(i)
                val code = s.optString("code")
                val raw = s.opt("value")
                val spec = specs[code]
                val (value, unit) = formatValue(raw, spec)
                out += Metric(
                    id = "tuya:$id:$code",
                    source = Source.TUYA,
                    title = "$name · ${label(code)}",
                    value = value,
                    unit = unit,
                    subtitle = if (online) "Tuya" else "offline",
                    updatedAt = now,
                    // przełącznik, który można zmienić z kafelka (gdy brak specyfikacji: zgadujemy po nazwie)
                    toggle = if (raw is Boolean && (spec?.writable ?: code.startsWith("switch"))) raw else null,
                )
            }
        }
        out
    }

    private fun formatValue(raw: Any?, spec: Spec?): Pair<String, String> {
        if (raw == null || raw == JSONObject.NULL) return "—" to ""
        return when (raw) {
            is Boolean -> (if (raw) "Wł." else "Wył.") to ""
            is Number -> {
                val scale = spec?.scale ?: 0
                val v = raw.toDouble() / 10.0.pow(scale)
                fmt(v, scale.coerceIn(0, 3)) to (spec?.unit ?: "")
            }
            else -> raw.toString().take(40) to (spec?.unit ?: "")
        }
    }

    private fun label(code: String): String = when (code) {
        "cur_power" -> "moc"
        "cur_voltage" -> "napięcie"
        "cur_current" -> "prąd"
        "add_ele" -> "energia"
        "switch", "switch_1" -> "przełącznik"
        "switch_2" -> "przełącznik 2"
        "temp_current", "va_temperature" -> "temperatura"
        "humidity_value", "va_humidity" -> "wilgotność"
        "battery_percentage" -> "bateria"
        else -> code
    }
}
