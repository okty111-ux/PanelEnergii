package pl.okty.panelenergii.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import pl.okty.panelenergii.data.Metric
import pl.okty.panelenergii.data.Source
import pl.okty.panelenergii.data.fmt
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

/**
 * Energa Operator "Mój Licznik" – nieoficjalne API aplikacji mobilnej
 * (api-mojlicznik.energa-operator.pl), to samo, którego używa integracja
 * Home Assistant "Energa My Meter API". Dane godzinowe pojawiają się z opóźnieniem
 * (zwykle kilka godzin do doby), dlatego pokazujemy też "wczoraj".
 */
class EnergaSource(
    private val username: String,
    private val password: String,
    private val deviceToken: String,
) {
    private val base = "https://api-mojlicznik.energa-operator.pl/dp"
    private val jar = MemoryCookieJar()
    private val client = Http.client.newBuilder().cookieJar(jar).build()
    private var loggedIn = false
    private var token: String? = null
    private val zone = ZoneId.of("Europe/Warsaw")

    private fun rawGet(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        val url = "$base$path".toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!params.containsKey("token")) token?.let { addQueryParameter("token", it) }
        }.build()
        val req = Request.Builder().url(url)
            .header("User-Agent", "Energa/3.1.2 (pl.energa-operator.mojlicznik; build:1; iOS 16.6.1) Alamofire/5.6.4")
            .header("Accept", "application/json")
            .header("Accept-Language", "pl-PL;q=1.0, en-PL;q=0.9")
            .get().build()
        return client.getJson(req)
    }

    private fun login() {
        jar.clear()
        token = null
        loggedIn = false
        try {
            rawGet("/apihelper/SessionStatus")
        } catch (e: Exception) {
            // tylko inicjalizuje sesję – błąd ignorujemy
        }
        val data = rawGet(
            "/apihelper/UserLogin",
            mapOf(
                "clientOS" to "ios",
                "notifyService" to "APNs",
                "username" to username,
                "password" to password,
                "token" to deviceToken,
            ),
        )
        if (!data.optBoolean("success")) {
            val msg = data.optString("error").ifBlank { data.optString("message") }
            throw IOException("Energa: logowanie nieudane${if (msg.isNotBlank()) " ($msg)" else ""} – sprawdź e-mail i hasło")
        }
        token = data.optString("token").ifBlank { data.optJSONObject("response")?.optString("token") }
            ?.takeIf { it.isNotBlank() }
        loggedIn = true
    }

    private fun call(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        if (!loggedIn) login()
        return try {
            rawGet(path, params)
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) {
                login()
                rawGet(path, params)
            } else throw e
        }
    }

    private fun midnightMs(day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Wartości godzinowe (kWh) dla danego dnia i kodu OBIS. */
    private fun hourly(meterPointId: String, obis: String, day: LocalDate): List<Float> = try {
        val r = call(
            "/resources/mchart",
            mapOf(
                "meterPoint" to meterPointId,
                "type" to "DAY",
                "meterObject" to obis,
                "mainChartDate" to midnightMs(day).toString(),
            ),
        )
        val chart = r.getJSONObject("response").optJSONArray("mainChart") ?: JSONArray()
        List(chart.length()) { i ->
            val zones = chart.getJSONObject(i).optJSONArray("zones") ?: JSONArray()
            var sum = 0.0
            for (z in 0 until zones.length()) {
                if (!zones.isNull(z)) sum += zones.optDouble(z, 0.0)
            }
            sum.toFloat()
        }
    } catch (e: Exception) {
        emptyList()
    }

    suspend fun fetch(): List<Metric> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val out = mutableListOf<Metric>()
        val data = call("/resources/user/data")
        val resp = data.optJSONObject("response") ?: throw IOException("Energa: pusta odpowiedź")
        val points = resp.optJSONArray("meterPoints") ?: JSONArray()
        val multi = points.length() > 1
        val today = LocalDate.now(zone)

        for (i in 0 until points.length()) {
            val mp = points.getJSONObject(i)
            val mpId = mp.optString("id")
            val serial = mp.optString("dev").ifBlank { mp.optString("meterNumber") }
            val tag = if (multi) " ($serial)" else ""

            var plus = 0.0
            var minus = 0.0
            val meas = mp.optJSONArray("lastMeasurements") ?: JSONArray()
            for (m in 0 until meas.length()) {
                val o = meas.getJSONObject(m)
                val zoneName = o.optString("zone")
                val v = o.optDouble("value", 0.0)
                if (zoneName.contains("A+")) plus += v
                if (zoneName.contains("A-")) minus += v
            }

            var obisPlus: String? = null
            var obisMinus: String? = null
            val objs = mp.optJSONArray("meterObjects") ?: JSONArray()
            for (k in 0 until objs.length()) {
                val obis = objs.getJSONObject(k).optString("obis")
                if (obis.startsWith("1-0:1.8.0")) obisPlus = obis
                if (obis.startsWith("1-0:2.8.0")) obisMinus = obis
            }

            val sub = "Mój Licznik"
            if (plus > 0) out += Metric("en:$mpId:aplus", Source.ENERGA, "Licznik – pobrana (A+)$tag", fmt(plus, 1), "kWh", sub, now, suggested = true)
            if (minus > 0) out += Metric("en:$mpId:aminus", Source.ENERGA, "Licznik – oddana (A−)$tag", fmt(minus, 1), "kWh", sub, now, suggested = true)

            fun daily(obis: String?, day: LocalDate, id: String, title: String, suggested: Boolean) {
                if (obis == null) return
                val h = hourly(mpId, obis, day)
                val total = h.sum().toDouble()
                val s = if (h.isEmpty()) "brak danych" else sub
                out += Metric(id, Source.ENERGA, title + tag, if (h.isEmpty()) "—" else fmt(total, 2), "kWh", s, now, h.ifEmpty { null }, suggested)
            }
            daily(obisPlus, today, "en:$mpId:today_in", "Pobór z sieci dziś", false)
            daily(obisMinus, today, "en:$mpId:today_out", "Oddane do sieci dziś", false)
            daily(obisPlus, today.minusDays(1), "en:$mpId:yday_in", "Pobór z sieci wczoraj", true)
            daily(obisMinus, today.minusDays(1), "en:$mpId:yday_out", "Oddane do sieci wczoraj", true)
        }
        out
    }
}
