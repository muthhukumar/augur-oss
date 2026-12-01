"""Augur design tokens: the single source for the Compose theme file and the CSS used by the M0 screens.

Base: Northstar design system, Geist palette (monochrome, no accent colour), Geist + Geist Mono type,
4-point space scale, radii, motion and haptics, as used by Atlas, Library and Tower.
Augur adds only launcher roles (glass over wallpaper, home scrim) and home-zone sizes from the spec.
"""

# role: (dark, light, doc). Values are #RRGGBB or #AARRGGBB (Android order).
COLORS = {
    # Northstar Geist palette, unchanged (northstar/android/core/design/.../NorthstarTokens.kt: GeistDarkColors / GeistLightColors)
    "canvas": ("#0A0A0A", "#FAFAFA", "Ground of every full-screen surface that is not home: search, onboarding, settings."),
    "surface": ("#111111", "#FFFFFF", "Cards, list groups, input wells."),
    "raised": ("#1A1A1A", "#FFFFFF", "Bottom sheets, menus, home cards."),
    "overlay": ("#1F1F1F", "#FFFFFF", "Dialogs, the widget menu."),
    "scrim": ("#B3000000", "#52000000", "Dimmer behind sheets and dialogs."),
    "lineSubtle": ("#1A1A1A", "#F2F2F2", "Hairlines between list rows."),
    "line": ("#2E2E2E", "#EBEBEB", "Card and sheet edges (replaces shadows in dark)."),
    "lineStrong": ("#6B6B6B", "#8F8F8F", "Control borders that must reach 3:1 (switch track off, segmented edge)."),
    "text": ("#EDEDED", "#171717", "Primary text and icons."),
    "textSecondary": ("#A1A1A1", "#4D4D4D", "Metadata, reasons, section labels."),
    "textTertiary": ("#8F8F8F", "#737373", "Placeholders, timestamps."),
    "textDisabled": ("#454545", "#C9C9C9", "Disabled labels only. Never for information."),
    "accent": ("#EDEDED", "#171717", "Monochrome accent FILL: primary button, switch on, selected segment, pinned badge."),
    "accentPressed": ("#CCCCCC", "#383838", "Pressed state of accent fills."),
    "accentSoft": ("#1F1F1F", "#EBEBEB", "Selected ground, card icon wells."),
    "onAccent": ("#0A0A0A", "#FFFFFF", "Text and icons on accent fills."),
    "focusRing": ("#52A8FF", "#0068D6", "Keyboard / D-pad focus ring, 2dp with a 2dp gap."),
    "danger": ("#FF6166", "#CB2A2F", "Errors, destructive actions, denied permissions. Always with a word or icon."),
    "dangerSoft": ("#2A1314", "#FFEBEB", "Ground for error cards."),
    "info": ("#52A8FF", "#0068D6", "Status: gap warning, links, the experiment arm. Always with a word or icon."),
    "infoSoft": ("#0A1D33", "#EBF5FF", "Ground for info cards."),
    # Augur launcher roles (new). Home sits on the wallpaper, so these are translucent.
    "homeGlass": ("#B8141414", "#C7FFFFFF", "Fill of the prediction-row tray, mode chip and search pill over the wallpaper (72% / 78%)."),
    "homeGlassLine": ("#26FFFFFF", "#14000000", "1dp edge on home glass so it separates from any wallpaper."),
    "homeScrim": ("#8C000000", "#73FAFAFA", "End colour of the bottom scrim (from 52% of screen height down) behind row, dock and search."),
    "homeText": ("#F5F5F5", "#111111", "Text and glyphs drawn on the wallpaper or home glass."),
    "homeTextSecondary": ("#D4D4D4", "#3D3D3D", "Secondary text on home glass (search placeholder, chip detail)."),
    "homeShadow": ("#80000000", "#00FFFFFF", "Text shadow under home text in dark (0,1dp,2dp); none in light."),
}

