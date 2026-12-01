package com.muthukumar.augur.core.design

import kotlin.math.max
import kotlin.math.min

/**
 * How home's foreground reads over the wallpaper (launcher step 6, part 1 §4): light or dark text,
 * and how strong the bottom scrim is. Sheets, search and Settings keep following the system theme.
 */
data class HomeTone(val lightText: Boolean, val scrimAlpha: Float)

/** The user's choice in Settings → Wallpaper. */
enum class HomeTextChoice(val label: String) { AUTO("Auto"), LIGHT("Light"), DARK("Dark") }

object HomeLegibility {
    /** The scrim's end alpha before it adapts: the M0 tokens (dark 0x8C, light 0x73). */
    const val BASE_DARK = 0x8C / 255f
    const val BASE_LIGHT = 0x73 / 255f

    /**
     * [supportsDarkText] is `WallpaperColors.HINT_SUPPORTS_DARK_TEXT` (null: no colours known, e.g.
     * before the first read); [primaryLuminance] the relative luminance (0..1) of the wallpaper's
     * primary colour. Auto: dark text where the wallpaper says it supports it, else light; with no
     * colours known, the system theme as before.
     *
     * The scrim then adapts to the contrast between that text and the wallpaper's main colour:
     * at 7:1 or better it drops to 40 % of its base so the wallpaper shows; at 3:1 or worse it rises
     * to 130 % (capped at 0.8 alpha); linear between.
     */
    fun of(choice: HomeTextChoice, supportsDarkText: Boolean?, primaryLuminance: Float?, systemDark: Boolean): HomeTone {
        val light = when (choice) {
            HomeTextChoice.LIGHT -> true
            HomeTextChoice.DARK -> false
            HomeTextChoice.AUTO -> supportsDarkText?.let { !it } ?: systemDark
        }
        val base = if (light) BASE_DARK else BASE_LIGHT
        val lum = primaryLuminance ?: return HomeTone(light, base)
        val text = if (light) TEXT_LIGHT_LUM else TEXT_DARK_LUM
        val cr = contrast(text, lum)
        val t = ((cr - 3f) / 4f).coerceIn(0f, 1f) // 0 at 3:1, 1 at 7:1
        val factor = 1.3f + (0.4f - 1.3f) * t
        return HomeTone(light, min(0.8f, base * factor))
    }

    /** WCAG contrast ratio of two relative luminances. */
    fun contrast(a: Float, b: Float): Float = (max(a, b) + 0.05f) / (min(a, b) + 0.05f)

    /** Relative luminance (WCAG) of an sRGB colour int. */
    fun luminance(argb: Int): Float {
        fun lin(c: Int): Float {
            val s = c / 255f
            return if (s <= 0.04045f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * lin((argb shr 16) and 0xFF) + 0.7152f * lin((argb shr 8) and 0xFF) + 0.0722f * lin(argb and 0xFF)
    }

    /** homeText in dark (#F5F5F5) and light (#111111). */
    private val TEXT_LIGHT_LUM = luminance(0xFFF5F5F5.toInt())
    private val TEXT_DARK_LUM = luminance(0xFF111111.toInt())
}
