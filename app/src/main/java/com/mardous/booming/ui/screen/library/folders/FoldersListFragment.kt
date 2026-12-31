/*
 * Copyright (c) 2025 Christians Martínez Alvarado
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

package com.mardous.booming.ui.screen.library.folders

import com.mardous.booming.extensions.isLandscape
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import com.mardous.booming.R
import com.mardous.booming.ui.IBackConsumer
import com.mardous.booming.ui.adapters.FileAdapter
import com.mardous.booming.ui.component.base.AbsRecyclerViewFragment

class FoldersListFragment : AbsRecyclerViewFragment<FileAdapter, GridLayoutManager>(),
    IBackConsumer {

    private val browser = FolderBrowser(this)

    override val titleRes: Int = R.string.folders_label
    override val isShuffleVisible: Boolean = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        libraryViewModel.getFileSystem().observe(viewLifecycleOwner) { fileSystem ->
            browser.show(fileSystem, toolbar.menu)
        }
    }

    override fun handleBackPress(): Boolean = browser.goUp()

    override fun onResume() {
        super.onResume()
        browser.reload()
    }

    override fun createLayoutManager(): GridLayoutManager {
        return GridLayoutManager(
            requireActivity(),
            resources.getInteger(if (isLandscape()) R.integer.default_list_columns_land else R.integer.default_list_columns)
        )
    }

    override fun createAdapter(): FileAdapter {
        return browser.createAdapter()
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateMenu(menu, inflater)
        browser.createMenu(menu, inflater)
    }

    override fun onPrepareMenu(menu: Menu) {
        super.onPrepareMenu(menu)
        browser.prepareMenu(menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean =
        browser.onMenuItemSelected(item) || super.onMenuItemSelected(item)

    override fun onMediaContentChanged() {
        super.onMediaContentChanged()
        browser.reload()
    }
}