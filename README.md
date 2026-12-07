# clonebudsappsupport

Android companion app (Kotlin + Jetpack Compose) for classic Bluetooth earbuds using HFP `+IPHONEACCEV` battery reporting.

## Features
- **Battery Monitor**: Parses HFP `+IPHONEACCEV` vendor events (`companyid.76`) with `ACTION_BATTERY_LEVEL_CHANGED` and `BluetoothDevice.getBatteryLevel()` reflection fallbacks, displayed in-app, in a foreground service notification, and in a Jetpack Glance home-screen widget.
- **Phone-Side Equalizer**: `android.media.audiofx.Equalizer` on global session `0` with `Flat`, `Bass Boost`, `Vocal`, `Treble`, and `Custom` vertical faders, persisted and re-applied on connect.
- **Background Sounds**: Real-time stereo **Brown**, **Pink**, and **White** noise synthesizer for acoustic masking alongside media playback.
