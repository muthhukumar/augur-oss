package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetProviderInfo
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.data.SpanLimits
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ProviderGroup(val pkg: String, val appLabel: String, val providers: List<Provider>)
private data class Provider(val info: AppWidgetProviderInfo, val label: String, val limits: SpanLimits)

/**
 * "Add a widget": every provider, grouped by app, searchable by app or widget name, with its sizes
 * on this grid as chips. Add places it at the first free spot; hold the preview and drag it onto
 * the grid to place it yourself (the sheet fades away during the drag but stays composed, because
 * the drag lives in it). Android may refuse a bind; the reason shows inline.
 */
@Composable
fun WidgetPicker(
    vm: HomeViewModel,
    refused: String?,
    drop: WidgetDrop,
    onPick: (AppWidgetProviderInfo, Pair<Int, Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val apps by vm.apps.collectAsStateWithLifecycle()
    val spec by vm.grid.collectAsStateWithLifecycle()
    val groups by produceState(emptyList<ProviderGroup>(), apps, spec) {
        val g = spec ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val labels = apps.associate { it.pkg to it.label }
            vm.widgetHost.providers()
                .groupBy { it.provider.packageName }
                .map { (pkg, ps) ->
                    ProviderGroup(
                        pkg, labels[pkg] ?: pkg,
                        ps.map { Provider(it, it.loadLabel(context.packageManager), vm.limitsOf(it, g)) }.sortedBy { it.label.lowercase() },
                    )
                }
                .sortedBy { it.appLabel.lowercase() }
        }
    }
    var query by remember { mutableStateOf("") }
    val shown = remember(groups, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) groups
        else groups.mapNotNull { g ->
            if (g.appLabel.lowercase().contains(q)) g
            else g.providers.filter { it.label.lowercase().contains(q) }.takeIf { it.isNotEmpty() }?.let { g.copy(providers = it) }
        }
    }
    val dragging = drop.item != null
    val alpha by animateFloatAsState(if (dragging) 0f else 1f, Augur.motion.snappy(), label = "picker")
    val c = Augur.colors
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        // Scrim: tap outside closes.
        Box(Modifier.fillMaxSize().background(c.scrim).pointerInput(Unit) { detectTapGestures { if (!dragging) onDismiss() } })
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = AugurSpace.space6)
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(topStart = AugurRadius.radiusXl, topEnd = AugurRadius.radiusXl))
                .background(c.raised)
                .pointerInput(Unit) { detectTapGestures { } } // touches on the sheet stay in it
                .windowInsetsPadding(WindowInsets.navigationBars)
                .windowInsetsPadding(WindowInsets.ime)
                .padding(horizontal = AugurSpace.space4)
                .testTag("widgetPicker"),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 14.dp).width(AugurSize.sheetHandle).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.lineStrong))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add a widget", style = Augur.type.title2, color = c.text, modifier = Modifier.weight(1f))
                Box(Modifier.size(AugurSize.touchMin).pressable(onClick = onDismiss), contentAlignment = Alignment.Center) { Glyph(AugurGlyphs.x, 18.dp) }
            }
            Text("Pick a size and tap Add, or hold a preview and drag it where you want it.", style = Augur.type.footnote, color = c.textSecondary)
            PickerSearch(query) { query = it }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown.isEmpty() && groups.isNotEmpty()) item { Text("No widgets match \"$query\".", style = Augur.type.footnote, color = c.textTertiary, modifier = Modifier.padding(vertical = 16.dp)) }
                for (g in shown) {
                    item(key = "h:" + g.pkg) {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val app = apps.firstOrNull { it.pkg == g.pkg }
                            if (app != null) com.muthukumar.augur.core.design.AppIcon(app.key, 28.dp, null) { vm.icon(app, it) }
                            Text(g.appLabel, style = Augur.type.bodyStrong, color = c.text, modifier = Modifier.weight(1f))
                            Text("${g.providers.size} widget${if (g.providers.size == 1) "" else "s"}", style = Augur.type.caption, color = c.textTertiary)
                        }
                    }
                    items(g.providers, key = { it.info.provider.flattenToString() + it.info.profile.hashCode() }) { p ->
                        ProviderItem(p, spec?.cols ?: 4, refused == p.info.provider.flattenToString(), drop, onPick)
                    }
                }
                item { Box(Modifier.height(AugurSpace.space6)) }
            }
        }
    }
}

