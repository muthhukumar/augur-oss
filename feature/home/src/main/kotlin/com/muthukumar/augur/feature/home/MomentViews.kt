package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.ClipAction
import com.muthukumar.augur.core.context.ClipChip
import com.muthukumar.augur.core.context.Ongoing
import com.muthukumar.augur.core.context.OngoingKind
import com.muthukumar.augur.core.context.RowEntry
import com.muthukumar.augur.core.context.ShortcutEntry
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.SheetRow
import com.muthukumar.augur.core.design.homeGlass
import com.muthukumar.augur.core.design.homeTextStyle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.engine.ClipKind

private val CHIP_H = 44.dp

fun clipGlyph(k: ClipKind): ImageVector = when (k) {
    ClipKind.ADDRESS -> AugurGlyphs.pin
    ClipKind.PHONE -> AugurGlyphs.phone
    ClipKind.URL -> AugurGlyphs.globe
    ClipKind.EMAIL -> AugurGlyphs.mail
}

fun clipActionGlyph(a: ClipAction): ImageVector = when (a) {
    ClipAction.MAP -> AugurGlyphs.pin
    ClipAction.DIAL -> AugurGlyphs.phone
    ClipAction.MESSAGE -> AugurGlyphs.message
    ClipAction.WEB -> AugurGlyphs.globe
    ClipAction.MAIL -> AugurGlyphs.mail
}

fun ongoingGlyph(k: OngoingKind): ImageVector = when (k) {
    OngoingKind.NAVIGATION -> AugurGlyphs.nav
    OngoingKind.MEDIA -> AugurGlyphs.music
    OngoingKind.CALL -> AugurGlyphs.phone
    OngoingKind.STOPWATCH -> AugurGlyphs.timer
    OngoingKind.PROGRESS -> AugurGlyphs.clock
}

/**
 * The "now" line above the actions strip (step 5): the ongoing pill (idea 4) and the clipboard chip
 * (idea 1), as glass chips like the strip's. Neither is the row: the pill follows the task live,
 * the chip comes with the clip and goes when home is left.
 */
@Composable
fun NowLine(
    ongoing: Ongoing?,
    ongoingApp: AppEntry?,
    clip: ClipChip?,
    appIcon: suspend (AppEntry, Int) -> android.graphics.Bitmap?,
    onOngoing: (Ongoing) -> Unit,
    onClip: (ClipChip) -> Unit,
    onClipMenu: (ClipChip) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberAugurHaptics()
    Row(
        modifier.fillMaxWidth().padding(horizontal = AugurSize.gutter).testTag("nowLine"),
        horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2),
    ) {
        if (ongoing != null) {
            val label = ongoingApp?.label ?: ongoing.pkg
            GlassChip(
                Modifier.weight(1f, fill = false)
                    .border(1.5.dp, Augur.colors.accent, RoundedCornerShape(AugurRadius.radiusFull))
                    .pressable { onOngoing(ongoing) }
                    .semantics { contentDescription = "Back to $label, ${ongoing.kind.label}" }
                    .testTag("ongoing"),
                lead = {
                    if (ongoingApp != null) AppIcon(ongoingApp.key, 30.dp, null) { appIcon(ongoingApp, it) }
                    else Disc(ongoingGlyph(ongoing.kind), accent = true)
                },
                title = "Back to $label",
                detail = ongoing.kind.label,
            )
        }
        if (clip != null) {
            GlassChip(
                Modifier.weight(1f, fill = false)
                    .pressable(onLongClick = { haptics.longPress(); onClipMenu(clip) }) { onClip(clip) }
                    .semantics { contentDescription = "${clip.best.title}. You copied ${clip.kind.noun}. Hold for other apps." }
                    .testTag("clip"),
                lead = { Disc(clipGlyph(clip.kind), accent = false) },
                title = clip.best.title,
                detail = "Copied ${clip.kind.noun}",
            )
        }
    }
}

