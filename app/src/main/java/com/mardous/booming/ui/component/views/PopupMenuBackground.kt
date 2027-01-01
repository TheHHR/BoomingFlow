package com.mardous.booming.ui.component.views

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import androidx.annotation.Keep
import com.google.android.material.R as M3R
import com.mardous.booming.R
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.util.Preferences
import org.xmlpull.v1.XmlPullParser

/** Behind every menu that pops up: in the color of the song when the app follows it, else in that of the theme. */
@Keep
class PopupMenuBackground : GradientDrawable() {

    private var verticalPadding = 0

    override fun inflate(r: Resources, parser: XmlPullParser, attrs: AttributeSet, theme: Resources.Theme?) {
        val isNight = (r.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val accent = PlayerAccentState.accentColor.value.takeIf { it != 0 } ?: AccentSchemes.NEUTRAL_ACCENT
        val color = TypedValue()
        when {
            Preferences.followPlayerColor -> setColor(AccentSchemes.viewScheme(accent, isNight).surfaceContainer)
            theme?.resolveAttribute(M3R.attr.colorSurfaceContainer, color, true) == true -> setColor(color.data)
        }
        cornerRadius = r.getDimension(R.dimen.m3_popup_window_corner_size)
        verticalPadding = (10 * r.displayMetrics.density).toInt()
    }

    override fun getPadding(padding: Rect): Boolean {
        padding.set(0, verticalPadding, 0, verticalPadding)
        return true
    }

    /** Not kept by the system: the next menu may be that of another song. */
    override fun getConstantState(): ConstantState? = null
}
