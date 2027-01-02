# A continuous swipe between Lawnchair and Twine

## Prompt for the local coding agent

Work in my Twine encrypted WebDAV fork on Linux. Target my Pixel 8 Pro running GrapheneOS with Lawnchair. Build a left-hand news panel that follows my finger in both directions. During a half swipe I should see half a feed and the actual live home screen in the remaining space. I must be able to hold, reverse, cancel or complete the gesture without a flash, blank strip or jump on release. Keep normal vertical reading and article taps working.

Start with the smallest experiment that can prove the transition. Follow the phases below in order. Work in a local branch, preserve existing edits, read AGENTS.md and keep a short PROGRESS.md with current phase, changed files, commands, results and the next test. After each phase record a small diff and test evidence. On a limited context window load only the current phase and relevant source files. Keep device results marked pending until observed. If no phone is attached, build the test APK and run local tests, then provide exact manual steps and wait for evidence before claiming success. Do not publish, replace the installed launcher, clear app data or modify GrapheneOS.

## 1. Establish what is painting white

Observed with Neo Feed on Lawnchair. As the feed begins to enter, the home screen turns white. On dismissal the feed slides away leaving white until release, when home reappears. This suggests an opaque stationary layer. It does not establish which process owns it.

Record the launcher and provider versions, Android build, theme, layout direction and display refresh rate. With an authorized device, use adb devices, adb shell pm list packages and adb shell dumpsys package PACKAGE to identify actual builds. Use a high-contrast wallpaper and visible icons. Record a slow open, pause halfway, reverse, then open fully and drag closed. Repeat in dark mode. If Neo Feed exposes a transparency setting, try minimum opacity, reopen the provider, compare and restore. A changing gap color implicates the provider. A transparent article surface is only a diagnostic.

### Fastest controlled experiment