@Composable
private fun GlassChip(modifier: Modifier, lead: @Composable () -> Unit, title: String, detail: String?) {
    Row(
        modifier.widthIn(max = 240.dp).height(CHIP_H).homeGlass(RoundedCornerShape(AugurRadius.radiusFull)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(start = 7.dp).size(30.dp), contentAlignment = Alignment.Center) { lead() }
        Column(Modifier.padding(start = 8.dp, end = 14.dp)) {
            Text(title, style = homeTextStyle(Augur.type.caption), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = homeTextStyle(Augur.type.caption).copy(color = Augur.colors.homeTextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Disc(icon: ImageVector, accent: Boolean) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(if (accent) Augur.colors.accent else Augur.colors.homeText.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, AugurSize.iconSm, if (accent) Augur.colors.onAccent else Augur.colors.homeText) }
}

/** Hold on the clipboard chip: every app that takes the clip, and Dismiss. Picking one teaches the engine. */
@Composable
fun ClipMenuSheet(chip: ClipChip, onPick: (com.muthukumar.augur.core.context.ClipTarget) -> Unit, onDismissChip: () -> Unit, onDismiss: () -> Unit) {
    AugurSheet(onDismiss = onDismiss) {
        Overline("You copied ${chip.kind.noun}", Modifier.padding(horizontal = AugurSpace.space1))
        Text(
            "Augur only knows it's ${chip.kind.noun}. The text is read when you pick an app.",
            style = Augur.type.footnote, color = Augur.colors.textSecondary,
            modifier = Modifier.padding(horizontal = AugurSpace.space1, vertical = AugurSpace.space2),
        )
        for (t in chip.targets) SheetRow(clipActionGlyph(t.action), t.title, onClick = { onPick(t) })
        SheetRow(AugurGlyphs.x, "Dismiss", "Don't offer this clip again", onClick = onDismissChip)
    }
}

// ---------------------------------------------------------------- the People line (idea 3)

/** Zero-query search's People line: a person's photo with their app as a badge, and their name. */
@Composable
fun PeopleLine(people: List<ShortcutEntry>, icon: suspend (ShortcutEntry, Int) -> android.graphics.Bitmap?, appIcon: suspend (ShortcutEntry, Int) -> android.graphics.Bitmap?, onOpen: (ShortcutEntry, Rect?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        for (p in people) {
            val bounds = rememberBounds()
            Column(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(AugurRadius.radiusSm)).trackBounds(bounds)
                    .pressable { onOpen(p, bounds.value) }
                    .semantics { contentDescription = "${p.label}, ${p.appLabel}" }
                    .testTag("person:${p.candKey}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(48.dp)) {
                    AppIcon(p.key, 48.dp, null) { icon(p, it) }
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(0.dp).size(22.dp).clip(CircleShape).background(Augur.colors.surface),
                        contentAlignment = Alignment.Center,
                    ) { AppIcon(p.pkg + "#badge", 18.dp, null) { appIcon(p, it) } }
                }
                Text(p.label, style = Augur.type.caption, color = Augur.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp).widthIn(max = 90.dp))
            }
        }
        repeat(4 - people.size) { Box(Modifier.weight(1f)) }
    }
}

// ---------------------------------------------------------------- peek (idea 6)

/** Starts and cancels peeks from anywhere an icon is held (row, dock, search). */
interface PeekStarter {
    fun start(app: AppEntry, entry: RowEntry?, anchor: Rect?)
    fun cancel()
}

val LocalPeek = staticCompositionLocalOf<PeekStarter?> { null }

/** What the peek card's buttons do. */
interface PeekActions {
    fun open(p: HomeViewModel.Peek)
    fun notNow(e: RowEntry)
    fun neverHere(e: RowEntry)
    fun pin(e: RowEntry)
    fun appInfo(app: AppEntry)
    fun removeFromDock(app: AppEntry)
    fun replaceInDock(slot: Int)
    fun bind(pkg: String, info: AppWidgetProviderInfo)
}

/**
 * A peek (step 5 idea 6). Hold any icon and a card rises above it: the app's widget, so you can
 * check it without opening the app, then the icon's options (for the row: Why, Not now, Never here,
 * Pin, App info). The first peek of an app asks which of its widgets to use. Tap outside to close;
 * a drag that started from the hold (onto the dock) closes it at once.
 */
@Composable
fun PeekLayer(
    vm: HomeViewModel,
    peek: HomeViewModel.Peek,
    rootOffset: androidx.compose.ui.geometry.Offset,
    placeName: String?,
    placeKnown: Boolean,
    actions: PeekActions,
    rowActions: RowActions,
    onDismiss: () -> Unit,
) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val density = LocalDensity.current
    val gap = with(density) { 12.dp.roundToPx() }
    val margin = with(density) { 24.dp.roundToPx() }
    val anchor = peek.anchor?.translate(-rootOffset.x, -rootOffset.y)
    Box(
        Modifier.fillMaxSize().background(c.scrim.copy(alpha = 0.35f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .testTag("peekScrim"),
    ) {
        // Above the icon if it fits, else below it; never off screen.
        Layout(content = {
            PeekCard(vm, peek, placeName, placeKnown, actions, rowActions, haptics)
        }) { measurables, constraints ->
            val w = constraints.maxWidth
            val card = measurables.first().measure(Constraints(maxWidth = w - 2 * with(density) { AugurSize.gutter.roundToPx() }, maxHeight = constraints.maxHeight - 2 * margin))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val x = (w - card.width) / 2
                val y = when {
                    anchor == null -> (constraints.maxHeight - card.height) / 2
                    anchor.top - gap - card.height >= margin -> (anchor.top - gap - card.height).toInt()
                    else -> (anchor.bottom + gap).toInt().coerceAtMost(constraints.maxHeight - card.height - margin)
                }
                card.place(x, y.coerceAtLeast(margin))
            }
        }
    }
}

