# Lawnchair overlay prototype

## Current phase

**Phase 2 is proven on one physical device.** A standalone, debug-only colored panel follows the
Lawnchair 16 gesture in both directions without a white, blank or opaque strip, and settles with
velocity-aware native-style momentum. RSS and the article list are still intentionally absent.

This is not a compatibility claim for other devices, Android builds or launchers.

## Tested environment

- Pixel 8 Pro (`husky`), serial `39131FDJG0042W`, authorized over USB.
- Android/GrapheneOS 17, API 37, build
  `google/husky/husky:17/CP4A.261205.008.B2/2026122600:user/release-keys`.
- `1008x2244`; active display mode `120.00 Hz`.
- Lawnchair `app.lawnchair`, `16.Beta 1` / version code `1600020100`.
- Neo Feed `com.saulhdev.neofeed`, `2.0.0` / version code `2002`.
- Provider used for final tests:
  `dev.sasikanth.rss.reader.overlay/.TwineOverlayService`, application ID
  `dev.sasikanth.rss.reader.overlay`, API version metadata `7`.

## White-background diagnosis

Neo Feed 2.0 source and the controlled Twine test localize the likely paint owner:

- Neo Feed `OverlayView.onCreate` assigns the themed overlay color at configurable alpha to the
  stationary dialog `Window`.
- It independently calls `setPanelBackgroundEnabled(false)`, which makes `overlay_root`
  transparent.
- The root can therefore be transparent while the full stationary window remains translucent or
  opaque behind it.
- The controlled provider uses `PixelFormat.TRANSLUCENT`, transparent window/decor/root surfaces,
  no dim-behind, and one opaque moving child. At held partial progress, the uncovered region shows
  the actual live Lawnchair wallpaper/icons with no white or blank gap.

This source diagnosis was compared with the installed Neo Feed version, but the installed Neo Feed
APK was not rebuilt for an A/B test. Its exact source commit is not established.

Source references inspected:

- Neo Feed commit `f84dfaa1fae7f9f864102920697048a38717e717`: `OverlayView.kt`,
  `OverlayService.kt`, `ConfigurationOverlayController.kt`, and the GSA controller package.
- Lawnchair commit `a64f523f710d30f27eeb41d3fbc9bde0aed58879`: `FeedBridge.kt`,
  `LauncherClient.java`, AIDL, `OverlayCallbackImpl.kt`, `OverlayEdgeEffect.java`, and Workspace.

## Implementation

- Standalone module: `overlayPrototype`.
- Exported `com.android.launcher3.WINDOW_OVERLAY` service with AIDL API 7.
- Binder validates the URI UID/package relationship and checks the real UID on every AIDL call.
- Uses the launcher-supplied application window token; rejects invalid/missing tokens.
- Direct main-thread host progress: `x = (p - 1) * W` for left-to-right; mirrored for RTL.
- Lawnchair owns touch capture before the panel is open and the provider owns release settling:
  the overlay contract has no velocity payload and Lawnchair's `onFlingVelocity` default is a
  no-op. The provider timestamps host progress samples, estimates the latest directional velocity,
  and uses the finger's speed when it starts settling.
- Settling matches Lawnchair `PagedView` thresholds: velocity wins above 500 dp/s; slow releases
  use the 40% significant-move threshold.
- Local touches use Android `VelocityTracker` capped by `ViewConfiguration`'s maximum fling
  velocity. Spring settlement is critically damped, starts at the exact release velocity and
  progress, clamps to `[0, 1]`, and avoids per-event tweening.
- A persistent, non-drawing input window becomes touchable on the first non-zero host progress
  sample, before `endScroll` arrives. During settling it spans the screen so a reverse finger does
  not wait for the visible area to expand or for a window flag to change. It returns to
  non-touchable immediately at a closed or fully-open endpoint.
- Host re-grabs are anchored to the panel's animated progress rather than restarting from zero.
- Full-open panel owns touch; horizontal close uses raw screen coordinates and velocity. Vertical
  movement remains available to child scrolling.
