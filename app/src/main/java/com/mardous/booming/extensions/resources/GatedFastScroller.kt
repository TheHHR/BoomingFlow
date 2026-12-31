/*
 * Copyright 2019 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.mardous.booming.extensions.resources

import android.util.SparseIntArray
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import android.view.MotionEvent
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mardous.booming.R
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder
import me.zhanghai.android.fastscroll.PopupTextProvider
import me.zhanghai.android.fastscroll.Predicate

/**
 * While a playlist reorder session is active the drag handle occupies
 * the trailing edge of every row — the same strip where the fast
 * scroller grabs gestures (48dp touch target around track/thumb). The
 * scroller intercepts before child views, so without a gate it steals
 * every drag started on the handle and the scrollbar "takes over".
 * The library ships no disable API, so the touch event listener is
 * gated at the app level instead.
 */
class FastScrollGate(var touchEnabled: Boolean = true)

/**
 * A [FastScroller] and its [FastScrollGate].
 */
class GatedFastScroller(val scroller: FastScroller, val gate: FastScrollGate)

/**
 * A port of the library's RecyclerViewHelper whose touch listener defers
 * to a [FastScrollGate]: while gated off the scroller never intercepts,
 * so gestures reach the drag handle. Unlike the library's, it does not
 * take all rows to be alike: see [Rows].
 */
