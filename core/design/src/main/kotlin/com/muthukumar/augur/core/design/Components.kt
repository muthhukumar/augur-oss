package com.muthukumar.augur.core.design

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Home glass: the tray, chip and search pill fill over the wallpaper, with its 1 dp edge. */
@Composable
fun Modifier.homeGlass(shape: Shape): Modifier {
    val c = Augur.colors
    return this.clip(shape).background(c.homeGlass, shape).border(1.dp, c.homeGlassLine, shape)
}

/** Text drawn on the wallpaper or home glass: home text colour plus the dark-theme shadow. */
@Composable
fun homeTextStyle(base: TextStyle): TextStyle {
    val c = Augur.colors
    return base.copy(
        color = c.homeText,
        shadow = androidx.compose.ui.graphics.Shadow(c.homeShadow, androidx.compose.ui.geometry.Offset(0f, 1f * LocalDensity.current.density), 2f * LocalDensity.current.density),
    )
}

/** An app or shortcut icon loaded off the main thread; a soft placeholder until it arrives. */
@Composable
fun AppIcon(key: Any, size: Dp, contentDescription: String?, modifier: Modifier = Modifier, load: suspend (sizePx: Int) -> Bitmap?) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, key, px) { value = load(px) }
    val m = modifier.size(size).let { if (contentDescription != null) it.semantics { this.contentDescription = contentDescription } else it }
    val b = bitmap
    if (b != null) {
        Image(b.asImageBitmap(), contentDescription = null, modifier = m)
    } else {
        Box(m.clip(CircleShape).background(Augur.colors.accentSoft))
    }
}

@Composable
fun Glyph(icon: ImageVector, size: Dp = AugurSize.iconMd, tint: androidx.compose.ui.graphics.Color = Augur.colors.textSecondary, modifier: Modifier = Modifier) {
    Icon(icon, contentDescription = null, tint = tint, modifier = modifier.size(size))
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusSm)
    Box(
        modifier
            .fillMaxWidth()
            .height(AugurSize.touchMin)
            .clip(shape)
            .background(if (enabled) c.accent else c.line, shape)
            .let { if (enabled) it.pressable(pressedScale = 0.98f, onClick = onClick) else it },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Augur.type.bodyStrong.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = if (enabled) c.onAccent else c.textDisabled)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(AugurRadius.radiusSm)
    Box(
        modifier.fillMaxWidth().height(AugurSize.touchMin).clip(shape).pressable(pressedScale = 0.98f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Augur.type.bodyStrong.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = Augur.colors.text)
    }
}

/** Small pill button used on home cards and in the widget picker. */
@Composable
fun CardButton(text: String, primary: Boolean, onClick: () -> Unit) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusFull)
    Box(
        Modifier
            .heightIn(min = AugurSize.touchMin)
            .pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(28.dp)
                .clip(shape)
                .background(if (primary) c.accent else c.surface, shape)
                .let { if (primary) it else it.border(1.dp, c.line, shape) }
                .padding(horizontal = AugurSpace.space3),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Augur.type.caption, color = if (primary) c.onAccent else c.text)
        }
    }
}

/** The 44 × 24 toggle from the design (on = accent fill). The thumb and fill move with the snappy spring. */
@Composable
fun Toggle(checked: Boolean, modifier: Modifier = Modifier) {
    val c = Augur.colors
    val shape = RoundedCornerShape(12.dp)
    val x by androidx.compose.animation.core.animateDpAsState(if (checked) 24.dp else 4.dp, Augur.motion.snappy(), label = "thumb")
    val track by androidx.compose.animation.animateColorAsState(if (checked) c.accent else c.accent.copy(alpha = 0f), Augur.motion.snappy(), label = "track")
    val thumb by androidx.compose.animation.animateColorAsState(if (checked) c.onAccent else c.lineStrong, Augur.motion.snappy(), label = "thumbColor")
    Box(
        modifier
            .size(44.dp, 24.dp)
            .clip(shape)
            .background(track, shape)
            .let { if (checked) it else it.border(2.dp, c.lineStrong, shape) },
    ) {
        Box(Modifier.offset(x = x, y = 4.dp).size(16.dp).clip(CircleShape).background(thumb))
    }
}

@Composable
fun Overline(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Augur.type.overline, color = Augur.colors.textSecondary, modifier = modifier)
}

/** A sheet row: glyph, title, optional subtitle, optional trailing content. 56 dp tall. */
@Composable
fun SheetRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    titleColor: androidx.compose.ui.graphics.Color = Augur.colors.text,
    onClick: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(AugurRadius.radiusSm))
            .clickable(onClick = onClick)
            .padding(horizontal = AugurSpace.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AugurSpace.space4),
    ) {
        Glyph(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.bodyStrong, color = titleColor)
            if (subtitle != null) Text(subtitle, style = Augur.type.footnote, color = Augur.colors.textSecondary)
        }
        trailing()
    }
}

/** Bottom sheet in Augur's style: raised surface, 28 dp top corners, the 32 × 4 handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AugurSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val c = Augur.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = c.raised,
        contentColor = c.text,
        scrimColor = c.scrim,
        shape = RoundedCornerShape(topStart = AugurRadius.radiusXl, topEnd = AugurRadius.radiusXl),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 14.dp).width(AugurSize.sheetHandle).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.lineStrong))
        },
    ) {
        Column(Modifier.padding(horizontal = AugurSpace.space4).padding(bottom = AugurSpace.space6)) { content() }
    }
}

@Composable
fun CenteredCaption(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Augur.type.footnote, color = Augur.colors.textTertiary, textAlign = TextAlign.Center, modifier = modifier.fillMaxWidth())
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