SPACE = {"space0": 0, "space05": 2, "space1": 4, "space2": 8, "space3": 12, "space4": 16, "space5": 20,
         "space6": 24, "space8": 32, "space10": 40, "space14": 56, "space18": 72}

RADIUS = {"radiusXs": 6, "radiusSm": 10, "radiusMd": 14, "radiusLg": 18, "radiusXl": 28, "radiusFull": 999}

# Home zones, from the spec's "Home screen UI" table (dp). Bottom-anchored so the row never moves.
SIZE = {
    "touchMin": (48, "Minimum touch target."),
    "gutter": (16, "Screen side gutter."),
    "modeChipHeight": (32, "Mode chip row."),
    "widgetMaxHeight": (220, "Widget stack height cap; the stack takes the current widget's height up to this."),
    "stackDotsHeight": (16, "Row of stack-position dots under the widget."),
    "stackDot": (6, "Diameter of one stack dot."),
    "cardHeight": (72, "Home card (0 or 1 at a time)."),
    "rowIcon": (56, "Prediction-row icon."),
    "rowTrayHeight": (112, "Prediction-row tray: 12 top + 56 icon + 4 + 16 label + 12 page dots + 12."),
    "dockIcon": (56, "Dock icon (no labels)."),
    "dockHeight": (72, "Dock row incl. touch padding."),
    "searchHeight": (48, "Search pill."),
    "badge": (20, "App badge on a predicted shortcut."),
    "sheetHandle": (32, "Bottom-sheet handle width (4dp tall)."),
    "iconSm": (16, "Small glyph (chip)."),
    "iconMd": (20, "Row / menu glyph."),
    "iconLg": (24, "Navigation glyph."),
    "listIcon": (40, "App icon in search results and lists."),
}

# (name, sp size, line height, weight, letterSpacing sp, family, use)
TYPE = [
    ("display", 34, 40, 600, -0.7, "sans", "Onboarding titles"),
    ("title1", 28, 34, 600, -0.5, "sans", "Settings screen titles"),
    ("title2", 22, 28, 600, -0.3, "sans", "Sheet titles"),
    ("title3", 17, 24, 600, -0.1, "sans", "Section headers, app name in the action sheet"),
    ("body", 15, 22, 400, 0.0, "sans", "Lists, settings rows, search results"),
    ("bodyStrong", 15, 22, 500, 0.0, "sans", "Emphasised list text, match highlight"),
    ("callout", 14, 20, 400, 0.0, "sans", "The \"Why this?\" line, onboarding sentence"),
    ("footnote", 13, 18, 400, 0.0, "sans", "Card body, row subtitles"),
    ("caption", 12, 16, 500, 0.1, "sans", "Prediction-row labels (spec: 12 sp), chips"),
    ("overline", 11, 14, 600, 0.9, "sans", "Group labels, uppercase"),
    ("mono", 14, 20, 500, 0.0, "mono", "Replay numbers, thresholds"),
    ("numeral", 48, 52, 600, -1.2, "sans", "Scorecard hero number"),
]

MOTION = {
    "instantMs": (90, "Press feedback."),
    "fastMs": (150, "Changed prediction slots cross-fade on return home (spec); chips; toggles."),
    "baseMs": (220, "Card enter, list insert/remove."),
    "slowMs": (300, "Screen transitions (search, settings)."),
    "deliberateMs": (420, "Onboarding step transitions."),
    "placeRefineWindowMs": (300, "The row may refine once, before first touch, within this time of display (spec)."),
    "widgetDwellMs": (2000, "A widget on screen this long without a launch counts as dwell (0.3)."),
    "widgetPinMinutes": (60, "\"Pin 1 h\" duration."),
    "notNowMinutes": (120, "\"Not now\" hides an app in this context bucket for 2 h."),
    "followOnWindowMs": (30000, "Slot-4 reward window (L3)."),
}
EASING = {"standard": (0.2, 0, 0, 1), "enter": (0.05, 0.7, 0.1, 1), "exit": (0.3, 0, 0.8, 0.15), "linear": (0, 0, 1, 1)}
SPRINGS = {"snappy": (0.9, 700, "Chips, toggles, segmented indicator, press release"),
           "gentle": (1.0, 380, "Sheets, search open/close, settings screens"),
           "drag": (0.8, 1500, "Anything under a finger: widget swipe, row paging, card swipe-away")}