- Closed window is transparent, non-focusable and non-touchable; binder death and detach remove the
  window/listeners.
- Debug logs are rate-limited and contain only geometry/callback values.
- No draw-over-apps, accessibility, root, screenshot, RSS, network or polling permission is used.

## Physical results

- Held geometry on the Pixel:
  - `p=0.2579365`, width `1008`, translation `-748`.
  - `p=0.50595236`, translation `-498`.
  - `p=0.75396824`, translation `-248`.
- Reversal from roughly 75% to 25% updated immediately and reversibly.
- Cancellation at roughly 75% settled to fully open from the current position.
- A local close from full open reached `p=0.30555558` and released to `p=0`.
- A fast short opening drag released at `p≈0.278` with `+3.49 screens/s` and settled fully open.
- A slow `p≈0.308` opening drag released at `+0.278 screens/s` and settled fully closed.
- A fast reverse drag released at `p≈0.685` with `-4.34 screens/s` and settled fully closed.
- Re-grabbing a closing reversal during settlement switched from the spring at `p≈0.814` to the
  finger at `p≈0.747` and continued in the finger's direction; the first local progress did not
  jump to zero or to the original release position.
- A fresh opening swipe released at `p≈0.269`; without an artificial delay, the next reverse
  gesture entered the currently visible panel at `x=250 px` and became provider-owned on the
  first spring frame at `p≈0.872`. It then closed from `p≈0.728` with `-2.08 screens/s`.
- At every partial checkpoint the uncovered region showed the actual live home surface, not a
  stationary white layer.
- Light-mode and dark-mode/follow-system checks both retained the live uncovered region.
- After closing, swiping upward opened Lawnchair's app drawer, confirming no invisible touch
  blocker at zero.
- Package replacement can leave Lawnchair's in-memory feed bridge stale. Toggling **Show feed**
  off/on reconnects it; no source-code workaround or launcher replacement was used.

## Size and performance

- Final standalone APK: `overlayPrototype/build/outputs/apk/debug/overlayPrototype-debug.apk`
  (about 1.7 MiB), versus the main FOSS ARM64 debug APK (about 49 MiB).
- Attached standalone process after the final repeated-cycle run: about `141 MiB` PSS, `8` views
  and `2` ViewRootImpls (one rendering window plus one non-drawing, normally non-touchable input
  window). The earlier main-app-process prototype was about `164 MiB` PSS.
- Android 17 Pixel 8 Pro, 120 Hz, debug build:
  - Removing percent-label layout updates reduced the provider from `3/25` modern janky frames to
    `1/25`; median `7 ms`, P95 `15 ms`, P99 `30 ms`, zero missed vsync.
  - Final velocity run, five open/close cycles: Lawnchair `0/277` modern janky frames, zero
    missed vsync, median/P90/P95 `5 ms`, P99 `7 ms`.
  - Provider in the same run: `11/489` modern janky frames (`2.25%`), zero missed vsync,
    median `5 ms`, P90 `12 ms`, P95 `14 ms`, P99 `18 ms`.
  - Baseline ordinary home-page swipes recorded `0/763` modern janky frames.
- Final no-delay open→reverse run, five repetitions: Lawnchair `0/156` modern janky frames and
  provider `0/149`; both had zero missed vsync and provider median/P90/P95/P99
  `5/5/7/9 ms`.
- These measurements are prototype/debug samples, not optimized-release or cross-device
  compatibility results. Perfetto/FrameTimeline remains outstanding.

## Build and checks

```bash
ANDROID_HOME=/home/lexyo/Projects/twine/.android-sdk steam-run ./gradlew --no-daemon \
  spotlessApply \
  :overlayPrototype:testDebugUnitTest \
  :overlayPrototype:detekt \
  :overlayPrototype:assembleDebug
```

All of the above passed. Twelve unit tests cover 0/25/50/75/100% geometry, RTL mirroring, width
changes, native slow-threshold decisions, fast open and fast opposite-direction close, velocity
sampling, stale/reversed release velocity, re-grab anchoring and invalid values.

