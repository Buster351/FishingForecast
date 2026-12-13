package com.example.fishingforecast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.example.fishingforecast.ui.ForecastScreen

private val FishingColors = lightColorScheme(
    primary = Color(0xFF0B5C8E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6EAF8),
    onPrimaryContainer = Color(0xFF06324F),
    secondary = Color(0xFF3F5A6B),
    secondaryContainer = Color(0xFFD5E5EE),
    onSecondaryContainer = Color(0xFF0E212B),
    background = Color(0xFFF3F7FA),
    onBackground = Color(0xFF111C24),
    surface = Color.White,
    onSurface = Color(0xFF111C24),
    surfaceVariant = Color(0xFFE2EAF0),
    onSurfaceVariant = Color(0xFF45565F),
    outline = Color(0xFF8795A0),
    outlineVariant = Color(0xFFD7E0E6),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFFBE4E2),
    onErrorContainer = Color(0xFF5C120E)
)

class MainActivity : ComponentActivity() {
    private val vm: ForecastViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = FishingColors) {
                Surface(color = MaterialTheme.colorScheme.background) { ForecastScreen(vm) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Refresh when the app is opened, but only if the saved forecast is more than 30 minutes old.
        vm.refresh(force = false)
    }
}