@Composable
private fun PickerSearch(query: String, onChange: (String) -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Row(
        Modifier
            .padding(vertical = AugurSpace.space3)
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(c.surface, shape)
            .border(1.dp, c.line, shape)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Glyph(AugurGlyphs.search, 18.dp)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search widgets", style = Augur.type.body, color = c.textTertiary)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Augur.type.body.copy(color = c.text),
                cursorBrush = SolidColor(c.focusRing),
                modifier = Modifier.fillMaxWidth().testTag("widgetSearch"),
            )
        }
        if (query.isNotEmpty()) Box(Modifier.size(40.dp).pressable { onChange("") }, contentAlignment = Alignment.Center) { Glyph(AugurGlyphs.x, 16.dp) }
    }
}

/** The sizes worth offering on this grid: the default, the smallest, full width, and the largest (up to 4 rows). */
internal fun sizeChoices(l: SpanLimits, cols: Int): List<Pair<Int, Int>> =
    listOf(
        l.defX to l.defY,
        l.minX to l.minY,
        l.clampX(cols) to l.defY,
        l.clampX(cols) to l.clampY(minOf(l.maxY, 4)),
    ).distinct().sortedWith(compareBy({ it.first * it.second }, { it.first }))

@Composable
private fun ProviderItem(p: Provider, cols: Int, refused: Boolean, drop: WidgetDrop, onPick: (AppWidgetProviderInfo, Pair<Int, Int>) -> Unit) {
    val context = LocalContext.current
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    val density = context.resources.displayMetrics.densityDpi
    val preview by produceState<ImageBitmap?>(null, p.info) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val d: Drawable? = p.info.loadPreviewImage(context, density) ?: p.info.loadIcon(context, density)
                d?.let {
                    val w = it.intrinsicWidth.takeIf { v -> v > 0 } ?: 256
                    val h = it.intrinsicHeight.takeIf { v -> v > 0 } ?: 256
                    it.toBitmap(w, h).asImageBitmap()
                }
            }.getOrNull()
        }
    }
    val sizes = remember(p.limits, cols) { sizeChoices(p.limits, cols) }
    var size by remember(p.limits) { mutableStateOf(p.limits.defX to p.limits.defY) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val shape = RoundedCornerShape(AugurRadius.radiusLg)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.canvas, shape)
            .border(1.dp, c.line, shape)
            .padding(12.dp),
    ) {
        // The preview, at the chosen size's shape. Hold it and drag to place the widget.
        Box(
            Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(RoundedCornerShape(AugurRadius.radiusMd))
                .background(c.surface)
                .onGloballyPositioned { coords = it }
                .pointerInput(p.info, size) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            haptics.longPress()
                            val w = coords?.localToWindow(at) ?: at
                            drop.start(WidgetDrop.Item(p.info, size.first, size.second, preview), w)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            coords?.let { drop.move(it.localToWindow(change.position)) }
                        },
                        onDragEnd = { drop.drop() },
                        onDragCancel = { drop.cancel() },
                    )
                }
                .semantics { contentDescription = "${p.label} preview. Hold and drag to place it on home." },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = preview
            Box(Modifier.padding(10.dp).aspectRatio(size.first.toFloat() / size.second, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
                if (bmp != null) Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.label, style = Augur.type.bodyStrong, color = c.text, modifier = Modifier.weight(1f), maxLines = 2)
            CardButton("Add", primary = true) { onPick(p.info, size) }
        }
        if (sizes.isNotEmpty()) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sizes.forEach { s -> SizeChip(s, s == size) { haptics.detent(); size = s } }
            }
        }
        if (refused) {
            Text("Android didn't allow this widget.", style = Augur.type.footnote, color = c.danger, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun SizeChip(s: Pair<Int, Int>, on: Boolean, onClick: () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Box(
        Modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(if (on) c.accent else c.surface, shape)
            .border(1.dp, if (on) c.accent else c.line, shape)
            .pressable(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = "${s.first} by ${s.second}"; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Text("${s.first} × ${s.second}", style = Augur.type.caption, color = if (on) c.onAccent else c.text)
    }
}
