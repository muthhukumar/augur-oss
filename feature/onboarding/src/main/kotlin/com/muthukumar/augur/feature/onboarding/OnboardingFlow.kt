package com.muthukumar.augur.feature.onboarding

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muthukumar.augur.core.context.AppEntry
import com.muthukumar.augur.core.context.AugurNotificationListener
import com.muthukumar.augur.core.context.Permissions
import com.muthukumar.augur.core.design.AppIcon
import com.muthukumar.augur.core.design.Augur
import com.muthukumar.augur.core.design.AugurGlyphs
import com.muthukumar.augur.core.design.AugurRadius
import com.muthukumar.augur.core.design.AugurSheet
import com.muthukumar.augur.core.design.AugurSize
import com.muthukumar.augur.core.design.AugurSpace
import com.muthukumar.augur.core.design.AugurTransitions
import com.muthukumar.augur.core.design.CardButton
import com.muthukumar.augur.core.design.Glyph
import com.muthukumar.augur.core.design.GhostButton
import com.muthukumar.augur.core.design.Overline
import com.muthukumar.augur.core.design.PrimaryButton
import com.muthukumar.augur.core.design.Toggle
import com.muthukumar.augur.core.design.pressable
import com.muthukumar.augur.core.design.rememberAugurHaptics

/** The six onboarding steps. [onDone] runs once Augur is the default home and setup is saved. */
@Composable
fun OnboardingFlow(vm: OnboardingViewModel, onDone: () -> Unit) {
    val context = LocalContext.current
    val step by vm.step.collectAsStateWithLifecycle()
    val p by vm.permissions.collectAsStateWithLifecycle()
    val denied by vm.runtimeDenied.collectAsStateWithLifecycle()
    val haptics = rememberAugurHaptics()
    val reduced = Augur.motion.reduced
    // Set when we sent the user to a settings screen, so returning with the grant moves on.
    var awaiting by rememberSaveable { mutableStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refresh()
    }
    LaunchedEffect(p, awaiting, step) {
        when {
            step == 2 && awaiting == 2 && p.usageAccess -> { awaiting = 0; vm.go(3) }
            step == 3 && awaiting == 3 && p.activityRecognition && p.preciseLocation -> { awaiting = 0; vm.go(4) }
            step == 4 && awaiting == 4 && p.notificationAccess -> { awaiting = 0; vm.notificationsAnswered(); vm.go(5) }
            // The role dialog's result may land in the other activity: holding the role is enough.
            step == 6 && p.defaultHome -> vm.finish(onDone)
        }
    }

    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onRuntimeResult()
        val now = vm.permissions.value
        if (now.activityRecognition && now.preciseLocation) vm.go(4) else haptics.reject()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refresh()
        if (vm.permissions.value.defaultHome) vm.finish(onDone) else haptics.reject()
    }

    BackHandler(enabled = step > 1) { vm.go(step - 1) }

    AnimatedContent(
        targetState = step,
        transitionSpec = { AugurTransitions.stepEnter(vm.forward, reduced) togetherWith AugurTransitions.stepExit(vm.forward, reduced) },
        label = "onboarding",
        modifier = Modifier.fillMaxSize().background(Augur.colors.canvas),
    ) { s ->
        when (s) {
            1 -> Step(
                1, "Your next app, one tap away",
                "Augur learns how you use this phone and puts the app you want next on your home screen. It has no internet access.",
                tag = null, primary = "Get started", onPrimary = { vm.go(2) },
            ) { IlloWelcome() }

            2 -> Step(
                2, "Allow usage access",
                "Augur needs to see which apps you open and when. Without it there are no suggestions.",
                primary = if (p.usageAccess) "Continue" else "Open usage access settings",
                onPrimary = {
                    if (p.usageAccess) vm.go(3) else {
                        awaiting = 2
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
                    }
                },
            ) { IlloUsage() }

            3 -> if (denied && !(p.activityRecognition && p.preciseLocation)) {
                Step(
                    3,
                    if (!p.preciseLocation) "Location is still off" else "Physical activity is still off",
                    if (!p.preciseLocation) "Turn on precise location while using the app. Augur reads it only while the home screen is visible."
                    else "Allow physical activity so Augur can tell walking from driving.",
                    primary = "Open app settings",
                    onPrimary = {
                        awaiting = 3
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${context.packageName}")))
                    },
                    extra = {
                        Row(Modifier.padding(top = AugurSpace.space4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Glyph(AugurGlyphs.lock, 14.dp, Augur.colors.textTertiary)
                            Text("Continue unlocks once both are allowed.", style = Augur.type.footnote, color = Augur.colors.textTertiary)
                        }
                    },
                ) { IlloDenied(p.activityRecognition, p.preciseLocation) }
            } else {
                Step(
                    3, "Allow activity and precise location",
                    "Location is read only while the home screen is visible. Precise is needed to tell Wi-Fi places apart.",
                    primary = if (p.activityRecognition && p.preciseLocation) "Continue" else "Allow",
                    onPrimary = {
                        if (p.activityRecognition && p.preciseLocation) vm.go(4) else runtime.launch(Permissions.RUNTIME)
                    },
                ) { IlloActivity() }
            }

            4 -> Step(
                4, "Notice who’s messaging you",
                "With notification access, Augur can tell when you opened an app from a notification. It never reads message text.",
                tag = "Optional",
                primary = if (p.notificationAccess) "Continue" else "Open notification access",
                onPrimary = {
                    if (p.notificationAccess) {
                        vm.notificationsAnswered()
                        vm.go(5)
                    } else {
                        awaiting = 4
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                ComponentName(context, AugurNotificationListener::class.java).flattenToString(),
                            ),
                        )
                    }
                },
                secondary = if (p.notificationAccess) null else "Skip",
                onSecondary = { vm.skipNotifications() },
            ) { IlloNotifications() }

            5 -> SetupHome(vm)

            else -> Step(
                6, "Make Augur your home screen",
                "Augur can only predict from the home screen, so set it as the default home app.",
                primary = if (p.defaultHome) "Continue" else "Set as default home",
                onPrimary = {
                    if (p.defaultHome) vm.finish(onDone)
                    else {
                        awaiting = 6
                        role.launch(context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
                    }
                },
            ) { IlloDefault() }
        }
    }
}

