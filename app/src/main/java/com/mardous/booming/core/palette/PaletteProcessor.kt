package com.mardous.booming.core.palette

import com.mardous.booming.core.model.theme.AccentSchemes
import com.kyant.m3color.score.Score
import com.kyant.m3color.quantize.QuantizerCelebi
import com.kyant.m3color.hct.Hct
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import androidx.core.graphics.ColorUtils
import com.mardous.booming.core.model.PaletteColor
import com.mardous.booming.core.model.SpatialSwatchColors
import com.mardous.booming.extensions.resources.isColorLight
import com.mardous.booming.util.color.NotificationColorUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

object PaletteProcessor {

    private const val POPULATION_FRACTION_FOR_MORE_VIBRANT = 1.0f
    private const val MIN_SATURATION_WHEN_DECIDING = 0.19f
    private const val MINIMUM_IMAGE_FRACTION = 0.002
    private const val POPULATION_FRACTION_FOR_DOMINANT = 0.01f
    private const val POPULATION_FRACTION_FOR_WHITE_OR_BLACK = 2.5f

    private const val MIN_CHROMA = 15.0
    private const val MIN_TONE = 12.0
    /** With less color than this, a cover is a black and white one. */
    private const val MIN_COLORED_SHARE = 0.03f

    private const val BLACK_MAX_LIGHTNESS = 0.08f
    private const val WHITE_MIN_LIGHTNESS = 0.90f
    private const val RESIZE_BITMAP_AREA = 150 * 150

    private const val LIGHTNESS_TEXT_DIFFERENCE_LIGHT = 20
    private const val LIGHTNESS_TEXT_DIFFERENCE_DARK = -10

    private val mBlackWhiteFilter = Palette.Filter { _: Int, hsl: FloatArray ->
        !isWhiteOrBlack(hsl)
    }

    suspend fun getPaletteColor(
        context: Context,
        bitmap: Bitmap,
        colorAccuracy: Boolean = true
    ): PaletteColor = withContext(Dispatchers.Default) {
        try {
            if (bitmap.isRecycled) {
                return@withContext PaletteColor.errorColor(context)
            }

            val requestedSize = if (colorAccuracy) 128 else 32
            val workingBitmap =
                if (bitmap.width > requestedSize || bitmap.height > requestedSize)
                    bitmap.scale(requestedSize, requestedSize)
                else bitmap

            // SpatialFlow-style extraction: a richer swatch pool, a
            // population-weighted chromatic accent and HSL post-processing
            // with monochrome fallbacks.
            val palette = Palette.from(workingBitmap)
                .maximumColorCount(24)
                .resizeBitmapArea(RESIZE_BITMAP_AREA)
                .generate()

            // Spatial background blobs (vibrant / dark-vibrant / dark-muted)
            // come from the same palette pass, so they cost nothing extra.
            // Fallback chains mirror SpatialFlow's PlayerPaletteEffect:
            // vibrant prefers the raw vibrant/light-vibrant swatches before
            // Palette's target-color search, dark-vibrant darkens the vibrant
            // tone via HSL when its swatch is missing (richer tones than a
            // plain target-color lookup), and dark-muted steps down through
            // muted before landing on the dominant color.
            val dominantInt = palette.dominantSwatch?.rgb ?: Color.BLACK
            val spatialVibrant = palette.vibrantSwatch?.rgb
                ?: palette.lightVibrantSwatch?.rgb
                ?: palette.getVibrantColor(dominantInt)
            val spatialDarkVibrant = palette.darkVibrantSwatch?.rgb
                ?: run {
                    val hsl = FloatArray(3)
                    ColorUtils.colorToHSL(spatialVibrant, hsl)
                    hsl[2] = (hsl[2] * 0.45f).coerceIn(0.12f, 0.32f)
                    ColorUtils.HSLToColor(hsl)
                }
            val spatialDarkMuted = palette.darkMutedSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: dominantInt
            val spatialColors = SpatialSwatchColors(
                vibrant = spatialVibrant,
                darkVibrant = spatialDarkVibrant,
                darkMuted = spatialDarkMuted
            )

            // The accent is chosen the way Android chooses the colours of a wallpaper: by how much of the
            // picture shares the hue, not by one swatch that happens to be the most saturated.
            val seed = accentOf(workingBitmap)
            val isMonochromatic = !AccentSchemes.isColorful(seed)

            val backgroundSwatch = palette.dominantSwatch
            val bgHsl = FloatArray(3)
            ColorUtils.colorToHSL(
                backgroundSwatch?.rgb ?: palette.getDominantColor(0xFF0F0F0F.toInt()),
                bgHsl
            )

            val accentHsl = FloatArray(3)
            val finalAccent = if (isMonochromatic) Color.WHITE else {
                // Bright enough to be seen where it is used as it is; the schemes only take hue and chroma.
                val hct = Hct.fromInt(seed)
                Hct.from(hct.hue, hct.chroma, hct.tone.coerceIn(60.0, 80.0)).toInt()
            }
            ColorUtils.colorToHSL(finalAccent, accentHsl)

            // Background post-processing.
            val finalBackground = if (isMonochromatic) {
                bgHsl[0] = 0f; bgHsl[1] = 0f; bgHsl[2] = 0.30f
                ColorUtils.HSLToColor(bgHsl)
            } else {
                if (bgHsl[1] < 0.16f) {
                    // Borrow hue from the accent when the dominant is muddy.
                    bgHsl[0] = accentHsl[0]
                    bgHsl[1] = (accentHsl[1] * 0.36f).coerceIn(0.18f, 0.40f)
                } else {
                    bgHsl[1] = bgHsl[1].coerceIn(0.18f, 0.60f)
                }
                bgHsl[2] = bgHsl[2].coerceIn(0.22f, 0.48f)
                ColorUtils.HSLToColor(bgHsl)
            }
            val foregroundColor = if (finalBackground.isColorLight) {
                selectForegroundColorForSwatches(
                    palette.darkVibrantSwatch,
                    palette.vibrantSwatch,
                    palette.darkMutedSwatch,
                    palette.mutedSwatch,
                    palette.dominantSwatch,
                    Color.BLACK
                )
            } else {
                selectForegroundColorForSwatches(
                    palette.lightVibrantSwatch,
                    palette.vibrantSwatch,
                    palette.lightMutedSwatch,
                    palette.mutedSwatch,
                    palette.dominantSwatch,
                    Color.WHITE
                )
            }

            val foregroundColors = ensureColors(finalBackground, foregroundColor)

            if (workingBitmap !== bitmap) {
                workingBitmap.recycle()
            }

            PaletteColor(
                backgroundColor = finalBackground,
                primaryColor = finalAccent,
                primaryTextColor = foregroundColors.first,
                secondaryTextColor = foregroundColors.second,
                spatialColors = spatialColors
            )
        } catch (t: Throwable) {
            Log.e("PaletteProcessor", "Failed to extract palette colors from bitmap", t)
            PaletteColor.errorColor(context)
        }
    }

