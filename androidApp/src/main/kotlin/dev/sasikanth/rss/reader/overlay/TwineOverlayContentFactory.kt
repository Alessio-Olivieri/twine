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

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import dev.sasikanth.rss.reader.ReaderApplication
import dev.sasikanth.rss.reader.core.model.local.ResolvedPost
import dev.sasikanth.rss.reader.home.overlay.OverlayFeedAppearance
import dev.sasikanth.rss.reader.home.overlay.OverlayFeedError
import dev.sasikanth.rss.reader.home.overlay.OverlayFeedState
import dev.sasikanth.rss.reader.home.overlay.OverlayScrollAnchor
import dev.sasikanth.rss.reader.home.overlay.TwineOverlayFeed
import dev.sasikanth.rss.reader.overlay.engine.OverlayContentDisposer
import dev.sasikanth.rss.reader.overlay.engine.OverlayContentFactory
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TwineOverlayContentFactory : OverlayContentFactory, OverlayContentDisposer {

  private var session: TwineOverlayContentSession? = null

  override fun create(context: Context): View {
    check(session == null)
    val newSession = TwineOverlayContentSession(context)
    session = newSession
    try {
      newSession.start()
      return newSession.view
    } catch (exception: RuntimeException) {
      newSession.dispose(newSession.view)
      session = null
      throw exception
    }
  }

  override fun dispose(view: View) {
    session?.dispose(view)
    session = null
  }
}

private class TwineOverlayContentSession(private val context: Context) {

  private val application = context.applicationContext as ReaderApplication
  private val component = application.appComponent
  private val controller = TwineOverlayContentController(context)
  private var host: TwineOverlayContentHost? = null

  val view = FrameLayout(context)

  fun start() {
    controller.loadInitialSnapshot()
    prewarmHost()
  }

  fun dispose(view: View) {
    disposeHost()
    controller.dispose()
    check(view === this.view)
  }

  private fun prewarmHost() {
    check(host == null)
    val newHost = TwineOverlayContentHost(context, component.imageLoader, controller)
    host = newHost
    view.addView(
      newHost.view,
      FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT,
      ),
    )
  }

  private fun disposeHost() {
    host?.let {
      it.dispose()
      view.removeView(it.view)
    }
    host = null
  }
}

private class TwineOverlayContentHost(
  context: Context,
  imageLoader: ImageLoader,
  controller: TwineOverlayContentController,
) {

  private val lifecycleOwner = OverlayLifecycleOwner()
  val view = OverlayLifecycleContentView(context, lifecycleOwner)

  init {
    lifecycleOwner.start()
    view.composeView.apply {
      setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
      setContent {
        setSingletonImageLoaderFactory { imageLoader }
        val state by controller.state.collectAsState()
        val appearance by controller.appearance.collectAsState()
        TwineOverlayFeed(
          state = state,
          appearance = appearance,
          onPostClick = controller::openPost,
          onScrollAnchorChange = controller::updateScrollAnchor,
        )
      }
    }
  }

  fun dispose() {
    lifecycleOwner.save()
    lifecycleOwner.stop()
    view.clearLifecycleOwner()
  }
}

private class OverlayLifecycleContentView(
  context: Context,
  private val owner: OverlayLifecycleOwner,
) : FrameLayout(context) {

  val composeView =
    ComposeView(context).also {
      addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

  override fun onAttachedToWindow() {
    lifecycleTargets().forEach {
      it.setLifecycleOwner(owner)
      it.setSavedStateRegistryOwner(owner)
    }
    super.onAttachedToWindow()
  }

  fun clearLifecycleOwner() {
    lifecycleTargets().forEach {
      it.setLifecycleOwner(null)
      it.setSavedStateRegistryOwner(null)
    }
  }

  private fun lifecycleTargets(): List<View> =
    generateSequence<View>(this) { (it.parent as? View) }.toList() + composeView
}

private fun View.setLifecycleOwner(owner: LifecycleOwner?) {
  val viewTreeLifecycleOwner = Class.forName("androidx.lifecycle.ViewTreeLifecycleOwner")
  viewTreeLifecycleOwner
    .getMethod("set", View::class.java, LifecycleOwner::class.java)
    .invoke(null, this, owner)
}

private fun View.setSavedStateRegistryOwner(owner: SavedStateRegistryOwner?) {
  val viewTreeSavedStateRegistryOwner =
    Class.forName("androidx.savedstate.ViewTreeSavedStateRegistryOwner")
  viewTreeSavedStateRegistryOwner
    .getMethod("set", View::class.java, SavedStateRegistryOwner::class.java)
    .invoke(null, this, owner)
}

private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
  private val registry = LifecycleRegistry(this)
  private val savedStateController = SavedStateRegistryController.create(this)

  override val lifecycle: Lifecycle
    get() = registry

  override val savedStateRegistry: SavedStateRegistry
    get() = savedStateController.savedStateRegistry

  init {
    savedStateController.performAttach()
    savedStateController.performRestore(Bundle.EMPTY)
  }

  fun start() {
    registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
    registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
  }

  fun stop() {
    registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
    registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
  }

  fun save() {
    savedStateController.performSave(Bundle())
  }
}

