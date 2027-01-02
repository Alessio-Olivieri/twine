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

import android.view.WindowManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverlayPanelStateTest {

  @Test
  fun leftPanelFollowsExactHostProgress() {
    val state = OverlayPanelState(isRtl = false)
    state.updateWidth(400f)

    assertEquals(-400f, state.updateProgress(0f)?.translationX)
    assertEquals(-300f, state.updateProgress(0.25f)?.translationX)
    assertEquals(-200f, state.updateProgress(0.5f)?.translationX)
    assertEquals(-100f, state.updateProgress(0.75f)?.translationX)
    assertEquals(0f, state.updateProgress(1f)?.translationX)
  }

  @Test
  fun rightPanelMirrorsLeftGeometry() {
    val state = OverlayPanelState(isRtl = true)
    state.updateWidth(400f)

    assertEquals(400f, state.updateProgress(0f)?.translationX)
    assertEquals(300f, state.updateProgress(0.25f)?.translationX)
    assertEquals(200f, state.updateProgress(0.5f)?.translationX)
    assertEquals(100f, state.updateProgress(0.75f)?.translationX)
    assertEquals(0f, state.updateProgress(1f)?.translationX)
  }

  @Test
  fun widthChangesPreserveVisibleFraction() {
    val state = OverlayPanelState(isRtl = false)
    state.updateWidth(400f)
    state.updateProgress(0.25f)

    assertEquals(-600f, state.updateWidth(800f)?.translationX)
  }

  @Test
  fun reversalAndCancellationContinueFromCurrentPosition() {
    val state = OverlayPanelState(isRtl = false)
    state.updateWidth(400f)

    state.updateProgress(0.75f)
    assertEquals(-200f, state.updateProgress(0.5f)?.translationX)
    assertEquals(1f, state.settleTarget(0f))

    state.updateProgress(0.25f)
    assertEquals(0f, state.settleTarget(0f))
  }

  @Test
  fun flingCanReverseSettleDirection() {
    val state = OverlayPanelState(isRtl = false)
    state.updateWidth(400f)
    state.updateProgress(0.75f)

    assertEquals(0f, state.settleTarget(-2f))
    assertEquals(1f, state.settleTarget(2f))
  }

  @Test
  fun fastShortSwipeOpensBeforePositionThreshold() {
    val state = OverlayPanelState(isRtl = false, density = 1f)
    state.updateWidth(1000f)
    state.updateProgress(0.25f)

    assertEquals(1f, state.settleTarget(0.75f))
  }

  @Test
  fun fastOppositeSwipeClosesPastPositionThreshold() {
    val state = OverlayPanelState(isRtl = false, density = 1f)
    state.updateWidth(1000f)
    state.updateProgress(0.75f)

    assertEquals(0f, state.settleTarget(-0.75f))
  }

  @Test
  fun slowReleaseUsesNativePositionThreshold() {
    val state = OverlayPanelState(isRtl = false, density = 1f)
    state.updateWidth(1000f)
    state.updateProgress(0.39f)
    assertEquals(0f, state.settleTarget(0.2f))

    state.updateProgress(0.41f)
    assertEquals(1f, state.settleTarget(-0.2f))
  }

  @Test
  fun hostVelocityTracksRecentMovementAndStaleRelease() {
    val tracker = OverlayVelocityTracker()
    tracker.reset(0L, 0f)
    tracker.addSample(16L, 0.1f)
    tracker.addSample(32L, 0.2f)

    assertEquals(6.25f, tracker.velocityAtRelease(40L))
    assertEquals(0f, tracker.velocityAtRelease(100L))
  }

  @Test
  fun hostVelocityUsesLatestDirectionAfterReversal() {
    val tracker = OverlayVelocityTracker()
    tracker.reset(0L, 0f)
    tracker.addSample(20L, 0.3f)
    tracker.addSample(40L, 0.55f)
    tracker.addSample(60L, 0.5f)
    tracker.addSample(80L, 0.4f)

    assertEquals(-3.75f, tracker.velocityAtRelease(80L), 0.0001f)
  }

  @Test
  fun regrabAnchorsHostProgressWithoutJump() {
    assertEquals(0.6f, anchoredProgress(0f, 0.6f))
    assertEquals(0.85f, anchoredProgress(0.25f, 0.6f))
    assertEquals(1f, anchoredProgress(0.75f, 0.6f))
  }

  @Test
  fun invalidProgressDoesNotChangeGeometry() {
    val state = OverlayPanelState(isRtl = false)
    state.updateWidth(400f)
    state.updateProgress(0.25f)

    assertNull(state.updateProgress(Float.NaN))
    assertEquals(0.25f, state.progress)
  }

  @Test
  fun decisiveHorizontalOwnsDirectionButVerticalAndDiagonalDoNot() {
    assertEquals(
      OverlayGestureAxis.Horizontal,
      resolveOverlayGestureAxis(deltaX = 24f, deltaY = 4f, touchSlop = 8),
    )
    assertEquals(
      OverlayGestureAxis.Horizontal,
      resolveOverlayGestureAxis(deltaX = -24f, deltaY = 4f, touchSlop = 8),
    )
    assertEquals(
      OverlayGestureAxis.Vertical,
      resolveOverlayGestureAxis(deltaX = 2f, deltaY = 24f, touchSlop = 8),
    )
    assertEquals(
      OverlayGestureAxis.Undecided,
      resolveOverlayGestureAxis(deltaX = 20f, deltaY = 18f, touchSlop = 8),
    )
  }

  @Test
  fun fullOpenPanelIsTouchableButNeverFocusable() {
    val flags =
      overlayInputWindowFlags(
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        touchable = true,
      )

    assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
    assertFalse(flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
  }

  @Test
  fun hiddenAndRapidTouchTransitionsRestorePassThroughWithoutChangingFocus() {
    var flags =
      WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    repeat(4) {
      flags = overlayInputWindowFlags(flags, touchable = true)
      assertFalse(flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)

      flags = overlayInputWindowFlags(flags, touchable = false)
      assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
      assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
    }
  }

  @Test
  fun closingSettlementReleasesInputBeforeSpringReachesExactZero() {
    assertFalse(
      ownsOverlayTouchProxy(progress = 0.02f, isPartialOwner = true, isClosingSettlement = true)
    )
    assertTrue(
      ownsOverlayTouchProxy(progress = 0.04f, isPartialOwner = true, isClosingSettlement = true)
    )
  }

  @Test
  fun hostAndOpeningSettlementKeepImmediateReversalOwnership() {
    assertTrue(
      ownsOverlayTouchProxy(
        progress = Float.MIN_VALUE,
        isPartialOwner = true,
        isClosingSettlement = false,
      )
    )
    assertTrue(
      ownsOverlayTouchProxy(progress = 0.02f, isPartialOwner = true, isClosingSettlement = false)
    )
  }
}