@Composable
private fun Progress(step: Int, tag: String?) {
    val c = Augur.colors
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(6) { i ->
                val color by animateColorAsState(if (i < step) c.accent else c.line, Augur.motion.enter(), label = "seg")
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(color))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Step $step of 6", style = Augur.type.caption, color = c.textSecondary, modifier = Modifier.weight(1f))
            if (tag != null) {
                val optional = tag == "Optional"
                Text(
                    tag.uppercase(),
                    style = Augur.type.overline,
                    color = if (optional) c.textSecondary else c.text,
                    modifier = Modifier
                        .clip(RoundedCornerShape(AugurRadius.radiusXs))
                        .background(if (optional) androidx.compose.ui.graphics.Color.Transparent else c.accentSoft)
                        .let { if (optional) it.border(1.dp, c.lineStrong, RoundedCornerShape(AugurRadius.radiusXs)) else it }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Step(
    step: Int,
    title: String,
    sentence: String,
    tag: String? = "Required",
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    extra: @Composable ColumnScope.() -> Unit = {},
    illo: @Composable ColumnScope.() -> Unit,
) {
    val c = Augur.colors
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = AugurSize.gutter)
            .padding(top = AugurSpace.space4, bottom = AugurSpace.space4),
    ) {
        Progress(step, tag)
        Spacer(Modifier.height(AugurSpace.space6))
        Column(
            Modifier
                .fillMaxWidth()
                .height(256.dp)
                .clip(RoundedCornerShape(AugurRadius.radiusLg))
                .background(c.surface)
                .border(1.dp, c.line, RoundedCornerShape(AugurRadius.radiusLg))
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            content = illo,
        )
        Spacer(Modifier.height(AugurSpace.space6))
        Text(title, style = Augur.type.title1, color = c.text)
        Text(sentence, style = Augur.type.body, color = c.textSecondary, modifier = Modifier.padding(top = AugurSpace.space3))
        extra()
        Spacer(Modifier.weight(1f))
        if (secondary != null) {
            GhostButton(secondary, onSecondary)
            Spacer(Modifier.height(AugurSpace.space3))
        }
        PrimaryButton(primary, onPrimary)
    }
}

// ---------------------------------------------------------------- illustrations

@Composable
private fun Caption(text: String) {
    Text(text, style = Augur.type.footnote, color = Augur.colors.textSecondary, modifier = Modifier.padding(top = AugurSpace.space3))
}

@Composable
private fun IlloWelcome() {
    val c = Augur.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Glyph(AugurGlyphs.clock, 14.dp)
        Text("08:12 · Home · Still", style = Augur.type.caption, color = c.textSecondary)
    }
    Row(
        Modifier.padding(vertical = AugurSpace.space4).fillMaxWidth().clip(RoundedCornerShape(AugurRadius.radiusXl)).background(c.canvas).padding(14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        listOf(AugurGlyphs.mail, AugurGlyphs.news, AugurGlyphs.activity, AugurGlyphs.bus).forEach { g ->
            Box(Modifier.size(44.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) { Glyph(g, 22.dp, c.onAccent) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Glyph(AugurGlyphs.lock, 14.dp)
        Text("Learned on this phone. No internet permission.", style = Augur.type.caption, color = c.textSecondary)
    }
}

@Composable
private fun IlloUsage() {
    val c = Augur.colors
    listOf("08:02" to AugurGlyphs.mail, "08:05" to AugurGlyphs.news, "08:11" to AugurGlyphs.bus, "08:40" to AugurGlyphs.music).forEach { (t, g) ->
        Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t, style = Augur.type.mono, color = c.textTertiary)
            Box(Modifier.size(28.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) { Glyph(g, 16.dp, c.text) }
            Box(Modifier.width(96.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.line))
            Text("opened", style = Augur.type.caption, color = c.textTertiary)
        }
    }
    Caption("Which app, and when. Never what you do inside it.")
}

@Composable
private fun IlloActivity() {
    val c = Augur.colors
    Overline("Motion")
    Row(Modifier.padding(vertical = AugurSpace.space2), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(AugurGlyphs.walk, "Walking", false), Triple(AugurGlyphs.home, "Still", false), Triple(AugurGlyphs.car, "In vehicle", true)).forEach { (g, t, on) ->
            Row(
                Modifier.clip(RoundedCornerShape(AugurRadius.radiusFull)).background(if (on) c.accent else c.canvas).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Glyph(g, 16.dp, if (on) c.onAccent else c.textSecondary)
                Text(t, style = Augur.type.caption, color = if (on) c.onAccent else c.text)
            }
        }
    }
    Overline("Place", Modifier.padding(top = AugurSpace.space2))
    Row(Modifier.padding(top = AugurSpace.space2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(AugurGlyphs.wifi, 18.dp)
        Column {
            Text("Office", style = Augur.type.bodyStrong, color = c.text)
            Text("Wi-Fi network you see on weekdays", style = Augur.type.footnote, color = c.textSecondary)
        }
    }
    Caption("Read when the home screen appears. Never in the background.")
}

@Composable
private fun IlloDenied(activity: Boolean, location: Boolean) {
    PermRow(AugurGlyphs.walk, "Physical activity", if (activity) "Allowed" else "Denied. Augur can’t tell walking from driving.", ok = activity)
    Spacer(Modifier.height(AugurSpace.space2))
    PermRow(AugurGlyphs.pinOff, "Precise location", if (location) "Allowed" else "Denied. Augur can’t tell your places apart.", ok = location)
    Caption("Android won’t ask again from here, so use App settings.")
}

@Composable
private fun PermRow(icon: ImageVector, title: String, body: String, ok: Boolean) {
    val c = Augur.colors
    val shape = RoundedCornerShape(AugurRadius.radiusMd)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (ok) androidx.compose.ui.graphics.Color.Transparent else c.dangerSoft)
            .let { if (ok) it.border(1.dp, c.line, shape) else it }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Glyph(icon, AugurSize.iconMd, if (ok) c.textSecondary else c.danger)
        Column(Modifier.weight(1f)) {
            Text(title, style = Augur.type.bodyStrong, color = c.text)
            Text(body, style = Augur.type.footnote, color = if (ok) c.textSecondary else c.danger)
        }
        Glyph(if (ok) AugurGlyphs.check else AugurGlyphs.alert, 18.dp, if (ok) c.textSecondary else c.danger)
    }
}

@Composable
private fun IlloNotifications() {
    val c = Augur.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(AugurRadius.radiusMd)).background(c.canvas).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) { Glyph(AugurGlyphs.bubble, 16.dp, c.onAccent) }
        Column(Modifier.weight(1f)) {
            Text("New message", style = Augur.type.bodyStrong, color = c.text)
            Text("Tapped", style = Augur.type.footnote, color = c.textSecondary)
        }
        Text("now", style = Augur.type.caption, color = c.textTertiary)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) { Glyph(AugurGlyphs.chevD) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(AugurRadius.radiusMd)).background(c.canvas).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(AugurGlyphs.bolt, 16.dp)
        Text("Logged as opened from a notification", style = Augur.type.footnote, color = c.text)
    }
    Caption("Only which app’s notification you tapped. Message text is never read.")
}