internal class TwineOverlayContentController(private val context: Context) {

  private val application = context.applicationContext as ReaderApplication
  private val component = application.appComponent
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var snapshotJob: Job? = null

  private val _state = MutableStateFlow(OverlayFeedState())
  val state: StateFlow<OverlayFeedState> = _state.asStateFlow()

  private val _appearance = MutableStateFlow(OverlayFeedAppearance())
  val appearance: StateFlow<OverlayFeedAppearance> = _appearance.asStateFlow()

  fun loadInitialSnapshot() {
    loadSnapshot()
  }

  fun refresh() {
    loadSnapshot()
  }

  fun updateScrollAnchor(anchor: OverlayScrollAnchor) {
    if (anchor.postId == null && state.value.posts.isNotEmpty()) return
    _state.update { it.copy(anchor = anchor) }
  }

  fun openPost(post: ResolvedPost) {
    scope.launch {
      val currentPost = component.rssRepository.resolvedPostById(post.id)
      if (currentPost == null) {
        loadSnapshot()
        return@launch
      }

      dispatchOverlayArticle(
        postId = currentPost.id,
        link = currentPost.link,
        dispatch = { url, result ->
          TwineOverlayLaunchGate.beginHostPause()
          launchOverlayArticleInDefaultBrowser(context, url) { dispatched ->
            if (!dispatched) {
              TwineOverlayLaunchGate.cancelHostPause()
            }
            result(dispatched)
          }
        },
        onDispatched = { id ->
          scope.launch { component.rssRepository.updatePostReadStatus(read = true, id = id) }
        },
      )
    }
  }

  fun dispose() {
    scope.cancel()
  }

  private fun loadSnapshot() {
    snapshotJob?.cancel()
    snapshotJob =
      scope.launch {
        _state.update { it.copy(isLoading = true, error = null) }
        try {
          val posts = async {
            component.widgetDataRepository.overlayUnreadPostsBlocking(MAXIMUM_POSTS)
          }
          val appearance =
            combine(
                component.settingsRepository.appThemeMode,
                component.settingsRepository.useAmoled,
                component.settingsRepository.themeVariant,
                component.settingsRepository.appFontStyle,
                component.settingsRepository.appFontScaleFactor,
                ::OverlayFeedAppearance,
              )
              .first()

          _appearance.value = appearance
          val newPosts = posts.await()
          _state.update {
            val refreshedAnchor =
              resolveOverlayRefreshAnchor(
                previousPostIds = it.posts.map(ResolvedPost::id),
                nextPostIds = newPosts.map(ResolvedPost::id),
                anchor = it.anchor,
              )
            OverlayFeedState.success(newPosts, refreshedAnchor).copy(revision = it.revision + 1)
          }
        } catch (exception: Exception) {
          if (exception is CancellationException) throw exception
          _state.update {
            if (it.posts.isEmpty()) {
              OverlayFeedState.failure(OverlayFeedError.DatabaseUnavailable, it.anchor)
            } else {
              it.copy(isLoading = false)
            }
          }
        }
      }
  }

  companion object {
    internal const val MAXIMUM_POSTS = 20
  }
}

