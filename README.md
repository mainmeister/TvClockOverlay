# TV Clock Overlay

A lightweight native Android TV / Google TV application that displays a 12-hour `HH:MM` clock (with leading zero and a transparent background) on top of all other apps, paired with a D-pad friendly settings UI and a built-in LAN Web UI & HTTP API for remote control and configuration.

---

## Table of Contents

- [1. End User Documentation](#1-end-user-documentation)
  - [1.1 Overview & Features](#11-overview--features)
  - [1.2 Sideloading & Initial Setup on Google TV](#12-sideloading--initial-setup-on-google-tv)
  - [1.3 Configuring the Clock on the TV](#13-configuring-the-clock-on-the-tv)
  - [1.4 Remote Control via Web Browser (Desktop & Phone)](#14-remote-control-via-web-browser-desktop--phone)
  - [1.5 Remote Control via Linux Command Line (`curl`)](#15-remote-control-via-linux-command-line-curl)
  - [1.6 Troubleshooting](#16-troubleshooting)
- [2. Technical Programmer's Reference](#2-technical-programmers-reference)
  - [2.1 Project Layout & File Map](#21-project-layout--file-map)
  - [2.2 Build Environment & Toolchain](#22-build-environment--toolchain)
  - [2.3 Android Manifest, Permissions & Foreground Service Compliance](#23-android-manifest-permissions--foreground-service-compliance)
  - [2.4 Architecture & Component Lifecycle](#24-architecture--component-lifecycle)
  - [2.5 Overlay Window Rendering & Positioning Engine](#25-overlay-window-rendering--positioning-engine)
  - [2.6 Embedded HTTP Server & REST API Specification](#26-embedded-http-server--rest-api-specification)
  - [2.7 Persistence Schema (`SharedPreferences`)](#27-persistence-schema-sharedpreferences)
  - [2.8 Development, Testing & Verification Workflow](#28-development-testing--verification-workflow)

---

## 1. End User Documentation

### 1.1 Overview & Features

**TV Clock Overlay** floats a clean, unobtrusive `HH:MM` 12-hour clock over any video player, streaming app, or launcher screen on Google TV:

- **12-hour `HH:MM` Format**: Displays hours with a leading zero (e.g., `09:30`, `12:05`) using tabular numerals so digits never jitter horizontally as minutes change.
- **Transparent & Non-Intrusive**: Renders with a transparent background and ignores remote/touch input, so it never steals focus from Netflix, YouTube, Kodi, or any other app.
- **Composable Position Selectors**: Choose any combination of `Top`, `Bottom`, `Left`, `Right`, and `Center` (default: `Center`).
- **Appearance Customization**: Adjust font size (`16–96 sp`), opacity (`15–100%`), edge margin (`0–96 dp`), text color (`White`, `Silver`, `Amber`, `Cyan`, `Mint`, `Coral`), and drop shadow.
- **Auto-Start on Boot**: Automatically restores the overlay and/or remote control server when the television boots.
- **Remote Web UI & HTTP API**: Toggle the clock and configure all native settings (position, font size, opacity, margin, text color, drop shadow, auto-start on boot, and remote API) from any computer or phone on your local network without leaving what you are watching.

---

### 1.2 Sideloading & Initial Setup on Google TV

Google TV often hides the **"Display over other apps"** (`SYSTEM_ALERT_WINDOW`) toggle in its Settings UI, so initial setup uses a one-time ADB command.

1. **Enable Developer Options & Debugging on Google TV**:
   - Open **Settings -> System -> About -> Android TV OS build** and click it 7 times until Developer options are enabled.
   - Open **Settings -> System -> Developer options** and enable **USB debugging** / **Wireless debugging** (or **Network debugging**).
   - Note the IP address and port shown on the Wireless debugging screen (e.g., `192.168.2.29:42729` on Wi-Fi, or `<IP>:5555` if using standard network ADB).
2. **Connect via ADB**:
   ```bash
   adb connect <GOOGLE_TV_IP>:<PORT>
   ```
3. **Install the APK**:
   ```bash
   adb install -r /home/mainmeister/wiki/projects/TvClockOverlay/app/build/outputs/apk/debug/app-debug.apk
   ```
4. **Grant Overlay Permission (One-Time)**:
   ```bash
   adb shell appops set com.mainmeister.tvclock SYSTEM_ALERT_WINDOW allow
   ```
5. **Launch the App**:
   - Open **TV Clock Overlay** from your Google TV apps list (or launch it via `adb shell am start -n com.mainmeister.tvclock/.MainActivity`).
   - Verify the top card reads **Overlay Permission: Granted**.

---

### 1.3 Configuring the Clock on the TV

Use your TV remote's D-pad to navigate the settings screen:

- **Overlay Active (`ON` / `OFF`)**: Turns the floating clock window on or off immediately.
- **Auto-Start on TV Boot (`ON` / `OFF`)**: When `ON` (default), the service restarts automatically after the TV reboots.
- **Remote API (`ON` / `OFF`)**: Enables or disables the built-in LAN Web UI and HTTP API on port `8766` (default: `ON`). The card displays the active URL and `curl` command for the TV's current network interface.
- **Clock Position (`Top`, `Bottom`, `Left`, `Right`, `Center`)**:
  - Selectors can be combined freely:
    - `Center` alone -> centered both vertically and horizontally (default).
    - `Top` + `Right` -> top-right corner.
    - `Top` + `Center` -> top edge, centered horizontally.
    - `Bottom` + `Left` -> bottom-left corner.
  - Opposite edges (`Top`/`Bottom` and `Left`/`Right`) automatically replace each other.
  - If all selectors are deselected, the position falls back to `Center`.
- **Appearance Controls**:
  - **Font Size**: `16 sp` to `96 sp` in `4 sp` steps (default: `36 sp`).
  - **Opacity**: `15%` to `100%` in `10%` steps (default: `85%`).
  - **Edge Margin**: `0 dp` to `96 dp` in `8 dp` steps (default: `24 dp`), applied to whichever edges are pinned.
  - **Text Color**: `White`, `Silver`, `Amber`, `Cyan`, `Mint`, or `Coral`.
  - **Drop Shadow**: `ON` (default) adds a dark shadow for legibility over bright video.

---

### 1.4 Remote Control via Web Browser (Desktop & Phone)

When **Remote API** is `ON`, the app serves a mobile- and desktop-friendly dark-mode control panel on port `8766`:

- **On Ethernet** (if `/etc/hosts` maps `television` to `192.168.2.11`):
  - Desktop browser: `http://television:8766`
  - Phone browser: `http://192.168.2.11:8766`
- **On Wi-Fi / Other IP**:
  - Open `http://<GOOGLE_TV_IP>:8766` (the exact IP is shown on the TV settings screen under **Remote Web / API Control**).

The web page provides full parity with the native TV settings screen:
- **Overlay Status & Power**: Live `ON / OFF` badge, resolved position, permission warning banner (when needed), and **Toggle Clock**, **Turn ON**, and **Turn OFF** buttons.
- **Clock Position**: Composable `Top`, `Bottom`, `Left`, `Right`, and `Center` chips with live resolved position readout.
- **Appearance**:
  - **Font Size** (`16–96 sp`), **Opacity** (`15–100%`), and **Edge Margin** (`0–96 dp`) with `-`/`+` step buttons and smooth range sliders.
  - **Text Color** preset chips (`White`, `Silver`, `Amber`, `Cyan`, `Mint`, `Coral`) plus a custom color picker.
  - **Drop Shadow** toggle (`ON` / `OFF`).
- **System & Startup**:
  - **Auto-Start on TV Boot** toggle (`ON` / `OFF`).
  - **Remote API** toggle (includes a confirmation prompt warning that disabling it disconnects the web UI until re-enabled on the TV).

---

### 1.5 Remote Control via Linux Command Line (`curl`)

You can toggle, query, or configure any clock setting from any Linux terminal or script without opening the TV settings page:

```bash
# Toggle the clock on/off
curl http://television:8766/toggle

# Turn the clock on or off
curl http://television:8766/on
curl http://television:8766/off

# Query current status & full configuration (returns JSON)
curl http://television:8766/status

# Update configuration via POST JSON
curl -X POST http://television:8766/config \
  -H 'Content-Type: application/json' \
  -d '{"position":"Top-Right","fontSizeSp":44,"opacityPercent":90,"textColor":"Amber","dropShadow":true}'

# Update configuration via GET query parameters
curl "http://television:8766/config?position=Bottom-Left&marginDp=32&textColor=%234FC3F7"

# Toggle a single position anchor (matches TV D-pad chip behavior)
curl -X POST http://television:8766/config -d '{"togglePosition":"top"}'
```

*(Replace `television` with `<GOOGLE_TV_IP>`, e.g., `192.168.2.11` on Ethernet or `192.168.2.29` on Wi-Fi, if the hostname is not in `/etc/hosts`.)*

---

### 1.6 Troubleshooting

- **"Overlay Permission: Required" on Google TV**:
  - Pressing **Grant Overlay Permission** opens Android's `ACTION_MANAGE_OVERLAY_PERMISSION` screen if available; on Google TV builds that hide it, a toast reminds you to run:
    ```bash
    adb shell appops set com.mainmeister.tvclock SYSTEM_ALERT_WINDOW allow
    ```
- **API Unreachable After Switching Wi-Fi <-> Ethernet**:
  - The embedded server binds to all interfaces (`0.0.0.0:8766`), so it works on whichever network interface is active. However, the TV's IP changes between Wi-Fi (e.g., `192.168.2.29`) and Ethernet (`192.168.2.11` / `television`).
- **Wireless Debugging Port Changed**:
  - Android's Wireless debugging assigns a new dynamic port each time it is toggled off and back on. Check the TV's Wireless debugging screen for the current `IP:port`.
- **Why Port `8766` Instead of `8765`?**:
  - Port `8765` on the Google TV is used by `DialogCompressor`. `TvClockOverlay` uses `8766` to avoid port collisions.
- **Toggling Fails with `403 Forbidden`**:
  - The API returns `{"error":"Overlay permission not granted"}` if you attempt `/on` or `/toggle` (toward `ON`) before granting `SYSTEM_ALERT_WINDOW`.

---

## 2. Technical Programmer's Reference

### 2.1 Project Layout & File Map

```text
TvClockOverlay/
├── build.gradle.kts                                         # Root Gradle plugins (AGP 8.12.0, Kotlin 2.2.0)
├── settings.gradle.kts                                      # Repositories & :app module include
├── gradle.properties                                        # JVM args, AndroidX, non-transitive R class
├── gradlew                                                  # Gradle wrapper script
├── local.properties                                         # Auto-generated sdk.dir by /tmp/build_tvclock.sh
├── README.md                                                # User & programmer documentation
├── gradle/wrapper/
│   ├── gradle-wrapper.jar                                   # Gradle 9.2.1 wrapper JAR
│   └── gradle-wrapper.properties                            # distributionUrl -> gradle-9.2.1-bin.zip
└── app/
    ├── build.gradle.kts                                     # App module config (SDK 36, minSdk 26, Java 17)
    └── src/main/
        ├── AndroidManifest.xml                              # Permissions, Leanback/TV flags, components
        ├── java/com/mainmeister/tvclock/
        │   ├── BootReceiver.kt                              # BOOT_COMPLETED / MY_PACKAGE_REPLACED receiver
        │   ├── ClockHttpServer.kt                           # Embedded ServerSocket HTTP/1.1 API + Web UI
        │   ├── ClockOverlayService.kt                       # Foreground specialUse service + WindowManager
        │   ├── ClockPrefs.kt                                # SharedPreferences wrapper + gravity/position logic
        │   └── MainActivity.kt                              # D-pad settings UI + live state receiver
        └── res/
            ├── drawable/
            │   ├── ic_launcher.xml                          # Vector app icon
            │   ├── tv_banner.xml                            # 320x180 Leanback TV launcher banner
            │   ├── tv_button_bg.xml                         # Focus/selected state selector for TV buttons
            │   └── tv_chip_bg.xml                           # Focus/selected state selector for position/color chips
            ├── layout/
            │   └── activity_main.xml                        # Scrollable TV settings layout
            └── values/
                ├── colors.xml                               # Dark TV palette & focus highlight colors
                ├── strings.xml                              # App name & ADB permission hint string
                └── styles.xml                               # Theme.TvClockOverlay, TvButton, TvChip
```

---

### 2.2 Build Environment & Toolchain

| Component | Version / Value | Notes |
| --- | --- | --- |
| Gradle Wrapper | `9.2.1` | Configured in `gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | `8.12.0` | `com.android.application` |
| Kotlin Android Plugin | `2.2.0` | `org.jetbrains.kotlin.android` |
| `compileSdk` / `targetSdk` | `36` | Matches local Android SDK `platforms/android-36` |
| `minSdk` | `26` | Required for `TYPE_APPLICATION_OVERLAY` and notification channels |
| `jvmTarget` / Compatibility | `JavaVersion.VERSION_17` | Bytecode target 17 |
| Dependencies | `androidx.core:core-ktx:1.13.1`, `androidx.appcompat:appcompat:1.7.0` | Zero third-party HTTP/JSON libraries |

**Important JDK Note**: Gradle's `compileDebugJavaWithJavac` task requires a full JDK providing `JAVA_COMPILER` (`javac`). On systems where `/usr/bin/java` points to a headless JRE without `javac`, `/tmp/build_tvclock.sh` automatically detects Android Studio's bundled JBR (`~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr`) or system JDK 17/21 packages, exports `JAVA_HOME`, and writes `local.properties` (`sdk.dir=...`) before invoking `./gradlew assembleDebug`.

---

### 2.3 Android Manifest, Permissions & Foreground Service Compliance

Declared in `app/src/main/AndroidManifest.xml`:

- **Permissions**:
  - `android.permission.SYSTEM_ALERT_WINDOW`: Required to attach `TYPE_APPLICATION_OVERLAY` windows above other apps.
  - `android.permission.FOREGROUND_SERVICE` & `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`: Required on Android 14+ (API 34+) for persistent overlay services; `ClockOverlayService` declares `android:foregroundServiceType="specialUse"` and `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="persistent_clock_overlay" />`.
  - `android.permission.RECEIVE_BOOT_COMPLETED`: Allows `BootReceiver` to restore the service on boot.
  - `android.permission.POST_NOTIFICATIONS`: Foreground service notification permission on Android 13+.
  - `android.permission.INTERNET` & `android.permission.ACCESS_NETWORK_STATE`: Required for `ClockHttpServer` (`ServerSocket` bind/accept and `NetworkInterface` enumeration).
- **Hardware / Software Features**:
  - `android.hardware.touchscreen` (`required="false"`) and `android.software.leanback` (`required="false"`).
- **Launcher Categories**:
  - `MainActivity` registers both `LEANBACK_LAUNCHER` (Android TV / Google TV) and `LAUNCHER` (phones/tablets).

---

### 2.4 Architecture & Component Lifecycle

The application has five Kotlin classes with strict separation of concerns:

```text
  [Desktop / Phone] ──HTTP (:8766)──▶ ClockHttpServer
                                           │ (runOnMainBlocking via Handler)
                                           ▼
  [BootReceiver] ──ACTION_SYNC──▶ ClockOverlayService ◀──ACTION_SYNC── [MainActivity]
                                     │           │                          ▲
                          WindowManager│           └──ACTION_STATE_CHANGED──┘
                                     ▼                (package-scoped broadcast)
                               [TextView Overlay]
```

- **State Reconciliation (`ClockOverlayService.syncState()`)**:
  - Evaluates `prefs.overlayEnabled && Settings.canDrawOverlays(this)` to add/update or remove the `TextView` overlay and register/unregister the time broadcast receiver.
  - Evaluates `prefs.apiEnabled` to start or stop `ClockHttpServer`.
  - If **both** `overlayEnabled` and `apiEnabled` are `false`, the service calls `stopSelf()` and returns `START_NOT_STICKY`. Otherwise, it updates the persistent foreground notification (`NotificationManager.notify(NOTIF_ID, buildNotification())`) and returns `START_STICKY`.
  - This design allows the HTTP API to stay alive when the clock overlay itself is toggled **OFF**, so the user can turn the clock back **ON** remotely.
- **Live UI Synchronization**:
  - When `ClockHttpServer` mutates overlay visibility or configuration settings, `ClockOverlayService` broadcasts `ClockOverlayService.ACTION_STATE_CHANGED` scoped to `packageName`.
  - `MainActivity` registers a `BroadcastReceiver` (`ContextCompat.RECEIVER_NOT_EXPORTED`) in `onStart()`/`onStop()` to immediately call `refreshUi()`.

---

### 2.5 Overlay Window Rendering & Positioning Engine

- **Window Type & Flags** (`ClockOverlayService.ensureOverlayAdded()`):
  - `TYPE_APPLICATION_OVERLAY` with `PixelFormat.TRANSLUCENT`.
  - Flags: `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or FLAG_LAYOUT_IN_SCREEN` so D-pad navigation and touch events pass directly through to underlying apps.
- **Clock Text & Efficiency**:
  - Uses `SimpleDateFormat("hh:mm", Locale.US)` (12-hour `HH:MM` with leading zero), `Typeface.create("sans-serif-medium", Typeface.NORMAL)`, `fontFeatureSettings = "tnum"` (tabular numerals), and `includeFontPadding = false`.
  - Updates via system broadcasts (`ACTION_TIME_TICK`, `ACTION_TIME_CHANGED`, `ACTION_TIMEZONE_CHANGED`) registered with `ContextCompat.RECEIVER_NOT_EXPORTED`—no polling timers.
- **Position Resolution** (`ClockPrefs.kt`):
  - `togglePosition(which: PositionKey)` enforces mutual exclusivity on `TOP`/`BOTTOM` and `LEFT`/`RIGHT`, clears `CENTER` when both a vertical and horizontal edge are active (corner placement), resets to pure `CENTER` if `CENTER` is pressed while a corner is active, and falls back to `CENTER` if all five flags would become `false`.
  - `computeGravity()` combines `Gravity.TOP | BOTTOM | CENTER_VERTICAL` with `Gravity.LEFT | RIGHT | CENTER_HORIZONTAL`.
  - Margin (`marginDp` converted to pixels) is applied to `params.x` only when `posLeft || posRight`, and to `params.y` only when `posTop || posBottom`, keeping centered axes truly centered.
- **Pre-`addView()` Layout & `overlayAdded` Flag**:
  - `ensureOverlayAdded()` calls `applyTextStyle(view)` and `populateLayoutParams(params)` **before** `windowManager.addView(view, params)` and records `overlayAdded = true`.
  - `applySettings()` updates the view via `windowManager.updateViewLayout(view, params)` whenever `overlayAdded` is `true` (rather than gating on `view.isAttachedToWindow`, which is still `false` synchronously right after `addView()`).

---

### 2.6 Embedded HTTP Server & REST API Specification

Implemented in `app/src/main/java/com/mainmeister/tvclock/ClockHttpServer.kt`:

- **Threading & Concurrency**:
  - `ServerSocket` with `reuseAddress = true` bound to `InetSocketAddress(port)` (`0.0.0.0:8766`).
  - Accepted client sockets (`soTimeout = 5000 ms`) are dispatched to `Executors.newCachedThreadPool()`.
  - State reads and `WindowManager` mutations are marshaled onto Android's main thread via `ClockOverlayService.runOnMainBlocking` (`Handler(Looper.getMainLooper())` + `CountDownLatch(1)` with a `2` second timeout).
- **IPv4 Discovery**:
  - `ClockHttpServer.getLocalIpv4Address()` iterates `NetworkInterface.getNetworkInterfaces()`, skipping down or loopback interfaces, and returns the first site-local `Inet4Address` (falling back to any non-loopback `Inet4Address`).
- **Headers**:
  - Every response includes `Access-Control-Allow-Origin: *`, `Access-Control-Allow-Methods: GET, POST, OPTIONS`, `Access-Control-Allow-Headers: Content-Type`, `Cache-Control: no-store`, and `Connection: close`.

#### Endpoint Matrix

| Method(s) | Path | Success Status | Response `Content-Type` | Behavior |
| --- | --- | --- | --- | --- |
| `GET`, `POST` | `/`, `/index.html` | `200 OK` | `text/html; charset=utf-8` | Serves self-contained responsive Web UI |
| `GET`, `POST` | `/status` | `200 OK` | `application/json; charset=utf-8` | Returns current `StatusSnapshot` JSON |
| `GET`, `POST` | `/toggle` | `200 OK` | `application/json; charset=utf-8` | Flips `overlayEnabled`; returns `403` if turning ON without permission |
| `GET`, `POST` | `/on` | `200 OK` | `application/json; charset=utf-8` | Sets `overlayEnabled = true`; returns `403` if without permission |
| `GET`, `POST` | `/off` | `200 OK` | `application/json; charset=utf-8` | Sets `overlayEnabled = false` and removes overlay |
| `GET`, `POST` | `/config` | `200 OK` | `application/json; charset=utf-8` | Applies partial config via query params and/or JSON body; returns updated `StatusSnapshot` |
| `OPTIONS` | `*` | `204 No Content` | `text/plain; charset=utf-8` | CORS preflight |
| `GET`, `POST` | *(other)* | `404 Not Found` | `application/json; charset=utf-8` | `{"error":"Not found"}` |
| *(other)* | `*` | `405 Method Not Allowed` | `application/json; charset=utf-8` | `{"error":"Method not allowed"}` |

#### `/config` Parameters

All fields are optional; omitted fields are left unchanged. Both `GET /config?key=value` and `POST /config` (JSON body) are supported.

| Parameter | Type | Accepted Values / Notes |
| --- | --- | --- |
| `overlayEnabled` (alias `visible`) | `Boolean` | `true`/`false` (`1`/`0`, `on`/`off`). Returns `403` if `true` without overlay permission. |
| `autoStartOnBoot` | `Boolean` | `true`/`false` |
| `apiEnabled` | `Boolean` | `true`/`false` (setting `false` flushes the `200 OK` response, then stops the HTTP server after ~250 ms) |
| `togglePosition` | `String` | `top`, `bottom`, `left`, `right`, `center` (mirrors native chip toggle logic) |
| `position` | `String` | `Center`, `Top-Center`, `Bottom-Center`, `Center-Left`, `Center-Right`, `Top-Left`, `Top-Right`, `Bottom-Left`, `Bottom-Right` (or `top`, `bottom`, `left`, `right`) |
| `posTop`, `posBottom`, `posLeft`, `posRight`, `posCenter` | `Boolean` | Direct anchor flags (normalized for mutual exclusivity) |
| `fontSizeSp` | `Int` | Clamped to `16..96` |
| `opacityPercent` | `Int` | Clamped to `15..100` |
| `marginDp` | `Int` | Clamped to `0..96` |
| `textColor` | `String` | Preset name (`White`, `Silver`, `Amber`, `Cyan`, `Mint`, `Coral`) or hex (`#RRGGBB` / `#AARRGGBB`) |
| `dropShadow` | `Boolean` | `true`/`false` |

#### JSON Schema (`StatusSnapshot`)

```json
{
  "visible": true,
  "overlayEnabled": true,
  "hasOverlayPermission": true,
  "autoStartOnBoot": true,
  "apiEnabled": true,
  "apiPort": 8766,
  "position": "Top-Right",
  "posTop": true,
  "posBottom": false,
  "posLeft": false,
  "posRight": true,
  "posCenter": false,
  "fontSizeSp": 36,
  "opacityPercent": 85,
  "marginDp": 24,
  "textColor": "#FFFFFF",
  "textColorName": "White",
  "dropShadow": true
}
```

Permission error (`403 Forbidden`):

```json
{
  "error": "Overlay permission not granted"
}
```

---

### 2.7 Persistence Schema (`SharedPreferences`)

Stored in private `SharedPreferences` file `"tv_clock_prefs"` via `ClockPrefs.kt`:

| Key | Type | Default | Range / Notes |
| --- | --- | --- | --- |
| `overlay_enabled` | `Boolean` | `false` | Whether the clock overlay is active |
| `auto_start_on_boot` | `Boolean` | `true` | Whether `BootReceiver` starts `ClockOverlayService` |
| `api_enabled` | `Boolean` | `true` | Whether `ClockHttpServer` listens on port `8766` |
| `pos_top` | `Boolean` | `false` | Vertical top anchor |
| `pos_bottom` | `Boolean` | `false` | Vertical bottom anchor |
| `pos_left` | `Boolean` | `false` | Horizontal left anchor |
| `pos_right` | `Boolean` | `false` | Horizontal right anchor |
| `pos_center` | `Boolean` | `true` | Center anchor (default) |
| `font_size_sp` | `Int` | `36` | Clamped to `16..96` |
| `text_color` | `Int` | `0xFFFFFFFF` | ARGB integer |
| `opacity_percent` | `Int` | `85` | Clamped to `15..100` |
| `drop_shadow` | `Boolean` | `true` | `setShadowLayer(6f, 2f, 2f, argb(210, 0, 0, 0))` |
| `margin_dp` | `Int` | `24` | Clamped to `0..96` |

---

### 2.8 Development, Testing & Verification Workflow

1. **Build Debug APK**:
   ```bash
   bash /tmp/build_tvclock.sh
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`
2. **Inspect APK Manifest & Permissions**:
   ```bash
   ~/Android/Sdk/build-tools/36.0.0/aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk | head -n 30
   ```
3. **Sideload & Launch on Google TV**:
   ```bash
   adb connect <GOOGLE_TV_IP>:<PORT>
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell appops set com.mainmeister.tvclock SYSTEM_ALERT_WINDOW allow
   adb shell am start -n com.mainmeister.tvclock/.MainActivity
   ```
4. **Smoke-Test the HTTP API & Web UI**:
   ```bash
   curl -s http://<GOOGLE_TV_IP>:8766/status
   curl -s http://<GOOGLE_TV_IP>:8766/toggle
   curl -s -D - -o /dev/null http://<GOOGLE_TV_IP>:8766/ | head -n 5
   ```