    /** The colour that stands for [bitmap], or 0 when it has none. */
    private fun accentOf(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return accentOf(pixels)
    }

    /**
     * Black and gray have a hue as well, often a purple one, and there is a lot of them in most
     * covers: counted, they would vote for a colour that is hardly to be seen.
     */
    internal fun accentOf(pixels: IntArray): Int {
        // First of the pixels, roughly but fast, or they would also be mixed into the colors next to them.
        val colored = pixels.filter { pixel ->
            val red = pixel shr 16 and 0xFF
            val green = pixel shr 8 and 0xFF
            val blue = pixel and 0xFF
            val brightest = maxOf(red, green, blue)
            brightest >= 40 && brightest - minOf(red, green, blue) >= 24
        }.toIntArray()
        if (colored.isEmpty()) return 0
        val colors = QuantizerCelebi.quantize(colored, 128).filterKeys { color ->
            Hct.fromInt(color).let { it.chroma >= MIN_CHROMA && it.tone >= MIN_TONE }
        }
        if (colors.values.sum() < pixels.size * MIN_COLORED_SHARE) return 0
        return Score.score(colors, 1, 0).first()
    }

    private fun selectForegroundColorForSwatches(
        moreVibrant: Palette.Swatch?,
        vibrant: Palette.Swatch?,
        moreMutedSwatch: Palette.Swatch?,
        mutedSwatch: Palette.Swatch?,
        dominantSwatch: Palette.Swatch?,
        fallbackColor: Int
    ): Int {
        var coloredCandidate = selectVibrantCandidate(moreVibrant, vibrant)
        if (coloredCandidate == null) {
            coloredCandidate = selectMutedCandidate(mutedSwatch, moreMutedSwatch)
        }
        return if (dominantSwatch != null && coloredCandidate != null) {
            if (dominantSwatch === coloredCandidate) {
                coloredCandidate.rgb
            } else if ((coloredCandidate.population.toFloat() / dominantSwatch.population < POPULATION_FRACTION_FOR_DOMINANT) &&
                dominantSwatch.hsl[1] > MIN_SATURATION_WHEN_DECIDING
            ) {
                dominantSwatch.rgb
            } else {
                coloredCandidate.rgb
            }
        } else if (dominantSwatch != null && hasEnoughPopulation(dominantSwatch)) {
            dominantSwatch.rgb
        } else {
            fallbackColor
        }
    }

