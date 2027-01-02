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
package dev.sasikanth.rss.reader.home.overlay

import dev.sasikanth.rss.reader.core.model.local.ResolvedPost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class OverlayFeedStateTest {

  @Test
  fun successfulSnapshotReplacesContentWithoutChangingAnchor() {
    val anchor = OverlayScrollAnchor(postId = "two", index = 1, offset = 18)
    val state = OverlayFeedState.success(listOf(post("one"), post("two")), anchor)

    assertEquals(anchor, state.anchor)
    assertEquals(listOf("one", "two"), state.posts.map(ResolvedPost::id))
    assertFalse(state.isLoading)
    assertNull(state.error)
  }

  @Test
  fun failureSnapshotIsAnExplicitLocalDataError() {
    val state =
      OverlayFeedState.failure(OverlayFeedError.DatabaseUnavailable, OverlayScrollAnchor(null))

    assertEquals(OverlayFeedError.DatabaseUnavailable, state.error)
    assertFalse(state.isLoading)
  }

  @Test
  fun matchingAnchorRestoresExactItemAndOffset() {
    val posts = listOf(post("one"), post("two"), post("three"))

    assertEquals(
      OverlayScrollRestore(index = 1, offset = 27),
      resolveOverlayScrollRestore(posts, OverlayScrollAnchor("two", 1, 27)),
    )
    assertEquals(
      OverlayScrollRestore(index = 1, offset = 0),
      resolveOverlayScrollRestore(posts, OverlayScrollAnchor("two", 1, -27)),
    )
  }

  @Test
  fun missingAnchorClampsToNextValidItemWithoutReusingStaleOffset() {
    val posts = listOf(post("two"), post("three"))

    assertEquals(
      OverlayScrollRestore(index = 0, offset = 0),
      resolveOverlayScrollRestore(posts, OverlayScrollAnchor("one", 0, 27)),
    )
    assertEquals(
      OverlayScrollRestore(index = 1, offset = 0),
      resolveOverlayScrollRestore(posts, OverlayScrollAnchor("four", 3, 27)),
    )
  }

  @Test
  fun lazyListOffsetIsStoredAsNonNegativeDistanceFromItemTop() {
    assertEquals(
      OverlayScrollAnchor(postId = "two", index = 1, offset = 27),
      overlayScrollAnchor(postId = "two", index = 1, itemOffset = -27),
    )
    assertEquals(
      OverlayScrollAnchor(postId = "two", index = 1, offset = 0),
      overlayScrollAnchor(postId = "two", index = 1, itemOffset = 14),
    )
  }

  @Test
  fun refreshKeepsPopulatedContentInsteadOfShowingLoadingStatus() {
    val populatedRefresh =
      OverlayFeedState.success(listOf(post("one")), OverlayScrollAnchor(null))
        .copy(isLoading = true)
    val emptyRefresh = OverlayFeedState.loading()

    assertFalse(shouldShowOverlayLoading(populatedRefresh))
    assertTrue(shouldShowOverlayLoading(emptyRefresh))
  }
}

private fun post(id: String) =
  ResolvedPost(
    id = id,
    sourceId = "feed",
    title = id,
    description = "",
    imageUrl = null,
    audioUrl = null,
    date = Instant.DISTANT_PAST,
    createdAt = Instant.DISTANT_PAST,
    link = "https://example.com/$id",
    commentsLink = null,
    flags = emptySet(),
    feedName = "Feed",
    feedIcon = "",
    feedHomepageLink = "",
    alwaysFetchFullArticle = false,
    showFeedFavIcon = false,
  )
