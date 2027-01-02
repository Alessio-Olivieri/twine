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
 *
 */
package dev.sasikanth.rss.reader.overlay

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import dev.sasikanth.rss.reader.overlay.engine.OverlayWindow

class TwineOverlayService : Service() {

  private val mainHandler = Handler(Looper.getMainLooper())
  private val binders = mutableMapOf<Int, TwineOverlayBinder>()

  override fun onBind(intent: Intent): IBinder? {
    val callerUid = intent.data?.port ?: return null
    val identity = OverlayBindIdentity.from(intent.data, callerUid) ?: return null
    val callingPackages = packageManager.getPackagesForUid(callerUid)?.toList().orEmpty()
    if (identity.hostPackage !in callingPackages || intent.action != OVERLAY_ACTION) return null

    return binders
      .getOrPut(callerUid) {
        TwineOverlayBinder(
          service = this,
          handler = mainHandler,
          callerUid = callerUid,
          serverVersion = identity.serverVersion,
          clientVersion = identity.clientVersion,
        )
      }
      .also { it.verifyVersions(identity) }
  }

  override fun onUnbind(intent: Intent): Boolean {
    val callerUid = intent.data?.port ?: return false
    mainHandler.post { binders.remove(callerUid)?.destroy() }
    return false
  }

  override fun onDestroy() {
    mainHandler.post {
      binders.values.forEach(TwineOverlayBinder::destroy)
      binders.clear()
    }
    super.onDestroy()
  }

  internal fun removeBinder(callerUid: Int, binder: TwineOverlayBinder) {
    mainHandler.post { if (binders[callerUid] === binder) binders.remove(callerUid) }
  }

  companion object {
    internal const val EXTRA_FROM_OVERLAY = "twine.from_overlay"
    private const val OVERLAY_ACTION = "com.android.launcher3.WINDOW_OVERLAY"
  }
}

internal data class OverlayBindIdentity(
  val callerUid: Int,
  val hostPackage: String,
  val serverVersion: Int,
  val clientVersion: Int,
) {
  companion object {
    fun from(data: Uri?, callerUid: Int): OverlayBindIdentity? =
      fromValues(
        scheme = data?.scheme,
        uriPort = data?.port ?: -1,
        callerUid = callerUid,
        hostPackage = data?.host,
        serverVersion = data?.getQueryParameter("v"),
        clientVersion = data?.getQueryParameter("cv"),
      )

    fun fromValues(
      scheme: String?,
      uriPort: Int,
      callerUid: Int,
      hostPackage: String?,
      serverVersion: String?,
      clientVersion: String?,
    ): OverlayBindIdentity? {
      val parsedServerVersion = serverVersion?.toIntOrNull() ?: return null
      val parsedClientVersion = clientVersion?.toIntOrNull() ?: return null
      if (
        scheme != "app" ||
          uriPort != callerUid ||
          hostPackage.isNullOrBlank() ||
          parsedServerVersion !in 3..7 ||
          parsedClientVersion <= 0
      ) {
        return null
      }
      return OverlayBindIdentity(callerUid, hostPackage, parsedServerVersion, parsedClientVersion)
    }
  }
}

