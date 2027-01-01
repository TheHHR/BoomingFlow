package com.mardous.booming.ui.screen.update

import java.io.File

sealed interface UpdateDownload {
    data object None : UpdateDownload
    data class Running(val percent: Int) : UpdateDownload
    data class Ready(val apk: File) : UpdateDownload
    data object Failed : UpdateDownload

    /** The installed app is signed with another key than the releases, so that Android refuses them. */
    data object OtherKey : UpdateDownload
}
