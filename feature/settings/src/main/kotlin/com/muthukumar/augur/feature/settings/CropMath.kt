package com.muthukumar.augur.feature.settings

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Crop and position for a gallery wallpaper (launcher step 6). The frame is the screen; the image is
 * drawn at [scale] with its top-left at ([x], [y]) in frame pixels, and always covers the frame.
 */
data class CropView(val scale: Float, val x: Float, val y: Float)

/** An integer rectangle in bitmap pixels (the `visibleCropHint` for `WallpaperManager.setBitmap`). */
data class CropRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

object CropMath {
    const val MAX_ZOOM = 5f

    /** The smallest scale at which a [bw]×[bh] image covers a [fw]×[fh] frame. */
    fun cover(bw: Int, bh: Int, fw: Float, fh: Float): Float = max(fw / bw, fh / bh)

    /** Centred at cover scale: where a new image starts. */
    fun initial(bw: Int, bh: Int, fw: Float, fh: Float): CropView {
        val s = cover(bw, bh, fw, fh)
        return CropView(s, (fw - bw * s) / 2f, (fh - bh * s) / 2f)
    }

    /**
     * Applies a pinch (zoom about [cx],[cy]) and a pan to [v], then keeps the scale in
     * cover..cover×[MAX_ZOOM] and the image over the whole frame (no empty edge).
     */
    fun transform(v: CropView, bw: Int, bh: Int, fw: Float, fh: Float, zoom: Float, panX: Float, panY: Float, cx: Float, cy: Float): CropView {
        val min = cover(bw, bh, fw, fh)
        val s = (v.scale * zoom).coerceIn(min, min * MAX_ZOOM)
        val k = s / v.scale
        val x = cx - (cx - v.x) * k + panX
        val y = cy - (cy - v.y) * k + panY
        return clamp(CropView(s, x, y), bw, bh, fw, fh)
    }

    fun clamp(v: CropView, bw: Int, bh: Int, fw: Float, fh: Float): CropView {
        val w = bw * v.scale
        val h = bh * v.scale
        return v.copy(x = v.x.coerceIn(fw - w, 0f), y = v.y.coerceIn(fh - h, 0f))
    }

    /** The part of the bitmap the frame shows. */
    fun visible(v: CropView, bw: Int, bh: Int, fw: Float, fh: Float): CropRect {
        val l = (-v.x / v.scale).roundToInt().coerceIn(0, bw)
        val t = (-v.y / v.scale).roundToInt().coerceIn(0, bh)
        val r = ((fw - v.x) / v.scale).roundToInt().coerceIn(l, bw)
        val b = ((fh - v.y) / v.scale).roundToInt().coerceIn(t, bh)
        return CropRect(l, t, r, b)
    }

    /** Power-of-two sample size so the decoded image's longer side is at most [maxSide]. */
    fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
        var s = 1
        while (max(w, h) / s > maxSide) s *= 2
        return s
    }
}
