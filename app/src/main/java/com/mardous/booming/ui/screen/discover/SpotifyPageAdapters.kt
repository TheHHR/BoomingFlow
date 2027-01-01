package com.mardous.booming.ui.screen.discover

import com.mardous.booming.data.model.Album
import android.graphics.Rect
import androidx.dynamicanimation.animation.SpringForce
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.core.view.children
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import coil3.load
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import com.mardous.booming.R
import com.mardous.booming.core.PlayerAccentState
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.util.Preferences
import com.mardous.booming.core.model.theme.AccentSchemes
import com.mardous.booming.extensions.isNightMode
import com.mardous.booming.coil.DEFAULT_ALBUM_IMAGE
import com.mardous.booming.coil.DEFAULT_ARTIST_IMAGE
import com.mardous.booming.coil.DEFAULT_PLAYLIST_IMAGE
import com.mardous.booming.coil.DEFAULT_SONG_IMAGE
import com.mardous.booming.coil.placeholderDrawableRes
import com.mardous.booming.databinding.ItemHomeGreetingBinding
import com.mardous.booming.databinding.ItemHomeShelfBinding
import com.mardous.booming.databinding.ItemSpotifyChipsBinding
import com.mardous.booming.databinding.ItemSpotifyConnectBinding
import com.mardous.booming.databinding.ItemSpotifyShortcutBinding
import com.mardous.booming.databinding.ItemSpotifyShortcutsBinding
import com.mardous.booming.online.data.spotify.SpotifyHomeChip
import com.mardous.booming.online.data.spotify.SpotifyHomeItem

/** One row of a page, bound by [bind]. */
class SingleItemAdapter<B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup, Boolean) -> B,
    private val bind: (B) -> Unit
) : RecyclerView.Adapter<SingleItemAdapter.ViewHolder<B>>() {

    class ViewHolder<B : ViewBinding>(val binding: B) : RecyclerView.ViewHolder(binding.root)

    private val stableId = View.generateViewId().toLong()

    init {
        setHasStableIds(true)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder<B> =
        ViewHolder(inflate(LayoutInflater.from(parent.context), parent, false))

    var isVisible = true
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    override fun onBindViewHolder(holder: ViewHolder<B>, position: Int) = bind(holder.binding)

    override fun getItemCount(): Int = if (isVisible) 1 else 0

    override fun getItemId(position: Int): Long = stableId
}

/** The colour that follows the player, or 0 when that is off. */
private val playerAccent: Int
    get() = if (Preferences.followPlayerColor) PlayerAccentState.accentColor.value else 0

/** Paints the first [count] rows in the colour of the player again, without blinking. */
fun RecyclerView.Adapter<*>.repaint(count: Int) = notifyItemRangeChanged(0, minOf(count, itemCount), Unit)

/** Filters over a list, one of which is chosen: that one is round, its neighbours are squarer. */
fun ItemSpotifyChipsBinding.show(
    entries: List<SpotifyHomeChip>,
    chosen: () -> String,
    onChoose: (String) -> Unit,
    onLongPress: ((View, String) -> Unit)? = null
) {
    val row = chips
    // Rows are bound again for a new colour or a new choice; the buttons stay, so that they can animate.
    if (row.children.map { (it as MaterialButton).text.toString() }.toList() != entries.map { it.label }) {
        row.removeAllViews()
        repeat(entries.size) { LayoutInflater.from(row.context).inflate(R.layout.item_spotify_chip, row, true) }
    }
    entries.forEachIndexed { index, entry ->
        val button = row.getChildAt(index) as MaterialButton
        button.text = entry.label
        button.setOnClickListener {
            if (entry.id != chosen()) {
                onChoose(entry.id)
                show(entries, chosen, onChoose, onLongPress)
            }
        }
        button.setOnLongClickListener { onLongPress?.invoke(it, entry.id); onLongPress != null }

        val on = entry.id == chosen()
        val accent = playerAccent
        if (accent != 0) {
            button.applyPlayerAccent(accent, tonal = !on)
        } else {
            fun color(attr: Int) = MaterialColors.getColorStateListOrNull(row.context, attr)
            button.backgroundTintList = color(if (on) androidx.appcompat.R.attr.colorPrimary else MaterialR.attr.colorSurfaceContainerHigh)
            button.setTextColor(color(if (on) MaterialR.attr.colorOnPrimary else MaterialR.attr.colorOnSurfaceVariant))
        }
        // The shape springs from one to the other. A row may be bound twice for one tap.
        val radius = row.resources.displayMetrics.density * if (on) 20 else 10
        val spring = button.getTag(R.id.chips) as? SpringAnimation
        when {
            spring != null -> spring.animateToFinalPosition(radius)
            button.isLaidOut -> button.cornerSpring().animateToFinalPosition(radius)
            else -> button.cornerRadius = radius.toInt()
        }
        // The row may be wider than the screen.
        if (on && !button.isSelected) button.post {
            button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height))
        }
        button.isSelected = on
    }
}