# Northstar's "bouncy" spring is intentionally not used: Augur has no completion moment.

MIN_SDK = 37  # Android 17; user decision 27 Nov 2026 (spec said 29)

# moment: (View constant, minApi, fallback, when)
HAPTICS = [
    ("longPress", "LONG_PRESS", 1, None, "Long-press opens a sheet or menu: row icon, dock icon, widget, empty home space (spec)."),
    ("correction", "CONFIRM", 30, "VIRTUAL_KEY", "A correction applies: Not now, Never here, Pin to dock, Unpin, Pin 1 h, Remove widget (spec)."),
    ("detent", "SEGMENT_TICK", 34, "CLOCK_TICK", "Row snaps to ranks 5-8 and back; widget stack snaps to the next widget; sheet detent."),
    ("threshold", "GESTURE_THRESHOLD_ACTIVATE", 34, "CLOCK_TICK", "Card swipe-away crosses 40% of its width."),
    ("thresholdCancel", "GESTURE_THRESHOLD_DEACTIVATE", 34, None, "Card swipe drops back below the threshold."),
    ("toggleOn", "TOGGLE_ON", 34, "CLOCK_TICK", "Settings switch on; focus tag on."),
    ("toggleOff", "TOGGLE_OFF", 34, "CLOCK_TICK", "Settings switch off; focus tag off."),
    ("reject", "REJECT", 30, "LONG_PRESS", "An action fails: app no longer installed, widget bind refused, required permission still missing."),
]
# Deliberately silent: tapping a row/dock icon to launch, typing in search, Enter, scrolling.


def argb(v):
    v = v.lstrip("#")
    return ("FF" + v) if len(v) == 6 else v


def css_color(v):
    """#AARRGGBB -> rgba() ; #RRGGBB unchanged."""
    v = v.lstrip("#")
    if len(v) == 6:
        return "#" + v
    a = int(v[0:2], 16) / 255
    r, g, b = (int(v[i:i + 2], 16) for i in (2, 4, 6))
    return f"rgba({r},{g},{b},{a:.3f})"


def kebab(name):
    out = ""
    for ch in name:
        out += ("-" + ch.lower()) if ch.isupper() else ch
    return out


def css_vars(mode):
    idx = 0 if mode == "dark" else 1
    return ";".join(f"--{kebab(k)}:{css_color(v[idx])}" for k, v in COLORS.items())


def css_static():
    parts = [f"--{kebab(k)}:{v}px" for k, v in SPACE.items()]
    parts += [f"--{kebab(k)}:{v}px" for k, v in RADIUS.items()]
    parts += [f"--{kebab(k)}:{v[0]}px" for k, v in SIZE.items()]
    parts += [f"--dur-{k[:-2]}:{v[0]}ms" for k, v in MOTION.items() if k in ("instantMs", "fastMs", "baseMs", "slowMs", "deliberateMs")]
    parts += [f"--ease-{k}:cubic-bezier({','.join(str(x) for x in v)})" for k, v in EASING.items()]
    return ";".join(parts)


def css_type_classes():
    out = []
    for name, size, lh, w, ls, fam, _ in TYPE:
        family = "var(--font-mono)" if fam == "mono" else "var(--font-sans)"
        out.append(f".t-{name}{{font-family:{family};font-size:{size}px;line-height:{lh}px;font-weight:{w};letter-spacing:{ls}px}}")
    return "\n".join(out)


# ---------------------------------------------------------------- Kotlin

