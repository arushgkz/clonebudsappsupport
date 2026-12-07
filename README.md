# CMF Buds Companion

**A clean, native Android companion app for classic Bluetooth earbuds.**  
Built with Kotlin, Jetpack Compose, and Jetpack Glance for earbuds without an official app.

---

## Highlights

### Orange Buds Showcase & Battery
- **Hardware-inspired UI** — Sculpted Left & Right matte orange earbud model with live connection indicator and rounded battery gauge.
- **Classic HFP `+IPHONEACCEV` Battery** — Listens directly for Apple HFP vendor-specific AT events (`companyid.76`, key `1`, `0–9` mapped to `10%–100%` in 10% steps).
- **Safe Fallbacks** — Uses `ACTION_BATTERY_LEVEL_CHANGED` and `BluetoothDevice.getBatteryLevel()` reflection wrapped in `try/catch`, with persisted state across restarts.
- **Always in Reach** — Live updates inside the app, an ongoing foreground notification (`connectedDevice`), and a **Jetpack Glance** home-screen widget.

### Sound & Equalizer
- **Studio-Style 5-Band EQ** — Vertical interactive faders for `android.media.audiofx.Equalizer` on the global audio mix (Session `0`).
- **Built-In Presets** — `Flat`, `Bass Boost`, `Vocal`, `Treble`, and `Custom` (persisted and automatically re-applied on reconnect).
- **Transparent Behavior** — Phone-side EQ only; the earbuds' internal firmware EQ cannot be modified over classic HFP/A2DP, and players using hardware audio offload may bypass Session `0`.

### Background Sounds (Acoustic Masking)
- **Real-Time Synthesis** — Click-free stereo **Brown**, **Pink**, and **White** noise generated in Kotlin via `AudioTrack` (`44.1 kHz`, `USAGE_MEDIA`).
- **Mixes Underneath Media** — Plays alongside music or video with an independent **Masking Level** slider and automatically pauses if the earbuds disconnect.
- *(Note: True anti-phase ANC requires microsecond-level DSP on earbud microphones and cannot be implemented over Bluetooth due to ~50–200 ms audio latency.)*

---

## Requirements

- **Android**: `minSdk 26` (Android 8.0+) · `compileSdk` / `targetSdk 34` (Android 14)
- **Permissions**:
  - `BLUETOOTH_CONNECT` (Android 12+) — read connection state and HFP battery broadcasts
  - `POST_NOTIFICATIONS` (Android 13+) — ongoing battery status notification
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
3. Install directly onto a connected device (USB or wireless ADB):
   ```bash
   ./gradlew installDebug
   ```

---

## Project Layout

```text
app/src/main/java/com/cmfbuds/companion/
├── MainActivity.kt                      # Compose UI & runtime permissions
├── audio/
│   ├── AmbientNoisePlayer.kt            # Real-time Brown/Pink/White noise synth
│   └── EqualizerController.kt           # Session-0 Equalizer & preset manager
├── bluetooth/
│   └── HfpBatteryParser.kt              # +IPHONEACCEV parser & reflection fallback
├── data/
│   └── AppPreferences.kt                # SharedPreferences persistence & StateFlow
├── service/
│   └── EarbudMonitorService.kt          # Foreground service, receivers & auto-EQ
├── ui/
│   ├── components/
│   │   ├── EarbudsIllustration.kt       # Custom Canvas orange earbuds model
│   │   └── VerticalEqFader.kt           # Interactive 5-band vertical faders
│   └── theme/Theme.kt                   # Adaptive light/dark Apple-style palette
└── widget/
    └── BatteryWidget.kt                 # Jetpack Glance home-screen widget
```