    private fun selectMutedCandidate(first: Palette.Swatch?, second: Palette.Swatch?): Palette.Swatch? {
        val firstValid = first != null && hasEnoughPopulation(first)
        val secondValid = second != null && hasEnoughPopulation(second)
        if (firstValid && secondValid) {
            val firstSaturation = first.hsl[1]
            val secondSaturation = second.hsl[1]
            val populationFraction = (first.population / second.population).toFloat()
            return if (firstSaturation * populationFraction > secondSaturation) first else second
        } else if (firstValid) {
            return first
        } else if (secondValid) {
            return second
        }
        return null
    }

    private fun selectVibrantCandidate(first: Palette.Swatch?, second: Palette.Swatch?): Palette.Swatch? {
        val firstValid = first != null && hasEnoughPopulation(first)
        val secondValid = second != null && hasEnoughPopulation(second)
        return if (firstValid && secondValid) {
            val firstPopulation = first.population
            val secondPopulation = second.population
            if (firstPopulation / secondPopulation.toFloat() < POPULATION_FRACTION_FOR_MORE_VIBRANT) second else first
        } else if (firstValid) {
            first
        } else if (secondValid) {
            second
        } else null
    }

    private fun hasEnoughPopulation(swatch: Palette.Swatch): Boolean {
        return swatch.population / RESIZE_BITMAP_AREA.toFloat() > MINIMUM_IMAGE_FRACTION
    }

    private fun isWhiteOrBlack(hsl: FloatArray): Boolean {
        return isBlack(hsl) || isWhite(hsl)
    }

    private fun isBlack(hslColor: FloatArray): Boolean {
        return hslColor[2] <= BLACK_MAX_LIGHTNESS
    }

    private fun isWhite(hslColor: FloatArray): Boolean {
        return hslColor[2] >= WHITE_MIN_LIGHTNESS
    }

    private fun ensureColors(backgroundColor: Int, mForegroundColor: Int): Pair<Int, Int> {
        var primaryTextColor: Int
        var secondaryTextColor: Int
        val backLum = NotificationColorUtil.calculateLuminance(backgroundColor)
        val textLum = NotificationColorUtil.calculateLuminance(mForegroundColor)
        val contrast = NotificationColorUtil.calculateContrast(mForegroundColor, backgroundColor)

        val backgroundLight = (backLum > textLum && NotificationColorUtil.satisfiesTextContrast(backgroundColor, Color.BLACK)) ||
                (backLum <= textLum && !NotificationColorUtil.satisfiesTextContrast(backgroundColor, Color.WHITE))

        if (contrast < 4.5f) {
            if (backgroundLight) {
                secondaryTextColor = NotificationColorUtil.findContrastColor(mForegroundColor, backgroundColor, true, 4.5)
                primaryTextColor = NotificationColorUtil.changeColorLightness(secondaryTextColor, -LIGHTNESS_TEXT_DIFFERENCE_LIGHT)
            } else {
                secondaryTextColor = NotificationColorUtil.findContrastColorAgainstDark(mForegroundColor, backgroundColor, true, 4.5)
                primaryTextColor = NotificationColorUtil.changeColorLightness(secondaryTextColor, -LIGHTNESS_TEXT_DIFFERENCE_DARK)
            }
        } else {
            primaryTextColor = mForegroundColor
            secondaryTextColor = NotificationColorUtil.changeColorLightness(
                primaryTextColor, if (backgroundLight) LIGHTNESS_TEXT_DIFFERENCE_LIGHT else LIGHTNESS_TEXT_DIFFERENCE_DARK
            )
            if (NotificationColorUtil.calculateContrast(secondaryTextColor, backgroundColor) < 4.5f) {
                secondaryTextColor = if (backgroundLight) {
                    NotificationColorUtil.findContrastColor(secondaryTextColor, backgroundColor, true, 4.5)
                } else {
                    NotificationColorUtil.findContrastColorAgainstDark(secondaryTextColor, backgroundColor, true, 4.5)
                }
                primaryTextColor = NotificationColorUtil.changeColorLightness(
                    secondaryTextColor,
                    if (backgroundLight) -LIGHTNESS_TEXT_DIFFERENCE_LIGHT else -LIGHTNESS_TEXT_DIFFERENCE_DARK
                )
            }
        }
        return primaryTextColor to secondaryTextColor
    }
}