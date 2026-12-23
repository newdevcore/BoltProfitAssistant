#!/usr/bin/env bash
set -euo pipefail

python3 - <<'PY'
from pathlib import Path
import re

root = Path.cwd()
launcher = root / "launcher3"
app = root / "app"
build_file = launcher / "build.gradle"
build = build_file.read_text()

# KSP's plugin marker is published to Maven Central. The upstream pluginManagement
# repositories only include Google and the Plugin Portal, so explicitly add Maven
# Central there (dependencyResolutionManagement repositories do not apply here).
settings_file = launcher / "settings.gradle"
settings = settings_file.read_text()
plugin_block = re.search(r'pluginManagement\s*\{\s*repositories\s*\{', settings)
if plugin_block and "mavenCentral()" not in settings[plugin_block.start():settings.find("\n}", plugin_block.start())]:
    insert_at = plugin_block.end()
    settings = settings[:insert_at] + "\n        mavenCentral()" + settings[insert_at:]
    settings_file.write_text(settings)

replacements = {
    "applicationId 'app.lawnchair'": "applicationId 'ro.boltprofit.assistant'",
    'applicationIdSuffix ".debug"': 'applicationIdSuffix ""',
    'resValue("string", "derived_app_name", "Lawnchair (Debug)")': 'resValue("string", "derived_app_name", "RidePulse")',
    'resValue("string", "derived_app_name", "Lawnchair")': 'resValue("string", "derived_app_name", "RidePulse")',
}
for old, new in replacements.items():
    build = build.replace(old, new)

# Licensee must recognize the upstream Android SDK and ML Kit terms introduced by RidePulse.
license_marker = "    allow(SpdxId.GPL_20_or_later)"
license_additions = """    allowUrl("https://developer.android.com/studio/terms.html")
    allowUrl("https://developers.google.com/ml-kit/terms")"""
if "developers.google.com/ml-kit/terms" not in build:
    if license_marker not in build:
        raise SystemExit("Could not locate Licensee configuration")
    build = build.replace(license_marker, license_marker + "\n" + license_additions, 1)

source_marker = "kotlin.directories.addAll('src', 'src_plugins', 'compose/facade/core', 'compose/facade/enabled', 'compose/features')"
source_additions = """kotlin.directories.addAll('../app/src/main/java')
            java.srcDirs += '../app/src/main/java'
            res.srcDirs += '../app/src/main/res'"""
if "../app/src/main/java" not in build:
    if source_marker not in build:
        raise SystemExit("Could not locate Launcher3 main source-set marker")
    build = build.replace(source_marker, source_marker + "\n            " + source_additions, 1)

dependency_marker = "    implementation libs.androidx.dynamicanimation"
dependency_additions = """    // RidePulse driver-assistant integration
    implementation 'com.google.mlkit:text-recognition:16.0.1'
    implementation 'com.google.android.gms:play-services-location:21.3.0'
    implementation 'androidx.lifecycle:lifecycle-runtime-ktx:2.8.7'
    implementation 'androidx.compose.material:material-icons-extended:1.7.8'"""
if "com.google.mlkit:text-recognition" not in build:
    if dependency_marker not in build:
        raise SystemExit("Could not locate Launcher3 dependency insertion point")
    build = build.replace(dependency_marker, dependency_marker + "\n" + dependency_additions, 1)
build_file.write_text(build)

# Change the Android app icon while retaining the upstream launcher activity.
base_manifest = launcher / "AndroidManifest.xml"
base = base_manifest.read_text()
base = base.replace('android:icon="@drawable/ic_launcher_home"', 'android:icon="@drawable/ic_ridepulse_launcher"')
if 'android:roundIcon=' not in base:
    base = base.replace('android:icon="@drawable/ic_ridepulse_launcher"', 'android:icon="@drawable/ic_ridepulse_launcher"\n        android:roundIcon="@drawable/ic_ridepulse_launcher"')
base_manifest.write_text(base)

# Add RidePulse services and the native home-screen widget to the launcher manifest overlay.
manifest_path = launcher / "lawnchair" / "AndroidManifest.xml"
manifest = manifest_path.read_text()
manifest = re.sub(r'<manifest(?![^>]*xmlns:tools=)', '<manifest xmlns:tools="http://schemas.android.com/tools"', manifest, count=1)
manifest = manifest.replace('android:icon="@mipmap/ic_launcher_home"', 'android:icon="@drawable/ic_ridepulse_launcher"')
manifest = manifest.replace('android:scheme="lawnchair"', 'android:scheme="ridepulse"')
permissions = """    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
    <uses-permission android:name="android.permission.SET_WALLPAPER" />
"""
if "android.permission.ACCESS_FINE_LOCATION" not in manifest:
    manifest = re.sub(r'(<manifest[^>]*>)', r'\1\n' + permissions, manifest, count=1)

