/*
 * Copyright (c) 2026 BoomingFlow contributors
 * Ported from SpatialFlow (SpatialFloatingLightView.kt + NonCanvasPaletteOverlay
 * + FilmGrainFilter.kt), GPL-3.0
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

package com.mardous.booming.ui.component.compose.decoration

import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Animatable
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Scale
import coil3.toBitmap
import com.mardous.booming.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap

/**
 * SpatialFlow's BlurredDrawableCache: a heap-proportional LruCache
 * (1/32 of max heap, safely bounded 2-8 MB) for finished blurred covers,
 * plus in-flight request deduplication so concurrent loads of the same
 * art share a single blur computation instead of racing.
 */
private object BlurredCoverCache {
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = (maxMemoryKb / 32).coerceIn(2048, 8192)

    private val cache = object : LruCache<String, ImageBitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4 / 1024).coerceAtLeast(1)
    }

    private val inFlightRequests = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    private fun put(key: String, cover: ImageBitmap) {
        synchronized(cache) { cache.put(key, cover) }
    }

    suspend fun getOrCompute(
        key: String,
        compute: suspend () -> ImageBitmap?
    ): ImageBitmap? {
        get(key)?.let { return it }

        val completer = CompletableDeferred<ImageBitmap?>()
        val existing = inFlightRequests.putIfAbsent(key, completer)
        if (existing != null) {
            return try {
                existing.await()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
        }

        return try {
            val result = withContext(Dispatchers.IO) {
                compute()
            }
            completer.complete(result)
            if (result != null) {
                put(key, result)
            }
            result
        } catch (e: Throwable) {
            completer.completeExceptionally(e)
            if (e is CancellationException) throw e
            null
        } finally {
            inFlightRequests.remove(key)
        }
    }
}

/**
 * SpatialFlow's reduced-motion check: system animator scale set to 0
 * (accessibility "remove animations") skips the spring color morphs and
 * renders the dim statically.
 */
