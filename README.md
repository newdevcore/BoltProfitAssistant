# RidePulse — Android driver assistant

RidePulse is a normal Android application for ridesharing drivers using Uber and Bolt. It installs like any other app, appears in the app drawer and has its own launcher icon. It does **not** replace the phone's home screen and does not request the Android HOME role.

## Home-screen widget

RidePulse includes a native, resizable Android App Widget. Add it from the phone launcher:

1. Long-press an empty area of the home screen.
2. Open **Widgets**.
3. Find **RidePulse** and drag it onto the home screen.
4. Resize it using the launcher's widget handles.

The widget shows the current shift phase, paid and deadhead kilometres, accepted offer totals and estimated fuel cost. It also provides shortcuts to open RidePulse, Uber, Bolt and Waze. The widget is independent of the launcher implementation and works with launchers that support Android App Widgets.

## Build

Open the repository in Android Studio and build the `:app` module, or use a local Gradle 8.9 installation with JDK 17:

    gradle --no-daemon clean assembleDebug

The debug APK is generated at:

    app/build/outputs/apk/debug/app-debug.apk

GitHub Actions builds the standalone APK and uploads it as the `ridepulse-standalone-debug-apk` artifact.

## Driver tools

- Uber/Bolt accessibility event detection and ML Kit OCR for offer cards. Partial cards are retained as INCOMPLETE instead of being silently dropped when OCR misses distance or ETA values.
- Fare analysis using pickup distance, trip distance, fuel, Bolt commission, weekly/monthly fixed costs, net lei/km and net lei/hour when ETA values are available.
- Offer history stored locally with Room.
- Driver dashboard with shift controls, earnings insights, cost settings and ride history.
- Foreground GPS telemetry, paid/deadhead distance accounting, estimated fuel cost and persisted location/time samples for hotspot insights.
- Configurable fuel consumption, fuel price, Bolt commission, other costs, fleet/contract costs, rent and profitability thresholds.
- Passenger privacy action that stops GPS telemetry and hides the offer overlay; it does not silently suppress third-party notifications.
- Quick replies copied to the clipboard. Messages are not sent automatically.
- Incident evidence tools: user-started audio recording, consent-based screen recording, Accessibility screenshot capture, GPS metadata and ZIP export.
- Native resizable home-screen widget with shift status, statistics and Uber/Bolt/Waze shortcuts.

## Platform and privacy limits

- RidePulse does not replace the default launcher and does not add a HOME intent filter.
- Android requires explicit runtime permissions and foreground-service disclosures for location and microphone use. Screen recording requires the system MediaProjection consent prompt. A previous consent cannot be used to bypass Android's current recording and foreground-service restrictions.
- Android does not expose a supported public API to force Uber or Bolt Offline. RidePulse opens the other app and provides assisted actions; it does not auto-tap third-party UI.
- Standard Android split-screen supports two apps only. Three simultaneous app windows are not supported on stock Pixel Android.
- Incident video records the phone display, not a road-facing dashcam. Screenshot capture requires the RidePulse Accessibility service to be enabled.
- GPS totals depend on accurate trip-phase signals. Verify Uber/Bolt trip-start/end detection on installed app versions before relying on distance or hotspot analytics.
- Hotspot values are estimates derived from accepted-offer economics during paid GPS segments, not verified platform demand or actual completed-trip revenue.

CI success confirms that the APK compiles; it does not replace physical-device testing. Validate permissions, Accessibility, overlay behavior, widget refresh and recording behavior on the target Pixel device before using RidePulse during live rides.
