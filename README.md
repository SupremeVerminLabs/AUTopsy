# AUTopsy (proof of concept, v0.3)

Read-only OBD2 scan and review app for Android. Aimed at repeat-visit ("comeback") cars: it collects what a generic
OBD2 adapter can see, flags things worth a closer look (including problems that have not lit the dash light),
and packages a case file you can hand to an AI model for a second opinion.

**Not tested on a car yet.** Everything below has run only against a simulated adapter.

## What it does
- Full scan: stored, pending and permanent codes, warning light, readiness monitors, VIN, freeze frame, live data snapshot
- Rule-based flags: recently cleared memory, incomplete monitors, fuel trims, charging voltage, slow warm-up,
  overheating, MAP vs barometric, adapter vs computer voltage. Each flag is labeled MEASURED or RULE_OF_THUMB
- Live data with min/max, to catch intermittent values
- Complaint and "already replaced" notes carried into the report
- Saved scans, share as text, JSON case file, or "copy AI prompt + case file" (no API key or network use in the app)
- Demo mode with fake data, clearly marked, for trying the screens without an adapter

## What it does not do
- No clearing codes, no actuator tests, no calibrations, nothing that writes to the car
- Generic OBD2 only: engine and emissions. Not ABS, airbag, body, or manufacturer-specific modules
- Does not talk to a scan tool's own vehicle interface (VCI). It needs its own ELM327-type adapter:
  Bluetooth Classic (paired in Android settings; three connection methods are tried), Bluetooth LE
  (found by an in-app search, needs Location on), or Wi-Fi (default 192.168.0.10:35000). USB is not supported yet
- No recall lookup yet; the AI prompt tells the model not to invent recalls or specifications

## Build
Push to GitHub: the "Build APK" workflow runs the tests and uploads `AUTopsy-apk`. Or run `bash build.sh`
with `ANDROID_HOME` set. Sideloaded builds are signed with a throwaway test key; uninstall before installing a newer build.

## Notes
Independent project, not affiliated with or endorsed by any scan tool maker. All code written for this project;
no third-party code included. "No codes" covers only what generic OBD2 reports.

## v0.4: reading a scan tool's own screens and reports

Some scan tools (like the Autel OTOFIX D1 Lite and its V1 VCI) use a private protocol that AUTopsy cannot talk to directly.
v0.4 adds ways to use what the scan tool already shows, with no adapter and no reverse engineering. All of it is read-only.

1. **Screen capture.** Turn on "AUTopsy screen capture" in Android Accessibility settings (Settings > Accessibility > Installed or
   downloaded apps). A blue **AUT** button floats over every app. Open the scan tool, show a code list or live data screen, and tap AUT:
   AUTopsy reads the visible text, groups it into rows, and keeps it in memory. Long-press AUT to review. Drag it to move it.
   It never taps or types, and it skips password and editable fields. Graphs and screens drawn as images cannot be read.
   On Android 13 and newer, an app installed outside the Play Store may show "Restricted setting": open the app's info page,
   use the menu at the top right, choose "Allow restricted settings", then turn the service on.
2. **Share to AUTopsy.** Share text or a PDF from the scan tool to AUTopsy from its share menu.
3. **Print to AUTopsy.** In Android's printing settings, enable the "AUTopsy (keep as PDF)" print service. Anything printed to it from an app
   that uses Android's print dialog is saved as a PDF inside AUTopsy. A scan tool that sends prints straight to a network printer on its
   own will not show it.

Captured text is labeled `SCREEN_TEXT` in findings and `SCREEN_CAPTURE` in the case file; PDFs go to an AI app with
the case prompt attached, and are labeled `PDF_REPORT`. Captured text is unverified (rows can be scrolled off or mislabeled), and the app says so.
Captures stay in memory only. PDFs stay in app storage (newest 10 kept) and leave the tablet only when you share them.

## v0.5: one-tap hardware test

The big green button on the home screen ("HARDWARE TEST") is meant for whoever is standing at the car. Plug the adapter in, key on, tap it.
AUTopsy tries every paired Bluetooth device (adapters first, scan tool interfaces last), then Wi-Fi at 192.168.0.10:35000, then up to three
nearby Bluetooth LE devices, stopping at the first one that answers. It shows a single-screen readout (verdict, tablet info, what was tried,
and what the car returned) to screenshot, with the full connection log below and a share button. It is read-only, and the VIN is cut to its
last 6 characters on the readout.

## v0.6: Feasibility Lab

The blue **FEASIBILITY LAB** button walks through working out what this tablet will let AUTopsy see. Everything is read-only.

- **Step 1 (look around):** which scan tool and remote apps are installed and what they expose to other apps (exported screens, services,
  data providers, and whether each provider answers a read); report, log and data files on storage (and which text files contain trouble codes);
  share and print options; programs listening on local ports; paired Bluetooth devices and the services they list; and whether other apps'
  system log lines are visible. Android 10 and newer hide much of this, so it mostly matters on older Android (the D1 Lite runs Android 9).
- **Step 2:** turn on screen capture, then tap AUT on scan tool screens. Each capture also records how the screen is built (real text, or
  drawn as a picture) so we know whether reading screens can work at all.
- **Step 3:** Bluetooth deep probe. Connects to each paired device, sends nothing, and records anything it says on its own, plus its
  Bluetooth LE service list.
- **Lab report:** a ROUTES block (YES / NO / ? for each way data could reach AUTopsy) then details, to screenshot or share.

To let AUTopsy see other apps' system log lines (a possible route to the scan tool's traffic), a one-time command from a computer is needed:
`adb shell pm grant io.github.autopsyobd android.permission.READ_LOGS`

