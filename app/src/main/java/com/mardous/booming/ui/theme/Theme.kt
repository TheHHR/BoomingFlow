package com.mardous.booming.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import com.kyant.m3color.hct.Hct
import com.mardous.booming.R
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.core.model.player.PlayerColorScheme
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.util.Preferences

private val lightScheme = lightColorScheme(
    primary = primaryLight,
    onPrimary = onPrimaryLight,
    primaryContainer = primaryContainerLight,
    onPrimaryContainer = onPrimaryContainerLight,
    secondary = secondaryLight,
    onSecondary = onSecondaryLight,
    secondaryContainer = secondaryContainerLight,
    onSecondaryContainer = onSecondaryContainerLight,
    tertiary = tertiaryLight,
    onTertiary = onTertiaryLight,
    tertiaryContainer = tertiaryContainerLight,
    onTertiaryContainer = onTertiaryContainerLight,
    error = errorLight,
    onError = onErrorLight,
    errorContainer = errorContainerLight,
    onErrorContainer = onErrorContainerLight,
    background = backgroundLight,
    onBackground = onBackgroundLight,
    surface = surfaceLight,
    onSurface = onSurfaceLight,
    surfaceVariant = surfaceVariantLight,
    onSurfaceVariant = onSurfaceVariantLight,
    outline = outlineLight,
    outlineVariant = outlineVariantLight,
    scrim = scrimLight,
    inverseSurface = inverseSurfaceLight,
    inverseOnSurface = inverseOnSurfaceLight,
    inversePrimary = inversePrimaryLight,
    surfaceDim = surfaceDimLight,
    surfaceBright = surfaceBrightLight,
    surfaceContainerLowest = surfaceContainerLowestLight,
    surfaceContainerLow = surfaceContainerLowLight,
    surfaceContainer = surfaceContainerLight,
    surfaceContainerHigh = surfaceContainerHighLight,
    surfaceContainerHighest = surfaceContainerHighestLight,
)

private val darkScheme = darkColorScheme(
    primary = primaryDark,
    onPrimary = onPrimaryDark,
    primaryContainer = primaryContainerDark,
    onPrimaryContainer = onPrimaryContainerDark,
    secondary = secondaryDark,
    onSecondary = onSecondaryDark,
    secondaryContainer = secondaryContainerDark,
    onSecondaryContainer = onSecondaryContainerDark,
    tertiary = tertiaryDark,
    onTertiary = onTertiaryDark,
    tertiaryContainer = tertiaryContainerDark,
    onTertiaryContainer = onTertiaryContainerDark,
    error = errorDark,
    onError = onErrorDark,
    errorContainer = errorContainerDark,
    onErrorContainer = onErrorContainerDark,
    background = backgroundDark,
    onBackground = onBackgroundDark,
    surface = surfaceDark,
    onSurface = onSurfaceDark,
    surfaceVariant = surfaceVariantDark,
    onSurfaceVariant = onSurfaceVariantDark,
    outline = outlineDark,
    outlineVariant = outlineVariantDark,
    scrim = scrimDark,
    inverseSurface = inverseSurfaceDark,
    inverseOnSurface = inverseOnSurfaceDark,
    inversePrimary = inversePrimaryDark,
    surfaceDim = surfaceDimDark,
    surfaceBright = surfaceBrightDark,
    surfaceContainerLowest = surfaceContainerLowestDark,
    surfaceContainerLow = surfaceContainerLowDark,
    surfaceContainer = surfaceContainerDark,
    surfaceContainerHigh = surfaceContainerHighDark,
    surfaceContainerHighest = surfaceContainerHighestDark,
)

@Composable
fun BoomingMusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    blackTheme: Boolean = Preferences.blackTheme,
    customFont: Boolean = Preferences.isCustomFont,
    content: @Composable () -> Unit
) {
    val accent by PlayerAccentState.accentColor.collectAsState()
    // Same contrast level the player's schemeFromAccent passes, so the
    // app chrome and the player's AppTheme primary compute identically.
    val contrastLevel = getSystemContrast()

    var colorScheme = when {
        // "Follow player color": the entire scheme (every role, not just the
        // accent ones) is generated from the song's color family with the
        // bundled M3 color engine. Wallpaper colors are NEVER used while the
        // toggle is on - before any song has played, the neutral gray accent
        // applies (the same look a coverless song produces).
        Preferences.followPlayerColor -> {
            val effectiveAccent = if (accent != 0) accent else AccentSchemes.NEUTRAL_ACCENT
            dynamicColorScheme(
                Hct.fromInt(effectiveAccent),
                darkTheme,
                // Colorful songs shift the app to the song's color family;
                // grayscale/coverless/idle playback uses the neutral scheme
                // for a clean gray look instead of reverting to Material You.
                if (AccentSchemes.isColorful(effectiveAccent)) {
                    PaletteStyle.TonalSpot
                } else {
                    PaletteStyle.Neutral
                },
                contrastLevel = contrastLevel
            )
        }

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> darkScheme
        else -> lightScheme
    }

    if (darkTheme && blackTheme) {
        colorScheme = colorScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainer = colorResource(R.color.surfaceContainerBlack),
            surfaceContainerLow = colorResource(R.color.surfaceContainerLowBlack),
            surfaceContainerLowest = colorResource(R.color.surfaceContainerLowestBlack)
        )
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        typography = if (customFont) customTypography else defaultTypography,
        content = content
    )
}

@Composable
fun PlayerTheme(
    playerColorScheme: PlayerColorScheme,
    content: @Composable () -> Unit
) {
    val base = MaterialTheme.colorScheme

    val targetScheme = remember(playerColorScheme) {
        if (playerColorScheme.mode == PlayerColorScheme.Mode.AppTheme) {
            base
        } else {
            base.copy(
                surface = playerColorScheme.surface,
                primary = playerColorScheme.primary,
                onPrimary = playerColorScheme.onPrimary,
                onSurface = playerColorScheme.onSurface,
                onSurfaceVariant = playerColorScheme.onSurfaceVariant
            )
        }
    }

    // Animate the remapped roles so the Compose lyrics recolor in lockstep
    // with the View-side player tint AnimatorSet (mode.preferredAnimDuration:
    // 500ms default, 1000ms MaterialYou/Spatial) instead of snapping to the
    // new song's colors mid-transition while the player surfaces still fade.
    val durationMillis = playerColorScheme.mode.preferredAnimDuration.toInt()
    val surface by animateColorAsState(targetScheme.surface, tween(durationMillis), label = "playerSurface")
    val primary by animateColorAsState(targetScheme.primary, tween(durationMillis), label = "playerPrimary")
    val onPrimary by animateColorAsState(targetScheme.onPrimary, tween(durationMillis), label = "playerOnPrimary")
    val onSurface by animateColorAsState(targetScheme.onSurface, tween(durationMillis), label = "playerOnSurface")
    val onSurfaceVariant by animateColorAsState(
        targetScheme.onSurfaceVariant,
        tween(durationMillis),
        label = "playerOnSurfaceVariant"
    )

    MaterialExpressiveTheme(
        colorScheme = targetScheme.copy(
            surface = surface,
            primary = primary,
            onPrimary = onPrimary,
            onSurface = onSurface,
            onSurfaceVariant = onSurfaceVariant
        ),
        typography = customTypography,
        content = content
    )
}