package dev.hydralauncher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: LauncherViewModel by viewModels()
    private lateinit var widgets: WidgetController
    private lateinit var actions: SystemActions
    private lateinit var settingsFile: SettingsFile
    private var isDefaultHome by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgets = WidgetController(this, viewModel)
        actions = SystemActions(this, viewModel::toast)
        settingsFile = SettingsFile(this, viewModel)
        isDefaultHome = actions.isDefaultHome()
        viewModel.onLocale(Locale.getDefault())
        if (savedInstanceState == null) showPinRequest(intent)
        setContent {
            val dark = viewModel.preferences.dark ?: isSystemInDarkTheme()
            val palette = if (dark) DarkPalette else LightPalette
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                window.setBackgroundDrawable(palette.page.toArgb().toDrawable())
            }
            // Home is the bottom of the stack: Back only ever undoes a filter or closes a panel.
            BackHandler(enabled = isDefaultHome || viewModel.isFiltering) { viewModel.reset() }
            ReportDrawnWhen { viewModel.loaded }
            HydraTheme(palette) {
                HomeScreen(viewModel, widgets, actions, settingsFile, dark, isDefaultHome)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        widgets.start()
    }

    override fun onResume() {
        super.onResume()
        val isDefault = actions.isDefaultHome()
        // Pinned shortcuts only become readable once this is the home app.
        if (isDefault != isDefaultHome) viewModel.reload()
        isDefaultHome = isDefault
    }

    override fun onStop() {
        widgets.stop()
        if (!isChangingConfigurations) viewModel.reset()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.reset()
        showPinRequest(intent)
    }

    private fun showPinRequest(intent: Intent) {
        actions.pinRequest(intent)?.let { viewModel.sheet = Sheet.AddItem(it) }
    }

    @Deprecated("AppWidgetHost only reports setup results through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        widgets.onActivityResult(requestCode, resultCode)
    }
}