def kotlin_theme():
    def kcolor(v):
        return f"Color(0x{argb(v)})"

    color_fields = "\n".join(f"    /** {doc} */\n    val {k}: Color," for k, (_, _, doc) in COLORS.items())
    dark = "\n".join(f"    {k} = {kcolor(d)}," for k, (d, _, _) in COLORS.items())
    light = "\n".join(f"    {k} = {kcolor(l)}," for k, (_, l, _) in COLORS.items())
    space = "\n".join(f"    val {k} = {v}.dp" for k, v in SPACE.items())
    radius = "\n".join(f"    val {k} = {v}.dp" for k, v in RADIUS.items())
    size = "\n".join(f"    /** {doc} */\n    val {k} = {v}.dp" for k, (v, doc) in SIZE.items())
    type_fields = "\n".join(f"    /** {use} */\n    val {n}: TextStyle," for n, *_, use in TYPE)
    type_vals = "\n".join(
        f"    {n} = TextStyle(fontFamily = {'mono' if fam == 'mono' else 'sans'}, fontSize = {s}.sp, lineHeight = {lh}.sp, "
        f"fontWeight = FontWeight({w}), letterSpacing = {ls}.sp"
        + (", fontFeatureSettings = \"tnum\"" if n in ("numeral", "mono") else "") + "),"
        for n, s, lh, w, ls, fam, _ in TYPE)
    motion = "\n".join(f"    /** {doc} */\n    const val {k} = {v}" for k, (v, doc) in MOTION.items())
    easing = "\n".join(f"    val {k} = CubicBezierEasing({', '.join(f'{x}f' for x in v)})" for k, v in EASING.items())
    springs = "\n".join(f"    /** {use} */\n    const val {k}Damping = {d}f\n    const val {k}Stiffness = {s}f" for k, (d, s, use) in SPRINGS.items())

    haptic_funs = []
    for name, const, api, fb, when in HAPTICS:
        c = f"HapticFeedbackConstants.{const}"
        if api <= MIN_SDK:
            body = f"perform({c})"
        elif fb:
            body = f"perform(if (Build.VERSION.SDK_INT >= {api}) {c} else HapticFeedbackConstants.{fb})"
        else:
            body = f"if (Build.VERSION.SDK_INT >= {api}) perform({c})"
        haptic_funs.append(f"    /** {when} */\n    fun {name}() {{ {body} }}")
    haptics = "\n".join(haptic_funs)

    return f'''// Generated by design/tools/build_design.py from design/tools/tokens.py. Do not edit by hand.
// Augur theme: Northstar design system, Geist palette (monochrome, no accent colour), light and dark.
// Fonts: copy geist_variable.ttf and geist_mono_variable.ttf (SIL OFL) into this module's res/font.
package com.muthukumar.augur.core.design

import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ------------------------------------------------------------------ colour

@Immutable
data class AugurColors(
{color_fields}
)

val AugurDarkColors = AugurColors(
{dark}
)

val AugurLightColors = AugurColors(
{light}
)

// ------------------------------------------------------------------ space, radius, size

object AugurSpace {{
{space}
}}

object AugurRadius {{
{radius}
}}

/** Home zones from the spec, bottom-anchored: search, dock, row, card, stack, mode chip. */
object AugurSize {{
{size}
}}

object AugurOpacity {{
    const val pressed = 0.10f
    const val selected = 0.08f
    const val disabled = 0.38f
    /** Inactive stack dot. */
    const val dotInactive = 0.40f
}}

// ------------------------------------------------------------------ type

@Immutable
data class AugurType(
{type_fields}
)

fun augurType(sans: FontFamily, mono: FontFamily) = AugurType(
{type_vals}
)

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(res: Int) = FontFamily(
    listOf(400, 500, 600, 700).map {{ w ->
        Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    }},
)

object AugurFonts {{
    val Sans = variableFamily(R.font.geist_variable)
    val Mono = variableFamily(R.font.geist_mono_variable)
}}

// ------------------------------------------------------------------ motion

object AugurMotion {{
{motion}
{easing}
{springs}
}}

/** Motion specs; under "Remove animations" springs become 0 ms or short cross-fades. Haptics stay. */
@Immutable
class AugurMotionScheme(val reduced: Boolean) {{
    /** Changed prediction slots cross-fade on return home. Unchanged slots never animate. */
    fun <T> slotCrossfade(): FiniteAnimationSpec<T> = tween(if (reduced) 0 else AugurMotion.fastMs, easing = AugurMotion.standard)
    fun <T> snappy(): FiniteAnimationSpec<T> = if (reduced) tween(0) else spring(AugurMotion.snappyDamping, AugurMotion.snappyStiffness)
    fun <T> gentle(): FiniteAnimationSpec<T> = if (reduced) tween(AugurMotion.fastMs) else spring(AugurMotion.gentleDamping, AugurMotion.gentleStiffness)
    fun <T> drag(): FiniteAnimationSpec<T> = spring(AugurMotion.dragDamping, AugurMotion.dragStiffness)
    fun <T> enter(): FiniteAnimationSpec<T> = tween(if (reduced) AugurMotion.fastMs else AugurMotion.baseMs, easing = AugurMotion.enter)
    /** Exits run about 30% faster than entrances. */
    fun <T> exit(): FiniteAnimationSpec<T> = tween(if (reduced) AugurMotion.instantMs else AugurMotion.fastMs, easing = AugurMotion.exit)
}}

// ------------------------------------------------------------------ haptics

/**
 * Augur's haptic map. Spec: LONG_PRESS on sheets, CONFIRM on corrections; the rest follows Northstar.
 * minSdk is {MIN_SDK}, so every constant is available and no fallbacks are needed.
 * The system touch-feedback setting is always respected.
 */
@Stable
class AugurHaptics(private val view: View) {{
    private fun perform(constant: Int) {{ view.performHapticFeedback(constant) }}

{haptics}
}}

@Composable
fun rememberAugurHaptics(): AugurHaptics {{
    val view = LocalView.current
    return remember(view) {{ AugurHaptics(view) }}
}}

// ------------------------------------------------------------------ theme

val LocalAugurColors = staticCompositionLocalOf {{ AugurDarkColors }}
val LocalAugurType = staticCompositionLocalOf {{ augurType(FontFamily.Default, FontFamily.Monospace) }}
val LocalAugurMotion = staticCompositionLocalOf {{ AugurMotionScheme(reduced = false) }}
val LocalAugurDark = staticCompositionLocalOf {{ true }}

object Augur {{
    val colors: AugurColors @Composable @ReadOnlyComposable get() = LocalAugurColors.current
    val type: AugurType @Composable @ReadOnlyComposable get() = LocalAugurType.current
    val motion: AugurMotionScheme @Composable @ReadOnlyComposable get() = LocalAugurMotion.current
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalAugurDark.current
}}

@Composable
fun systemReducedMotion(): Boolean {{
    val context = LocalContext.current
    return remember {{
        runCatching {{ Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }}
            .getOrDefault(false)
    }}
}}

/**
 * Follows the system dark setting. Dynamic colour is off: the palette is the Geist palette in both modes,
 * and only the wallpaper brings colour to home. A Material 3 scheme is bridged so stock M3 pieces match.
 */
@Composable
fun AugurTheme(
    dark: Boolean = isSystemInDarkTheme(),
    reduceMotion: Boolean = systemReducedMotion(),
    content: @Composable () -> Unit,
) {{
    val colors = if (dark) AugurDarkColors else AugurLightColors
    val type = remember {{ augurType(AugurFonts.Sans, AugurFonts.Mono) }}
    val motion = remember(reduceMotion) {{ AugurMotionScheme(reduceMotion) }}
    val m3 = if (dark) {{
        darkColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent, background = colors.canvas, onBackground = colors.text,
            surface = colors.canvas, onSurface = colors.text, surfaceVariant = colors.surface, onSurfaceVariant = colors.textSecondary,
            surfaceContainer = colors.surface, surfaceContainerHigh = colors.raised, surfaceContainerHighest = colors.overlay,
            outline = colors.lineStrong, outlineVariant = colors.line, error = colors.danger, scrim = colors.scrim,
            secondary = colors.accent, tertiary = colors.info,
        )
    }} else {{
        lightColorScheme(
            primary = colors.accent, onPrimary = colors.onAccent, background = colors.canvas, onBackground = colors.text,
            surface = colors.canvas, onSurface = colors.text, surfaceVariant = colors.surface, onSurfaceVariant = colors.textSecondary,
            surfaceContainer = colors.surface, surfaceContainerHigh = colors.raised, surfaceContainerHighest = colors.overlay,
            outline = colors.lineStrong, outlineVariant = colors.line, error = colors.danger, scrim = colors.scrim,
            secondary = colors.accent, tertiary = colors.info,
        )
    }}
    val selection = TextSelectionColors(handleColor = colors.focusRing, backgroundColor = colors.focusRing.copy(alpha = 0.3f))
    MaterialTheme(colorScheme = m3) {{
        CompositionLocalProvider(
            LocalAugurColors provides colors,
            LocalAugurType provides type,
            LocalAugurMotion provides motion,
            LocalAugurDark provides dark,
            LocalTextSelectionColors provides selection,
            LocalIndication provides ripple(color = colors.text),
            content = content,
        )
    }}
}}
'''


