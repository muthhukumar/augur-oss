package com.muthukumar.augur.feature.settings

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.HomeTextChoice
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.rememberAugurHaptics
import com.muthukumar.augur.engine.RhythmStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings → Home → Wallpaper (launcher step 6, part 1 §4 and idea 7): the rhythm wallpaper and its
 * options, a gallery image cropped on the device for home, lock or both, the system picker, and how
 * home's text reads over whatever is set.
 */
@Composable
internal fun WallpaperPage(vm: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs by vm.wallpaperPrefs.collectAsStateWithLifecycle()
    val now by vm.wallpaperNow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var cropping by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshWallpaper() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val side = context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) } * 2
            val bmp = vm.decodeImage(uri, side)
            if (bmp == null) failed = "Couldn't open that image." else { failed = null; cropping = bmp }
        }
    }

    Frame("Wallpaper", onBack) {
        Info("Now: ${now?.kind ?: "…"}")

        Overline("Rhythm", Modifier.padding(top = AugurSpace.space2))
        Info("Your week of launches as a quiet ring: the current hour marked, your mode's hours in its tint. Drawn on the phone only when shown and once an hour; nothing animates unless you turn on Rise.")
        Group {
            LayoutLine("Shape") {
                Segmented(RhythmStyle.entries.map { it.label }, prefs.style.ordinal, enabled = true, label = "Rhythm shape") { vm.setRhythmStyle(RhythmStyle.entries[it]) }
            }
            Divider()
            SwitchLine("Rise in when shown", prefs.rise) { vm.setRhythmRise(it) }
        }
        ActionRow(AugurGlyphs.sparkle, if (now?.rhythm == true) "Rhythm is set" else "Use rhythm wallpaper", "Opens Android's preview; tap Set there") {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, vm.rhythmComponent)
            runCatching { context.startActivity(intent) }
                .onFailure { runCatching { context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) } }
        }

        Overline("Image", Modifier.padding(top = AugurSpace.space4))
        ActionRow(AugurGlyphs.image, "Choose a photo", "Crop and position it, then set it on home, lock or both") {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        ActionRow(AugurGlyphs.chevR, "System wallpaper picker", "Android's own wallpapers and styles") {
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Set wallpaper")) }
        }
        failed?.let { Info(it) }

        Overline("Home text", Modifier.padding(top = AugurSpace.space4))
        Info(now?.hint ?: "Reading the wallpaper's colours…")
        Group {
            LayoutLine("Text over the wallpaper") {
                Segmented(HomeTextChoice.entries.map { it.label }, prefs.homeText.ordinal, enabled = true, label = "Home text") {
                    vm.setHomeText(HomeTextChoice.entries[it]); vm.refreshWallpaper()
                }
            }
        }
    }

    cropping?.let { bmp ->
        CropOverlay(bmp, onCancel = { cropping = null }) { rect, target ->
            val ok = vm.setImage(bmp, rect, target)
            if (ok) cropping = null
            ok
        }
    }
}

/**
 * Full-screen crop: the frame is the screen, so what you see is what home (or lock) shows.
 * Pinch to zoom (up to 5×), drag to position; the image always covers the screen.
 */
@Composable
private fun CropOverlay(bmp: Bitmap, onCancel: () -> Unit, onSet: suspend (CropRect, SettingsViewModel.WallpaperTarget) -> Boolean) {
    val image = remember(bmp) { bmp.asImageBitmap() }
    val haptics = rememberAugurHaptics()
    val scope = rememberCoroutineScope()
    var frame by remember { mutableStateOf(IntSize.Zero) }
    var view by remember { mutableStateOf<CropView?>(null) }
    var target by remember { mutableStateOf(SettingsViewModel.WallpaperTarget.BOTH) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onCancel)

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onSizeChanged { sz ->
                frame = sz
                if (view == null && sz.width > 0) view = CropMath.initial(bmp.width, bmp.height, sz.width.toFloat(), sz.height.toFloat())
            }
            .pointerInput(bmp) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val v = view ?: return@detectTransformGestures
                    view = CropMath.transform(v, bmp.width, bmp.height, frame.width.toFloat(), frame.height.toFloat(), zoom, pan.x, pan.y, centroid.x, centroid.y)
                }
            }
            .semantics { contentDescription = "Wallpaper crop. Pinch to zoom, drag to position." },
    ) {
        view?.let { v ->
            Canvas(Modifier.fillMaxSize()) {
                drawImage(
                    image,
                    dstOffset = IntOffset(v.x.roundToInt(), v.y.roundToInt()),
                    dstSize = IntSize((bmp.width * v.scale).roundToInt(), (bmp.height * v.scale).roundToInt()),
                )
            }
        }
        Text(
            "Pinch and drag to position",
            style = Augur.type.footnote,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = AugurSpace.space4)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(AugurRadius.radiusFull)).padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(AugurSize.gutter)
                .background(Augur.colors.overlay, RoundedCornerShape(AugurRadius.radiusLg))
                .padding(AugurSpace.space4),
            verticalArrangement = Arrangement.spacedBy(AugurSpace.space3),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Set on", style = Augur.type.bodyStrong, color = Augur.colors.text, modifier = Modifier.weight(1f))
                val all = SettingsViewModel.WallpaperTarget.entries
                Segmented(all.map { it.label }, target.ordinal, enabled = !busy, label = "Set on") { target = all[it] }
            }
            error?.let { Text(it, style = Augur.type.footnote, color = Augur.colors.danger) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AugurSpace.space2, Alignment.End)) {
                CardButton("Cancel", primary = false) { onCancel() }
                run {
                    CardButton(if (busy) "Setting…" else "Set wallpaper", primary = true) {
                        val v = view ?: return@CardButton
                        if (busy) return@CardButton
                        busy = true
                        scope.launch {
                            val ok = onSet(CropMath.visible(v, bmp.width, bmp.height, frame.width.toFloat(), frame.height.toFloat()), target)
                            busy = false
                            if (ok) haptics.correction() else { haptics.reject(); error = "Android didn't accept the wallpaper." }
                        }
                    }
                }
            }
        }
    }
}
