package com.mardous.booming.ui.component

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.View
import android.view.ViewPropertyAnimator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator

/**
 * Lets a list fold up and out as one movement: what goes fades away, what comes fades in and the rest
 * slides to its place, all at the same time. By default they wait for each other.
 */
class FoldItemAnimator : SimpleItemAnimator() {

    private val pending = LinkedHashMap<RecyclerView.ViewHolder, () -> Unit>()
    private val running = HashMap<RecyclerView.ViewHolder, () -> Unit>()

    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
        endAnimation(holder)
        val view = holder.itemView
        view.alpha = 0f
        view.translationY = -SLIDE_DP * view.resources.displayMetrics.density
        // The rows that were here have to be on their way first, or they would be seen through it.
        pending[holder] = {
            animate(holder, { it.alpha(1f).translationY(0f).setStartDelay(DURATION / 3).setDuration(DURATION * 2 / 3) }, ::dispatchAddFinished)
        }
        return true
    }

    override fun animateRemove(holder: RecyclerView.ViewHolder): Boolean {
        endAnimation(holder)
        // The others slide over it.
        holder.itemView.translationZ = -1f
        pending[holder] = { animate(holder, { it.alpha(0f).setDuration(DURATION / 2) }, ::dispatchRemoveFinished) }
        return true
    }

    override fun animateMove(holder: RecyclerView.ViewHolder, fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
        val view = holder.itemView
        // It may still be on the way to the place it had before.
        val x = fromX + view.translationX - toX
        val y = fromY + view.translationY - toY
        endAnimation(holder)
        if (x == 0f && y == 0f) {
            dispatchMoveFinished(holder)
            return false
        }
        view.translationX = x
        view.translationY = y
        pending[holder] = {
            animate(holder, { it.translationX(0f).translationY(0f).setDuration(DURATION) }, ::dispatchMoveFinished)
        }
        return true
    }

    override fun animateChange(
        oldHolder: RecyclerView.ViewHolder,
        newHolder: RecyclerView.ViewHolder?,
        fromLeft: Int, fromTop: Int, toLeft: Int, toTop: Int
    ): Boolean {
        if (oldHolder === newHolder) return animateMove(oldHolder, fromLeft, fromTop, toLeft, toTop)
        endAnimation(oldHolder)
        dispatchChangeFinished(oldHolder, true)
        newHolder?.let {
            endAnimation(it)
            dispatchChangeFinished(it, false)
        }
        return false
    }

    /** A row with new content is bound again in place: two of them over each other would blink. */
    override fun canReuseUpdatedViewHolder(viewHolder: RecyclerView.ViewHolder) = true

    override fun runPendingAnimations() {
        val starts = pending.values.toList()
        pending.clear()
        starts.forEach { it() }
    }

    private fun animate(
        holder: RecyclerView.ViewHolder,
        target: (ViewPropertyAnimator) -> Unit,
        finished: (RecyclerView.ViewHolder) -> Unit
    ) {
        val view = holder.itemView
        fun finish() {
            if (running.remove(holder) == null) return
            view.animate().setListener(null)
            view.reset()
            finished(holder)
            if (!isRunning) dispatchAnimationsFinished()
        }
        running[holder] = {
            view.animate().setListener(null).cancel()
            finish()
        }
        view.animate().setInterpolator(FastOutSlowInInterpolator()).setStartDelay(0)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finish()
            })
            .also(target)
            .start()
    }

    private fun View.reset() {
        alpha = 1f
        translationX = 0f
        translationY = 0f
        translationZ = 0f
    }

    override fun endAnimation(item: RecyclerView.ViewHolder) {
        if (pending.remove(item) != null) {
            item.itemView.reset()
            dispatchAnimationFinished(item)
        }
        running[item]?.invoke()
    }

    override fun endAnimations() {
        pending.keys.toList().forEach(::endAnimation)
        running.keys.toList().forEach(::endAnimation)
        dispatchAnimationsFinished()
    }

    override fun isRunning(): Boolean = pending.isNotEmpty() || running.isNotEmpty()

    companion object {
        const val DURATION = 260L
        private const val SLIDE_DP = 12
    }
}