private fun MaterialButton.cornerSpring() =
    SpringAnimation(this, object : FloatPropertyCompat<MaterialButton>("cornerRadius") {
        override fun getValue(view: MaterialButton) = view.cornerRadius.toFloat()
        override fun setValue(view: MaterialButton, value: Float) {
            view.cornerRadius = value.toInt().coerceAtLeast(0)
        }
    }).also {
        it.spring = SpringForce().setDampingRatio(0.6f).setStiffness(800f)
        setTag(R.id.chips, it)
    }

fun greetingAdapter(text: String) = SingleItemAdapter(ItemHomeGreetingBinding::inflate) { it.greeting.text = text }

/** The row that asks to sign in. */
fun connectAdapter(onClick: () -> Unit) = SingleItemAdapter(ItemSpotifyConnectBinding::inflate) { row ->
    row.connectButton.applyPlayerAccent(playerAccent)
    playerAccent.takeIf { it != 0 }?.let { accent ->
        row.root.setCardBackgroundColor(AccentSchemes.viewScheme(accent, row.root.context.isNightMode).surfaceContainer)
    }
    row.connectButton.setOnClickListener { onClick() }
}

fun shelfAdapter(
    title: String,
    items: List<SpotifyHomeItem>,
    onClick: (SpotifyHomeItem, View) -> Unit
): RecyclerView.Adapter<*> = Shelf(title, onClick).also { it.show(items) }.adapter

/**
 * A title over cards that scroll sideways. The third card peeks in, which says that there is more.
 * Without cards there is no title either.
 */
class Shelf(private val title: String, onClick: (SpotifyHomeItem, View) -> Unit) {

    private val cards = SpotifyCardAdapter(R.layout.item_home_card, title, onClick)

    /** [local] are the albums of the phone among the [items], by their uri. */
    fun show(items: List<SpotifyHomeItem>, local: Map<String, Album> = emptyMap()) {
        // What comes in before the first card is to be seen, unless the cards were scrolled.
        val isAtStart = shelf?.canScrollHorizontally(if (shelf?.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1 else -1) == false
        cards.localAlbums = local
        cards.dataSet = items
        if (isAtStart) shelf?.scrollToPosition(0)
        adapter.isVisible = items.isNotEmpty()
    }

    private var shelf: RecyclerView? = null

    val adapter = SingleItemAdapter(ItemHomeShelfBinding::inflate) { binding ->
        shelf = binding.shelf
        binding.title.text = title
        if (binding.shelf.layoutManager == null) {
            binding.shelf.layoutManager =
                LinearLayoutManager(binding.root.context, LinearLayoutManager.HORIZONTAL, false).apply {
                    // As many cards as are seen, made ready while the page still scrolls towards them.
                    initialPrefetchItemCount = 3
                }
        }
        if (binding.shelf.adapter !== cards) binding.shelf.adapter = cards
    }
}

/** Two columns of small cards, for what the listener comes back to. */
fun shortcutsAdapter(
    items: List<SpotifyHomeItem>,
    onClick: (SpotifyHomeItem, View) -> Unit
) = SingleItemAdapter(ItemSpotifyShortcutsBinding::inflate) { binding ->
    val inflater = LayoutInflater.from(binding.root.context)
    val columns = listOf(binding.start, binding.end)
    columns.forEach { it.removeAllViews() }
    items.forEachIndexed { index, item ->
        val card = ItemSpotifyShortcutBinding.inflate(inflater, columns[index % 2], true)
        val look = item.look(binding.root.context)
        card.title.text = look.title
        if (look.round) card.image.shapeAppearanceModel = roundShape
        card.image.load(look.image) {
            placeholderDrawableRes(card.root.context, look.placeholder)
        }
        card.image.transitionName = "shortcut/${item.uri}"
        card.root.setOnClickListener { onClick(item, card.image) }
    }
}

/** Of the pictures of artists. */
val roundShape: ShapeAppearanceModel =
    ShapeAppearanceModel.builder().setAllCornerSizes(RelativeCornerSize(0.5f)).build()

/** How an item of any kind is shown on a card. */
class CardLook(
    val title: String,
    val text: String,
    /** Anything Coil can load. */
    val image: Any?,
    val placeholder: Int,
    val round: Boolean = false
)

fun SpotifyHomeItem.look(context: android.content.Context): CardLook = when (this) {
    is SpotifyHomeItem.Playlist -> CardLook(
        title = name,
        text = ownerName ?: context.getString(R.string.playlist_label),
        image = if (id == SpotifyHomeItem.LIKED_SONGS_ID) R.drawable.liked_songs_cover else imageUrl,
        placeholder = DEFAULT_PLAYLIST_IMAGE
    )
    is SpotifyHomeItem.Album -> CardLook(
        title = name,
        text = artists.joinToString { it.name }.ifEmpty { context.getString(R.string.album) },
        image = imageUrl,
        placeholder = DEFAULT_ALBUM_IMAGE
    )
    is SpotifyHomeItem.Artist ->
        CardLook(name, context.getString(R.string.artist), imageUrl, DEFAULT_ARTIST_IMAGE, round = true)
    is SpotifyHomeItem.Track -> CardLook(
        title = track.name,
        text = track.artists.joinToString { it.name },
        image = track.album?.images?.maxByOrNull { it.width ?: 0 }?.url,
        placeholder = DEFAULT_SONG_IMAGE
    )
}
