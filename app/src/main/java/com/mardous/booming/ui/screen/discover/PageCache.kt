package com.mardous.booming.ui.screen.discover

import android.os.SystemClock
import android.util.LruCache

/** Pages seen lately, by the id of what they are about, so that opening one again is instant. */
class PageCache<T : Any> {

    private class Entry<T>(val page: T, val at: Long)

    private val entries = LruCache<String, Entry<T>>(20)

    operator fun get(id: String): T? =
        entries.get(id)?.takeIf { SystemClock.elapsedRealtime() - it.at < MAX_AGE }?.page

    operator fun set(id: String, page: T) {
        entries.put(id, Entry(page, SystemClock.elapsedRealtime()))
    }

    private companion object {
        const val MAX_AGE = 60 * 60 * 1000L
    }
}
