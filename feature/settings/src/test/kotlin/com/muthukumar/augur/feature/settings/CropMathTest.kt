package com.muthukumar.augur.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    // A 4000×3000 landscape photo on a 1080×2400 screen.
    private val bw = 4000
    private val bh = 3000
    private val fw = 1080f
    private val fh = 2400f

    @Test fun startsCentredAtCoverScale() {
        val v = CropMath.initial(bw, bh, fw, fh)
        assertEquals(0.8f, v.scale, 1e-6f) // height decides: 2400 / 3000
        val r = CropMath.visible(v, bw, bh, fw, fh)
        assertEquals(0, r.top)
        assertEquals(3000, r.bottom)
        assertEquals(1325, r.left) // (4000 − 1350) / 2
        assertEquals(2675, r.right)
        // Same aspect as the screen.
        assertEquals(fw / fh, (r.right - r.left).toFloat() / (r.bottom - r.top), 0.01f)
    }

    @Test fun neverShowsAnEmptyEdge() {
        var v = CropMath.initial(bw, bh, fw, fh)
        v = CropMath.transform(v, bw, bh, fw, fh, zoom = 0.2f, panX = 5000f, panY = -5000f, cx = 0f, cy = 0f)
        assertEquals(0.8f, v.scale, 1e-6f) // can't zoom out past cover
        assertEquals(0f, v.x, 1e-3f) // dragged right as far as it goes: left edge at 0
        assertEquals(0f, v.y, 1e-3f)
        val r = CropMath.visible(v, bw, bh, fw, fh)
        assertEquals(0, r.left)
        assertEquals(1350, r.right)
    }

    @Test fun zoomKeepsThePointUnderTheFingers() {
        val v0 = CropMath.initial(bw, bh, fw, fh)
        val cx = 540f
        val cy = 1200f
        val bx = (cx - v0.x) / v0.scale
        val by = (cy - v0.y) / v0.scale
        val v = CropMath.transform(v0, bw, bh, fw, fh, zoom = 2f, panX = 0f, panY = 0f, cx = cx, cy = cy)
        assertEquals(1.6f, v.scale, 1e-6f)
        assertEquals(cx, v.x + bx * v.scale, 0.5f)
        assertEquals(cy, v.y + by * v.scale, 0.5f)
        assertTrue(CropMath.transform(v, bw, bh, fw, fh, 100f, 0f, 0f, cx, cy).scale <= 0.8f * CropMath.MAX_ZOOM + 1e-4f)
    }

    @Test fun sampleSizeFitsTheLongerSide() {
        assertEquals(1, CropMath.sampleSize(4000, 3000, 4800))
        assertEquals(2, CropMath.sampleSize(8000, 6000, 4800))
        assertEquals(4, CropMath.sampleSize(12000, 9000, 4800))
    }
}
