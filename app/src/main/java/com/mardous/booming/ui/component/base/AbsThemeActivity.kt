/*
 * Copyright (c) 2024 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.ui.component.base

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color.TRANSPARENT
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewGroupCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.mardous.booming.R
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.core.model.theme.AppTheme
import com.mardous.booming.extensions.hasQ
import com.mardous.booming.extensions.resources.isColorLight
import com.mardous.booming.extensions.resources.surfaceColor
import com.mardous.booming.util.Preferences

/**
 * @author Christians M. A. (mardous)
 */
abstract class AbsThemeActivity : AppCompatActivity() {

    private var windowInsetsController: WindowInsetsControllerCompat? = null

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        updateTheme()
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT))
        super.onCreate(savedInstanceState)
        windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (hasQ()) {
            window.isNavigationBarContrastEnforced = false
            window.decorView.isForceDarkAllowed = false
        }
        if (Preferences.rotationLockEnabled) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
        ViewGroupCompat.installCompatInsetsDispatch(window.decorView)
    }

    /** Opened for a moment: it is in the colors of the song that plays then. Others paint each new song themselves. */
    protected open val isShortLived = true

    private fun updateTheme() {
        val appTheme = AppTheme.createAppTheme()
        setTheme(appTheme.themeRes)
        if (appTheme.applyDynamicColors) {
            val dynamicColorsOptions = DynamicColorsOptions.Builder()
                .setOnAppliedCallback {
                    // The overlay only resolves under night/v31 resources;
                    // without an active night mode it would silently no-op
                    // and leave gray dynamic-color surfaces.
                    appTheme.dynamicColorOverlay?.takeIf { isNightModeActive() }?.let { setTheme(it) }
                }
            DynamicColors.applyToActivityIfAvailable(this, dynamicColorsOptions.build())
        } else {
            // "Follow player color" is on: wallpaper colors are suppressed,
            // so the black-theme overlay must be applied directly instead of
            // riding on the dynamic-colors callback. The overlay only
            // resolves under night/v31 resources; below that it no-ops.
            val accent = PlayerAccentState.accentColor.value
            if (isShortLived && accent != 0) {
                DynamicColors.applyToActivityIfAvailable(
                    this, DynamicColorsOptions.Builder().setContentBasedSource(AccentSchemes.seedOf(accent)).build()
                )
            }
            if (isNightModeActive()) {
                appTheme.dynamicColorOverlay?.let { setTheme(it) }
            }
        }
        if (Preferences.isCustomFont) {
            setTheme(R.style.CustomFontThemeOverlay)
        }
    }

    private fun isNightModeActive(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

    fun setLightStatusBar(lightStatusBar: Boolean = surfaceColor().isColorLight) {
        windowInsetsController?.isAppearanceLightStatusBars = lightStatusBar
    }

    fun setLightNavigationBar(lightNavigationBar: Boolean = surfaceColor().isColorLight) {
        windowInsetsController?.isAppearanceLightNavigationBars = lightNavigationBar
    }

    override fun onDestroy() {
        super.onDestroy()
        windowInsetsController = null
    }
}