# Bolt Profit Assistant — Android

Native Kotlin Android prototype for analyzing Bolt Driver offers locally.

## Current prototype
- Jetpack Compose configuration screen
- Bolt Driver accessibility-service detection
- Initial Romanian fare/distance/duration parser
- Fuel, commission and per-kilometre profitability calculator
- Floating overlay with estimated profitability
- ML Kit OCR engine component
- Room entities and DAO for ride history

## Build
Requires JDK 17, Android SDK Platform 35 and Android Gradle Plugin 8.7.3.

GitHub Actions workflow: **Build Bolt Profit Assistant APK**. It creates a debug APK artifact for testing.

## Known limitations
This is an early prototype, not a production-ready app. MediaProjection screen capture is not wired to OCR, settings are not persisted or connected to the service, and ride analyses are not yet saved to Room. The offer parser needs calibration against real Bolt Driver Romania screenshots. Do not rely on the current heuristic for real ride-acceptance decisions.

The app does not log in to Bolt, accept rides, or interact with Bolt buttons.