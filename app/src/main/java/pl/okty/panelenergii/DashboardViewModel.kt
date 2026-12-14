package pl.okty.panelenergii

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import pl.okty.panelenergii.data.AppSettings
import pl.okty.panelenergii.data.Metric
import pl.okty.panelenergii.data.Source
import pl.okty.panelenergii.data.Store
import pl.okty.panelenergii.data.TileConfig
import pl.okty.panelenergii.sources.EnergaSource
import pl.okty.panelenergii.sources.SolarEdgeSource
import pl.okty.panelenergii.sources.TuyaSource

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    var settings by mutableStateOf(store.loadSettings())
        private set
    val metrics = mutableStateMapOf<String, Metric>()
    val layout = mutableStateListOf<TileConfig>()
    val errors = mutableStateMapOf<Source, String>()
    var refreshing by mutableStateOf(false)
        private set

    private var solarEdge: SolarEdgeSource? = null
    private var tuya: TuyaSource? = null
    private var energa: EnergaSource? = null

    private var lastSe = 0L
    private var lastEnerga = 0L
    private var autoJob: Job? = null
    private var refreshJob: Job? = null

    init {
        store.loadMetrics().forEach { metrics[it.id] = it }
        layout.addAll(store.loadLayout())
        buildSources()
    }

    private fun buildSources() {
        val s = settings
        solarEdge = if (s.seEnabled && s.seApiKey.isNotBlank() && s.seSiteId.isNotBlank())
            SolarEdgeSource(s.seApiKey.trim(), s.seSiteId.trim()) else null
        tuya = if (s.tuyaEnabled && s.tuyaAccessId.isNotBlank() && s.tuyaSecret.isNotBlank())
            TuyaSource(
                s.tuyaEndpoint, s.tuyaAccessId.trim(), s.tuyaSecret.trim(),
                s.tuyaDeviceIds.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() },
            ) else null
        energa = if (s.energaEnabled && s.energaUser.isNotBlank() && s.energaPass.isNotBlank())
            EnergaSource(s.energaUser.trim(), s.energaPass, store.energaDeviceToken()) else null
        lastSe = 0
        lastEnerga = 0
    }

    fun updateSettings(s: AppSettings) {
        settings = s
        store.saveSettings(s)
        errors.clear()
        buildSources()
        refresh(force = true)
    }

    /**
     * force = ręczne odświeżenie. SolarEdge ma limit 300 zapytań/dobę, a Energa
     * i tak publikuje dane z opóźnieniem – dlatego te dwa źródła mają własne minimalne odstępy.
     */
    fun refresh(force: Boolean): Job {
        refreshJob?.let { if (it.isActive) return it }
        val job = viewModelScope.launch {
            refreshing = true
            val now = System.currentTimeMillis()
            val jobs = mutableListOf<Job>()

            solarEdge?.let { src ->
                val minGap = if (force) 2 * 60_000L else 15 * 60_000L
                if (now - lastSe >= minGap) {
                    lastSe = now
                    jobs += launch { load(Source.SOLAREDGE) { src.fetch() } }
                }
            }
            tuya?.let { src -> jobs += launch { load(Source.TUYA) { src.fetch() } } }
            energa?.let { src ->
                val minGap = if (force) 60_000L else 30 * 60_000L
                if (now - lastEnerga >= minGap) {
                    lastEnerga = now
                    jobs += launch { load(Source.ENERGA) { src.fetch() } }
                }
            }
            jobs.joinAll()

            store.saveMetrics(metrics.values.toList())
            addSuggestedOnce()
            refreshing = false
        }
        refreshJob = job
        return job
    }

    private suspend fun load(source: Source, block: suspend () -> List<Metric>) {
        try {
            val list = block()
            list.forEach { metrics[it.id] = it }
            errors.remove(source)
        } catch (e: Exception) {
            errors[source] = e.message ?: e.javaClass.simpleName
        }
    }

    /** Przy pierwszych danych z każdego źródła dodaje sugerowane kafelki, żeby pulpit nie był pusty. */
    private fun addSuggestedOnce() {
        var changed = false
        for (source in Source.entries) {
            if (store.suggestedAdded(source)) continue
            val suggested = metrics.values.filter { it.source == source && it.suggested }.sortedBy { m ->
                SUGGESTED_ORDER.indexOfFirst { m.id.endsWith(it) }.let { i -> if (i < 0) 99 else i }
            }
            if (suggested.isEmpty()) continue
            suggested.forEach { m ->
                if (layout.none { it.metricId == m.id }) {
                    layout += TileConfig(m.id, if (m.series != null) settings.columns else 1)
                }
            }
            store.setSuggestedAdded(source)
            changed = true
        }
        if (changed) saveLayout()
    }

    fun startAuto() {
        autoJob?.cancel()
        autoJob = viewModelScope.launch {
            while (isActive) {
                refresh(force = false).join()
                delay(settings.refreshMinutes.coerceAtLeast(1) * 60_000L)
            }
        }
    }

    fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
    }

    // ---------- sterowanie ----------

    /** Kliknięcie kafelka-przełącznika Tuya: odwraca stan urządzenia. */
    fun toggle(id: String) {
        val m = metrics[id] ?: return
        val current = m.toggle ?: return
        val src = tuya ?: return
        val parts = id.split(':') // tuya:<deviceId>:<code>
        if (parts.size < 3 || parts[0] != "tuya") return
        val deviceId = parts[1]
        val code = parts.drop(2).joinToString(":")
        val target = !current
        // od razu pokazujemy nowy stan, a po chwili pobieramy prawdziwy
        metrics[id] = m.copy(toggle = target, value = if (target) "Wł." else "Wył.")
        viewModelScope.launch {
            try {
                src.sendCommand(deviceId, code, target)
                errors.remove(Source.TUYA)
                delay(1500)
                load(Source.TUYA) { src.fetch() }
            } catch (e: Exception) {
                metrics[id] = m
                errors[Source.TUYA] = e.message ?: "Nie udało się przełączyć"
            }
        }
    }

    // ---------- układ kafelków ----------

    fun move(from: Int, to: Int) {
        if (from == to || from !in layout.indices || to !in layout.indices) return
        layout.add(to, layout.removeAt(from))
    }

    fun saveLayout() = store.saveLayout(layout.toList())

    fun cycleSpan(id: String, columns: Int) {
        val i = layout.indexOfFirst { it.metricId == id }
        if (i < 0) return
        val cur = layout[i].span
        layout[i] = layout[i].copy(span = if (cur >= columns) 1 else cur + 1)
        saveLayout()
    }

    /** Przesunięcie kafelka o jedno miejsce (przyciski ◀ ▶ – wygodne pilotem). */
    fun shift(id: String, by: Int) {
        val i = layout.indexOfFirst { it.metricId == id }
        move(i, (i + by).coerceIn(0, layout.lastIndex))
        saveLayout()
    }

    fun removeTile(id: String) {
        layout.removeAll { it.metricId == id }
        saveLayout()
    }

    fun addTile(id: String) {
        if (layout.any { it.metricId == id }) return
        val m = metrics[id]
        layout += TileConfig(id, if (m?.series != null) settings.columns else 1)
        saveLayout()
    }

    fun availableToAdd(): List<Metric> {
        val used = layout.map { it.metricId }.toSet()
        return metrics.values.filter { it.id !in used }.sortedWith(compareBy({ it.source.ordinal }, { it.title }))
    }

    private companion object {
        val SUGGESTED_ORDER = listOf(":power", ":today", ":month", ":yday_in", ":yday_out", ":aplus", ":aminus")
    }
}