The final APK was installed with `adb install -r`; no app data was cleared.

## Rollback

In Lawnchair select Neo Feed/Google or disable the feed, then uninstall only the test provider:

```bash
adb uninstall dev.sasikanth.rss.reader.overlay
```

The test also enabled Lawnchair's hidden `pref_ignoreFeedWhitelist` flag so the untrusted debug
provider can appear. Disable that flag again in Lawnchair's debug menu. No launcher APK, GrapheneOS
component or app data clearing is required.

## Next test

Proceed to Phase 3: connect a stable snapshot of up to 20 cached unread Twine posts to the moving
panel, without sync/network work during gestures and without marking posts read. Reuse the widget's
unread query and validated article routing.

## Phase 3 integration

The Phase 2 source tree and debug binary were archived before the extraction:

- revision: `a661b17b785c2261a3fa2888850e89441027fda7`
- `overlay-phase2-baseline.tar.gz`: `868e3841178bdb1ef89e92c244f4ecca130eed9a536cbca0411573439f5d5b32`
- `overlay-phase2-baseline.apk`: `aabf8edff545185ed144fee78dc9104ff31e976906e1d0bf148ad1f07de087f9`
- `overlay-phase2-baseline.patch`: empty because `overlayPrototype` was an untracked Phase 2 module;
  the complete source/build copy is the authoritative binary archive

`overlayPrototype` is now the Android library `overlayEngine`. The library owns the proven
geometry, velocity/spring settlement, touch proxy, AIDL callbacks and transparent window contract;
the host supplies a content View. The standalone service was removed and the main Twine package now
exports `com.android.launcher3.WINDOW_OVERLAY`.

`androidApp` owns the service, binder identity and per-call UID checks, launcher-token window,
Compose lifecycle/saved-state owner, a session-scoped state controller and the existing deep-link
reader boundary. The controller takes one local `WidgetDataRepository` query for at most 20
chronological unread posts, re-queries on reader return, and never observes gesture progress.
Stale IDs are revalidated before starting `MainActivity`; list entries disappearing between
snapshots clamp to the next valid index.

The shared `home/overlay` adapter uses the existing `PostListItem`, source/time metadata, theme,
font, theme-variant and AMOLED locals. Overlay cards disable post actions and image requests so
composition cannot mutate read/bookmark state or initiate network image work. Reader actions remain
owned by the existing reader.

### Local verification

Passed:

```bash
ANDROID_HOME=/home/lexyo/Projects/twine/.android-sdk steam-run ./gradlew --no-daemon \
  :overlayEngine:testDebugUnitTest \
  :overlayEngine:detekt \
  :shared:jvmTest --tests dev.sasikanth.rss.reader.home.overlay.OverlayFeedStateTest \
  :androidApp:testFossDebugUnitTest \
  :androidApp:assembleFossDebug \
  detekt
```

The focused engine suite covers 13 geometry, invalid-value, velocity, anchoring, reversal and
gesture-direction cases. The shared suite covers snapshot success/error and exact/missing-anchor
restoration. The Android suite covers launcher UID/protocol identity. Spotless and global Detekt
passed. The unfiltered `:shared:jvmTest` run completed 586 tests with one unrelated failure in
`JvmAudioPlayerTest.playbackSpeedScalesOutputDurationViaAtempo` because the installed FFmpeg could
not parse the `"2.0000"` atempo value.

The FOSS ARM64 debug APK was produced at
`androidApp/build/outputs/apk/foss/debug/androidApp-foss-arm64-v8a-debug.apk`, SHA-256
`eca6823efc51e19acdb46133742b5af340734e9246ce07d5a966b0c710baf302`. Final replacement used:

```bash
adb install -r androidApp/build/outputs/apk/foss/debug/androidApp-foss-arm64-v8a-debug.apk
```

### Integrated device evidence

