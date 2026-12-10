# CMF Buds Companion

**A native Android companion app for classic Bluetooth earbuds — built with Kotlin, Jetpack Compose, and Jetpack Glance.**  
Designed for earbuds without an official companion app, organized into three zero-scroll tabs (**Buds**, **Sound**, **Gate**) with spring-animated controls.

---

## Highlights

### Buds — Orange Showcase, Battery & 8:00 AM Lifetime Ping
- **Hardware-Inspired UI** — Sculpted Left & Right matte orange earbud model with live connection status, tabular battery percentage, and rounded battery gauge.
- **Classic HFP `+IPHONEACCEV` Battery** — Listens for Apple HFP vendor-specific AT events (`companyid.76`, key `1`, `0–9` mapped to `10%–100%` in 10% steps).
- **Safe Fallbacks & Widget** — Uses `ACTION_BATTERY_LEVEL_CHANGED` and `BluetoothDevice.getBatteryLevel()` reflection inside `try/catch`, persisted across restarts in a foreground notification (`connectedDevice`) and a **Jetpack Glance** home-screen widget.
- **Battery Lifetime & 8:00 AM Charge Ping** — Tracks active connected listening time, learns your `% / hr` drain rate from observed drops, projects when the buds will run out based on your daily pace (`Auto` or `1h–6h`), and schedules an `AlarmManager` **8:00 AM** reminder on the day they are due to die (re-scheduled automatically after reboot).

### Sound — Equalizer & Background Sounds
- **Studio-Style 5-Band EQ** — Vertical interactive faders for `android.media.audiofx.Equalizer` on the global audio mix (Session `0`) with `Flat`, `Bass Boost`, `Vocal`, `Treble`, and `Custom` presets (persisted and auto-applied on reconnect).
- **Transparent Behavior** — Phone-side EQ only; the earbuds' internal firmware EQ cannot be modified over classic HFP/A2DP, and players using hardware offload may bypass Session `0`.
- **Background Sounds (Acoustic Masking)** — Click-free stereo **Brown**, **Pink**, and **White** noise synthesized in real time via `AudioTrack` (`44.1 kHz`, `USAGE_MEDIA`). Mixes underneath music/video with an independent **Level** slider and auto-pauses when earbuds disconnect.
- *(Note: True anti-phase ANC requires microsecond-level DSP on earbud microphones and cannot be built over Bluetooth due to ~50–200 ms latency.)*

### Gate — Office Gate Auto-Volume & Interactive Map Picker
- **OpenStreetMap Gate Picker** — Pan, pinch-zoom, and search by street/landmark (`osmdroid` + Android `Geocoder`, zero API key required) to place a pin with a live **100–300 m** orange geofence circle (`150 m` default).
- **Auto-Lower & Restore** — Lowers `STREAM_MUSIC` to `round(maxVolume * 0.10)` (min `1` step) on entering the gate (`GEOFENCE_TRANSITION_ENTER` / `DWELL`), saves your previous step, and restores it on `EXIT` (toggleable, default ON), wrapped in `try/catch` for DND/volume policies.
- **Office Wi-Fi SSID Fallback** — Optional battery-friendly trigger by matching your office Wi-Fi SSID (`Geofence`, `Office Wi-Fi`, or `Both`).
- **Built for Background Reliability** — Two-step `ACCESS_FINE_LOCATION` → `ACCESS_BACKGROUND_LOCATION` ("Allow all the time") flow, battery-optimization exclusion prompt, **Test now (Set 10%)** button, and automatic geofence re-registration on `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`.
- *(Note: On earbuds without AVRCP Absolute Volume support, `setStreamVolume` lowers the phone's `bt_a2dp` stream volume rather than the earbuds' internal amplifier.)*

---

## Requirements

- **Android**: `minSdk 26` (Android 8.0+) · `compileSdk` / `targetSdk 34` (Android 14)
- **Permissions**:
  - `BLUETOOTH_CONNECT` (Android 12+) — connection state & HFP battery events
  - `POST_NOTIFICATIONS` (Android 13+) — battery status, 8:00 AM charge pings & gate alerts
  - `ACCESS_FINE_LOCATION` & `ACCESS_BACKGROUND_LOCATION` — office gate geofencing & Wi-Fi SSID
  - `SCHEDULE_EXACT_ALARM` / `RECEIVE_BOOT_COMPLETED` — 8:00 AM reminders & reboot persistence
  - `INTERNET` — OpenStreetMap tile loading (cached in app `cacheDir`)
- **Build Toolchain**: JDK 17 + Android SDK (`platforms;android-34`, `build-tools;34.0.0`)

---

## Build & Install (CLI)

1. Point `local.properties` at your Android SDK:
   ```properties
   sdk.dir=C\:\\Android\\Sdk
   ```
2. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
3. Install onto a connected device (USB or wireless ADB):
   ```bash
   ./gradlew installDebug
   ```

---

## Project Layout

```text
app/src/main/java/com/cmfbuds/companion/
├── MainActivity.kt                      # Zero-scroll 3-tab UI & runtime permissions
├── audio/
│   ├── AmbientNoisePlayer.kt            # Real-time Brown/Pink/White noise synth
│   └── EqualizerController.kt           # Session-0 Equalizer & preset manager
├── bluetooth/
│   └── HfpBatteryParser.kt              # +IPHONEACCEV parser & reflection fallback
├── data/
│   └── AppPreferences.kt                # SharedPreferences persistence & StateFlows
├── lifetime/
│   ├── BatteryLifetimeEstimator.kt      # Drain-rate learning & shut-off prediction
│   └── ChargeReminderScheduler.kt       # 8:00 AM AlarmManager & boot/update receiver
├── office/
│   ├── GeofenceTransitionReceiver.kt    # Geofence ENTER / DWELL / EXIT receiver
│   ├── OfficeGeofenceManager.kt         # Play Services GeofencingClient & Wi-Fi SSID
│   └── OfficeVolumeController.kt        # 10% STREAM_MUSIC lowering & exit restore
├── service/
│   └── EarbudMonitorService.kt          # Foreground service, HFP/Wi-Fi & usage tracking
├── ui/
│   ├── components/
│   │   ├── BouncyAnimations.kt          # Spring press modifiers & floating tab bar
│   │   ├── EarbudsIllustration.kt       # Custom Canvas orange earbuds model
│   │   ├── GateMapPickerDialog.kt       # Interactive OpenStreetMap pin & radius picker
│   │   ├── OfficeGateCard.kt            # Gate tab controls & permission flows
│   │   └── VerticalEqFader.kt           # Interactive 5-band vertical faders
│   └── theme/Theme.kt                   # Adaptive light/dark Apple-style palette
└── widget/
    └── BatteryWidget.kt                 # Jetpack Glance home-screen widget
```
