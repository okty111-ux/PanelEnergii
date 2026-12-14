package pl.okty.panelenergii.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import pl.okty.panelenergii.data.Metric
import pl.okty.panelenergii.data.Source
import pl.okty.panelenergii.data.fmtEnergyWh
import pl.okty.panelenergii.data.fmtPower
import java.time.LocalDate
import java.time.ZoneId

/**
 * SolarEdge Monitoring API (monitoringapi.solaredge.com).
 * Limit: 300 zapytań na dobę na instalację – aplikacja robi 3 zapytania na odświeżenie
 * i odświeża SolarEdge nie częściej niż co 15 minut (patrz DashboardViewModel).
 */
class SolarEdgeSource(private val apiKey: String, private val siteId: String) {
    private val base = "https://monitoringapi.solaredge.com"
    private val zone = ZoneId.of("Europe/Warsaw")

    private fun get(path: String, extra: Map<String, String> = emptyMap()): JSONObject {
        val url = "$base$path".toHttpUrl().newBuilder().apply {
            extra.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("api_key", apiKey)
        }.build()
        return try {
            Http.client.getJson(Request.Builder().url(url).get().build())
        } catch (e: HttpStatusException) {
            when (e.code) {
                403 -> throw java.io.IOException("SolarEdge: zły klucz API lub ID instalacji")
                429 -> throw java.io.IOException("SolarEdge: przekroczony dzienny limit zapytań (300)")
                else -> throw e
            }
        }
    }

    suspend fun fetch(): List<Metric> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Metric>()
        val now = System.currentTimeMillis()

        // --- przegląd: moc teraz + energia dziś / miesiąc / rok / całość
        val ov = get("/site/$siteId/overview").getJSONObject("overview")
        val lastUpdate = ov.optString("lastUpdateTime") // "2026-11-30 13:45:10"
        val sub = if (lastUpdate.length >= 16) "falownik ${lastUpdate.substring(11, 16)}" else ""

        // moc w ciągu dnia (kwadranse) – do mini-wykresu
        val series: List<Float>? = try {
            val d = LocalDate.now(zone).toString()
            val p = get(
                "/site/$siteId/power",
                mapOf("startTime" to "$d 00:00:00", "endTime" to "$d 23:59:59"),
            ).getJSONObject("power").getJSONArray("values")
            List(p.length()) { i ->
                val o = p.getJSONObject(i)
                if (o.isNull("value")) 0f else o.optDouble("value", 0.0).toFloat()
            }
        } catch (e: Exception) {
            null
        }

        val power = ov.optJSONObject("currentPower")?.optDouble("power", Double.NaN)
        fmtPower(power).let { (v, u) ->
            out += Metric("se:power", Source.SOLAREDGE, "SolarEdge – moc teraz", v, u, sub, now, series, suggested = true)
        }

        fun energy(key: String, id: String, title: String, suggested: Boolean = false) {
            val wh = ov.optJSONObject(key)?.optDouble("energy", Double.NaN)
            val (v, u) = fmtEnergyWh(wh)
            out += Metric(id, Source.SOLAREDGE, title, v, u, sub, now, suggested = suggested)
        }
        energy("lastDayData", "se:today", "SolarEdge – produkcja dziś", true)
        energy("lastMonthData", "se:month", "SolarEdge – w tym miesiącu", true)
        energy("lastYearData", "se:year", "SolarEdge – w tym roku")
        energy("lifeTimeData", "se:lifetime", "SolarEdge – od początku")

        // --- przepływ mocy (działa tylko z licznikiem SolarEdge; bez niego po prostu pomijamy)
        try {
            val f = get("/site/$siteId/currentPowerFlow").getJSONObject("siteCurrentPowerFlow")
            val unit = f.optString("unit", "kW")
            val conns = f.optJSONArray("connections")
            var gridImport = false
            var gridExport = false
            if (conns != null) for (i in 0 until conns.length()) {
                val c = conns.getJSONObject(i)
                if (c.optString("from").equals("GRID", true)) gridImport = true
                if (c.optString("to").equals("GRID", true)) gridExport = true
            }
            fun flow(key: String, id: String, title: String, subtitle: String = sub) {
                val o = f.optJSONObject(key) ?: return
                val v = o.optDouble("currentPower", Double.NaN)
                val w = if (unit.equals("kW", true)) v * 1000 else v
                val (vs, us) = fmtPower(w)
                out += Metric(id, Source.SOLAREDGE, title, vs, us, subtitle, now)
            }
            flow("PV", "se:flow:pv", "SolarEdge – PV (przepływ)")
            flow("LOAD", "se:flow:load", "Zużycie domu (SolarEdge)")
            flow(
                "GRID", "se:flow:grid", "Sieć (SolarEdge)",
                when {
                    gridExport -> "oddawanie do sieci"
                    gridImport -> "pobór z sieci"
                    else -> sub
                },
            )
            flow("STORAGE", "se:flow:storage", "Magazyn energii (SolarEdge)")
        } catch (e: Exception) {
            // brak licznika / brak danych o przepływie – to normalne
        }
        out
    }
}
