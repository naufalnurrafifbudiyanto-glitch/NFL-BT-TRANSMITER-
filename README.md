# NFL BT Transmitter

Android app for forwarding live mono audio from a compatible USB Audio Class sound card to a Bluetooth A2DP output.

## Initial target
- Android 6.0 (API 23) and newer.
- USB audio capture: mono PCM input.
- Bluetooth A2DP output: stereo, with mono copied to left and right.
- Live forwarding, not record-then-playback.
- Adjustable input gain.
- Foreground service to keep transmission running with the screen off.

## Compatibility notes
- The phone must support USB host/OTG and recognize the sound card as a USB Audio Class device.
- Compatibility depends on the phone firmware and sound card; not every combination works.
- Bluetooth A2DP adds latency, so this is not intended for latency-critical live monitoring.
- Pair the Bluetooth speaker in Android Settings before starting transmission.

## Build
The GitHub Actions workflow will build a debug APK. Download it from the workflow run's Artifacts section.
