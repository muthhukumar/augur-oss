package com.muthukumar.augur.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muthukumar.augur.core.context.CaptureTarget
import com.muthukumar.augur.core.context.Tile
import com.muthukumar.augur.core.context.TileState
import com.muthukumar.augur.core.context.TileSuggestion
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.CenteredCaption
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.SheetRow
import com.muthukumar.augur.core.design.Toggle
import com.muthukumar.augur.core.design.VSpace
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics

fun tileGlyph(t: Tile): ImageVector = when (t) {
    Tile.FLASHLIGHT -> AugurGlyphs.flashlight
    Tile.LOCK -> AugurGlyphs.lock
    Tile.DND -> AugurGlyphs.dnd
    Tile.TIMER -> AugurGlyphs.timer
    Tile.ALARM -> AugurGlyphs.alarm
    Tile.NOW_PLAYING -> AugurGlyphs.music
    Tile.CALENDAR -> AugurGlyphs.calendar
    Tile.WIFI -> AugurGlyphs.wifi
    Tile.BLUETOOTH -> AugurGlyphs.bluetooth
    Tile.INTERNET -> AugurGlyphs.globe
    Tile.ROTATION -> AugurGlyphs.rotate
    Tile.BRIGHTNESS -> AugurGlyphs.sun
    Tile.CAPTURE -> AugurGlyphs.pencil
}

/**
 * The short state under a tile's name: "On", the next alarm, the event, what's playing. [showOff]:
 * the Actions sheet says "Off" too; a strip chip doesn't (its ring already says on or off).
 */
fun tileDetail(s: TileState?, showOff: Boolean = true): String? = when {
    s == null -> null
    s.tile == Tile.NOW_PLAYING && s.on != null -> (if (s.on == true) "Playing · " else "Paused · ") + s.detail
    s.detail != null -> s.detail
    s.on == true -> "On"
    s.on == false && showOff -> "Off"
    else -> null
}

/**
 * The actions strip (launcher step 4): up to 2 predicted tiles above the row, as glass chips. It is
 * ranked with the row and changes only on return home; a tile's on/off state updates live. Tap
 * runs the tile; hold opens Why / Not now / Hide.
 */
