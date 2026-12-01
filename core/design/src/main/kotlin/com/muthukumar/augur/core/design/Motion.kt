package com.muthukumar.augur.core.design

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * The shared motion vocabulary, so every screen moves the same way (M0 interaction notes).
 * Everything reads [Augur.motion], so "Remove animations" turns springs into instant swaps or
 * short fades everywhere at once.
 */
object AugurTransitions {
    /** Card enter: 220 ms fade + 8 dp rise (enter easing). */
    @Composable
    fun cardEnter(): EnterTransition {
        val rise = with(LocalDensity.current) { 8.dp.roundToPx() }
        return fadeIn(Augur.motion.enter()) + slideInVertically(Augur.motion.enter()) { rise }
    }

    /** Exits run about 30% faster than entrances. */
    @Composable
    fun fadeExit(): ExitTransition = fadeOut(Augur.motion.exit())

    /** Search and full screens: gentle spring in from below, 150 ms exit. */
    @Composable
    fun screenEnter(): EnterTransition {
        val rise = with(LocalDensity.current) { 24.dp.roundToPx() }
        return fadeIn(Augur.motion.enter()) + slideInVertically(Augur.motion.gentle()) { rise }
    }

    @Composable
    fun screenExit(): ExitTransition {
        val drop = with(LocalDensity.current) { 24.dp.roundToPx() }
        return fadeOut(Augur.motion.exit()) + slideOutVertically(Augur.motion.exit()) { drop }
    }

    /** Onboarding steps: forward slides left, back slides right, over the deliberate duration. */
    fun stepEnter(forward: Boolean, reduced: Boolean): EnterTransition {
        if (reduced) return fadeIn(androidx.compose.animation.core.tween(AugurMotion.fastMs))
        val spec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(AugurMotion.deliberateMs, easing = AugurMotion.standard)
        return fadeIn(androidx.compose.animation.core.tween(AugurMotion.deliberateMs, easing = AugurMotion.standard)) +
            slideInHorizontally(spec) { w -> if (forward) w / 4 else -w / 4 }
    }

    fun stepExit(forward: Boolean, reduced: Boolean): ExitTransition {
        if (reduced) return fadeOut(androidx.compose.animation.core.tween(AugurMotion.instantMs))
        val spec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(AugurMotion.slowMs, easing = AugurMotion.exit)
        return fadeOut(androidx.compose.animation.core.tween(AugurMotion.fastMs, easing = AugurMotion.exit)) +
            slideOutHorizontally(spec) { w -> if (forward) -w / 4 else w / 4 }
    }
}

/** Press feedback: scales to 0.94 under the finger with the snappy spring. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, pressedScale: Float = 0.94f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f, Augur.motion.snappy(), label = "press")
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Click (and optional long-press) with the press-scale feedback and the theme's ripple. */
@Composable
fun Modifier.pressable(
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    pressedScale: Float = 0.94f,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val m = this.pressScale(source, pressedScale)
    return if (onLongClick == null) {
        m.clickable(interactionSource = source, indication = null, onClickLabel = onClickLabel, onClick = onClick)
    } else {
        m.combinedClickable(interactionSource = source, indication = null, onClickLabel = onClickLabel, onLongClick = onLongClick, onClick = onClick)
    }
}

