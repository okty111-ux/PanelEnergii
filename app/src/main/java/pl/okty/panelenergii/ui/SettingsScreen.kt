package pl.okty.panelenergii.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import pl.okty.panelenergii.BuildConfig
import pl.okty.panelenergii.data.AppSettings
import pl.okty.panelenergii.data.appSettingsFromJson
import pl.okty.panelenergii.data.toJson
import pl.okty.panelenergii.sources.SettingsTransfer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

private val TUYA_REGIONS = listOf(
    "Europa Środkowa" to "https://openapi.tuyaeu.com",
    "Europa Zachodnia" to "https://openapi-weaz.tuyaeu.com",
    "USA" to "https://openapi.tuyaus.com",
    "Chiny" to "https://openapi.tuyacn.com",
    "Indie" to "https://openapi.tuyain.com",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(initial: AppSettings, isTv: Boolean, onSave: (AppSettings) -> Unit, onBack: () -> Unit) {
    var s by remember { mutableStateOf(initial) }
    var refreshText by remember { mutableStateOf(initial.refreshMinutes.toString()) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // przesyłanie ustawień telefon -> TV
    var receiving by remember { mutableStateOf(false) }
    val pin = remember { SettingsTransfer.newPin() }
    var tvIp by remember { mutableStateOf("") }
    var tvPin by remember { mutableStateOf("") }
    var transferStatus by remember { mutableStateOf("") }

    LaunchedEffect(receiving) {
        if (!receiving) return@LaunchedEffect
        transferStatus = ""
        try {
            val json = SettingsTransfer.receive(pin)
            onSave(appSettingsFromJson(json, s))
        } catch (e: Exception) {
            if (e !is kotlinx.coroutines.CancellationException) {
                transferStatus = "Błąd: ${e.message}"
                receiving = false
            }
        }
    }

    fun current() = s.copy(refreshMinutes = refreshText.toIntOrNull()?.coerceIn(1, 999) ?: 5)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ustawienia") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wstecz")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Section("Ogólne")
            OutlinedTextField(
                value = refreshText,
                onValueChange = { refreshText = it.filter(Char::isDigit).take(3) },
                label = { Text("Odświeżanie co (minuty)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Hint("SolarEdge odświeża się najwyżej co 15 min (limit 300 zapytań/dobę), Energa co 30 min (dane i tak spływają z opóźnieniem).")
            Text("Liczba kolumn – telefon", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { n ->
                    FilterChip(selected = s.columns == n, onClick = { s = s.copy(columns = n) }, label = { Text("$n") })
                }
            }
            Text("Liczba kolumn – telewizor", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (2..6).forEach { n ->
                    FilterChip(selected = s.tvColumns == n, onClick = { s = s.copy(tvColumns = n) }, label = { Text("$n") })
                }
            }

            HorizontalDivider()
            SourceHeader("SolarEdge", s.seEnabled) { s = s.copy(seEnabled = it) }
            if (s.seEnabled) {
                Field("Klucz API", s.seApiKey, secret = true) { s = s.copy(seApiKey = it) }
                Field("ID instalacji (Site ID)", s.seSiteId, number = true) { s = s.copy(seSiteId = it) }
                Hint("Portal monitoringu SolarEdge → Administracja → Dostęp do instalacji → Dostęp do API: zaznacz zgodę, wygeneruj klucz. Site ID widać w adresie strony instalacji.")
            }

            HorizontalDivider()
            SourceHeader("Tuya", s.tuyaEnabled) { s = s.copy(tuyaEnabled = it) }
            if (s.tuyaEnabled) {
                Text("Centrum danych", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TUYA_REGIONS.forEach { (name, url) ->
                        FilterChip(
                            selected = s.tuyaEndpoint == url,
                            onClick = { s = s.copy(tuyaEndpoint = url) },
                            label = { Text(name) },
                        )
                    }
                }
                Field("Access ID / Client ID", s.tuyaAccessId) { s = s.copy(tuyaAccessId = it) }
                Field("Access Secret / Client Secret", s.tuyaSecret, secret = true) { s = s.copy(tuyaSecret = it) }
                Field("ID urządzeń (opcjonalnie, po przecinku)", s.tuyaDeviceIds) { s = s.copy(tuyaDeviceIds = it) }
                Hint("iot.tuya.com → Cloud → Development → Twój projekt → Overview. Puste ID urządzeń = wszystkie urządzenia z konta Smart Life/Tuya połączonego z projektem (Devices → Link App Account).")
            }

            HorizontalDivider()
            SourceHeader("Energa – Mój Licznik", s.energaEnabled) { s = s.copy(energaEnabled = it) }
            if (s.energaEnabled) {
                Field("E-mail (login)", s.energaUser) { s = s.copy(energaUser = it) }
                Field("Hasło", s.energaPass, secret = true) { s = s.copy(energaPass = it) }
                Hint("Te same dane co do mojlicznik.energa-operator.pl. To nieoficjalne API aplikacji mobilnej – Energa może je kiedyś zmienić.")
            }

            HorizontalDivider()
            Section("Telewizor")
            if (isTv) {
                Hint("Zamiast wpisywać klucze pilotem, wyślij je z aplikacji Panel Energii na telefonie (ta sama sieć Wi-Fi).")
                if (!receiving) {
                    Button(onClick = { receiving = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Odbierz ustawienia z telefonu")
                    }
                } else {
                    val ip = SettingsTransfer.localIp(context) ?: "brak sieci"
                    Text("Czekam na telefon…", style = MaterialTheme.typography.titleMedium)
                    Text("Adres telewizora:  $ip", style = MaterialTheme.typography.headlineSmall)
                    Text("PIN:  $pin", style = MaterialTheme.typography.headlineSmall)
                    Hint("Na telefonie: Ustawienia → Telewizor → wpisz adres i PIN → Wyślij na telewizor.")
                    Button(onClick = { receiving = false }) { Text("Anuluj") }
                }
            } else {
                Hint("Na telewizorze otwórz Ustawienia → Odbierz ustawienia z telefonu i przepisz adres oraz PIN.")
                Field("Adres telewizora (np. 192.168.0.50)", tvIp) { tvIp = it }
                Field("PIN z telewizora", tvPin, number = true) { tvPin = it }
                Button(
                    onClick = {
                        transferStatus = "Wysyłam…"
                        scope.launch {
                            transferStatus = try {
                                SettingsTransfer.send(tvIp, tvPin, current().toJson())
                                "Wysłano ✓ – telewizor zapisał ustawienia"
                            } catch (e: Exception) {
                                "Błąd: ${e.message}"
                            }
                        }
                    },
                    enabled = tvIp.isNotBlank() && tvPin.length == 6,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Wyślij na telewizor") }
            }
            if (transferStatus.isNotBlank()) Text(transferStatus, style = MaterialTheme.typography.bodyMedium)

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onSave(current()) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Zapisz i odśwież") }

            Spacer(Modifier.height(16.dp))
            Text(
                "Panel Energii ${BuildConfig.VERSION_NAME} · przygotował Okty",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SourceHeader(title: String, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    secret: Boolean = false,
    number: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                secret -> KeyboardType.Password
                number -> KeyboardType.Number
                else -> KeyboardType.Text
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
