# RidePulse Launcher

RidePulse is migrating from a custom Compose prototype to a real Launcher3-based Android home app.

## Launcher foundation

The new launcher source is pinned in the `launcher3` Git submodule:
- Upstream: [Lawnchair Launcher](https://github.com/LawnchairLauncher/lawnchair)
- Branch: `16-dev`
- Base: Android Open Source Project Launcher3 (Android 16)
- Official AOSP source: https://android.googlesource.com/platform/packages/apps/Launcher3

Lawnchair is an open-source Launcher3 derivative that ports Pixel Launcher-style behavior and adds customization. It is not Google's proprietary Pixel Launcher source. Its existing launcher architecture replaces the hand-built Compose home screen as the target foundation.

## Open in Android Studio

Initialize the pinned source tree:

```bash
git clone --recurse-submodules https://github.com/newdevcore/BoltProfitAssistant.git
cd BoltProfitAssistant
git submodule update --init --recursive
```

Open the `launcher3` directory as the Android Studio project. The upstream project currently targets Android 16 / API 37 and uses JDK 21.

The GitHub Actions workflow builds the `Lawnchair + Quickstep + GitHub + Debug` variant, applies RidePulse package branding, and uploads the APK artifact.

## RidePulse driver-assistant modules

The existing `app` module contains the earlier RidePulse implementation and service prototypes:
- Uber/Bolt offer recognition and local offer profitability calculations.
- Assisted multi-app reminder after recognized trip acceptance (manual Offline action in the provider app).
- Local hotspot aggregation engine.
- Foreground GPS telemetry service for paid vs deadhead distance.
- Local incident metadata vault and explicitly user-started, visible audio recording service.
- Android notification listener declaration; it does not suppress notifications.

These RidePulse-specific components still need to be migrated into the Launcher3 application and exposed through launcher-native surfaces (for example, a RidePulse widget/shortcut and settings). The launcher foundation build is separate from that integration work.

## Platform limits

- Android does not expose a supported public API to force a driver app offline. RidePulse can open the other app and display an assisted reminder; it cannot auto-tap third-party UI.
- Full Pixel Quickstep/Recents integration requires privileged/system-level access on many devices. A normal third-party HOME app cannot reproduce every privileged Pixel Launcher behavior.
- GPS categorization depends on accurate trip phase signals. Verify Uber/Bolt trip-start/end states before relying on paid/deadhead totals.
- Incident audio remains visible and user-started. Covert capture and hidden rolling microphone buffers are not implemented.
- Android notification-listener access does not permit silently hiding all third-party notifications.
