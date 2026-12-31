package com.mardous.booming.ui.screen.settings

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.RippleDrawable
import android.view.View
import androidx.annotation.ColorInt
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroupAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.mardous.booming.R
import com.mardous.booming.extensions.dp
import com.mardous.booming.extensions.resolveColor

/** Puts the settings between two titles on one surface: round at its ends, with a slit between the rows. */
class PreferenceGroupDecoration(@param:ColorInt private val color: () -> Int) : RecyclerView.ItemDecoration() {

    private data class Look(val isFirst: Boolean, val isLast: Boolean, val color: Int)

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION || !isRow(parent, position)) return
        val side = 16.dp(view.resources)
        outRect.set(side, 0, side, 2.dp(view.resources))
        paint(view, Look(!isRow(parent, position - 1), !isRow(parent, position + 1), color()))
    }

    @SuppressLint("RestrictedApi")
    private fun isRow(parent: RecyclerView, position: Int): Boolean {
        val adapter = parent.adapter as? PreferenceGroupAdapter ?: return false
        return position in 0 until adapter.itemCount && adapter.getItem(position) !is PreferenceCategory
    }

    private fun paint(view: View, look: Look) {
        if (view.getTag(R.id.preference_look) == look) return
        view.setTag(R.id.preference_look, look)
        val end = 20.dp(view.resources).toFloat()
        val inner = 4.dp(view.resources).toFloat()
        val top = if (look.isFirst) end else inner
        val bottom = if (look.isLast) end else inner
        val shape = MaterialShapeDrawable(
            ShapeAppearanceModel.builder()
                .setTopLeftCornerSize(top).setTopRightCornerSize(top)
                .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
                .build()
        ).apply { fillColor = ColorStateList.valueOf(look.color) }
        val ripple = ColorStateList.valueOf(view.context.resolveColor(androidx.appcompat.R.attr.colorControlHighlight))
        // The background would bring its own padding.
        val padding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
        view.background = RippleDrawable(ripple, shape, null)
        view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
    }
}