- Pixel 8 Pro (`husky`), serial `39131FDJG0042W`, authorized over USB.
- Android/GrapheneOS 17, build
  `google/husky/husky:17/CP4A.261205.008.B2/2026122600:user/release-keys`.
- `1008x2244`, 120.00 Hz; Lawnchair `16.Beta 1`, version code `1600020100`.
- Twine debug package replacement kept the original `firstInstallTime` from 2026-12-27 and the
  existing `rss_reader.db`, WAL and preferences. No data was cleared or copied into another
  database/process.
- Lawnchair discovered the integrated provider as `Twine(D)`. As with Phase 2, after package
  replacement the feed bridge needed one off/on toggle to reconnect.
- A full left-to-right drag followed exact geometry. For example, `p=0.48412728` produced
  `-519.9997 px` at width `1008 px`; the release settled to `p=1`.
- The composed panel rendered "Latest unread" and the valid cached-empty state ("No cached unread
  articles") on the tested database. The article tap and reader-return scenarios could therefore
  not be exercised on this device state.
- Ten slow open-close cycles were measured with `dumpsys gfxinfo framestats`:
  - provider: 2440 frames, 6 modern janky (`0.25%`), 50 legacy janky (`2.05%`),
    median/P90/P95/P99 `5/6/6/14 ms`, zero missed vsync
  - Lawnchair: 1714 frames, 0 modern janky, 17 legacy (`0.99%`), median/P90/P95/P99
    `5/5/6/8 ms`, zero missed vsync
- After the repeated cycles: integrated Twine process PSS `252183 KiB`, RSS `393428 KiB`,
  11 views and 2 `ViewRootImpl`s. This is a debug/main-process measurement and is not
  apples-to-apples with the 1.7 MiB Phase 2 standalone process sample (141 MiB PSS, 8 views,
  2 roots), but confirms the expected Compose/main-app memory increase.
- Closing the provider left vertical swipes live: an upward swipe opened Lawnchair's app drawer.
- Service lifecycle was exercised through Lawnchair process restart/reconnect and provider package
  replacement. Binder death is handled by window removal.

### Remaining limitations

The test database had no unread posts, so article tap validation, read/bookmark synchronization and
anchor restoration after a real reader round trip remain unobserved on device; their local snapshot
and anchor logic are covered by tests. Perfetto/FrameTimeline, offline refresh with a known cached
post, 10 fast cycles, diagonal/rapid reversal capture, dark-mode capture and process-death recovery
after a populated feed were not measured in this run. Frame and memory values are debug-build
samples, not optimized-release or cross-device claims.

## Phase 3 second pass (audit fixes)

Implemented the audit corrections in-place:

- Overlay scroll anchors store a non-negative distance from the visible item's top. Collection
  converts the lazy-list's negative item offset with `(-offset).coerceAtLeast(0)`, and restoration
  supplies that non-negative offset directly to `scrollToItem`.
- Refresh updates retain populated content and the anchor. The loading indicator renders only for
  an empty initial snapshot; an existing list remains composed and scroll-stable during re-query.
- Shared `App` has an assisted `finishOverlayReader: () -> Boolean` callback. Android handles it only
  for an activity actually launched from the overlay and notifies the refresh bridge after
  `finish()` has made `MainActivity` finishing. Existing widget routes have no overlay extra and
  preserve `navigator.goBack()`; other platforms return false.
- Reader Back and Close use that callback only for `FromScreen.UnreadWidget`.
- `overlayEngine` now emits content visibility transitions: hidden at initial/settled zero and on
  detach, visible on the first nonzero progress. The Twine controller, 20-post local snapshot and
  anchor remain alive for the window session, while the Compose View/lifecycle/saved-state owner is
  created on opening and removed/disposed at zero.

Focused verification passed:

```bash
ANDROID_HOME=/home/lexyo/Projects/twine/.android-sdk steam-run ./gradlew --no-daemon \
  spotlessApply \
  :overlayEngine:testDebugUnitTest \
  :overlayEngine:detekt \
  :shared:jvmTest \
    --tests dev.sasikanth.rss.reader.home.overlay.OverlayFeedStateTest \
    --tests dev.sasikanth.rss.reader.app.OverlayReaderExitTest \
  :androidApp:testFossDebugUnitTest \
  :androidApp:assembleFossDebug \
  :desktopApp:compileKotlinJvm \
  detekt
```

Tests cover anchor conversion/restoration, stable populated refresh, overlay-reader versus widget
fallback, invalid/zero/nonzero visibility transitions and two repeated content create/dispose
cycles.

### Second-pass device evidence

Installed the replacement without clearing data:

```bash
adb install -r androidApp/build/outputs/apk/foss/debug/androidApp-foss-arm64-v8a-debug.apk
```

Final ARM64 debug APK SHA-256:
`4f60b68f011bd806b4afd69a6097a0cc1a547ff3a5b06a4a01c151786addba17`. The original install time
remained 2026-12-27 and no database/preferences were removed.

Ten complete slow open-close cycles, ending hidden, produced:

- Lawnchair: 1903 frames, 2 modern janky (`0.11%`), median/P90/P95/P99 `5/6/7/9 ms`, zero missed
  vsync.
- Twine provider: 2378 frames, 27 modern janky (`1.14%`), median/P90/P95/P99 `5/5/6/18 ms`,
  10 missed vsync.
- Hidden after the run: `245260 KiB` PSS, `391848 KiB` RSS, 8 views, 2 ViewRootImpls.

Against the prior `252183 KiB` PSS / 11-view sample, hidden PSS decreased by `6923 KiB` (about
2.7%) and retained Android views dropped by 3. The remaining two roots are the transparent panel
and touch-proxy windows required by the unchanged engine contract.

The repeated lazy Compose lifecycle has a measured timing cost: provider missed-vsync count and
jank increased versus the previous always-retained sample (`0.25%` janky, zero misses). Geometry,
velocity settlement, rapid open/close (three repeated rapid cycles), and exact hidden release still
functioned without an opaque strip or invisible closed blocker. This tradeoff should be reassessed
if 120 Hz misses are not acceptable.

One initial rapid automation attempt hit an input-dispatch timeout because the provider had no
focused window and the service process was killed; the ANR stack was idle rather than blocked in
Twine code. After reconnect, three timed rapid open/close cycles and the stable ten-cycle run both
completed. Focus/interruption behavior remains a physical-device risk until repeated cold/process
recreation runs are collected.

### Second-pass untested limitations

The device still had no cached unread posts. Article taps, direct Reader finish versus Twine Home,
read/bookmark changes, populated-list anchor restoration and populated reader-return refresh remain
code-reviewed and locally tested but physically untested. Dark mode, offline populated loading and
Perfetto/FrameTimeline remain unmeasured.

## Phase 3 third pass (gesture-path review fix)

Code review identified that delayed disposal still allowed the first interaction after its deadline
to create a Compose host synchronously. The delayed-retention state and timer were removed. The
Compose host is now prewarmed once when the attached overlay session is created, retained for that
window's complete lifetime, and disposed only during detach/window cleanup. `OverlayWindow`
progress and interaction callbacks no longer perform any content lifecycle action.

The callback death recipient is registered before creating the content session. Content creation,
window creation and touch-proxy attachment are covered by the same failure cleanup, which disposes
the session, clears child views and unlinks the callback.

`MainActivity` no longer clears overlay-return state solely from `onStop`; only the explicit reader
finish path clears state and notifies the overlay bridge. Existing background sync and icon
lifecycle behavior remains unchanged.

Refresh anchors now use the previous snapshot to select the nearest surviving immediate successor
identity when the anchored post disappears, reset the scroll offset to zero, and only use index
clamping when no surviving successor exists. `PostMetadataConfig` owns `showPostActions` with a
true default, removing the extra raw leaf-composable parameter while retaining the overlay's
action-free presentation.

This review correction intentionally trades the previously measured hidden memory reduction for
strict gesture independence. The installed APK from the previous pass is not evidence for this
source revision; final verification and replacement are recorded below for the reviewed source.

## Phase 3 final reviewed build

The final FOSS ARM64 debug APK was installed with `adb install -r` without clearing data. Its
SHA-256 is:

`4976feae424226256b443b44d1e2d13136c265f05587e4dd80b3c1ec554f9d69`

The existing `firstInstallTime` remained 2026-12-27. Package replacement still required one
Lawnchair **Show feed** off/on cycle to reconnect the launcher's in-memory bridge.

### Final focused checks

Passed after the review fixes:

```bash
ANDROID_HOME=/home/lexyo/Projects/twine/.android-sdk steam-run ./gradlew --no-daemon \
  spotlessApply \
  :overlayEngine:testDebugUnitTest \
  :overlayEngine:detekt \
  :shared:jvmTest \
    --tests dev.sasikanth.rss.reader.home.overlay.OverlayFeedStateTest \
    --tests dev.sasikanth.rss.reader.app.OverlayReaderExitTest \
  :androidApp:testFossDebugUnitTest \
  :androidApp:assembleFossDebug \
  detekt
```

Focused matrix coverage includes host geometry, invalid values, RTL, width changes, anchoring,
fling thresholds, reversal, cancellation, direction classification, empty/loading/error
snapshots, stable populated refresh, positive scroll offsets, successor identity after
deletion/insertion, overlay-only Reader exit, and UID/package/protocol identity.

### Final physical evidence

All samples came from the final reviewed APK on the Pixel 8 Pro at 120 Hz. Debug logs were cleared
before repeated-cycle runs and confirmed the expected settlement endpoint counts.

- Ten slow complete cycles:
  - Twine: 1093 frames, 8 modern janky (`0.73%`), 35 legacy (`3.20%`), median/P90/P95/P99
    `5/6/7/18 ms`, zero missed vsync.
  - Lawnchair: 722 frames, 0 modern janky, 3 legacy (`0.42%`), median/P90/P95/P99
    `5/5/6/8 ms`, zero missed vsync.
  - Hidden process: `245187 KiB` PSS, `394324 KiB` RSS, 12 views, 2 ViewRootImpls.
- Ten fast complete cycles:
  - Twine: 461 frames, 5 modern janky (`1.08%`), 40 legacy (`8.68%`), median/P90/P95/P99
    `5/8/13/17 ms`, zero missed vsync.
  - Lawnchair: 281 frames, 0 modern janky, median/P90/P95/P99 `5/6/6/8 ms`, zero missed vsync.
- Five no-delay open-to-reverse pairs: 464 frames, 0 modern janky, 6 legacy (`1.29%`),
  median/P90/P95/P99 `5/5/6/13 ms`, zero missed vsync; logcat recorded 5 target-open and 5
  target-close settlements.
- After closing, an upward swipe opened Lawnchair's all-apps drawer, confirmed by its
  `apps_list_view` hierarchy.

Compared with the Phase 2 final velocity sample (5 cycles, 2.25% provider jank and p95/p99
14/18 ms), the integrated final APK's P99 stayed at 18 ms for the slow run and dropped to 17 ms
for the fast run; modern jank improved while missed vsync remained zero. The full Twine debug
process PSS is not apples-to-apples with the 1.7 MiB standalone Phase 2 provider at about 141 MiB.

### Final remaining limitations

The installed database still had no cached unread posts. Real article tap, vertical list
scrolling, read/bookmark synchronization, populated anchor restoration, offline populated loading
and physical Reader return to the overlay remain untested; their state transitions, routing and
fallbacks are covered locally. Diagonal discrimination is covered by unit tests, not a
populated-list physical recording. Perfetto/FrameTimeline and optimized-release/staging
before/after profiling remain outstanding. No user data was cleared, Twine was not uninstalled,
and no GrapheneOS or Lawnchair component was replaced.
