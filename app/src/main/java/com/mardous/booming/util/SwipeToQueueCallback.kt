package com.mardous.booming.util

import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import androidx.appcompat.content.res.AppCompatResources
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.extensions.isNightMode
import com.mardous.booming.R
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/**
 * Swipe a song row right to play it next, left to add it to the queue.
 * The swipe never completes (the row springs back on release); the action fires on
 * release if the finger got past [TRIGGER_FRACTION] of the width.
 * Rows opt in by implementing [Target]; vertical single-column lists only.
 */
class SwipeToQueueCallback : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    interface Target {
        val canSwipeToQueue: Boolean
        fun onSwipeToQueue(playNext: Boolean)
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var armed: RecyclerView.ViewHolder? = null
    private var armedPlayNext = false

    override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
        val lm = recyclerView.layoutManager
        val verticalList = lm is LinearLayoutManager && lm.orientation == RecyclerView.VERTICAL &&
                (lm !is GridLayoutManager || lm.spanCount == 1)
        return if (verticalList && (viewHolder as? Target)?.canSwipeToQueue == true) {
            super.getSwipeDirs(recyclerView, viewHolder)
        } else 0
    }

    override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder) = Float.MAX_VALUE

    override fun getSwipeEscapeVelocity(defaultValue: Float) = Float.MAX_VALUE

    override fun onChildDraw(
        c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
        dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
    ) {
        if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            return
        }
        val view = viewHolder.itemView
        val limit = view.width * TRIGGER_FRACTION
        val reached = abs(dX) >= limit
        // Rubber band: the row slows down and stops short of the edge, so it reads as "pull", not "dismiss".
        val maxShown = view.width * MAX_SHOWN_FRACTION
        val shownDx = sign(dX) * maxShown * (1 - exp(-abs(dX) / maxShown))
        if (isCurrentlyActive) {
            if (reached && armed !== viewHolder) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            armed = if (reached) viewHolder else null
            armedPlayNext = dX > 0
        }
        if (shownDx != 0f) {
            val playNext = shownDx > 0
            val scheme = PlayerAccentState.accentColor.value.takeIf { it != 0 && Preferences.followPlayerColor }
                ?.let { AccentSchemes.viewScheme(it, view.context.isNightMode) }
            paint.color = when {
                scheme == null -> MaterialColors.getColor(
                    view,
                    if (reached) com.google.android.material.R.attr.colorPrimaryContainer
                    else com.google.android.material.R.attr.colorSurfaceContainerHighest
                )
                reached -> scheme.primaryContainer
                else -> scheme.surfaceContainer
            }
            val left = if (playNext) view.left.toFloat() else view.right + shownDx
            val right = if (playNext) view.left + shownDx else view.right.toFloat()
            c.drawRect(left, view.top.toFloat(), right, view.bottom.toFloat(), paint)
            AppCompatResources.getDrawable(
                view.context,
                if (playNext) R.drawable.ic_queue_play_next_24dp else R.drawable.ic_queue_music_24dp
            )?.mutate()?.let { icon ->
                icon.setTint(when {
                    scheme == null -> MaterialColors.getColor(
                        view,
                        if (reached) com.google.android.material.R.attr.colorOnPrimaryContainer
                        else com.google.android.material.R.attr.colorOnSurfaceVariant
                    )
                    reached -> scheme.onPrimaryContainer
                    else -> scheme.onSurfaceVariant
                })
                val size = icon.intrinsicWidth
                val margin = (abs(shownDx) - size) / 2
                val iconLeft = if (playNext) view.left + margin else view.right - margin - size
                val top = view.top + (view.height - size) / 2
                icon.setBounds(iconLeft.toInt(), top, iconLeft.toInt() + size, top + size)
                if (margin > 0) icon.draw(c)
            }
        }
        super.onChildDraw(c, recyclerView, viewHolder, shownDx, dY, actionState, isCurrentlyActive)
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        if (armed === viewHolder) {
            armed = null
            (viewHolder as? Target)?.onSwipeToQueue(armedPlayNext)
        }
    }

    private class Helper : ItemTouchHelper(SwipeToQueueCallback())

    companion object {
        private const val TRIGGER_FRACTION = 0.25f
        private const val MAX_SHOWN_FRACTION = 0.4f

        /** Idempotent: ConcatAdapters attach several song adapters to one list. */
        fun attach(recyclerView: RecyclerView) {
            for (i in 0 until recyclerView.itemDecorationCount) {
                if (recyclerView.getItemDecorationAt(i) is Helper) return
            }
            Helper().attachToRecyclerView(recyclerView)
        }
    }
}
