package com.mardous.booming.ui.screen.player.cover

import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.viewpager.widget.PagerAdapter
import coil3.dispose
import coil3.toBitmap
import com.google.android.material.card.MaterialCardView
import com.google.android.material.imageview.ShapeableImageView
import com.mardous.booming.R
import com.mardous.booming.coil.songImage
import com.mardous.booming.core.model.PaletteColor
import com.mardous.booming.core.palette.PaletteProcessor
import com.mardous.booming.data.model.Song
import com.mardous.booming.extensions.resources.setCornerRadius
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The covers of the queue. Those that went out of reach are used again for the ones that come. */
class AlbumCoverPagerAdapter(
    dataSet: List<Song>,
    private val palettes: LruCache<Long, MutableStateFlow<PaletteColor?>>,
    private val scope: CoroutineScope
) : PagerAdapter() {

    /** May only grow at its end: the pages that are there stay as they are. */
    var dataSet: List<Song> = dataSet
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    private val unusedPages = ArrayDeque<View>()

    override fun getCount(): Int = dataSet.size

    override fun isViewFromObject(view: View, page: Any): Boolean = view === page

    override fun instantiateItem(container: ViewGroup, position: Int): Any {
        val page = unusedPages.removeLastOrNull() ?: createPage(container)
        // New parameters: in those of a used page ViewPager left the position it had.
        container.addView(page, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        loadCover(page.findViewById(R.id.player_image), dataSet[position])
        return page
    }

    override fun destroyItem(container: ViewGroup, position: Int, page: Any) {
        page as View
        container.removeView(page)
        page.findViewById<ImageView>(R.id.player_image).dispose()
        unusedPages.addLast(page)
    }

    private fun createPage(container: ViewGroup): View {
        val layout =
            if (Preferences.isCarouselEffect) R.layout.fragment_album_cover_carousel
            else R.layout.fragment_album_cover_m3
        val page = LayoutInflater.from(container.context).inflate(layout, container, false)
        val cornerRadius = Preferences.getNowPlayingImageCornerRadius(container.context).toFloat()
        when (val image = page.findViewById<ImageView>(R.id.player_image)) {
            is ShapeableImageView -> image.setCornerRadius(cornerRadius)
            else -> page.findViewById<MaterialCardView>(R.id.player_image_card).setCornerRadius(cornerRadius)
        }
        return page
    }

    private fun loadCover(image: ImageView, song: Song) {
        val context = image.context
        val palette = palettes[song.id]
        image.songImage(song) {
            memoryCacheKey("nowplaying:song:${song.id}")
            listener(
                onError = { _, _ -> palette.value = PaletteColor.errorColor(context) },
                onSuccess = { _, result ->
                    scope.launch { palette.value = PaletteProcessor.getPaletteColor(context, result.image.toBitmap()) }
                }
            )
        }
    }
}
