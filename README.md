# RidePulse Launcher

Android launcher for rideshare drivers (Uber/Bolt), built with Kotlin and Jetpack Compose.

## Current repository modules
- Existing local offer recognition and profitability calculation for Uber/Bolt, with offer history in Room.
- Android HOME launcher intent and RidePulse dashboard.
- Assisted multi-app reminder after recognized trip acceptance (manual Offline action in the provider app).
- Local hotspot aggregation engine (only emits insights with at least three stored samples in a rolling 28-day window).
- Foreground GPS telemetry service for paid vs deadhead distance, gated by Android location permission.
- Local incident metadata vault and explicitly user-started, visible audio recording service.
- Android notification listener declaration; it does not suppress notifications. The app directs the user to system Do Not Disturb settings instead.

## Important implementation limits
- Android does not expose a supported public API to force a driver app offline. RidePulse opens the other app and displays an assisted reminder; it does not auto-tap third-party UI.
- Split-screen is OEM/launcher dependent. The UI reports failure where the OS refuses adjacent launches.
- OCR reads what is visible through Android accessibility/screenshot APIs and ML Kit. Layout changes or incomplete cards may produce no result; incomplete values must never be treated as real fares or distances.
- GPS categorization depends on an accurate phase signal. Current trip-state integration is a first pass; verify real Uber/Bolt trip-start/end states on each app version before relying on paid/deadhead totals.
- Incident audio is visible and user-started. Covert capture and hidden rolling microphone buffers are not implemented. Camera recording and automatic screen capture are not implemented.
- Android notification-listener access does not permit an app to silently hide all third-party notifications. Use Android DND policy/settings.
- Quick replies copy a prepared message; RidePulse does not send a message automatically.
- The hotspot engine currently provides a local aggregation primitive. Durable storage of trip GPS samples and a hotspot screen are not wired into the existing Room schema yet.
- Fuel settings and calculations are estimates. Configure true fuel/electricity usage and prices; no example values should be treated as real vehicle data.

## Building
Run ./gradlew testDebugUnitTest assembleDebug. GitHub Actions builds and uploads the debug APK as an artifact.