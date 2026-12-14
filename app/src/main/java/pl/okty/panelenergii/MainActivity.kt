package pl.okty.panelenergii

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import pl.okty.panelenergii.ui.DashboardScreen
import pl.okty.panelenergii.ui.PanelTheme
import pl.okty.panelenergii.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: DashboardViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isTv = (getSystemService(UI_MODE_SERVICE) as UiModeManager).currentModeType ==
            Configuration.UI_MODE_TYPE_TELEVISION
        setContent {
            PanelTheme {
                var showSettings by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = showSettings) { showSettings = false }
                if (showSettings) {
                    SettingsScreen(
                        initial = vm.settings,
                        isTv = isTv,
                        onSave = { vm.updateSettings(it); showSettings = false },
                        onBack = { showSettings = false },
                    )
                } else {
                    DashboardScreen(vm = vm, isTv = isTv, onOpenSettings = { showSettings = true })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.startAuto()
    }

    override fun onPause() {
        vm.stopAuto()
        super.onPause()
    }
}
