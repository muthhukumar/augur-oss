package com.muthukumar.augur.feature.home

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** Gestures the grid reacts to, reported by [StackWidgetHostView]. */
interface WidgetGestures {
    /** Held still: the menu opens at ([x], [y]), the finger's position in this view. */
    fun onLongPress(appWidgetId: Int, x: Float, y: Float)
    /** Horizontal drag of [dx] px since the finger went down (stacks only). */
    fun onDrag(dx: Float)
    fun onDragEnd(velocityX: Float)
    fun onTap(appWidgetId: Int)
}

/**
 * A hosted widget that lets the widget keep taps and scrolls, but takes long-presses (the widget
 * menu) and, in a stack ([swipes]), horizontal swipes. Movement is measured in screen coordinates,
 * because the view itself moves with the swipe.
 */
class StackWidgetHostView(context: Context) : AppWidgetHostView(context) {
    var gestures: WidgetGestures? = null
    /** A stack takes horizontal swipes; a widget on its own leaves them to the widget. */
    var swipes = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var downRawX = 0f
    private var downRawY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var longPressed = false
    private var moved = false
    private var velocity: VelocityTracker? = null
    private val longPress = Runnable {
        longPressed = true
        // The next event is intercepted, which sends the widget's own views ACTION_CANCEL.
        gestures?.onLongPress(appWidgetId, downX, downY)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                downX = ev.x
                downY = ev.y
                dragging = false
                longPressed = false
                moved = false
                postDelayed(longPress, longPressMs)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (abs(dx) > slop || abs(dy) > slop) {
                    moved = true
                    removeCallbacks(longPress)
                }
                if (swipes && !dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.2f) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (!moved && !longPressed) gestures?.onTap(appWidgetId)
                recycleVelocity()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                recycleVelocity()
            }
        }
        return longPressed
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) gestures?.onDrag(ev.rawX - downRawX)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    velocity?.computeCurrentVelocity(1000)
                    gestures?.onDragEnd(velocity?.xVelocity ?: 0f)
                }
                dragging = false
                recycleVelocity()
            }
        }
        return dragging || longPressed || super.onTouchEvent(ev)
    }

    /** Velocity in screen coordinates too. */
    private fun track(ev: MotionEvent) {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) recycleVelocity()
        val v = velocity ?: VelocityTracker.obtain().also { velocity = it }
        val e = MotionEvent.obtain(ev)
        e.setLocation(ev.rawX, ev.rawY)
        v.addMovement(e)
        e.recycle()
    }

    private fun recycleVelocity() {
        velocity?.recycle()
        velocity = null
    }

    /** Tells the widget its real size on the grid, in dp. */
    fun fitTo(widthDp: Float, heightDp: Float) {
        updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
    }
}

private class StackAppWidgetHost(context: Context, id: Int) : AppWidgetHost(context, id) {
    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        StackWidgetHostView(context)
}

/** Augur's single `AppWidgetHost`. Listening follows `HomeActivity` start/stop. */
@Singleton
class WidgetHost @Inject constructor(@ApplicationContext private val context: Context) {
    private val host: AppWidgetHost = StackAppWidgetHost(context, HOST_ID)
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)

    fun startListening() = runCatching { host.startListening() }
    fun stopListening() = runCatching { host.stopListening() }

    fun allocate(): Int = host.allocateAppWidgetId()
    fun delete(id: Int) = host.deleteAppWidgetId(id)
    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    /** True when Android bound it without asking; otherwise the caller asks with ACTION_APPWIDGET_BIND. */
    fun bindIfAllowed(id: Int, info: AppWidgetProviderInfo): Boolean =
        manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)

    fun createView(activityContext: Context, id: Int, info: AppWidgetProviderInfo): StackWidgetHostView =
        host.createView(activityContext, id, info) as StackWidgetHostView

    fun startConfigure(activity: android.app.Activity, id: Int, requestCode: Int) =
        host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)

    /** Every provider across the user's profiles, grouped later by app. */
    fun providers(): List<AppWidgetProviderInfo> {
        val um = context.getSystemService(android.os.UserManager::class.java)
        return um.userProfiles.flatMap { manager.getInstalledProvidersForProfile(it) }
    }

    fun bindIntent(id: Int, info: AppWidgetProviderInfo) =
        android.content.Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    fun providerOf(id: Int): ComponentName? = info(id)?.provider

    companion object { const val HOST_ID = 1024 }
}
