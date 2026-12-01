package com.muthukumar.augur.feature.home

import android.app.ActivityOptions
import android.os.Bundle
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView

/** Opens apps growing out of the icon or row that was tapped (system scale-up animation). */
class LaunchOptions(private val view: View) {
    fun rect(b: Rect?): android.graphics.Rect? =
        b?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }

    fun bundle(b: Rect?): Bundle? = b?.let {
        ActivityOptions.makeScaleUpAnimation(view, it.left.toInt(), it.top.toInt(), it.width.toInt(), it.height.toInt()).toBundle()
    }
}

@Composable
fun rememberLaunchOptions(): LaunchOptions {
    val view = LocalView.current
    return remember(view) { LaunchOptions(view) }
}

/** Where a tappable thing sits in the window. A plain holder, so layout never recomposes. */
class Bounds { var value: Rect? = null }

@Composable
fun rememberBounds(): Bounds = remember { Bounds() }

fun Modifier.trackBounds(b: Bounds): Modifier = onGloballyPositioned { b.value = it.boundsInWindow() }