Inspect [Neo Feed OverlayView.kt](https://github.com/NeoApplications/Neo-Feed/blob/main/app/src/main/java/com/saulhdev/feeder/manager/service/OverlayView.kt#L141-L148). In the upstream source reviewed, onCreate assigns a theme color with configurable alpha to getWindow().setBackgroundDrawable and calls setPanelBackgroundEnabled(false). The method applyPanelBackground independently colors R.id.overlay_root. Check the installed version and trace all later calls before editing. Record the source commit.

If a matching Neo Feed debug build is practical, use a separate checkout and application ID. Compare an unchanged build with a test build using the same settings. In the test build replace the window color with ColorDrawable(Color.TRANSPARENT). Apply a solid contrasting color only to the actual horizontally moving child. Try setPanelBackgroundEnabled(true) only if overlay_root moves with the drawer. Check theme changes and later controller calls for resets. Keep the final panel opaque. Do not change the feed content, motion curve or launcher during this comparison.

If that build is unavailable, run the same A/B in the minimal provider below. A successful Twine test is sufficient even if Neo Feed remains unmodified.

## 2. Prove the transition with one colored panel

Use the supplied Twine-Encrypted-Sync.zip based on v3.16.0. The patch is already applied. Read VERIFICATION.md and ENCRYPTED_SYNC.md. Establish the baseline with ./gradlew :androidApp:tasks --all and the listed FOSS debug assemble task. Preserve sync, signing, desktop behavior and widget entitlement checks. A tiny separate debug application is acceptable if the main build is blocked.

Use these implementation references and verify against the exact Lawnchair release.

- [Lawnchair](https://github.com/LawnchairLauncher/lawnchair) — search WINDOW_OVERLAY, overlayScrollChanged, onOverlayScrollChanged, workspace translation and alpha.
- [Neo Feed](https://github.com/NeoApplications/Neo-Feed) — start at AndroidManifest.xml, OverlayService, ConfigurationOverlayController and OverlayView. Follow the drawer controller into its dependency if necessary.
- [Minimal provider](https://github.com/digitalby/hello_custom_discover) — inspect the AIDL, attach paths and debug harness. Verify transaction IDs, flags and scroll direction independently. Check licenses before reusing code.

Implement an Android-only bound service discoverable via com.android.launcher3.WINDOW_OVERLAY. Match the host's supported protocol version, intent filters and metadata. Use the launcher-supplied application window token and compatible panel type. Validate caller and attachment, handle binder death and reject invalid tokens. Use no general draw-over-apps permission, accessibility service, root, screenshot of home or persistent polling. Start with a colored View and a large label. No RSS or network work yet.

### Rendering contract

- Stationary window and root must support transparency. Check PixelFormat.TRANSLUCENT, transparent decor and theme backgrounds, no dim-behind, no opaque parent or full-width loading surface. Keep the window hidden until width and initial translation are valid.
- Draw the entire visible feed including its background, toolbar, loading state and insets in a single moving child. Use the current measured panel width W. Normalize raw host values to openness p in [0,1] after logging both endpoints. For a left panel use x = (p - 1) × W. Mirror for a right panel. At p = 0.25, 0.5 and 0.75 the visible feed occupies exactly 25%, 50% and 75% of W.
- Update the transform directly from the gesture on the main thread. Avoid tweening each event. Use one progress owner at a time. Follow the verified callback contract so Lawnchair can transform its own workspace throughout the drag and settle. Never apply the host transform twice.
- Trace opening from home and closing from inside the panel separately. When fully open the provider may receive touch events itself. Use horizontal touch slop, direction and velocity, preserve vertical list gestures and handle cancellation. On release continue from the current position. Cancel settling immediately on re-grab. Restore touch and focus to home at zero. Remove windows and listeners on detach.
- Log timestamp, gesture owner, raw progress, p, measured width, translation and callback progress in debug builds. Never log articles or tokens.

### Decision before integrating RSS

Hold at 25%, 50% and 75% in both directions. Verify that wallpaper and icons remain visible in the uncovered region throughout, including the frame before and after release. Test a rapid reversal and cancelled drag. If this passes, proceed.

If the gap remains, temporarily make the entire provider visually transparent while keeping callbacks active. Inspect window layers with adb shell dumpsys window and a local system trace. If icons disappear only when progress callbacks run, inspect Lawnchair's workspace fade, scrim and visibility logic. Compare the same provider with Kvaesitso if available. If home stays visible but stationary, the reveal works. Actual side-by-side movement of home icons depends on launcher behavior. Document that distinction. If a host patch is required, identify the exact code and propose a separate minimal diff before maintaining a launcher fork. Never hide a failed test with a black gap.

## 3. Connect Twine once the gesture passes

Reuse the local unread-post query and article routing patterns from androidApp/src/main/kotlin/dev/sasikanth/rss/reader/widget/TwineUnreadLargeWidget.kt. Trace WidgetPost, the post ID and MainActivity intent handling. Glance widget UI is specific to widgets. Render a lightweight list in the moving panel using standard Android views or Compose with correct lifecycle and saved-state ownership.

Start with up to 20 cached unread articles. Label this list accurately. Personalized ranking is separate future work. Show source, headline, time and availability. Keep a stable snapshot during a drag. Open articles by validated local ID, restore list position on return and handle missing items. Viewing the panel must never mark articles read. Avoid refresh, sync or heavy database work on swipe. Keep the existing app and widgets usable without a launcher connection.

## 4. Verify and deliver

- Unit test endpoint normalization, width changes, reversals, cancellation, settling and right-to-left geometry. Test attach, reattach and detach without stale callbacks.
- On the phone repeat 10 slow and 10 fast cycles in each theme. Test offline, cold start, vertical scroll, Back, Home, article return, screen lock, launcher restart and provider process recreation. Confirm no invisible touch blocker when closed.
- Capture frame timing with Perfetto FrameTimeline on the device at its active refresh rate. Compare with ordinary home-page swipes. Check retained memory after repeated cycles and hidden network activity. Use recordings for visual defects and traces for timing.
- Return a debug APK, source diff, build and rollback instructions, exact tested versions, a before/after recording or frame sequence if available, test results and outstanding limitations. Keep recordings local. Rollback should require only deselecting the provider and removing the separate debug build.

The first milestone is a convincing two-way swipe on the actual device. A compiling APK or a preview inside an activity alone cannot establish that.
