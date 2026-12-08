# AUTopsy (proof of concept)

Read-only OBD2 test app: voltage, stored and pending codes, RPM, coolant temperature.
Needs a Bluetooth Classic ELM327-compatible adapter (not BLE or Wi-Fi), paired in Android settings.
It does not clear codes or run tests.

## Build
Push these files to a GitHub repository. Open Actions, run "Build APK", download
AUTopsy-apk and unzip it. Or run `bash build.sh` with ANDROID_HOME set.

## Notes
Independent project, not affiliated with or endorsed by any scan tool maker.
All code written for this project; no third-party code included.
"No codes" covers only what generic OBD2 reports, not every module.