components = """
        <activity
            android:name="ro.boltprofit.assistant.RidePulseDashboardActivity"
            android:exported="true"
            android:label="RidePulse • Panou șofer"
            android:theme="@style/AppTheme">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <service
            android:name="ro.boltprofit.assistant.service.BoltAccessibilityService"
            android:exported="true"
            android:label="RidePulse • Detectare Uber/Bolt"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data
                android:name="android.accessibilityservice"
                android:resource="@xml/bolt_accessibility_config" />
        </service>

        <service
            android:name="ro.boltprofit.assistant.service.LocationTelemetryService"
            android:exported="false"
            android:foregroundServiceType="location" />

        <service
            android:name="ro.boltprofit.assistant.service.IncidentAudioService"
            android:exported="false"
            android:foregroundServiceType="microphone" />

        <service
            android:name="ro.boltprofit.assistant.service.IncidentVideoService"
            android:exported="false"
            android:foregroundServiceType="mediaProjection" />

        <service
            android:name="ro.boltprofit.assistant.privacy.PrivacyNotificationListener"
            android:label="RidePulse Privacy Guard"
            android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
            android:exported="true">
            <intent-filter>
                <action android:name="android.service.notification.NotificationListenerService" />
            </intent-filter>
        </service>

        <receiver
            android:name="ro.boltprofit.assistant.widget.RidePulseWidgetProvider"
            android:label="RidePulse"
            android:exported="true">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
            </intent-filter>
            <meta-data
                android:name="android.appwidget.provider"
                android:resource="@xml/ridepulse_widget_info" />
        </receiver>

        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.files"
            android:exported="false"
            android:grantUriPermissions="true"
            tools:replace="android:authorities">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths"
                tools:replace="android:resource" />
        </provider>
"""
if "ro.boltprofit.assistant.widget.RidePulseWidgetProvider" not in manifest:
    manifest = manifest.replace("    </application>", components + "    </application>")
manifest_path.write_text(manifest)

# Disable the upstream live-information endpoint; RidePulse does not use that service.
config_file = launcher / "lawnchair" / "res" / "values" / "config.xml"
if config_file.exists():
    config_text = config_file.read_text()
    config_text = re.sub(
        r'(<string name="config_default_live_information_endpoint"[^>]*>).*?(</string>)',
        r'\1\2',
        config_text,
        flags=re.DOTALL,
    )
    config_file.write_text(config_text)

# Replace the visible product name in resource text, without renaming resource IDs or legal notices.
for strings_file in launcher.rglob("strings.xml"):
    text = strings_file.read_text(errors="ignore")
    text = re.sub(
        r'(<string\b[^>]*>)(.*?)(</string>)',
        lambda m: m.group(1) + re.sub(r'(?i)\bLawnchair\b|\bLauncher3\b', 'RidePulse', m.group(2)) + m.group(3),
        text,
        flags=re.DOTALL,
    )
    strings_file.write_text(text)

# Also replace exact brand words in Kotlin/Java UI string literals, not class/package identifiers.
for source_file in list(launcher.rglob("*.kt")) + list(launcher.rglob("*.java")):
    text = source_file.read_text(errors="ignore")
    def replace_literal(match):
        value = re.sub(r'(?i)\bLawnchair\b|\bLauncher3\b', 'RidePulse', match.group(1))
        value = value.replace("lawnchair://", "ridepulse://")
        return '"' + value + '"'
    updated = re.sub(r'"([^"\n]*)"', replace_literal, text)
    if updated != text:
        source_file.write_text(updated)

# Make the legacy app label a branded fallback as well.
root_strings = app / "src" / "main" / "res" / "values" / "strings.xml"
if root_strings.exists():
    text = root_strings.read_text()
    if "ridepulse_widget_description" not in text:
        text = text.replace("</resources>", '    <string name="ridepulse_widget_description">Statistici și comenzi rapide pentru curse Uber și Bolt.</string>\n</resources>')
    root_strings.write_text(text)

# Place the RidePulse widget on the initial launcher workspace. Launcher3's default
# layout parser binds this provider automatically on a fresh workspace/profile.
workspace_dir = launcher / "lawnchair" / "res" / "xml"
for layout_name, span_x in (
    ("default_workspace_4x4.xml", 4),
    ("default_workspace_4x5.xml", 4),
    ("default_workspace_5x5.xml", 5),
):
    layout_file = workspace_dir / layout_name
    if not layout_file.exists():
        continue
    layout_text = layout_file.read_text()
    provider_class = "ro.boltprofit.assistant.widget.RidePulseWidgetProvider"
    if provider_class not in layout_text:
        if layout_name == "default_workspace_4x5.xml":
            # Replace the stock clock widget so RidePulse is visible on the first home page.
            layout_text = re.sub(
                r"\s*<appwidget\s+launcher:className=\"com\.android\.alarmclock\.AnalogAppWidgetProvider\".*?/>\s*",
                "\n",
                layout_text,
                flags=re.DOTALL,
            )
        widget_entry = f"""    <!-- RidePulse driver dashboard widget: added automatically on the first home page. -->
    <appwidget
        launcher:packageName="ro.boltprofit.assistant"
        launcher:className="{provider_class}"
        launcher:screen="0"
        launcher:x="0"
        launcher:y="0"
        launcher:spanX="{span_x}"
        launcher:spanY="3" />
"""
        layout_text = layout_text.replace("</favorites>", widget_entry + "</favorites>")
        layout_file.write_text(layout_text)

print("RidePulse source sets, dependencies, app label, icon, services, widget and resource branding configured.")
PY