@Composable
private fun IlloDefault() {
    val c = Augur.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(56.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.lineStrong))
        Glyph(AugurGlyphs.arrowR, 22.dp, modifier = Modifier.padding(horizontal = 20.dp))
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(AugurRadius.radiusLg)).background(c.accent), contentAlignment = Alignment.Center) {
            Glyph(AugurGlyphs.home, 32.dp, c.onAccent)
        }
    }
    Text(
        "Press Home or swipe up from the bottom edge and you land on Augur.",
        style = Augur.type.footnote,
        color = c.textSecondary,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = AugurSpace.space5),
    )
}

// ---------------------------------------------------------------- step 5

@Composable
private fun SetupHome(vm: OnboardingViewModel) {
    val c = Augur.colors
    val dock by vm.dock.collectAsStateWithLifecycle()
    val byUsage by vm.byUsage.collectAsStateWithLifecycle()
    val tagged by vm.tagged.collectAsStateWithLifecycle()
    val focus by vm.focus.collectAsStateWithLifecycle()
    val haptics = rememberAugurHaptics()
    var pickSlot by remember { mutableStateOf<Int?>(null) }
    var editFocus by remember { mutableStateOf(false) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val tagList = if (showAll) byUsage else byUsage.take(8)

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = AugurSize.gutter).padding(vertical = AugurSpace.space4)) {
        Progress(5, null)
        LazyColumn(Modifier.weight(1f)) {
            item {
                Text("Set up your home", style = Augur.type.title1, color = c.text, modifier = Modifier.padding(top = AugurSpace.space6))
                Text("Pick your dock, then tag apps that pull you in.", style = Augur.type.body, color = c.textSecondary, modifier = Modifier.padding(top = AugurSpace.space3))
                Overline("Dock · from your most used", Modifier.padding(top = AugurSpace.space6, bottom = AugurSpace.space3))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    dock.forEachIndexed { slot, app -> DockPick(app, slot, vm, onRemove = { vm.setDock(slot, null) }, onPick = { pickSlot = slot }) }
                }
                Overline("Distracting apps · hidden during focus hours", Modifier.padding(top = AugurSpace.space6, bottom = AugurSpace.space1))
            }
            items(tagList, key = { it.key }) { app ->
                val on = app.pkg in tagged
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .pressable(pressedScale = 0.99f) {
                            if (on) haptics.toggleOff() else haptics.toggleOn()
                            vm.toggleTag(app.pkg)
                        }
                        .semantics { contentDescription = "${app.label}, ${if (on) "tagged" else "not tagged"} as distracting" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppIcon(app.key, 32.dp, null) { vm.icon(app, it) }
                    Text(app.label, style = Augur.type.body, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Toggle(on)
                }
            }
            if (byUsage.size > 8) {
                item {
                    Text(
                        if (showAll) "Show fewer" else "Show all ${byUsage.size} apps",
                        style = Augur.type.bodyStrong,
                        color = c.text,
                        modifier = Modifier.heightIn(min = AugurSize.touchMin).pressable { showAll = !showAll }.padding(vertical = 12.dp),
                    )
                }
            }
            item {
                Overline("Focus hours", Modifier.padding(top = AugurSpace.space4, bottom = AugurSpace.space3))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(AugurRadius.radiusMd))
                        .background(c.surface)
                        .border(1.dp, c.line, RoundedCornerShape(AugurRadius.radiusMd))
                        .pressable(pressedScale = 0.99f) { editFocus = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Glyph(AugurGlyphs.focus)
                    Column(Modifier.weight(1f)) {
                        Text(focus.summary, style = Augur.type.bodyStrong, color = c.text)
                        if (focus.days.isNotEmpty()) Text(focus.window, style = Augur.type.footnote, color = c.textSecondary)
                    }
                    Glyph(AugurGlyphs.chevR, 18.dp)
                }
                Spacer(Modifier.height(AugurSpace.space4))
            }
        }
        PrimaryButton("Continue", { vm.saveSetup() })
    }

    pickSlot?.let { slot ->
        AppPicker(vm, onPick = {
            haptics.correction()
            vm.setDock(slot, it)
            pickSlot = null
        }, onDismiss = { pickSlot = null })
    }
    if (editFocus) FocusEditor(focus, onSave = { vm.setFocus(it); editFocus = false }, onDismiss = { editFocus = false })
}

