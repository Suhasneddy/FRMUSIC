package com.unshoo.pixelmusic.ui.glancewidget

import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.palette.graphics.Palette
import com.unshoo.pixelmusic.data.visualizer.ArtworkColors
import kotlin.math.abs

private data class CachedArtworkColors(
    val bytes: ByteArray,
    val colors: ArtworkColors?
)

private val artworkColorsCache = object : LruCache<Int, CachedArtworkColors>(16) {}

/**
 * Extracts up to four coordinated swatches once per artwork byte-array instance. The identity
 * check prevents a recycled identity hash from ever pairing a cached palette with new artwork.
 * A 96 px sample keeps decoding and Palette generation off the critical rendering path.
 */
internal fun resolveWidgetArtworkColors(bitmapData: ByteArray?): ArtworkColors? {
    val data = bitmapData?.takeIf { it.isNotEmpty() } ?: return null
    val cacheKey = System.identityHashCode(data)
    artworkColorsCache.get(cacheKey)?.let { cached ->
        if (cached.bytes === data) return cached.colors
    }

    val colors = runCatching { extractArtworkColors(data) }
        .onFailure { error ->
            Log.w(WIDGET_ERROR_TAG, "Artwork palette extraction failed; using song fallback", error)
        }
        .getOrNull()
    artworkColorsCache.put(cacheKey, CachedArtworkColors(data, colors))
    return colors
}

private fun extractArtworkColors(data: ByteArray): ArtworkColors? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 96 || bounds.outHeight / sampleSize > 96) {
        sampleSize *= 2
    }
    val bitmap = BitmapFactory.decodeByteArray(
        data,
        0,
        data.size,
        BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
    ) ?: return null
    return try {
        val palette = Palette.from(bitmap)
            .maximumColorCount(14)
            .clearFilters()
            .generate()
        val swatches = listOfNotNull(
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.mutedSwatch,
            palette.lightMutedSwatch,
            palette.darkMutedSwatch,
            palette.dominantSwatch
        ).distinctBy { it.rgb }
        val primary = (palette.vibrantSwatch ?: palette.dominantSwatch ?: swatches.firstOrNull())
            ?.rgb ?: return null
        val secondary = chooseDistinct(
            candidates = listOfNotNull(
                palette.lightVibrantSwatch,
                palette.lightMutedSwatch,
                palette.mutedSwatch,
                palette.dominantSwatch
            ),
            reference = primary,
            minimumHueDistance = 16f
        )?.rgb ?: swatches.firstOrNull { it.rgb != primary }?.rgb
        val accent = chooseDistinct(
            candidates = swatches,
            reference = primary,
            minimumHueDistance = 58f
        )?.rgb ?: palette.lightVibrantSwatch?.rgb ?: secondary
        val background = (palette.darkMutedSwatch ?: palette.darkVibrantSwatch ?: palette.mutedSwatch)
            ?.rgb
        ArtworkColors(
            primary = primary,
            secondary = secondary,
            accent = accent,
            background = background
        )
    } finally {
        bitmap.recycle()
    }
}

private fun chooseDistinct(
    candidates: List<Palette.Swatch>,
    reference: Int,
    minimumHueDistance: Float
): Palette.Swatch? {
    val referenceHue = hueOf(reference)
    return candidates
        .distinctBy { it.rgb }
        .filter { it.rgb != reference }
        .maxByOrNull { candidate ->
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(candidate.rgb, hsv)
            val hueDistance = abs(((hsv[0] - referenceHue + 540f) % 360f) - 180f)
            val saturationBonus = hsv[1] * 18f
            val passes = hueDistance >= minimumHueDistance
            (if (passes) 200f else 0f) + hueDistance + saturationBonus + candidate.population * 0.00001f
        }
}

private fun hueOf(color: Int): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color, hsv)
    return hsv[0]
}
