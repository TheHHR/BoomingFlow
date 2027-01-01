package com.mardous.booming.extensions.resources

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.mardous.booming.R
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.extensions.isNightMode
import kotlin.math.abs

/** The colour of a cover behind the top of its page, which goes as the cover scrolls away. */
class CoverGlow private constructor(page: ViewGroup, private val header: View) {

    /** Or else it is in the bar above the list. */
    private val isInList = header.parent is RecyclerView
    private val gradient = GradientDrawable().apply { orientation = GradientDrawable.Orientation.TOP_BOTTOM }
    private var color = 0
    private var strength = 0f
    private var inSight = 1f

    init {
        page.background = LayerDrawable(arrayOf(gradient)).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, page.resources.displayMetrics.heightPixels * 3 / 5)
        }
        page.children.filterIsInstance<AppBarLayout>().forEach { bar ->
            bar.isLiftOnScroll = false
            bar.statusBarForeground = null
            bar.setBackgroundColor(Color.TRANSPARENT)
            bar.addOnOffsetChangedListener { _, offset ->
                if (!isInList) fade(abs(offset) / bar.totalScrollRange.coerceAtLeast(1).toFloat())
            }
        }
        page.children.filterIsInstance<RecyclerView>().firstOrNull()?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(list: RecyclerView, dx: Int, dy: Int) {
                    val manager = list.layoutManager as? LinearLayoutManager ?: return
                    val first = manager.findViewByPosition(0)
                    fade(if (first == null) 1f else -first.top / first.height.coerceAtLeast(1).toFloat())
                }
            }
        )
    }

    private fun fade(gone: Float) {
        inSight = (1f - gone).coerceIn(0f, 1f)
        draw()
    }

    private fun draw() {
        gradient.alpha = (255 * strength * inSight).toInt()
    }

    private fun show(@ColorInt accent: Int) {
        val newColor = AccentSchemes.viewScheme(accent, header.context.isNightMode).primaryContainer
        if (newColor == color) return
        color = newColor
        gradient.colors = intArrayOf(newColor, ColorUtils.setAlphaComponent(newColor, 0))
        ValueAnimator.ofFloat(strength, 1f).setDuration(400).apply {
            addUpdateListener {
                strength = it.animatedValue as Float
                draw()
            }
        }.start()
        draw()
    }

    companion object {
        /** [header] is the part of a page that has its cover. */
        fun show(header: View, @ColorInt accent: Int) {
            if (accent == 0) return
            val page = generateSequence(header.parent) { it.parent }
                .filterIsInstance<CoordinatorLayout>().firstOrNull() ?: return
            val glow = page.getTag(R.id.tag_cover_glow) as? CoverGlow
                ?: CoverGlow(page, header).also { page.setTag(R.id.tag_cover_glow, it) }
            glow.show(accent)
        }
    }
}