@Composable
private fun DockPick(app: AppEntry?, slot: Int, vm: OnboardingViewModel, onRemove: () -> Unit, onPick: () -> Unit) {
    val c = Augur.colors
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            if (app != null) {
                AppIcon(app.key, 48.dp, "${app.label}, dock slot ${slot + 1}", Modifier.pressable(onClick = onPick)) { vm.icon(app, it) }
                Box(
                    Modifier
                        .offset(x = 34.dp, y = (-4).dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(c.raised)
                        .border(1.dp, c.line, CircleShape)
                        .pressable(onClick = onRemove)
                        .semantics { contentDescription = "Remove ${app.label} from the dock" },
                    contentAlignment = Alignment.Center,
                ) { Glyph(AugurGlyphs.x, 12.dp) }
            } else {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).border(1.5.dp, c.lineStrong, CircleShape).pressable(onClick = onPick)
                        .semantics { contentDescription = "Empty dock slot ${slot + 1}. Add an app." },
                    contentAlignment = Alignment.Center,
                ) { Glyph(AugurGlyphs.plus) }
            }
        }
        Text(
            app?.label ?: "Add",
            style = Augur.type.caption,
            color = if (app != null) c.text else c.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun AppPicker(vm: OnboardingViewModel, onPick: (AppEntry) -> Unit, onDismiss: () -> Unit) {
    val apps by vm.apps.collectAsStateWithLifecycle()
    val c = Augur.colors
    AugurSheet(onDismiss = onDismiss) {
        Text("Choose a dock app", style = Augur.type.title2, color = c.text)
        LazyColumn(Modifier.padding(top = AugurSpace.space2).heightIn(max = 560.dp)) {
            items(apps, key = { it.key }) { app ->
                Row(
                    Modifier.fillMaxWidth().height(52.dp).pressable(pressedScale = 0.98f) { onPick(app) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AppIcon(app.key, 36.dp, null) { vm.icon(app, it) }
                    Text(app.label, style = Augur.type.body, color = c.text)
                }
            }
        }
    }
}

@Composable
private fun FocusEditor(initial: FocusHours, onSave: (FocusHours) -> Unit, onDismiss: () -> Unit) {
    val c = Augur.colors
    val haptics = rememberAugurHaptics()
    var f by remember { mutableStateOf(initial) }
    AugurSheet(onDismiss = onDismiss) {
        Text("Focus hours", style = Augur.type.title2, color = c.text)
        Text("Tagged apps are never suggested in these hours.", style = Augur.type.footnote, color = c.textSecondary)
        Row(Modifier.fillMaxWidth().padding(vertical = AugurSpace.space4), horizontalArrangement = Arrangement.SpaceBetween) {
            FocusHours.DAYS.forEachIndexed { d, name ->
                val on = d in f.days
                val bg by animateColorAsState(if (on) c.accent else c.surface, Augur.motion.snappy(), label = "day")
                Box(
                    Modifier
                        .size(AugurSize.touchMin)
                        .clip(CircleShape)
                        .background(bg)
                        .border(1.dp, if (on) c.accent else c.line, CircleShape)
                        .pressable {
                            if (on) haptics.toggleOff() else haptics.toggleOn()
                            f = f.copy(days = if (on) f.days - d else f.days + d)
                        }
                        .semantics { contentDescription = "$name, ${if (on) "on" else "off"}" },
                    contentAlignment = Alignment.Center,
                ) { Text(name.take(1), style = Augur.type.bodyStrong, color = if (on) c.onAccent else c.text) }
            }
        }
        Stepper("Starts", f.startMin, onChange = { f = f.copy(startMin = it.coerceAtMost(f.endMin - 30)) })
        Stepper("Ends", f.endMin, onChange = { f = f.copy(endMin = it.coerceAtLeast(f.startMin + 30)) })
        Spacer(Modifier.height(AugurSpace.space4))
        PrimaryButton("Done", { onSave(f) })
    }
}

@Composable
private fun Stepper(label: String, minutes: Int, onChange: (Int) -> Unit) {
    val c = Augur.colors
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Augur.type.body, color = c.textSecondary, modifier = Modifier.weight(1f))
        CardButton("−", primary = false) { onChange((minutes - 30).coerceAtLeast(0)) }
        Text(
            "%02d:%02d".format(minutes / 60, minutes % 60),
            style = Augur.type.mono.copy(fontWeight = FontWeight(600)),
            color = c.text,
            modifier = Modifier.padding(horizontal = AugurSpace.space3),
        )
        CardButton("+", primary = false) { onChange((minutes + 30).coerceAtMost(24 * 60)) }
    }
}
