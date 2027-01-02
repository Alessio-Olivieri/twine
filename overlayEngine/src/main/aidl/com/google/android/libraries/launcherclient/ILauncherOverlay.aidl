package com.google.android.libraries.launcherclient;

import android.os.Bundle;
import android.view.WindowManager.LayoutParams;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

interface ILauncherOverlay {
  oneway void startScroll();
  oneway void onScroll(in float progress);
  oneway void endScroll();
  oneway void windowAttached(
      in LayoutParams layoutParams,
      in ILauncherOverlayCallback callback,
      in int options);
  oneway void windowDetached(in boolean isChangingConfigurations);
  oneway void closeOverlay(in int options);
  oneway void onPause();
  oneway void onResume();
  oneway void openOverlay(in int options);
  oneway void requestVoiceDetection(in boolean start);
  String getVoiceSearchLanguage();
  boolean isVoiceDetectionRunning();
  boolean hasOverlayContent();
  oneway void windowAttached2(in Bundle bundle, in ILauncherOverlayCallback callback);
  oneway void unusedMethod();
  oneway void setActivityState(in int flags);
  boolean startSearch(in byte[] data, in Bundle bundle);
}
