# Validation and known limitations

## Local verification
- Node protocol unit tests: presence freshness, UID path validity, TURN validation, ICE normalization and signaling failure classification.
- React/Vite production bundling checked with installed dependencies. This checks build syntax and imports, not live Firebase or Safari behavior.
- JSON, XML and workflow syntax checks passed; protocol field names match across Android, browser and rules. The Firebase Realtime Database emulator (v4.11.2) also passed all 19 assertions in web/integration/rules.mjs: authorized owner access, anonymous and cross-owner denial, candidate/heartbeat/relay validation and orphan session rejection. The first local run stalled because of environment proxy settings; rerunning with proxy variables unset succeeded. This does not prove production deployment or media connectivity.
- No Android SDK/Gradle runner or Samsung physical device available in the development environment. The APK has **not been compiled, installed or device-tested** here. The workflow is provided to perform the build, manifest/ABI/signature checks on GitHub and repeats the web and Firebase rule tests.
- Firebase cloud deployment and Vercel deployment require the owner's accounts. No account, configuration or secret was created or obtained.
- Downloaded and inspected the pinned WebRTC AAR: its manifest minSdk is 21 and it includes armeabi-v7a and arm64-v8a native libraries; checked the Java callback method signatures. Downloaded Firebase Auth and Realtime Database AARs: their manifests declare minSdk 19 and 14 respectively. API 23 is the app minimum; full dependency merging, installation and Camera1 behavior still require the APK build and physical J7. SDK versions are pinned for older-device compatibility, not represented as the newest security-patched versions.

## Physical acceptance checklist
- [ ] GitHub Android build green, app-debug APK artifact available, minimum SDK 23 and ARMv7 native library checked.
- [ ] GitHub web build and Firebase rule tests green.
- [ ] Samsung installation, email/password sign-in, camera permission granted.
- [ ] Enable from visible Activity, persistent notification appears, online status on viewer.
- [ ] Live view for 10 minutes on same Wi-Fi; confirm rear camera, picture orientation, acceptable frame rate and temperature.
- [ ] Stop view and confirm camera hardware is released; re-start and confirm video.
- [ ] Switch to front camera / 360p or 720p by disabling and re-enabling locally.
- [ ] Screen off 15 minutes with live view, then screen off while idle and start from viewer. Confirm behavior on this specific Samsung ROM.
- [ ] iPhone cellular test; repeat from another WAN. If necessary configure TURN, confirm connection.
- [ ] Close Safari abruptly / disconnect viewer network; confirm capture releases after about 45–55 seconds when heartbeats stop (timing depends on scheduling).
- [ ] Disconnect and reconnect Samsung Wi-Fi; confirm online status recovers and a fresh session can be opened.
- [ ] Open second viewer: verify busy response; first viewer continues.
- [ ] Sign out / disable on phone; camera stops. Reboot: manually enable.
- [ ] Verify anonymous and unrelated Firebase account cannot read owner path, SDP or TURN data.
- [ ] Retest after 1 hour and overnight with ventilation and battery health monitoring.

## Scope and design tradeoffs
This is a video-only MVP with owner authentication, one enabled camera and one active viewer, local quality/front-rear selection, optional relay settings, local snapshot and network reconnect handling for Firebase. Automatic video reconnection is bounded; if a session fails, the viewer starts a new one. No audio, remote flash/zoom, event detection, recording, continuous loop storage, cloud notifications or multiple cameras. Implement those only after confirming core video works reliably. Frame dimensions are requested; sensor/capture hardware may choose a nearby supported size. No always-on or guaranteed network/thermal performance promise. The debug APK should only be installed privately, not released to a store. 
