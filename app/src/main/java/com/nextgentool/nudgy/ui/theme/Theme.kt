package com.nextgentool.nudgy.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// App shape tokens (M3 slots mapped to prototype radii):
//   extraSmall 16dp (fields), small/medium 14dp, large 22dp (cards),
//   extraLarge 28dp (sheet tops). Pills use CircleShape.
val NudgyShapes = Shapes(
    extraSmall = RoundedCornerShape(16.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

internal fun nudgyColorScheme(darkTheme: Boolean) =
    if (darkTheme) {
        // Dark is locked off in the product today; complete every slot
        // anyway so a future dark theme cannot inherit M3 baseline colours.
        darkColorScheme(
            primary = NudgyTealBright,
            onPrimary = Color(0xFF00332E),
            primaryContainer = NudgyTealContainerDark,
            onPrimaryContainer = Color(0xFF99F6E4),
            inversePrimary = NudgyPrimary,
            secondary = Color(0xFFB8B2A8),
            onSecondary = Color(0xFF1C1E26),
            secondaryContainer = NudgyTealContainerDark,
            onSecondaryContainer = Color(0xFF99F6E4),
            tertiary = Color(0xFF38311F),
            onTertiary = Color(0xFFF5F1EA),
            tertiaryContainer = Color(0xFF38311F),
            onTertiaryContainer = Color(0xFFF5F1EA),
            background = Color(0xFF1C1E26),
            onBackground = Color(0xFFF5F1EA),
            surface = Color(0xFF262833),
            onSurface = Color(0xFFF5F1EA),
            surfaceVariant = Color(0xFF1C1E26),
            onSurfaceVariant = Color(0xFFB8B2A8),
            surfaceTint = Color(0xFF262833),
            inverseSurface = Color(0xFFF5F1EA),
            inverseOnSurface = Color(0xFF111827),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            outline = Color(0xFF3A3D47),
            outlineVariant = Color(0xFF3A3D47),
            scrim = Color(0xFF000000),
            surfaceBright = Color(0xFF343743),
            surfaceDim = Color(0xFF1C1E26),
            surfaceContainerLowest = Color(0xFF171922),
            surfaceContainerLow = Color(0xFF22242E),
            surfaceContainer = Color(0xFF262833),
            surfaceContainerHigh = Color(0xFF2D303C),
            surfaceContainerHighest = Color(0xFF343743)
        )
    } else {
        // Every M3 slot is set from the prototype palette. Leaving slots
        // unset leaked M3 baseline lavender-grey into dialogs, pickers and
        // sheets (surfaceContainerHigh/Low). Coral is deliberately absent
        // from the scheme: it is lawful only as logo/high-priority/offline/
        // calendar dots, never as a component default.
        lightColorScheme(
            primary = NudgyPrimary,
            onPrimary = Color.White,
            primaryContainer = NudgyTealSoft,
            onPrimaryContainer = NudgyTealDark,
            inversePrimary = NudgyPrimaryLight,
            secondary = NudgySub,
            onSecondary = Color.White,
            secondaryContainer = NudgyTealSoft,
            onSecondaryContainer = NudgyTealDark,
            tertiary = NudgyCream,
            onTertiary = NudgyInk,
            tertiaryContainer = NudgyCream,
            onTertiaryContainer = NudgyInk,
            background = NudgyBackground,
            onBackground = NudgyInk,
            surface = Color.White,
            onSurface = NudgyInk,
            surfaceVariant = NudgyBackground,
            onSurfaceVariant = NudgySub,
            surfaceTint = Color.White,
            inverseSurface = NudgyInk,
            inverseOnSurface = Color.White,
            error = NudgyError,
            onError = Color.White,
            errorContainer = NudgyErrorContainer,
            onErrorContainer = NudgyError,
            outline = NudgyBorder,
            outlineVariant = NudgyCardBorder,
            scrim = NudgyInk,
            surfaceBright = Color.White,
            surfaceDim = NudgyTrack,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color.White,
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color.White,
            surfaceContainerHighest = NudgyTrack
        )
    }

@Composable
fun NudgyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                // Dark theme => light system bars (icons on dark), and vice versa.
                insetsController.isAppearanceLightStatusBars = !darkTheme
                insetsController.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalNudgyPalette provides nudgyPaletteFor(darkTheme)) {
        MaterialTheme(
            colorScheme = nudgyColorScheme(darkTheme),
            shapes = NudgyShapes,
            typography = if (darkTheme) TypographyDark else Typography,
            content = content
        )
    }
}
