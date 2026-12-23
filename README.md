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

- Uber/Bolt accessibility event detection and ML Kit OCR for offer cards. Uber parsing tolerates fare-only/partial cards so offers are retained as INCOMPLETE instead of being silently dropped when OCR misses distance or ETA values; screenshot OCR now uses the event's matching app window and a faster retry cadence.
- Fare analysis using pickup distance, trip distance, fuel, Bolt commission, weekly/monthly fixed costs, net lei/km and net lei/hour when both pickup and trip ETAs are available.
- Offer history stored in Room.
- A RidePulse driver dashboard available from the app drawer.
- A resizable, redesigned home-screen widget with shift phase, paid/deadhead kilometres, accepted-offer total, estimated fuel cost and direct Uber/Bolt/Waze launch actions. The build inserts it into Launcher3's default workspace layouts for fresh launcher profiles; existing launcher databases are not silently rewritten on upgrade.
- Three two-app presets: Uber + Bolt, Uber + Waze, Bolt + Waze. RidePulse launches the secondary app first, then the primary app, and asks its enabled Accessibility service to dock the foreground app and select the secondary task from Recents. This is UI automation and depends on Android exposing the split-docking action and the Recents accessibility tree. The driver must still set the other platform Offline manually.
- Foreground GPS telemetry, paid/deadhead distance accounting, estimated fuel cost and persisted location/time profitability samples for hotspot insights.
- Configurable fuel consumption, fuel price, Bolt commission, other costs, fleet/contract costs, rent and profitability thresholds.
- Passenger privacy action that stops GPS telemetry and hides the offer overlay; it does not silently suppress third-party notifications.
- Quick replies copied to the clipboard. Messages are not sent automatically.
- Incident evidence: user-started visible audio recording, consent-based screen recording, Accessibility screenshot capture, GPS metadata and ZIP export.

## Important limits

- Android does not expose a supported public API to force Uber or Bolt Offline. RidePulse opens the other app and provides an assisted reminder; it does not auto-tap third-party UI.
- Android's standard split-screen supports two apps only. RidePulse uses the public Accessibility global docking action plus Recents task selection; Android may omit that action or change the Recents UI, in which case the second app must be selected manually. Three simultaneous app windows are not supported by stock Pixel Android; the three-app tiling preset is reported as unsupported rather than claiming success.
- Incident video currently records the phone display, not a road-facing dashcam. Screenshot capture requires the RidePulse accessibility service to be enabled.
- GPS totals depend on accurate trip-phase signals. Verify Uber/Bolt trip-start/end detection on the installed app versions before relying on distance or hotspot analytics.
- Hotspot values are estimates derived from accepted offer economics during paid GPS segments, not verified platform demand or actual completed-trip revenue.
- Full privileged Pixel Recents integration is not available to ordinary third-party HOME apps on every device.

The branch is still undergoing CI and physical-device validation. A successful CI build does not replace testing on the target Pixel 6.