class GatedRecyclerViewHelper(
    private val view: RecyclerView,
    private val gate: FastScrollGate,
    private val popupTextProvider: PopupTextProvider? = null
) : FastScroller.ViewHelper {

    private val tempRect = Rect()

    override fun addOnPreDrawListener(onPreDraw: Runnable) {
        view.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
                onPreDraw.run()
            }
        })
    }

    override fun addOnScrollChangedListener(onScrollChanged: Runnable) {
        view.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                onScrollChanged.run()
            }
        })
    }

    override fun addOnTouchEventListener(onTouchEvent: Predicate<MotionEvent>) {
        view.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(
                recyclerView: RecyclerView,
                event: MotionEvent
            ): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    Log.d("BoomingFlowDrag", "scroller saw DOWN, gate=${gate.touchEnabled}")
                }
                if (!gate.touchEnabled) return false
                return onTouchEvent.test(event)
            }

            override fun onTouchEvent(recyclerView: RecyclerView, event: MotionEvent) {
                onTouchEvent.test(event)
            }
        })
    }

    /** The rows of the list as it scrolls: where each begins, and the first item in it. */
    private class Rows(val tops: IntArray, val items: IntArray, val height: Int)

    private var rows: Rows? = null

    /** By view type: a title is lower than a row, and a row lower than a line of covers. */
    private val heights = SparseIntArray()
    private var observed: RecyclerView.Adapter<*>? = null
    private val observer = object : RecyclerView.AdapterDataObserver() {
        override fun onChanged() { rows = null }
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) { rows = null }
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) { rows = null }
    }

    private fun rows(): Rows? {
        val layoutManager = verticalLinearLayoutManager ?: return null
        val adapter = view.adapter ?: return null
        if (adapter !== observed) {
            observed?.unregisterAdapterDataObserver(observer)
            adapter.registerAdapterDataObserver(observer)
            observed = adapter
            heights.clear()
            rows = null
        }
        // What was seen of each kind stands for those that were not.
        for (index in 0 until view.childCount) {
            val holder = view.getChildViewHolder(view.getChildAt(index))
            if (holder.bindingAdapterPosition == RecyclerView.NO_POSITION) continue
            view.getDecoratedBoundsWithMargins(holder.itemView, tempRect)
            if (tempRect.height() > 0 && heights.get(holder.itemViewType) == 0) {
                heights.put(holder.itemViewType, tempRect.height())
                rows = null
            }
        }
        if (heights.size() == 0) return null
        rows?.let { return it }

        val grid = layoutManager as? GridLayoutManager
        val columns = grid?.spanCount ?: 1
        val usual = heights.valueAt(heights.size() - 1)
        val count = adapter.itemCount
        val tops = IntArray(count)
        val items = IntArray(count)
        var size = 0
        var top = 0
        var height = 0
        var used = columns
        for (position in 0 until count) {
            val span = grid?.spanSizeLookup?.getSpanSize(position) ?: 1
            if (used + span > columns) {
                top += height
                tops[size] = top
                items[size++] = position
                height = heights.get(adapter.getItemViewType(position), usual)
                used = 0
            }
            used += span
        }
        return Rows(tops.copyOf(size), items.copyOf(size), top + height).also { rows = it }
    }

    /** The last row that begins at or before [value] in [starts]. */
    private fun rowAt(starts: IntArray, value: Int): Int =
        starts.binarySearch(value).let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)

    override fun getScrollRange(): Int {
        val rows = rows() ?: return 0
        return if (rows.items.isEmpty()) 0 else view.paddingTop + rows.height + view.paddingBottom
    }

    override fun getScrollOffset(): Int {
        val rows = rows() ?: return 0
        val position = firstItemAdapterPosition
        if (position == RecyclerView.NO_POSITION || rows.items.isEmpty()) return 0
        return view.paddingTop + rows.tops[rowAt(rows.items, position)] - firstItemOffset
    }

    override fun scrollTo(offset: Int) {
        // Stop any scroll in progress for RecyclerView.
        view.stopScroll()
        val rows = rows() ?: return
        if (rows.items.isEmpty()) return
        val y = offset - view.paddingTop
        val row = rowAt(rows.tops, y)
        // LinearLayoutManager actually takes offset from paddingTop instead of top of RecyclerView.
        verticalLinearLayoutManager
            ?.scrollToPositionWithOffset(rows.items[row], rows.tops[row] - y - view.paddingTop)
    }

    override fun getPopupText(): CharSequence? {
        var provider = popupTextProvider
        if (provider == null) {
            val adapter = view.adapter
            if (adapter is PopupTextProvider) {
                provider = adapter
            }
        }
        if (provider == null) return null
        val position = firstItemAdapterPosition
        if (position == RecyclerView.NO_POSITION) return null
        return provider.getPopupText(view, position)
    }

    private val firstItemAdapterPosition: Int
        get() {
            if (view.childCount == 0) return RecyclerView.NO_POSITION
            val itemView = view.getChildAt(0) ?: return RecyclerView.NO_POSITION
            val linearLayoutManager = verticalLinearLayoutManager
                ?: return RecyclerView.NO_POSITION
            return linearLayoutManager.getPosition(itemView)
        }

    private val firstItemOffset: Int
        get() {
            val itemView = view.getChildAt(0) ?: return 0
            view.getDecoratedBoundsWithMargins(itemView, tempRect)
            return tempRect.top
        }

    private val verticalLinearLayoutManager: LinearLayoutManager?
        get() {
            val layoutManager = view.layoutManager as? LinearLayoutManager ?: return null
            if (layoutManager.orientation != RecyclerView.VERTICAL) return null
            return layoutManager
        }
}

/**
 * Builds the same MD2 fast scroller as [createFastScroller], but with
 * a [FastScrollGate] wired through a [GatedRecyclerViewHelper].
 */
fun RecyclerView.createGatedFastScroller(disablePopup: Boolean = false): GatedFastScroller {
    val gate = FastScrollGate()
    val helper = GatedRecyclerViewHelper(this, gate)
    val builder = FastScrollerBuilder(this)
        .useMd2Style()
        .setViewHelper(helper)
    ContextCompat.getDrawable(context, R.drawable.scroller_thumb)?.let {
        builder.setThumbDrawable(it)
    }
    ContextCompat.getDrawable(context, R.drawable.scroller_track)?.let {
        builder.setTrackDrawable(it)
    }
    if (disablePopup) {
        builder.setPopupTextProvider { _, _ -> "" }
    }
    return GatedFastScroller(builder.build(), gate)
}
