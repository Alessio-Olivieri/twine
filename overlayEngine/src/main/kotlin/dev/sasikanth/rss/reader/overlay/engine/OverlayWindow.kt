/*
 * Copyright 2026 Sasikanth Miriyampalli
 *
 * Licensed under the GPL, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.gnu.org/licenses/gpl-3.0.en.html
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.sasikanth.rss.reader.overlay.engine

import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback

fun interface OverlayContentFactory {
  fun create(context: Context): View
}

interface OverlayContentDisposer {
  fun dispose(view: View)
}

public class OverlayWindow(
  private val context: Context,
  private val hostLayoutParams: WindowManager.LayoutParams,
  private val callback: ILauncherOverlayCallback,
  private val serviceComponent: ComponentName,
  private val contentFactory: OverlayContentFactory,
) : IBinder.DeathRecipient {

  private val mainThread = Looper.getMainLooper().thread
  private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
  private val isRtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
  private val density = context.resources.displayMetrics.density
  private val panelState = OverlayPanelState(isRtl, density)
  private val hostVelocityTracker = OverlayVelocityTracker()
  private val maximumFlingVelocity =
    ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
  private val progressHolder = FloatValueHolder()
  private val springAnimation =
    SpringAnimation(progressHolder).apply {
      setMinValue(0f)
      setMaxValue(1f)
      setMinimumVisibleChange(MIN_SETTLE_VISIBLE_CHANGE)
      addUpdateListener { _, value, _ -> applyProgress(value, OWNER_SETTLE) }
    }
  private val panel =
    OverlayPanelView(context, isRtl).apply {
      currentProgress = { panelState.progress }
      onInteractionStarted = ::beginLocalInteraction
      onVerticalInteractionStarted = ::resumeSettlementAfterVerticalTouch
      onProgressChanged = { applyProgress(it, OWNER_LOCAL) }
      onInteractionEnded = ::settleAfterLocalInteraction
    }
  private val dialog =
    Dialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
      requestWindowFeature(Window.FEATURE_NO_TITLE)
    }
  private val window = requireNotNull(dialog.window)
  private val root = FrameLayout(context)
  private val layoutParams = WindowManager.LayoutParams().apply { copyFrom(hostLayoutParams) }

  private var callbackBinder: IBinder? = null
  private var attached = false
  private var initialized = false
  private var interactionOwner = OWNER_IDLE
  private var settlementTarget = Float.NaN
  private var interruptedSettlementTarget: Float? = null
  private var hostProgressAnchor = 0f
  private var lastLogMillis = 0L
  private var lastPublishedProgress = Float.NaN
  private var touchProxy: OverlayTouchProxyView? = null
  private var touchProxyLayoutParams: WindowManager.LayoutParams? = null
  private var contentView: View? = null

  fun attach() {
    check(Looper.myLooper() == Looper.getMainLooper())
    if (attached) return

    window.setWindowManager(
      null,
      hostLayoutParams.token,
      serviceComponent.flattenToShortString(),
      true,
    )
    window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    window.setDimAmount(0f)

    layoutParams.apply {
      width = WindowManager.LayoutParams.MATCH_PARENT
      height = WindowManager.LayoutParams.MATCH_PARENT
      type = WindowManager.LayoutParams.TYPE_DRAWN_APPLICATION
      gravity = Gravity.TOP or Gravity.START
      format = PixelFormat.TRANSLUCENT
      alpha = 0f
      dimAmount = 0f
      softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
      flags =
        flags or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
          WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    callbackBinder = callback.asBinder()
    try {
      callbackBinder?.linkToDeath(this, 0)
    } catch (exception: RemoteException) {
      cleanupAttachFailure()
      throw exception
    }

    try {
      root.apply {
        setBackgroundColor(Color.TRANSPARENT)
        addView(
          panel,
          FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
          ),
        )
      }
      panel.apply {
        setBackgroundColor(Color.TRANSPARENT)
        contentView =
          contentFactory.create(context).also {
            addView(
              it,
              FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
              ),
            )
          }
        addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
          panelState.updateWidth(view.width.toFloat())?.let { renderFrame(it) }
        }
      }

      window.setContentView(root)
      window.decorView.setBackgroundColor(Color.TRANSPARENT)
      window.decorView.visibility = View.GONE
      window.setAttributes(layoutParams)
      windowManager.addView(window.decorView, layoutParams)
      attached = true
    } catch (exception: RuntimeException) {
      cleanupAttachFailure()
      throw exception
    }
    publishStatus(OVERLAY_STATUS)
  }

  fun beginHostInteraction(timestampMs: Long) {
    if (!attached) return
    springAnimation.cancel()
    hostProgressAnchor = panelState.progress
    hostVelocityTracker.reset(timestampMs, hostProgressAnchor)
    interactionOwner = OWNER_HOST
    attachTouchProxy()
    setTouchProxyEnabled(enabled = true)
    updateTouchability()
  }

  fun applyHostProgress(rawProgress: Float, timestampMs: Long) {
    if (!attached) return
    if (!rawProgress.isFinite()) {
      Log.w(TAG, "Ignoring non-finite overlay progress: $rawProgress")
      return
    }
    springAnimation.cancel()
    val anchoredProgress = anchoredProgress(rawProgress, hostProgressAnchor)
    hostVelocityTracker.addSample(timestampMs, anchoredProgress)
    interactionOwner = OWNER_HOST
    applyProgress(anchoredProgress, OWNER_HOST)
  }

  fun endHostInteraction(timestampMs: Long) {
    val velocity = hostVelocityTracker.velocityAtRelease(timestampMs)
    settle(panelState.settleTarget(velocity), velocity)
  }

  fun open() {
    settle(1f, 0f)
  }

  fun close(animated: Boolean) {
    if (!animated) {
      springAnimation.cancel()
      applyProgress(0f, OWNER_IDLE)
      return
    }
    settle(0f, 0f)
  }

  fun detach() {
    check(Looper.myLooper() == Looper.getMainLooper())
    if (!attached) return

    springAnimation.cancel()
    removeTouchProxy()
    callbackBinder?.unlinkToDeath(this, 0)
    callbackBinder = null
    windowManager.removeViewImmediate(window.decorView)
    contentView?.let { (contentFactory as? OverlayContentDisposer)?.dispose(it) }
    contentView = null
    panel.removeAllViews()
    root.removeAllViews()
    dialog.dismiss()
    attached = false
  }

  override fun binderDied() {
    window.decorView.post { detach() }
  }

  private fun beginLocalInteraction() {
    interruptedSettlementTarget =
      if (springAnimation.isRunning && settlementTarget.isFinite()) settlementTarget else null
    springAnimation.cancel()
    interactionOwner = OWNER_LOCAL
    updateTouchability()
  }

  private fun resumeSettlementAfterVerticalTouch() {
    interruptedSettlementTarget?.let {
      interruptedSettlementTarget = null
      settle(it, 0f)
    }
  }

  private fun settleAfterLocalInteraction(velocityPerSecond: Float) {
    if (interactionOwner == OWNER_SETTLE && springAnimation.isRunning) return
    settle(panelState.settleTarget(velocityPerSecond), velocityPerSecond)
  }

  private fun settle(targetProgress: Float, velocityPerSecond: Float) {
    if (!attached) return
    interactionOwner = OWNER_SETTLE
    settlementTarget = targetProgress
    springAnimation.cancel()
    springAnimation.setStartValue(panelState.progress)
    val boundedVelocity =
      if (velocityPerSecond.isFinite() && panelState.width > 0f) {
        val maximumProgressVelocity = maximumFlingVelocity / panelState.width
        velocityPerSecond.coerceIn(-maximumProgressVelocity, maximumProgressVelocity)
      } else {
        0f
      }
    if (boundedVelocity.isFinite()) {
      springAnimation.setStartVelocity(boundedVelocity)
    }
    springAnimation.spring =
      SpringForce(targetProgress).apply {
        dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
        stiffness = SPRING_STIFFNESS
      }
    if (BuildConfig.DEBUG) {
      Log.d(
        TAG,
        "settling from=${panelState.progress} target=$targetProgress " +
          "velocity=$boundedVelocity rawVelocity=$velocityPerSecond",
      )
    }
    val alreadyAtBoundary =
      targetProgress == panelState.progress &&
        if (targetProgress == 0f) boundedVelocity <= 0f else boundedVelocity >= 0f
    if (alreadyAtBoundary) {
      updateTouchability()
      return
    }
    updateTouchability()
    if (panelState.width <= 0f) {
      panel.post {
        if (attached) {
          springAnimation.start()
        }
      }
    } else {
      springAnimation.start()
    }
  }

  private fun applyProgress(progress: Float, owner: Int) {
    if (!attached || Thread.currentThread() !== mainThread) return
    val frame = panelState.updateProgress(progress) ?: return
    interactionOwner = owner
    updateTouchability()
    if (frame.progress == lastPublishedProgress) return
    renderFrame(frame)
    try {
      callback.overlayScrollChanged(frame.progress)
    } catch (exception: RemoteException) {
      Log.w(TAG, "Launcher died while receiving overlay progress", exception)
      detach()
      return
    }
    lastPublishedProgress = frame.progress
    logFrame(progress, frame)
  }

  private fun renderFrame(frame: OverlayPanelFrame) {
    if (window.decorView.visibility != View.VISIBLE && frame.progress > 0f) {
      window.decorView.visibility = View.VISIBLE
    } else if (frame.progress == 0f) {
      window.decorView.visibility = View.GONE
    }
    panel.translationX = frame.translationX
    if (!initialized) {
      initialized = true
      layoutParams.alpha = 1f
      windowManager.updateViewLayout(window.decorView, layoutParams)
    }
  }

  private fun updateTouchability() {
    if (!attached) return
    val touchable = panelState.progress >= FULLY_OPEN_THRESHOLD
    val flags = overlayInputWindowFlags(layoutParams.flags, touchable)
    if (flags != layoutParams.flags) {
      layoutParams.flags = flags
      windowManager.updateViewLayout(window.decorView, layoutParams)
    }
    updateTouchProxy()
  }

  private fun updateTouchProxy() {
    if (interactionOwner == OWNER_LOCAL) return
    val isPartialOwner =
      (interactionOwner == OWNER_HOST || interactionOwner == OWNER_SETTLE) &&
        panelState.progress > 0f &&
        panelState.progress < FULLY_OPEN_THRESHOLD
    val isClosingSettlement = interactionOwner == OWNER_SETTLE && settlementTarget == 0f
    if (ownsOverlayTouchProxy(panelState.progress, isPartialOwner, isClosingSettlement)) {
      attachTouchProxy()
      setTouchProxyEnabled(enabled = true)
    } else {
      removeTouchProxy()
    }
  }

  private fun attachTouchProxy() {
    if (touchProxy != null) return
    val params =
      WindowManager.LayoutParams().apply {
        copyFrom(hostLayoutParams)
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        type = WindowManager.LayoutParams.TYPE_DRAWN_APPLICATION
        gravity = Gravity.TOP or Gravity.START
        format = PixelFormat.TRANSLUCENT
        x = 0
        y = 0
        flags =
          flags or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
      }
    val view =
      OverlayTouchProxyView(context, panel).apply {
        isClickable = true
        isFocusable = false
        setWillNotDraw(true)
      }
    windowManager.addView(view, params)
    touchProxy = view
    touchProxyLayoutParams = params
  }

  private fun setTouchProxyEnabled(enabled: Boolean) {
    val params = touchProxyLayoutParams ?: return
    val flags = overlayInputWindowFlags(params.flags, enabled)
    if (flags == params.flags) return
    params.flags = flags
    windowManager.updateViewLayout(touchProxy, params)
  }

  private fun removeTouchProxy() {
    touchProxy?.let(windowManager::removeViewImmediate)
    touchProxy = null
    touchProxyLayoutParams = null
  }

  private fun cleanupAttachFailure() {
    removeTouchProxy()
    if (attached) {
      windowManager.removeViewImmediate(window.decorView)
      attached = false
    }
    contentView?.let { (contentFactory as? OverlayContentDisposer)?.dispose(it) }
    contentView = null
    panel.removeAllViews()
    root.removeAllViews()
    callbackBinder?.unlinkToDeath(this, 0)
    callbackBinder = null
  }

  private fun publishStatus(status: Int) {
    try {
      callback.overlayStatusChanged(status)
    } catch (exception: RemoteException) {
      Log.w(TAG, "Launcher died before overlay status could be published", exception)
    }
  }

  private class OverlayTouchProxyView(context: Context, private val panel: OverlayPanelView) :
    View(context) {

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = panel.dispatchTouchEvent(event)
  }

  private fun logFrame(rawProgress: Float, frame: OverlayPanelFrame) {
    if (!BuildConfig.DEBUG) return
    val now = SystemClock.uptimeMillis()
    if (frame.progress == 0f || frame.progress == 1f || now - lastLogMillis >= LOG_INTERVAL_MS) {
      lastLogMillis = now
      Log.d(
        TAG,
        "owner=$interactionOwner raw=$rawProgress progress=${frame.progress} " +
          "width=${panelState.width} translation=${frame.translationX} " +
          "callback=${frame.progress}",
      )
    }
  }

  companion object {
    private const val TAG = "TwineOverlay"
    private const val OVERLAY_STATUS = 27
    private const val OWNER_IDLE = 0
    private const val OWNER_HOST = 1
    private const val OWNER_LOCAL = 2
    private const val OWNER_SETTLE = 3
    private const val SPRING_STIFFNESS = 900f
    private const val MIN_SETTLE_VISIBLE_CHANGE = 0.001f
    private const val FULLY_OPEN_THRESHOLD = 0.999f
    private const val LOG_INTERVAL_MS = 50L
  }
}

internal fun overlayInputWindowFlags(currentFlags: Int, touchable: Boolean): Int {
  val flags = currentFlags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
  return if (touchable) {
    flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
  } else {
    flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
  }
}

internal fun ownsOverlayTouchProxy(
  progress: Float,
  isPartialOwner: Boolean,
  isClosingSettlement: Boolean,
): Boolean {
  val minimumProgress = if (isClosingSettlement) CLOSE_INPUT_RELEASE_THRESHOLD else Float.MIN_VALUE
  return isPartialOwner && progress >= minimumProgress
}

private const val CLOSE_INPUT_RELEASE_THRESHOLD = 0.04f
