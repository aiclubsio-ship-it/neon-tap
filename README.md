# NEON TAP

Native Android floating auto-clicker (Kotlin, AccessibilityService, SYSTEM_ALERT_WINDOW).

## Build (GitHub Actions)
Push to `main` -> Actions -> "Build NEON TAP APK" -> download artifact `NEON-TAP-debug-apk`
(`NEON-TAP-debug.apk`). On failure, the log shows the Gradle stack trace and a
`build-reports` artifact is uploaded. Stack: JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24,
compileSdk/targetSdk 34, minSdk 26. No Gradle wrapper is committed; the workflow installs Gradle.

## Architecture
| Component | File |
|---|---|
| MainActivity (dashboard, setup, config UI) | MainActivity.kt |
| OverlayManager (panel, collapse, status) | OverlayManager.kt |
| OverlayService (foreground service) | OverlayService.kt |
| AccessibilityAutomationService (tap dispatch only) | AccessibilityAutomationService.kt |
| ClickEngine (UI-independent scheduler) | ClickEngine.kt |
| TargetManager (marker + SAVE/DELETE) | TargetManager.kt |
| ActionButtonManager (4 independent buttons) | ActionButtonManager.kt |
| ConfigurationRepository (SharedPreferences, local only) | ConfigurationRepository.kt |
| ThemeManager (neon design system) | ThemeManager.kt |
| Models, singletons | Core.kt, OverlayUtil.kt |
| Logo | res/drawable/ic_neon_logo.xml (+ adaptive launcher icon) |

## Android limitations (be honest about them)
- Taps come from `AccessibilityService.dispatchGesture`, which is asynchronous. The engine
  sends the next tap only after the previous completes, so very fast presets (20 ms) may run
  slower than configured. The dashboard shows the measured clicks/s.
- Only one gesture is in flight at a time across all buttons.
- Some apps and system screens (secure windows, banking apps, some games) ignore or block
  accessibility taps.
- Android 13+: for sideloaded APKs, enable Settings > Apps > NEON TAP > menu > "Allow restricted
  settings" before the accessibility switch becomes usable.
- Targets are stored as screen fractions plus orientation. A target saved in portrait is refused
  in landscape (and vice versa) until re-saved.

## Usage
1. Install APK, open NEON TAP, follow SETUP REQUIRED (overlay + accessibility).
2. Pick a button (1-4), enable it, choose mode/speed/size, ADD TARGET (drag marker, SAVE).
3. START OVERLAY. Use MOVE on the panel to reposition buttons (buttons never click while in
   move mode, so dragging can't trigger taps). STOP ALL is always on the panel and in the
   notification.

## Manual test checklist
1 fresh install - 2 permission setup - 3 start/stop overlay - 4 four buttons - 5 four targets -
6 different speeds - 7 hold start/release - 8 toggle - 9 single - 10 burst (+cancel) -
11 drag buttons/panel - 12 STOP ALL - 13 rotate (clicking refused until target re-saved) -
14 disable accessibility while running (automation stops, status turns red) - 15 restart app, config persists.

## Touch behaviour while the overlay is visible
- No NEON TAP window is screen-sized. Each button, the panel and the target marker is its own small
  window, so the game receives every touch outside those bounds (FLAG_NOT_TOUCH_MODAL), keeps its
  keyboard (FLAG_NOT_FOCUSABLE) and can be touched together with a button (FLAG_SPLIT_TOUCH).
- Android documents that dispatchGesture() cancels any gesture in progress (including the user's), and a
  real touch during an injected tap cancels that tap. Real-finger play and injected taps at the same time
  therefore cannot be guaranteed; use TOGGLE and keep your hands off the screen for reliable clicking.
  A cancelled tap is retried after 30 ms; 25 cancellations in a row stop the session.
- Debug: `adb logcat -s NeonTap` prints button DOWN/UP/CANCEL and cancelled taps.
