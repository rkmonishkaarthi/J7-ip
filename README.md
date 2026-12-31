# J7 IP Camera • v1.0 source project

Private, video-only Android camera + browser viewer. Designed for one Samsung Galaxy J7 Prime and one owner, with Android API 23 (6.0) as the minimum and 480p/15 fps as the default. No microphone access, no cloud video storage, no ads, no inbound/router ports. An enabled foreground service displays a notification and waits for an owner-authenticated viewing session. 

## Architecture
- Android native Kotlin, Camera1 texture capturer for older devices, WebRTC encoder factory (hardware where supported, software fallback), foreground service and wake lock.
- Firebase Email/Password auth, Realtime Database for presence, SDP/ICE signaling, heartbeat and optional TURN settings. Owner UID rules; same account on both devices. Firebase never receives live video frames.
- React / Vite viewer on Vercel; Safari supports inline WebRTC viewing. One live viewer; a competing request shows busy. Snapshot downloads on viewer device; no local or cloud continuous recording.
- WebRTC tries direct peer-to-peer communication using STUN. A working TURN relay is needed on some restrictive mobile, corporate or carrier NAT networks. TURN carries encrypted media and may cost money.

Read **SETUP-IPHONE.md** for complete steps. Read **TESTING.md** for validation and limitations. Start with a private GitHub repository.

## Repo layout
```
android/                    Android Gradle project
web/                        Viewer, package lock, unit and rules tests
database.rules.json         Owner-only Realtime Database rules
firebase.json                Firebase emulator configuration
.github/workflows/build.yml  Manual GitHub Actions build, tests, APK artifact
SETUP-IPHONE.md              Mobile-only setup
TESTING.md                   Validation / device test plan
```

## License and third-party software
Project source is provided for your use and modification. Firebase, WebRTC, React and Vite are separately licensed dependencies; respect their licenses. APK is a private debug build, not a Google Play distribution.

## Privacy and security
Use a strong unique password and do not share the GitHub account. No self-registration UI; create your owner account in Firebase Console. Firebase config identifies your project and is not an admin credential; rules enforce access. Never add a service-account key to the app, dashboard or repository. TURN credentials are readable by the signed-in owner and Firebase project administrators; use dedicated limited credentials and rotate them. Do not use a TURN provider master API key or shared secret as the client credential. Old Android versions and pinned compatible SDKs may lack later security fixes. Keep the J7 isolated from sensitive network resources, restrict installed apps and do not use it for sensitive monitoring. Only monitor places where you have permission and notify people as appropriate.
