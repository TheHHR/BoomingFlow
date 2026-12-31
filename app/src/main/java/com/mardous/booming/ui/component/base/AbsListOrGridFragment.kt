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

import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.animation.AnimationUtils
import androidx.annotation.LayoutRes
import androidx.core.content.edit
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mardous.booming.R
import com.mardous.booming.core.model.GridViewType
import com.mardous.booming.extensions.isLandscape

/** A list that is seen in one of two ways: as rows, or as a grid of covers, three in a line. */
abstract class AbsListOrGridFragment<Adt : RecyclerView.Adapter<*>> :
    AbsRecyclerViewFragment<Adt, GridLayoutManager>() {

    /** What the settings of this list start with. */
    protected abstract val preferenceName: String

    protected open val isGridByDefault: Boolean = true
    protected open val defaultViewType: GridViewType = GridViewType.Normal

    // It was the number of columns once, which is why it is a number: more than one is the grid.
    protected var isGridMode: Boolean
        get() = sharedPreferences.getInt("${preferenceName}_grid_size", if (isGridByDefault) 2 else 1) > 1
        private set(value) {
            sharedPreferences.edit { putInt("${preferenceName}_grid_size", if (value) 2 else 1) }
            onViewChanged()
        }

    protected var viewType: GridViewType
        get() = sharedPreferences.getString("${preferenceName}_view_type", null)
            .let { name -> GridViewType.entries.firstOrNull { it.name == name } } ?: defaultViewType
        private set(value) {
            sharedPreferences.edit { putString("${preferenceName}_view_type", value.name) }
            onViewChanged()
        }

    @get:LayoutRes
    protected open val itemLayoutRes: Int
        get() = if (isGridMode) viewType.layoutRes else R.layout.item_list

    private val columns: Int
        get() = resources.getInteger(
            when {
                isGridMode -> if (resources.isLandscape) R.integer.default_grid_columns_land else R.integer.default_grid_columns
                else -> if (resources.isLandscape) R.integer.default_list_columns_land else R.integer.default_list_columns
            }
        )

    override fun createLayoutManager() = GridLayoutManager(requireContext(), columns)

    protected open fun onViewChanged() {
        invalidateLayoutManager()
        invalidateAdapter()
        applyPadding()
        recyclerView.layoutAnimation =
            AnimationUtils.loadLayoutAnimation(requireContext(), R.anim.layout_animation_fall_down)
        recyclerView.scheduleLayoutAnimation()
        requireActivity().invalidateMenu()
    }

    private fun applyPadding() {
        val miniPlayerHeight = libraryViewModel.getMiniPlayerMargin().value?.totalMargin ?: 0
        val padding = GridViewType.getMarginForLayout(itemLayoutRes)
        recyclerView.setPadding(padding, padding, padding, padding + miniPlayerHeight)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyPadding()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        menu.findItem(R.id.action_list_or_grid).run {
            isVisible = true
            setIcon(if (isGridMode) R.drawable.ic_view_list_24dp else R.drawable.ic_grid_view_24dp)
            setTitle(if (isGridMode) R.string.action_view_as_list else R.string.action_view_as_grid)
        }
        menu.findItem(R.id.action_view_type).run {
            isVisible = isGridMode
            subMenu?.findItem(viewType.itemId)?.isChecked = true
        }
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_list_or_grid) {
            isGridMode = !isGridMode
            return true
        }
        GridViewType.entries.firstOrNull { it.itemId == item.itemId }?.let {
            viewType = it
            return true
        }
        return super.onMenuItemSelected(item)
    }
}