# ---------------------------------------------------------------- contrast check

def _lin(c):
    c /= 255
    return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4


def _rgba(v):
    v = argb(v)
    return int(v[0:2], 16) / 255, tuple(int(v[i:i + 2], 16) for i in (2, 4, 6))


def _over(top, bottom_rgb):
    a, rgb = _rgba(top)
    return tuple(round(a * t + (1 - a) * b) for t, b in zip(rgb, bottom_rgb))


def _lum(rgb):
    r, g, b = (_lin(x) for x in rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def ratio(fg_rgb, bg_rgb):
    a, b = sorted((_lum(fg_rgb), _lum(bg_rgb)), reverse=True)
    return (a + 0.05) / (b + 0.05)


def contrast_report():
    """Text pairs that must reach 4.5:1 (3:1 for lineStrong). Home glass is tested over the worst wallpaper:
    pure white behind dark-theme glass and pure black behind light-theme glass."""
    rows = []
    for mode, i in (("dark", 0), ("light", 1)):
        c = {k: v[i] for k, v in COLORS.items()}
        for fg in ("text", "textSecondary", "textTertiary"):
            for bg in ("canvas", "surface", "raised", "overlay"):
                rows.append((mode, fg, bg, ratio(_rgba(c[fg])[1], _rgba(c[bg])[1]), 4.5))
        rows.append((mode, "lineStrong", "canvas", ratio(_rgba(c["lineStrong"])[1], _rgba(c["canvas"])[1]), 3.0))
        rows.append((mode, "onAccent", "accent", ratio(_rgba(c["onAccent"])[1], _rgba(c["accent"])[1]), 4.5))
        rows.append((mode, "danger", "raised", ratio(_rgba(c["danger"])[1], _rgba(c["raised"])[1]), 4.5))
        rows.append((mode, "info", "raised", ratio(_rgba(c["info"])[1], _rgba(c["raised"])[1]), 4.5))
        worst = (255, 255, 255) if mode == "dark" else (0, 0, 0)
        glass = _over(c["homeGlass"], worst)
        for fg in ("homeText", "homeTextSecondary"):
            rows.append((mode, fg, "homeGlass over " + ("white" if mode == "dark" else "black") + " wallpaper",
                         ratio(_rgba(c[fg])[1], glass), 4.5))
    return rows
