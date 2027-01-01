package com.mardous.booming.util

/** One value that takes long to make, kept for as long as what it was made from, its key, is the same. */
class Remembered<V : Any> {

    private class Entry<V>(val key: Any, val value: V)

    @Volatile
    private var entry: Entry<V>? = null

    fun get(key: Any, make: () -> V): V {
        entry?.let { if (it.key == key) return it.value }
        return synchronized(this) {
            entry?.takeIf { it.key == key }?.value ?: make().also { entry = Entry(key, it) }
        }
    }
}
