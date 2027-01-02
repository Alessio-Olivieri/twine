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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

  @Test
  fun overlayArticleAcceptsOnlyHttpUrlsWithHosts() {
    assertEquals(
      "https://example.com/articles/story?from=feed#comments",
      validatedOverlayArticleUrl("  https://example.com/articles/story?from=feed#comments  "),
    )
    assertEquals("http://example.com/story", validatedOverlayArticleUrl("http://example.com/story"))
    assertNull(validatedOverlayArticleUrl(null))
    assertNull(validatedOverlayArticleUrl(""))
    assertNull(validatedOverlayArticleUrl("twine://reader/story"))
    assertNull(validatedOverlayArticleUrl("javascript:alert(1)"))
    assertNull(validatedOverlayArticleUrl("https:///missing-host"))
    assertNull(validatedOverlayArticleUrl("https://example.com/has a space"))
  }

  @Test
  fun overlayArticleReturnsIdOnlyAfterOriginalUrlDispatch() {
    var dispatchedUrl: String? = null
    var dispatchedPostId: String? = null

    dispatchOverlayArticle(
      postId = "post-one",
      link = "https://example.com/articles/original",
      dispatch = { url, result -> dispatchedUrl = url.also { result(true) } },
      onDispatched = { dispatchedPostId = it },
    )

    assertEquals("post-one", dispatchedPostId)
    assertEquals("https://example.com/articles/original", dispatchedUrl)
  }

  @Test
  fun overlayArticleDoesNotReturnIdWhenDispatchFailsOrUrlIsMissing() {
    var dispatchedPostId: String? = null
    dispatchOverlayArticle(
      postId = "post-one",
      link = "https://example.com/articles/original",
      dispatch = { _, result -> result(false) },
      onDispatched = { dispatchedPostId = it },
    )
    assertNull(dispatchedPostId)

    var dispatchCalled = false
    dispatchOverlayArticle(
      postId = "post-one",
      link = null,
      dispatch = { _, result ->
        dispatchCalled = true
        result(true)
      },
      onDispatched = { dispatchedPostId = it },
    )
    assertFalse(dispatchCalled)
    assertNull(dispatchedPostId)
  }

  @Test
  fun overlayArticleSupportsBothHttpSchemes() {
    assertTrue(validatedOverlayArticleUrl("HTTP://example.com/story") != null)
    assertTrue(validatedOverlayArticleUrl("https://example.com/story") != null)
  }

  @Test
  fun externalArticleLaunchKeepsOnlyTheImmediateHostPause() {
    TwineOverlayLaunchGate.beginHostPause(nowMs = 1_000L)
    assertTrue(TwineOverlayLaunchGate.consumeHostPause(nowMs = 2_000L))
    assertFalse(TwineOverlayLaunchGate.consumeHostPause(nowMs = 2_001L))
  }

  @Test
  fun externalArticleLaunchDoesNotSuppressUnrelatedOrFailedPauses() {
    TwineOverlayLaunchGate.beginHostPause(nowMs = 1_000L)
    assertFalse(TwineOverlayLaunchGate.consumeHostPause(nowMs = 7_000L))

    TwineOverlayLaunchGate.beginHostPause(nowMs = 10_000L)
    TwineOverlayLaunchGate.cancelHostPause()
    assertFalse(TwineOverlayLaunchGate.consumeHostPause(nowMs = 10_001L))
  }
}
