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

import kotlin.math.abs

private const val HORIZONTAL_GESTURE_RATIO = 1.2f

internal data class OverlayPanelFrame(val progress: Float, val translationX: Float)

internal fun anchoredProgress(rawProgress: Float, startProgress: Float): Float =
  (startProgress + rawProgress.coerceIn(0f, 1f)).coerceIn(0f, 1f)

internal enum class OverlayGestureAxis {
  Undecided,
  Horizontal,
  Vertical,
}

internal fun resolveOverlayGestureAxis(
  deltaX: Float,
  deltaY: Float,
  touchSlop: Int,
): OverlayGestureAxis {
  val absoluteX = abs(deltaX)
  val absoluteY = abs(deltaY)
  return when {
    absoluteX > touchSlop && absoluteX > absoluteY * HORIZONTAL_GESTURE_RATIO ->
      OverlayGestureAxis.Horizontal
    absoluteY > touchSlop && absoluteY > absoluteX -> OverlayGestureAxis.Vertical
    else -> OverlayGestureAxis.Undecided
  }
}

internal class OverlayVelocityTracker(
  private val sampleWindowMs: Long = SAMPLE_WINDOW_MS,
  private val staleSampleMs: Long = STALE_SAMPLE_MS,
) {

  private val samples = mutableListOf<ProgressSample>()

  fun reset(timestampMs: Long, progress: Float) {
    samples.clear()
    samples.add(ProgressSample(timestampMs, progress.coerceIn(0f, 1f)))
  }

  fun addSample(timestampMs: Long, progress: Float) {
    if (!progress.isFinite()) return
    val normalizedProgress = progress.coerceIn(0f, 1f)
    val last = samples.lastOrNull()
    if (last == null || timestampMs < last.timestampMs) {
      reset(timestampMs, normalizedProgress)
      return
    }
    if (timestampMs == last.timestampMs) {
      samples[samples.lastIndex] = ProgressSample(timestampMs, normalizedProgress)
    } else {
      samples.add(ProgressSample(timestampMs, normalizedProgress))
    }

    val cutoff = timestampMs - sampleWindowMs
    while (samples.size > 2 && samples[1].timestampMs < cutoff) {
      samples.removeAt(0)
    }
  }

  fun velocityAtRelease(timestampMs: Long): Float {
    val newest = samples.lastOrNull() ?: return 0f
    if (timestampMs < newest.timestampMs || timestampMs - newest.timestampMs > staleSampleMs) {
      return 0f
    }

    val previous = samples.getOrNull(samples.lastIndex - 1) ?: return 0f
    val lastDelta = newest.progress - previous.progress
    if (lastDelta == 0f) return 0f

    var oldest = previous
    var index = samples.lastIndex - 1
    while (index > 0) {
      val current = samples[index]
      val earlier = samples[index - 1]
      val delta = current.progress - earlier.progress
      if (delta * lastDelta <= 0f) break
      oldest = earlier
      index--
    }

    val elapsedSeconds = (newest.timestampMs - oldest.timestampMs) / 1000f
    if (elapsedSeconds <= 0f) return 0f
    return (newest.progress - oldest.progress) / elapsedSeconds
  }

  private data class ProgressSample(val timestampMs: Long, val progress: Float)

  companion object {
    const val SAMPLE_WINDOW_MS = 120L
    const val STALE_SAMPLE_MS = 50L
  }
}

internal class OverlayPanelState(private val isRtl: Boolean, private val density: Float = 1f) {

  var progress: Float = 0f
    private set

  var width: Float = 0f
    private set

  fun updateWidth(width: Float): OverlayPanelFrame? {
    if (!width.isFinite() || width <= 0f) return null
    this.width = width
    return currentFrame()
  }

  fun updateProgress(progress: Float): OverlayPanelFrame? {
    if (!progress.isFinite()) return null
    this.progress = progress.coerceIn(0f, 1f)
    return currentFrame()
  }

  fun settleTarget(velocityPerSecond: Float): Float {
    val flingThreshold = flingVelocityThreshold()
    if (
      velocityPerSecond.isFinite() &&
        flingThreshold.isFinite() &&
        abs(velocityPerSecond) > flingThreshold
    ) {
      return if (velocityPerSecond < 0f) 0f else 1f
    }
    return if (progress >= SETTLE_THRESHOLD) 1f else 0f
  }

  fun currentFrame(): OverlayPanelFrame? {
    if (width <= 0f) return null
    val translationX =
      if (isRtl) {
        (1f - progress) * width
      } else {
        (progress - 1f) * width
      }
    return OverlayPanelFrame(progress, translationX)
  }

  private fun flingVelocityThreshold(): Float {
    if (width <= 0f) return Float.POSITIVE_INFINITY
    return FLING_THRESHOLD_DP_PER_SECOND * density / width
  }

  companion object {
    private const val SETTLE_THRESHOLD = 0.4f
    private const val FLING_THRESHOLD_DP_PER_SECOND = 500f
  }
}
