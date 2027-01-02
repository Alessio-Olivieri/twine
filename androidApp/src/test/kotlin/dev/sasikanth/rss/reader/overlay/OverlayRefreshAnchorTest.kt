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
package dev.sasikanth.rss.reader.overlay

import dev.sasikanth.rss.reader.home.overlay.OverlayScrollAnchor
import kotlin.test.Test
import kotlin.test.assertEquals

class OverlayRefreshAnchorTest {

  @Test
  fun missingAnchorPrefersNextSurvivingIdentityAndResetsOffset() {
    assertEquals(
      OverlayScrollAnchor(postId = "three", index = 1, offset = 0),
      resolveOverlayRefreshAnchor(
        previousPostIds = listOf("one", "two", "three", "four"),
        nextPostIds = listOf("new", "three", "four"),
        anchor = OverlayScrollAnchor(postId = "two", index = 1, offset = 27),
      ),
    )
  }

  @Test
  fun missingAnchorClampsByIndexOnlyWithoutSurvivingSuccessor() {
    assertEquals(
      OverlayScrollAnchor(postId = "new", index = 0, offset = 0),
      resolveOverlayRefreshAnchor(
        previousPostIds = listOf("one", "two"),
        nextPostIds = listOf("new"),
        anchor = OverlayScrollAnchor(postId = "two", index = 8, offset = 27),
      ),
    )
  }

  @Test
  fun survivingAnchorKeepsOffsetAndUpdatesIndex() {
    assertEquals(
      OverlayScrollAnchor(postId = "two", index = 1, offset = 27),
      resolveOverlayRefreshAnchor(
        previousPostIds = listOf("one", "two"),
        nextPostIds = listOf("new", "two"),
        anchor = OverlayScrollAnchor(postId = "two", index = 1, offset = 27),
      ),
    )
  }
}