private fun Context.isReducedMotionEnabled(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
        Settings.Global.getFloat(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    } else {
        false
    }

private fun coverCacheKey(model: Any?): String? = when (model) {
    null -> null
    is Song -> "song_${model.id}"
    else -> model.toString()
}

/**
 * The Spatial now playing background, matching SpatialFlow's visible
 * composition, rendered as a STATIC (non-panning) backdrop:
 * 1. Album cover downscaled to a 96px square, tint passes applied pre-blur
 *    ([SpatialTintTransformation]: 2.0x saturation + OVERLAY/plain tints),
 *    then blurred (radius 12 via Google's RenderScript Toolkit - the same
 *    engine SpatialFlow uses). Served through an LruCache (1/32 of max
 *    heap, 2-8 MB) with in-flight request deduplication, exactly like
 *    SpatialFlow's BlurredDrawableCache. On song change the new cover
 *    fades in over the previous one, which stays until then.
 * 2. The black lossEffect dim (0.42 * 0.618 on the player page, fading out
 *    on the lyrics page) is drawn FIRST, and the palette gradient on TOP
 *    of it - SpatialFlow's exact stacking (NonCanvasPaletteOverlay is a
 *    later sibling than SpatialFloatingLight's dim).
 * 3. The palette gradient itself is STATIC
 *    (vibrant 30% -> dark-vibrant 20% -> dark-muted 15%), spring-morphed
 *    on song change with SpatialFlow's NonCanvasPaletteOverlay specs.
 * 4. Apple Music-style tactile film grain (SpatialFlow's FilmGrainLayer:
 *    AGSL on Android 13+, tiled noise bitmap below), always on, over both
 *    the player and lyrics pages.
 * Under reduced motion, the springs and the dim fade are suppressed.
 */
@Composable
fun SpatialBackdrop(
    coverModel: Any?,
    vibrant: Color,
    darkVibrant: Color,
    darkMuted: Color,
    dimmed: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isReducedMotion = remember(context) { context.isReducedMotionEnabled() }

    // SpatialFlow's NonCanvasPaletteOverlay spring specs. The values are read where they are drawn,
    // so that a change of color draws again and composes nothing.
    val colorSpec: AnimationSpec<Color> =
        if (isReducedMotion) snap() else spring(stiffness = 100f, dampingRatio = 0.8f)
    val animatedVibrant = animateColorAsState(vibrant, colorSpec, label = "spatial_vibrant")
    val animatedDarkVibrant = animateColorAsState(darkVibrant, colorSpec, label = "spatial_dark_vibrant")
    val animatedDarkMuted = animateColorAsState(darkMuted, colorSpec, label = "spatial_dark_muted")

    // SpatialFloatingLight's lossEffect: tweened 0 <-> 0.618 dim progress.
    val dimAlpha = animateFloatAsState(
        targetValue = if (dimmed) 0.618f else 0f,
        animationSpec = if (isReducedMotion) snap() else tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "spatial_loss_effect"
    )

    // The covers, the newest on top. It fades in over the ones before, which stay until it covers them:
    // also when songs are skipped faster than that.
    val covers = remember { mutableStateListOf<CoverLayer>() }
    val scope = rememberCoroutineScope()
    val coverKey = coverCacheKey(coverModel)
    LaunchedEffect(coverKey) {
        val cover = loadBlurredCover(context, coverModel) ?: return@LaunchedEffect
        if (covers.lastOrNull()?.image === cover) return@LaunchedEffect
        val layer = CoverLayer(cover, Animatable(if (covers.isEmpty() || isReducedMotion) 1f else 0f))
        covers += layer
        scope.launch {
            layer.alpha.animateTo(1f, tween(durationMillis = 700, easing = LinearOutSlowInEasing))
            val index = covers.indexOf(layer)
            if (index > 0) covers.removeRange(0, index)
        }
    }

    // Kept as a picture, so that what moves over it does not draw all of this again.
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.background(Color.Black)) {
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    covers.forEach { drawCover(it.image, it.alpha.value) }
                    // lossEffect: 0.42 alpha * 0.618 animated progress,
                    // drawn UNDER the palette gradient (SpatialFlow stacks
                    // NonCanvasPaletteOverlay above the dim).
                    drawRect(Color.Black, alpha = 0.42f * dimAlpha.value)
                    // NonCanvasPaletteOverlay: static palette gradient.
                    drawRect(
                        Brush.verticalGradient(
                            listOf(
                                animatedVibrant.value.copy(alpha = 0.30f),
                                animatedDarkVibrant.value.copy(alpha = 0.20f),
                                animatedDarkMuted.value.copy(alpha = 0.15f)
                            )
                        )
                    )
                }
        )

        FilmGrainLayer(
            alphaProvider = { 1f },
            intensity = 0.055f,
            modifier = Modifier.matchParentSize()
        )
    }
}

private class CoverLayer(val image: ImageBitmap, val alpha: Animatable<Float, AnimationVector1D>)

/** Fills the area with the middle of [image]. */
private fun DrawScope.drawCover(image: ImageBitmap, alpha: Float) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val width = (size.width / scale).toInt().coerceIn(1, image.width)
    val height = (size.height / scale).toInt().coerceIn(1, image.height)
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - width) / 2, (image.height - height) / 2),
        srcSize = IntSize(width, height),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha
    )
}

/** The blurred cover of [model], from memory if it was asked for before. */
suspend fun loadBlurredCover(context: Context, model: Any?): ImageBitmap? {
    val key = coverCacheKey(model) ?: return null
    return BlurredCoverCache.getOrCompute(key) {
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(96, 96)
            .scale(Scale.FILL)
            .allowHardware(false)
            .transformations(
                SpatialTintTransformation(),
                ToolkitBlurTransformation(radius = 12)
            )
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        (result as? SuccessResult)?.image?.toBitmap()?.darkEnough()?.asImageBitmap()
    }
}

/** The text on it is light: a cover that is nearly white is made darker. */
private fun Bitmap.darkEnough(): Bitmap {
    val pixels = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    val brightness = pixels.map { (it shr 8) and 0xFF }.average() / 255
    if (brightness <= MAX_BRIGHTNESS) return this
    return copy(Bitmap.Config.ARGB_8888, true).also {
        val alpha = (255 * (1 - MAX_BRIGHTNESS / brightness)).toInt()
        android.graphics.Canvas(it).drawColor(android.graphics.Color.argb(alpha, 0, 0, 0))
    }
}

private const val MAX_BRIGHTNESS = 0.45
