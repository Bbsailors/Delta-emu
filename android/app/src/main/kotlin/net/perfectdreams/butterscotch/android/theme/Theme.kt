package net.perfectdreams.butterscotch.android.theme

import android.app.Activity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** The app's fixed color scheme (Gece Mavisi) */
private val AppColorScheme: ColorScheme by lazy { AppThemes.NIGHT.toColorScheme() }

@Composable
fun ButterscotchAndroidTheme(
    content: @Composable () -> Unit
) {
    val colorScheme = AppColorScheme

    // Light themes need dark status/navigation bar icons, otherwise they vanish on the light background
    val view = LocalView.current
    val lightBars = colorScheme.background.luminance() > 0.5f
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