internal fun resolveOverlayRefreshAnchor(
  previousPostIds: List<String>,
  nextPostIds: List<String>,
  anchor: OverlayScrollAnchor,
): OverlayScrollAnchor {
  if (nextPostIds.isEmpty()) return OverlayScrollAnchor(postId = null)

  anchor.postId?.let { anchorId ->
    val survivingIndex = nextPostIds.indexOf(anchorId)
    if (survivingIndex >= 0) {
      return anchor.copy(index = survivingIndex)
    }

    val previousIndex = previousPostIds.indexOf(anchorId)
    if (previousIndex >= 0) {
      for (candidateIndex in (previousIndex + 1) until previousPostIds.size) {
        val successorId = previousPostIds[candidateIndex]
        val nextIndex = nextPostIds.indexOf(successorId)
        if (nextIndex >= 0) {
          return OverlayScrollAnchor(postId = successorId, index = nextIndex)
        }
      }
    }
  }

  val clampedIndex = anchor.index.coerceIn(0, nextPostIds.lastIndex)
  return OverlayScrollAnchor(postId = nextPostIds[clampedIndex], index = clampedIndex)
}

internal fun dispatchOverlayArticle(
  postId: String,
  link: String?,
  dispatch: (String, (Boolean) -> Unit) -> Unit,
  onDispatched: (String) -> Unit,
) {
  val url = validatedOverlayArticleUrl(link) ?: return
  dispatch(url) { dispatched ->
    if (dispatched) {
      onDispatched(postId)
    }
  }
}

internal fun validatedOverlayArticleUrl(link: String?): String? {
  val candidate = link?.trim().orEmpty()
  val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
  if (
    uri.scheme?.lowercase() !in setOf("http", "https") ||
      uri.host.isNullOrBlank() ||
      uri.rawAuthority.isNullOrBlank()
  ) {
    return null
  }
  return candidate
}

internal fun launchOverlayArticleInDefaultBrowser(
  context: Context,
  url: String,
  onDispatched: (Boolean) -> Unit,
) {
  val packageManager = context.packageManager
  if (!Settings.canDrawOverlays(context)) {
    onDispatched(false)
    return
  }
  val browserProbe =
    Intent(Intent.ACTION_VIEW, BROWSER_PROBE_URL.toUri())
      .addCategory(Intent.CATEGORY_DEFAULT)
      .addCategory(Intent.CATEGORY_BROWSABLE)
  try {
    val resolvedBrowser =
      packageManager.resolveActivity(browserProbe, PackageManager.MATCH_DEFAULT_ONLY)
    if (
      resolvedBrowser?.activityInfo == null ||
        resolvedBrowser.activityInfo.packageName == context.packageName
    ) {
      onDispatched(false)
      return
    }
    val launchIntent =
      Intent(Intent.ACTION_VIEW, url.toUri()).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (resolvedBrowser.activityInfo.packageName != "android") {
          component =
            ComponentName(
              resolvedBrowser.activityInfo.packageName,
              resolvedBrowser.activityInfo.name,
            )
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val backgroundStartMode =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
          ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
        } else {
          ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        }
      val creatorOptions =
        ActivityOptions.makeBasic()
          .setPendingIntentCreatorBackgroundActivityStartMode(backgroundStartMode)
          .toBundle()
      val senderOptions =
        ActivityOptions.makeBasic()
          .setPendingIntentBackgroundActivityStartMode(backgroundStartMode)
          .apply { setPendingIntentBackgroundActivityLaunchAllowed(true) }
          .toBundle()
      PendingIntent.getActivity(
          context,
          url.hashCode(),
          launchIntent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          creatorOptions,
        )
        .send(
          context,
          0,
          null,
          { _, _, resultCode, _, _ -> onDispatched(resultCode == 0) },
          null,
          null,
          senderOptions,
        )
    } else {
      context.startActivity(launchIntent)
      onDispatched(true)
    }
  } catch (_: ActivityNotFoundException) {
    onDispatched(false)
  } catch (_: PendingIntent.CanceledException) {
    onDispatched(false)
  } catch (_: SecurityException) {
    onDispatched(false)
  }
}

internal object TwineOverlayReaderReturnBridge {
  private val listeners = mutableSetOf<() -> Unit>()

  fun register(listener: () -> Unit): () -> Unit {
    listeners += listener
    return { listeners -= listener }
  }

  fun notifyReaderClosed() {
    listeners.toList().forEach { it() }
  }
}

private const val BROWSER_PROBE_URL = "https://example.invalid/"