@Composable
private fun PeekCard(
    vm: HomeViewModel,
    p: HomeViewModel.Peek,
    placeName: String?,
    placeKnown: Boolean,
    actions: PeekActions,
    rowActions: RowActions,
    haptics: com.muthukumar.augur.core.design.AugurHaptics,
) {
    val c = Augur.colors
    val peeks: Map<String, com.muthukumar.augur.core.data.PeekWidget> by vm.peekWidgets.collectAsStateWithLifecycle()
    val bound: Pair<Int, AppWidgetProviderInfo>? = peeks[p.app.pkg]?.appWidgetId?.let { id -> vm.peekWidgetInfo(id)?.let { id to it } }
    val providers = remember(p.app.pkg, bound == null) { if (bound == null) vm.peekProviders(p.app.pkg) else emptyList() }
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AugurRadius.radiusXl))
            .background(c.raised)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // taps inside don't close it
            .padding(AugurSpace.space4)
            .testTag("peek"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val e = p.entry
            if (e != null) PredictedIcon(e, 40.dp, rowActions) else AppIcon(p.app.key, 40.dp, null) { rowActions.appIcon(p.app, it) }
            Column(Modifier.weight(1f)) {
                Text(e?.label ?: p.app.label, style = Augur.type.title3, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = when {
                    e != null -> e.why ?: "You open it often, and opened it recently"
                    p.dockSlot != null -> "Dock · slot ${p.dockSlot + 1}"
                    else -> p.app.label
                }
                Text(sub, style = Augur.type.footnote, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("why"))
            }
            Text(
                "Open", style = Augur.type.bodyStrong, color = c.accent,
                modifier = Modifier.clip(RoundedCornerShape(AugurRadius.radiusFull)).pressable { actions.open(p) }.padding(horizontal = 12.dp, vertical = 8.dp).testTag("peekOpen"),
            )
        }
        when {
            bound != null -> {
                val (id, info) = bound
                val hDp = with(LocalDensity.current) { info.minHeight.toDp() }.coerceIn(110.dp, 240.dp)
                Box(
                    Modifier.padding(top = AugurSpace.space3).fillMaxWidth().height(hDp).clip(RoundedCornerShape(AugurRadius.radiusLg)).background(c.surface)
                        .testTag("peekWidget"),
                ) { PeekWidgetView(vm, id, info, hDp) }
            }
            providers.isNotEmpty() -> {
                Text("Peek at ${p.app.label}: pick a widget", style = Augur.type.footnote, color = c.textSecondary, modifier = Modifier.padding(top = AugurSpace.space3, bottom = AugurSpace.space2))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2), modifier = Modifier.testTag("peekChooser")) {
                    items(providers, key = { it.provider.flattenToString() }) { info -> ProviderChoice(info) { haptics.correction(); actions.bind(p.app.pkg, info) } }
                }
            }
        }
        Row(Modifier.padding(top = AugurSpace.space3).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2)) {
            val e = p.entry
            when {
                e != null -> {
                    PeekButton(AugurGlyphs.eyeOff, "Not now") { haptics.correction(); actions.notNow(e) }
                    if (placeKnown) PeekButton(AugurGlyphs.pinOff, "Never here", detail = placeName) { haptics.correction(); actions.neverHere(e) }
                    PeekButton(AugurGlyphs.dock, "Pin") { haptics.correction(); actions.pin(e) }
                }
                p.dockSlot != null -> {
                    PeekButton(AugurGlyphs.x, "Remove") { haptics.correction(); actions.removeFromDock(p.app) }
                    PeekButton(AugurGlyphs.dock, "Replace") { actions.replaceInDock(p.dockSlot) }
                }
            }
            PeekButton(AugurGlyphs.appInfo, "App info") { actions.appInfo(p.app) }
            if (bound != null) PeekButton(AugurGlyphs.gear, "Widget") { vm.resetPeek(p.app.pkg) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PeekButton(icon: ImageVector, label: String, detail: String? = null, onClick: () -> Unit) {
    val c = Augur.colors
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(AugurRadius.radiusMd)).background(c.accentSoft).pressable(onClick = onClick)
            .padding(vertical = 10.dp)
            .semantics { contentDescription = if (detail != null) "$label at $detail" else label }
            .testTag("peek:$label"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph(icon, AugurSize.iconSm, c.text)
        Text(label, style = Augur.type.caption, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ProviderChoice(info: AppWidgetProviderInfo, onClick: () -> Unit) {
    val context = LocalContext.current
    val preview by produceState<android.graphics.Bitmap?>(null, info) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { (info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0))?.toBitmap() }.getOrNull()
        }
    }
    val label = remember(info) { runCatching { info.loadLabel(context.packageManager) }.getOrDefault("Widget") }
    Column(
        Modifier.width(120.dp).clip(RoundedCornerShape(AugurRadius.radiusMd)).background(Augur.colors.surface).pressable(onClick = onClick).padding(8.dp)
            .semantics { contentDescription = "Peek with $label" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
            preview?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
        Text(label, style = Augur.type.caption, color = Augur.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun PeekWidgetView(vm: HomeViewModel, id: Int, info: AppWidgetProviderInfo, heightDp: androidx.compose.ui.unit.Dp) {
    val activity = LocalContext.current
    val view = remember(id) { vm.widgetHost.createView(activity, id, info) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth.value
        LaunchedEffect(view, w) { view.fitTo(w, heightDp.value) }
        AndroidView(factory = { view.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } }, modifier = Modifier.fillMaxSize())
    }
}
