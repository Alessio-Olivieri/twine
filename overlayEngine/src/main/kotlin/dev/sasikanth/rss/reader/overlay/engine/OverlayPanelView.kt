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

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout

internal class OverlayPanelView(context: Context, private val isRtl: Boolean) :
  FrameLayout(context) {

  var currentProgress: () -> Float = { 0f }
  var onInteractionStarted: () -> Unit = {}
  var onVerticalInteractionStarted: () -> Unit = {}
  var onProgressChanged: (Float) -> Unit = {}
  var onInteractionEnded: (Float) -> Unit = {}

  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
  private val maximumFlingVelocity =
    ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
  private var velocityTracker: VelocityTracker? = null
  private var downX = 0f
  private var downY = 0f
  private var horizontalDownX = 0f
  private var startProgress = 0f
  private var isDraggingHorizontally = false
  private var hasReportedVerticalInteraction = false
  private var isVerticalGesture = false

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    trackVelocity(event)
    return super.dispatchTouchEvent(event)
  }

  override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        downX = event.rawX
        downY = event.rawY
        startProgress = currentProgress()
        isDraggingHorizontally = false
        hasReportedVerticalInteraction = false
        isVerticalGesture = false
        horizontalDownX = downX
        onInteractionStarted()
      }

      MotionEvent.ACTION_MOVE -> {
        if (isVerticalGesture) return false
        val dx = event.rawX - downX
        val dy = event.rawY - downY
        when (resolveOverlayGestureAxis(dx, dy, touchSlop)) {
          OverlayGestureAxis.Horizontal -> {
            isDraggingHorizontally = true
            return true
          }
          OverlayGestureAxis.Vertical -> reportVerticalInteraction()
          OverlayGestureAxis.Undecided -> Unit
        }
      }

      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL -> {
        finishInteraction(event.actionMasked == MotionEvent.ACTION_CANCEL)
      }
    }
    return false
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> return true
      MotionEvent.ACTION_MOVE -> {
        if (!isDraggingHorizontally && !isVerticalGesture) {
          val dx = event.rawX - downX
          val dy = event.rawY - downY
          when (resolveOverlayGestureAxis(dx, dy, touchSlop)) {
            OverlayGestureAxis.Horizontal -> {
              isDraggingHorizontally = true
            }
            OverlayGestureAxis.Vertical -> reportVerticalInteraction()
            OverlayGestureAxis.Undecided -> Unit
          }
        }
        if (isDraggingHorizontally) {
          val directionalDistance =
            if (isRtl) {
              horizontalDownX - event.rawX
            } else {
              event.rawX - horizontalDownX
            }
          onProgressChanged(startProgress + directionalDistance / width.coerceAtLeast(1))
        }
      }

      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL -> {
        finishInteraction(event.actionMasked == MotionEvent.ACTION_CANCEL)
      }
    }
    return isDraggingHorizontally
  }

  private fun trackVelocity(event: MotionEvent) {
    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
      velocityTracker?.recycle()
      velocityTracker = VelocityTracker.obtain()
    }
    velocityTracker?.let { tracker ->
      val rawEvent = MotionEvent.obtain(event)
      rawEvent.offsetLocation(event.rawX - event.x, event.rawY - event.y)
      tracker.addMovement(rawEvent)
      rawEvent.recycle()
    }
  }

  private fun finishInteraction(cancelled: Boolean) {
    velocityTracker?.let { tracker ->
      if (cancelled) {
        onInteractionEnded(0f)
      } else {
        tracker.computeCurrentVelocity(1000, maximumFlingVelocity)
        val directionalVelocity =
          if (isRtl) {
            -tracker.xVelocity
          } else {
            tracker.xVelocity
          }
        onInteractionEnded(directionalVelocity / width.coerceAtLeast(1))
      }
      tracker.recycle()
    }
    velocityTracker = null
    isDraggingHorizontally = false
    isVerticalGesture = false
  }

  private fun reportVerticalInteraction() {
    if (hasReportedVerticalInteraction) return
    hasReportedVerticalInteraction = true
    isVerticalGesture = true
    onVerticalInteractionStarted()
  }
}
