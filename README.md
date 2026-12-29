# ammu — Control Suite v2.1

An advanced, privacy-first Android Accessibility & Floating Quick-Control Suite built in Kotlin (`com.bharath.ammu`).

## What's New in v2.1
- **Voice Commands (`VoiceCommandActivity` & `VoiceCommandParser`)**: Tap the glowing Mic button on the dashboard **or** inside the Floating Dock over any app to speak commands like *"screenshot"*, *"scroll up"*, *"auto scroll"*, *"hide dock"*, *"stop"*, or the name of any saved macro (zero API keys required—uses Android's built-in speech recognizer).
- **Per-App Gesture Profiles (`AppProfileModels`)**: Automatically switches swipe speed, swipe distance, and auto-scroll interval based on the active app's package name (ships with presets for Instagram Reels, YouTube Shorts, and Chrome Reading, plus quick-add chips for WhatsApp & Reddit).

## Included from v2.0
- **Dark Material 3 Dashboard** with live Accessibility service status badge, one-tap permission setup, and API-level indicator.
- **10 System Controls**: Home, Back, Recents, Notifications, Quick Settings, Screenshot (API 28+), Lock Screen (API 28+), Power Menu, Split Screen, and All Apps (API 31+).
- **Floating Assistive Dock (`FloatingOverlayService`)**: Draggable, edge-snapping floating bubble over other apps with an expandable glassmorphic control panel. Long-press the bubble to jump back to **ammu**.
- **Quick Settings Tile (`AmmuTileService`)**: Toggle the floating dock on/off right from Android's notification shade.
- **Gesture Studio & Live Touchpad (`GesturePadView`)**: Drag to dispatch custom screen swipes or tap to click remotely, plus 4-way directional buttons, 2× Tap center, adjustable swipe duration/distance sliders, and an **Auto-Scroll Loop** with configurable interval.
- **Automation Macros**: Chain multiple actions and delays into one-tap repeatable sequences with a visual builder dialog. Ships with 3 starter macros (`Quick Check`, `Auto-Reader ×3`, `Clear Back Home`).
- **Haptics, Preferences & Activity Log**: Persistent settings (`SharedPreferences`), customizable bubble size and opacity, haptic feedback toggle, and a live timestamped action log.
- **Optimized App Icon**: Launcher PNG resized from 2.8 MB to ~241 KB (`512×512`) for faster APK builds and installs.

## Build APK with GitHub Actions
1. Push the contents of this folder to your `main` branch on GitHub.
2. Open the **Actions** tab and run **Build ammu APK** (or let the push trigger it automatically).
3. Download `ammu-debug-apk` from the workflow artifacts and install `app-debug.apk` on your Android phone (Android 8.0 / API 26+).

## First-Time Phone Setup
1. Open **ammu** and tap **Accessibility** to enable *ammu Quick Controls*.
2. Tap **Overlay Perm** to grant *Display over other apps* permission for the floating dock.
3. Tap **Launch Dock** (or add the **ammu Dock** Quick Settings tile).
4. Optional: On Android 13+, allow notifications when prompted so the foreground dock stays active reliably.

## Privacy
All actions run 100% locally on your device. `canRetrieveWindowContent` is set to `false`—no screen text or app content is ever read, stored, or sent anywhere (only the active app's `packageName` is checked locally for gesture profile matching).