@Composable
fun TileStrip(
    tiles: List<TileSuggestion>,
    states: Map<Tile, TileState>,
    onUse: (Tile) -> Unit,
    onMenu: (TileSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberAugurHaptics()
    Row(
        modifier.fillMaxWidth().padding(horizontal = AugurSize.gutter).testTag("tileStrip"),
        horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2),
    ) {
        for (t in tiles) {
            val state = states[t.tile]
            val on = state?.on == true
            val detail = tileDetail(state, showOff = false)
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 220.dp)
                    .height(TILE_CHIP)
                    .homeGlass(RoundedCornerShape(AugurRadius.radiusFull))
                    .let { if (on) it.border(1.5.dp, Augur.colors.accent, RoundedCornerShape(AugurRadius.radiusFull)) else it }
                    .pressable(onLongClick = { haptics.longPress(); onMenu(t) }) { onUse(t.tile) }
                    .semantics { contentDescription = "${t.tile.label}${detail?.let { ", $it" } ?: ""}, suggested action. Hold for options." }
                    .testTag("tile:${t.tile.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.padding(start = 6.dp).size(30.dp).clip(CircleShape)
                        .background(if (on) Augur.colors.accent else Augur.colors.homeText.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(tileGlyph(t.tile), AugurSize.iconSm, if (on) Augur.colors.onAccent else Augur.colors.homeText)
                }
                Column(Modifier.padding(start = 8.dp, end = 14.dp)) {
                    Text(t.tile.label, style = homeTextStyle(Augur.type.caption), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (detail != null) {
                        Text(detail, style = homeTextStyle(Augur.type.caption).copy(color = Augur.colors.homeTextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private val TILE_CHIP = 44.dp

/**
 * Every tile, from the home menu ("Actions") or a chip's menu: a 3-column grid of round buttons.
 * Toggles show their state; a tile that needs a grant says so under its name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TilesSheet(states: Map<Tile, TileState>, hidden: Set<String>, onUse: (Tile) -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        Overline("Actions", Modifier.padding(horizontal = AugurSpace.space1))
        VSpace(AugurSpace.space3)
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = 3,
            verticalArrangement = Arrangement.spacedBy(AugurSpace.space3),
        ) {
            for (t in Tile.entries.filter { it.id !in hidden }) {
                val s = states[t]
                val on = s?.on == true
                val sub = s?.need?.let { "Needs access" } ?: tileDetail(s)
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(AugurRadius.radiusSm)).pressable { onUse(t) }.padding(vertical = 6.dp)
                        .semantics { contentDescription = "${t.label}${sub?.let { ", $it" } ?: ""}" }
                        .testTag("sheetTile:${t.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(if (on) Augur.colors.accent else Augur.colors.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(tileGlyph(t), AugurSize.iconMd, if (on) Augur.colors.onAccent else Augur.colors.accent)
                    }
                    Text(t.label, style = Augur.type.footnote, color = Augur.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(sub ?: " ", style = Augur.type.caption, color = Augur.colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        VSpace(AugurSpace.space3)
        CenteredCaption("Actions you use often show up above the row, like apps do.")
    }
}

/** Hold on a strip chip: why it is there, and the corrections. */
@Composable
fun TileMenuSheet(s: TileSuggestion, onNotNow: () -> Unit, onHide: () -> Unit, onAll: () -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        Row(Modifier.padding(horizontal = AugurSpace.space1), verticalAlignment = Alignment.CenterVertically) {
            Glyph(tileGlyph(s.tile), AugurSize.iconMd, Augur.colors.accent)
            Column(Modifier.padding(start = AugurSpace.space3)) {
                Text(s.tile.label, style = Augur.type.title3, color = Augur.colors.text)
                Text(s.why ?: "Suggested for this moment", style = Augur.type.footnote, color = Augur.colors.textSecondary)
            }
        }
        VSpace(AugurSpace.space3)
        SheetRow(AugurGlyphs.clock, "Not now", "Hidden here for 2 hours", onClick = onNotNow)
        SheetRow(AugurGlyphs.eyeOff, "Never suggest this action", "Still in Actions and search; Settings → Home brings it back", onClick = onHide)
        SheetRow(AugurGlyphs.bars, "All actions", onClick = onAll) { Glyph(AugurGlyphs.chevR, 18.dp) }
    }
}

/** Timer: a few lengths, started in the clock app without opening it; Other opens its timer screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerSheet(onStart: (Int?) -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        Overline("Start a timer", Modifier.padding(horizontal = AugurSpace.space1))
        VSpace(AugurSpace.space3)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2), verticalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
            for (m in TIMER_MINUTES) Chip("$m min", Modifier.testTag("timer:$m")) { onStart(m) }
            Chip("Other…") { onStart(null) }
        }
    }
}

private val TIMER_MINUTES = listOf(1, 3, 5, 10, 15, 25, 30, 60)

@Composable
private fun Chip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(AugurRadius.radiusFull)).background(Augur.colors.accentSoft)
            .pressable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Augur.type.bodyStrong, color = Augur.colors.accent) }
}

/** Brightness: a slider (perceptual 0–1) and the adaptive switch. Moving the slider turns adaptive off. */
@Composable
fun BrightnessSheet(initial: Float, adaptive: Boolean, onLevel: (Float) -> Unit, onAdaptive: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var level by remember { mutableFloatStateOf(initial) }
    var auto by remember { mutableStateOf(adaptive) }
    AugurSheet(onDismiss = onDismiss) {
        Overline("Brightness", Modifier.padding(horizontal = AugurSpace.space1))
        VSpace(AugurSpace.space2)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = AugurSpace.space1)) {
            Glyph(AugurGlyphs.sun, AugurSize.iconSm)
            Slider(
                value = level,
                onValueChange = { level = it; auto = false; onLevel(it) },
                modifier = Modifier.weight(1f).padding(horizontal = AugurSpace.space2).testTag("brightness"),
                colors = SliderDefaults.colors(thumbColor = Augur.colors.accent, activeTrackColor = Augur.colors.accent, inactiveTrackColor = Augur.colors.line),
            )
            Glyph(AugurGlyphs.sun, AugurSize.iconMd)
        }
        SheetRow(AugurGlyphs.sparkle, "Adaptive brightness", "Follows the light around you", onClick = { auto = !auto; onAdaptive(auto) }) { Toggle(auto) }
    }
}

/** Capture without a chosen app: pick the note or task app it sends to (Settings → Home changes it). */
@Composable
fun CaptureSheet(targets: List<CaptureTarget>, onPick: (CaptureTarget) -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        Overline("Capture to", Modifier.padding(horizontal = AugurSpace.space1))
        Text(
            "Capture opens this app's share screen with an empty note. Pick it once; change it in Settings → Home.",
            style = Augur.type.footnote, color = Augur.colors.textSecondary, modifier = Modifier.padding(horizontal = AugurSpace.space1, vertical = AugurSpace.space2),
        )
        if (targets.isEmpty()) CenteredCaption("No app on this phone takes shared text.")
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(targets, key = { it.pkg }) { t -> SheetRow(AugurGlyphs.pencil, t.label, onClick = { onPick(t) }) }
        }
    }
}