internal class TwineOverlayBinder(
  private val service: TwineOverlayService,
  private val handler: Handler,
  private val callerUid: Int,
  private var serverVersion: Int,
  private var clientVersion: Int,
) : ILauncherOverlay.Stub() {

  private var window: OverlayWindow? = null
  private var destroyed = false

  override fun startScroll() {
    checkCaller()
    val timestampMs = SystemClock.uptimeMillis()
    postMain { window?.beginHostInteraction(timestampMs) }
  }

  override fun onScroll(progress: Float) {
    checkCaller()
    val timestampMs = SystemClock.uptimeMillis()
    postMain { window?.applyHostProgress(progress, timestampMs) }
  }

  override fun endScroll() {
    checkCaller()
    val timestampMs = SystemClock.uptimeMillis()
    postMain { window?.endHostInteraction(timestampMs) }
  }

  override fun windowAttached(
    layoutParams: WindowManager.LayoutParams,
    callback: ILauncherOverlayCallback,
    options: Int,
  ) {
    checkCaller()
    postAttach(layoutParams, callback)
  }

  override fun windowDetached(isChangingConfigurations: Boolean) {
    checkCaller()
    postMain(::destroyWindow)
  }

  override fun closeOverlay(options: Int) {
    checkCaller()
    postMain { window?.close(animated = options and ANIMATE_FLAG != 0) }
  }

  override fun onPause() {
    checkCaller()
    if (!TwineOverlayLaunchGate.consumeHostPause()) {
      postMain { window?.close(animated = false) }
    }
  }

  override fun onResume() {
    checkCaller()
  }

  override fun openOverlay(options: Int) {
    checkCaller()
    postMain { window?.open() }
  }

  override fun requestVoiceDetection(start: Boolean) {
    checkCaller()
  }

  override fun getVoiceSearchLanguage(): String? {
    checkCaller()
    return null
  }

  override fun isVoiceDetectionRunning(): Boolean {
    checkCaller()
    return false
  }

  override fun hasOverlayContent(): Boolean {
    checkCaller()
    return true
  }

  override fun windowAttached2(bundle: Bundle?, callback: ILauncherOverlayCallback?) {
    checkCaller()
    val layoutParams =
      if (bundle == null) {
        null
      } else {
        @Suppress("DEPRECATION")
        bundle.getParcelable("layout_params") as? WindowManager.LayoutParams
      }
    if (layoutParams == null || callback == null) return
    postAttach(layoutParams, callback)
  }

  override fun unusedMethod() {
    checkCaller()
  }

  override fun setActivityState(flags: Int) {
    checkCaller()
    if (flags and ACTIVITY_STARTED_OR_RESUMED == 0) {
      if (!TwineOverlayLaunchGate.consumeHostPause()) {
        postMain { window?.close(animated = false) }
      }
    }
  }

  override fun startSearch(data: ByteArray?, bundle: Bundle?): Boolean {
    checkCaller()
    return false
  }

  fun verifyVersions(identity: OverlayBindIdentity) {
    if (identity.serverVersion != serverVersion || identity.clientVersion != clientVersion) {
      serverVersion = identity.serverVersion
      clientVersion = identity.clientVersion
      postMain(::destroyWindow)
    }
  }

  fun destroy() {
    if (destroyed) return
    destroyed = true
    val cleanup = {
      destroyWindow()
      service.removeBinder(callerUid, this)
    }
    if (Looper.myLooper() == Looper.getMainLooper()) cleanup() else handler.post(cleanup)
  }

  private fun postAttach(
    layoutParams: WindowManager.LayoutParams,
    callback: ILauncherOverlayCallback,
  ) {
    if (layoutParams.token == null) return
    postMain {
      destroyWindow()
      try {
        val contentFactory = TwineOverlayContentFactory()
        window =
          OverlayWindow(
              context = service,
              hostLayoutParams = layoutParams,
              callback = callback,
              serviceComponent = ComponentName(service, TwineOverlayService::class.java),
              contentFactory = contentFactory,
            )
            .also(OverlayWindow::attach)
      } catch (exception: RemoteException) {
        Log.w(TAG, "Launcher died while attaching overlay window", exception)
      } catch (exception: RuntimeException) {
        Log.e(TAG, "Unable to attach overlay window", exception)
      }
    }
  }

  private fun destroyWindow() {
    window?.let {
      window = null
      it.detach()
    }
  }

  private fun postMain(block: () -> Unit) {
    if (destroyed) return
    if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
  }

  private fun checkCaller() {
    if (Binder.getCallingUid() != callerUid) {
      throw SecurityException("Overlay caller does not match the bound UID")
    }
  }

  companion object {
    private const val TAG = "TwineOverlay"
    private const val ANIMATE_FLAG = 1
    private const val ACTIVITY_STARTED_OR_RESUMED = 3
  }
}

internal object TwineOverlayLaunchGate {
  private var expectedAtMs: Long? = null

  @Synchronized
  fun beginHostPause(nowMs: Long = SystemClock.uptimeMillis()) {
    expectedAtMs = nowMs
  }

  @Synchronized
  fun cancelHostPause() {
    expectedAtMs = null
  }

  @Synchronized
  fun consumeHostPause(nowMs: Long = SystemClock.uptimeMillis()): Boolean {
    val expectedAtMs = expectedAtMs
    this.expectedAtMs = null
    return expectedAtMs != null && nowMs - expectedAtMs in 0..HOST_PAUSE_WINDOW_MS
  }

  private const val HOST_PAUSE_WINDOW_MS = 5_000L
}
