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

package com.mardous.booming.data.model.search

import androidx.annotation.StringRes
import com.mardous.booming.R

data class SearchQuery(
    val filterMode: FilterMode? = null,
    val searched: String? = null,
    val timestamp: Long = System.currentTimeMillis()
) {

    enum class FilterMode(@StringRes val titleRes: Int) {
        Songs(R.string.songs_label),
        Albums(R.string.albums_label),
        Artists(R.string.artists_label),
        Genres(R.string.genres_label),
        Playlists(R.string.playlists_label)
    }
}