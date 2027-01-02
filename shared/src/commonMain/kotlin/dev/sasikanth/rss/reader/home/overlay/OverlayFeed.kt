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

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sasikanth.rss.reader.core.model.local.ResolvedPost
import dev.sasikanth.rss.reader.core.model.local.ThemeVariant
import dev.sasikanth.rss.reader.data.repository.AppThemeMode
import dev.sasikanth.rss.reader.home.ui.PostItemActions
import dev.sasikanth.rss.reader.home.ui.PostListItem
import dev.sasikanth.rss.reader.home.ui.PostMetadataConfig
import dev.sasikanth.rss.reader.ui.AppTheme
import dev.sasikanth.rss.reader.ui.LocalAppFont
import dev.sasikanth.rss.reader.ui.LocalAppFontScale
import dev.sasikanth.rss.reader.ui.getOverriddenColorScheme
import dev.sasikanth.rss.reader.ui.systemDynamicColorScheme
import dev.sasikanth.rss.reader.utils.LocalAmoledSetting
import dev.sasikanth.rss.reader.utils.LocalBlockImage
import dev.sasikanth.rss.reader.utils.LocalHasPointer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import org.jetbrains.compose.resources.stringResource
import twine.shared.generated.resources.Res
import twine.shared.generated.resources.overlayLatestUnread
import twine.shared.generated.resources.overlayNoPosts
import twine.shared.generated.resources.overlaySnapshotFailed

@Composable
fun TwineOverlayFeed(
  state: OverlayFeedState,
  appearance: OverlayFeedAppearance,
  onPostClick: (ResolvedPost, Int) -> Unit,
  onScrollAnchorChange: (OverlayScrollAnchor) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isSystemDark = isSystemInDarkTheme()
  val useDarkTheme =
    appearance.themeVariant.isDark(
      when (appearance.appThemeMode) {
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
        AppThemeMode.Auto -> isSystemDark
      }
    )
  val systemDynamicColors =
    if (appearance.themeVariant == ThemeVariant.SystemDynamic) {
      systemDynamicColorScheme(useDarkTheme)
    } else {
      null
    }
  val overriddenColorScheme =
    systemDynamicColors ?: appearance.themeVariant.getOverriddenColorScheme(useDarkTheme)

  CompositionLocalProvider(
    LocalAppFont provides appearance.appFont,
    LocalAppFontScale provides appearance.appFontScaleFactor,
    LocalAmoledSetting provides appearance.useAmoled,
    LocalBlockImage provides true,
    LocalHasPointer provides false,
  ) {
    AppTheme(useDarkTheme = useDarkTheme, overriddenColorScheme = overriddenColorScheme) {
      OverlayFeedContent(
        state = state,
        onPostClick = onPostClick,
        onScrollAnchorChange = onScrollAnchorChange,
        modifier = modifier,
      )
    }
  }
}

@Composable
private fun OverlayFeedContent(
  state: OverlayFeedState,
  onPostClick: (ResolvedPost, Int) -> Unit,
  onScrollAnchorChange: (OverlayScrollAnchor) -> Unit,
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  val currentPosts = rememberUpdatedState(state.posts)
  val currentOnScrollAnchorChange = rememberUpdatedState(onScrollAnchorChange)
  var restoreInProgress by remember { mutableStateOf(true) }

  LaunchedEffect(state.revision, state.posts) {
    restoreInProgress = true
    val restore = resolveOverlayScrollRestore(state.posts, state.anchor)
    listState.scrollToItem(index = restore.index, scrollOffset = restore.offset.coerceAtLeast(0))
    restoreInProgress = false
  }

  LaunchedEffect(listState, currentPosts) {
    snapshotFlow {
        if (restoreInProgress) return@snapshotFlow null
        val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull()
        val post = firstVisible?.let { currentPosts.value.getOrNull(it.index.coerceAtLeast(0)) }
        overlayScrollAnchor(
          postId = post?.id,
          index = firstVisible?.index ?: 0,
          itemOffset = firstVisible?.offset ?: 0,
        )
      }
      .filterNotNull()
      .distinctUntilChanged()
      .collect(currentOnScrollAnchorChange.value)
  }

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .background(AppTheme.colorScheme.backdrop)
        .windowInsetsPadding(WindowInsets.safeDrawing)
  ) {
    Text(
      text = stringResource(Res.string.overlayLatestUnread),
      style = MaterialTheme.typography.titleLarge,
      fontWeight = FontWeight.Medium,
      color = AppTheme.colorScheme.onSurface,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
    )

    when {
      shouldShowOverlayLoading(state) -> {
        OverlayStatus(content = { CircularProgressIndicator(color = AppTheme.colorScheme.primary) })
      }
      state.error != null -> {
        OverlayStatus(text = stringResource(Res.string.overlaySnapshotFailed))
      }
      state.posts.isEmpty() -> {
        OverlayStatus(text = stringResource(Res.string.overlayNoPosts))
      }
      else -> {
        LazyColumn(modifier = Modifier.fillMaxSize(), state = listState) {
          itemsIndexed(items = state.posts, key = { _, post -> post.id }) { index, post ->
            PostListItem(
              item = post,
              actions = PostItemActions(onClick = { onPostClick(post, index) }),
              postMetadataConfig = PostMetadataConfig.DEFAULT.copy(showPostActions = false),
              contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
              blockImages = true,
              applyHorizontalSystemBarInsets = false,
              sharedElementScope = null,
              showAudioDownloadIndicator = false,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun OverlayStatus(text: String? = null, content: @Composable (() -> Unit)? = null) {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    if (text != null) {
      Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = AppTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(32.dp),
      )
    } else {
      content?.invoke()
    }
  }
}
