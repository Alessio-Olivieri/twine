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

import androidx.compose.runtime.Immutable
import dev.sasikanth.rss.reader.core.model.local.ResolvedPost
import dev.sasikanth.rss.reader.core.model.local.ThemeVariant
import dev.sasikanth.rss.reader.data.repository.AppFont
import dev.sasikanth.rss.reader.data.repository.AppThemeMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@Immutable
data class OverlayFeedAppearance(
  val appThemeMode: AppThemeMode = AppThemeMode.Auto,
  val useAmoled: Boolean = false,
  val themeVariant: ThemeVariant = ThemeVariant.Dynamic,
  val appFont: AppFont = AppFont.Outfit,
  val appFontScaleFactor: Float = 1f,
)

@Immutable
data class OverlayScrollAnchor(val postId: String?, val index: Int = 0, val offset: Int = 0)

@Immutable data class OverlayScrollRestore(val index: Int, val offset: Int)

@Immutable
data class OverlayFeedState(
  val posts: ImmutableList<ResolvedPost> = persistentListOf(),
  val isLoading: Boolean = true,
  val error: OverlayFeedError? = null,
  val anchor: OverlayScrollAnchor = OverlayScrollAnchor(null),
  val revision: Long = 0,
) {
  companion object {
    fun loading(anchor: OverlayScrollAnchor = OverlayScrollAnchor(null)): OverlayFeedState =
      OverlayFeedState(isLoading = true, anchor = anchor)

    fun success(posts: List<ResolvedPost>, anchor: OverlayScrollAnchor): OverlayFeedState =
      OverlayFeedState(posts = posts.toImmutableList(), isLoading = false, anchor = anchor)

    fun failure(error: OverlayFeedError, anchor: OverlayScrollAnchor): OverlayFeedState =
      OverlayFeedState(isLoading = false, error = error, anchor = anchor)
  }
}

enum class OverlayFeedError {
  DatabaseUnavailable
}

internal fun shouldShowOverlayLoading(state: OverlayFeedState): Boolean =
  state.isLoading && state.posts.isEmpty()

fun resolveOverlayScrollRestore(
  posts: List<ResolvedPost>,
  anchor: OverlayScrollAnchor,
): OverlayScrollRestore {
  if (posts.isEmpty()) return OverlayScrollRestore(index = 0, offset = 0)
  val matchingIndex = anchor.postId?.let { id -> posts.indexOfFirst { it.id == id } } ?: -1
  return if (matchingIndex >= 0) {
    OverlayScrollRestore(index = matchingIndex, offset = anchor.offset.coerceAtLeast(0))
  } else {
    OverlayScrollRestore(index = anchor.index.coerceIn(0, posts.lastIndex), offset = 0)
  }
}

internal fun overlayScrollAnchor(
  postId: String?,
  index: Int,
  itemOffset: Int,
): OverlayScrollAnchor =
  OverlayScrollAnchor(postId = postId, index = index, offset = (-itemOffset).coerceAtLeast(0))
