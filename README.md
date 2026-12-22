# RidePulse Launcher

RidePulse is an Android HOME launcher with a native ridesharing assistant for Uber and Bolt drivers.

## Launcher

The home app is built on Android Open Source Project Launcher3 with an open-source Pixel-style customization layer. It retains the normal launcher workspace, app drawer, dock, folders, widgets, wallpaper picker, gestures and launcher settings.

The build applies RidePulse branding to the visible app name, icon, onboarding/settings strings and driver surfaces. Upstream license and copyright notices are retained.

## Build

    git clone --recurse-submodules https://github.com/newdevcore/BoltProfitAssistant.git
    cd BoltProfitAssistant
    git submodule update --init --recursive

Open the launcher3 directory in Android Studio or use the GitHub Actions workflow. The current build uses JDK 21 and Android 16 / API 37.

## RidePulse driver tools

The launcher APK includes the RidePulse driver modules:

- Uber/Bolt accessibility event detection and ML Kit OCR for offer cards.
- Fare analysis using pickup distance, trip distance, fuel, Bolt commission, weekly/monthly fixed costs, net lei/km and net lei/hour when both pickup and trip ETAs are available.
- Offer history stored in Room.
- A RidePulse driver dashboard available from the app drawer.
- A resizable home-screen widget with shift phase, paid/deadhead kilometres, accepted offer value and direct Uber/Bolt/Waze launch actions.
- Four app-layout presets: Uber + Bolt, Uber + Waze, Bolt + Waze, and an experimental three-window layout (Uber/Bolt across the top, Waze below) when Android freeform windows are enabled. Two-app split placement remains subject to Android/OEM task management. The driver must still set the other platform Offline manually.
- Foreground GPS telemetry, paid/deadhead distance accounting, estimated fuel cost and persisted location/time profitability samples for hotspot insights.
- Configurable fuel consumption, fuel price, Bolt commission, other costs, fleet/contract costs, rent and profitability thresholds.
- Passenger privacy action that stops GPS telemetry and hides the offer overlay; it does not silently suppress third-party notifications.
- Quick replies copied to the clipboard. Messages are not sent automatically.
- Incident evidence: user-started visible audio recording, consent-based screen recording, Accessibility screenshot capture, GPS metadata and ZIP export.

## Important limits

- Android does not expose a supported public API to force Uber or Bolt Offline. RidePulse opens the other app and provides an assisted reminder; it does not auto-tap third-party UI.
- Android's public split-screen API does not guarantee forced placement from a third-party launcher. Pair presets request adjacent task launches; Android/OEM policy decides whether they actually tile. Three simultaneous app windows are not supported by standard split-screen: the three-window preset uses freeform launch bounds and requires freeform windowing enabled, plus all three apps accepting resizable windows. Stock Pixel firmware may not expose or honor this mode.
- Incident video currently records the phone display, not a road-facing dashcam. Screenshot capture requires the RidePulse accessibility service to be enabled.
- GPS totals depend on accurate trip-phase signals. Verify Uber/Bolt trip-start/end detection on the installed app versions before relying on distance or hotspot analytics.
- Hotspot values are estimates derived from accepted offer economics during paid GPS segments, not verified platform demand or actual completed-trip revenue.
- Full privileged Pixel Recents integration is not available to ordinary third-party HOME apps on every device.

The branch is still undergoing CI and physical-device validation. A successful CI build does not replace testing on the target Pixel 6.
