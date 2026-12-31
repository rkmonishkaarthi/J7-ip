# Setup using just your iPhone and Samsung J7 Prime

You need your own GitHub, Firebase (Google) and Vercel accounts. You do not need Android Studio, a PC or a payment card for normal personal free-tier setup. Free allowances and availability can change. Do not enter or share account passwords in ChatGPT.

## 1. Check the Samsung
Open Settings → About phone → Software information. Confirm Android 6.0 or later (API 23+), sufficient free storage and working Google Play services. If possible install the latest official update available for your variant. Check that rear camera works in the native Camera app; inspect the battery for swelling, overheating, or damage. Stop using a damaged device. Start with Wi-Fi and the 480p default.

## 2. Create a GitHub repository using your iPhone
1. In Safari open https://github.com/new and sign in. Use Request Desktop Website if buttons are missing.
2. Create a **private** repository named `j7-ip-camera`, initialize it with README, and create it.
3. Open Code → Codespaces → Create codespace on main. Free personal Codespaces quota may be limited. Use Firefox/Chrome/Safari desktop site if needed.
4. In the browser editor open the terminal (menu Terminal → New Terminal). It should be at the new repository root e.g. `/workspaces/j7-ip-camera`.
5. Download the companion **J7-Mobile-Installer.txt** on your iPhone, open it in Files, select all and copy the plain-text command. Paste it into the Codespaces terminal and press Return. It extracts the source tree into the current repo; it never uses your credentials or uploads anything. Keep this separate from existing projects, because it replaces the default README.
   - Alternate: download and unzip the source archive on your iPhone; use Codespaces Explorer's Upload command to upload the archive itself (if available), then run `unzip -o J7-IP-Camera.zip` from the repo root. The archive has files at its root, not an extra enclosing folder. Do not commit the archive.
   - If copy/paste is difficult in Files, open the installer in a plain-text editor or use the iPhone's desktop web interface; paste only into your own new Codespace's terminal.
6. In terminal run:
   ```sh
   git status --short
   git add .
   git commit -m "Add private J7 camera project"
   git push
   ```
   If GitHub rejects the push because the Codespaces token cannot create workflows, commit everything *except* the workflow from a new repo state (or reset the unpushed commit with `git reset --soft HEAD~1`, then `git reset -- .github/workflows/build.yml`, commit and push), then use GitHub's web **Add file → Create new file** with the exact path `.github/workflows/build.yml` and paste its contents from Codespaces. Do not use a public repository to work around permissions. Confirm all files are there. Stop the Codespace after setup to preserve free usage.

## 3. Create the Firebase project
1. Visit https://console.firebase.google.com/ in Safari (desktop website if needed). Add a new project, e.g. `monish-j7-cam`. Analytics is not needed. Leave billing on Spark.
2. Build → Authentication → Get started → Sign-in method → Email/Password → enable Email/Password (not email link).
3. Authentication → Users → Add user. Specify an email you control and a long unique password. Both camera and viewer use this exact owner account. Do not make a new account in each app. No signup page is included.
4. Build → Realtime Database → Create Database. Choose a nearby supported region, e.g. Singapore, if available; use **Locked mode**. Copy the database URL exactly (it may end in `.firebasedatabase.app` or `.firebaseio.com`).
5. In Realtime Database → Rules, replace the entire editor contents with the contents of `database.rules.json` from your repo, then Publish. Never use public test-mode rules.
6. Verify Rules Playground if available: anonymous read/write to `/owners` must fail. The project-specific UID path is private.

## 4. Register the Android application and build the APK
1. Firebase Project settings (gear) → General → Your apps → Android icon.
2. Android package name: **com.monish.ipcamera** exactly. App nickname optional. SHA-1 not required for email/password. Register app.
3. Download `google-services.json` AFTER creating Realtime Database. Open it in Files/plain text and verify it includes `project_info.firebase_url`. If missing, redownload after database creation.
4. In your private GitHub repo: Settings → Secrets and variables → Actions → New repository secret. Name: **GOOGLE_SERVICES_JSON**. Value: the entire JSON contents (not the filename). Save. This is Firebase's client config, not a service-account JSON. If copying from iOS Files proves difficult, upload the downloaded JSON to Codespaces temporarily, open it in the editor, copy its contents, then remove the file from the Codespace. Never commit it.
5. Optional for seamless future APK updates: create a persistent private debug signing key from a trusted Codespace with Java installed:
   ```sh
   keytool -genkeypair -keystore /tmp/j7-debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Private Camera,C=IN"
   base64 -w0 /tmp/j7-debug.keystore; echo
   ```
   Copy the base64 output into an Actions secret named `ANDROID_DEBUG_KEYSTORE_B64`. Keep it private; delete the temporary key file after saving and securely retain a backup if you intend to use it again. If you skip this, each hosted runner can generate a different debug signing key, so an update may require uninstalling the old app (which deletes its app data). This is private testing, not production signing.
6. GitHub repo → Actions → Build J7 Camera → Run workflow → main → Run workflow. Enable Actions if requested. Wait for the Android and web jobs. The Android job assembles an APK and checks API level, ARMv7 library and signature. The web job builds the viewer and runs security-rule emulator checks.
7. Open the finished run → Artifacts → `J7-Camera-APK` (available 7 days). Download directly on the **Samsung** in Chrome after signing into GitHub, or download on the iPhone and transfer privately via your own Google Drive/other trusted file transfer. The downloaded artifact is a ZIP; extract it to obtain `J7-Camera.apk`. Never distribute the APK publicly.
8. Samsung Settings → Security or Biometrics and security → Install unknown apps (on Android 8), or Security → Unknown sources (Android 6/7). Permit installation only for the chosen trusted file manager/browser. Install the APK and turn the permission off again. You do not need Developer Options or USB debugging. If Android says incompatible, share the exact error and the Android version; don't bypass compatibility checks.
9. Open J7 IP Camera → sign in → choose rear camera/default 480p → Enable camera → grant camera permission. Keep the persistent notification visible. Screen-off performance requires physical testing. If the camera service is killed, reopen the app and enable it manually. Start from the visible app, not a background launcher.

## 5. Deploy the web viewer from iPhone
1. In the same Firebase Project settings → General → Your apps → Web icon (</>) → Register app (Firebase Hosting not needed).
2. Copy the values from the web config: apiKey, authDomain, databaseURL, projectId, appId. If databaseURL is absent, use the URL from step 3.
3. Sign in at https://vercel.com/new → import this private GitHub repo. Grant Vercel access only to this repository. Set **Root Directory = web**, Framework = Vite. Build command `npm run build`, output directory `dist`; install command default (lockfile present).
4. Add these five environment variables in Vercel Project Settings → Environment Variables. Add them to Production (and Preview if you need previews). Do not wrap values in quotes.

| Vercel variable | Firebase config value |
|---|---|
| VITE_FIREBASE_API_KEY | apiKey |
| VITE_FIREBASE_AUTH_DOMAIN | authDomain |
| VITE_FIREBASE_DATABASE_URL | databaseURL |
| VITE_FIREBASE_PROJECT_ID | projectId |
| VITE_FIREBASE_APP_ID | appId |

5. Deploy or redeploy after environment variables are saved. Open the generated HTTPS URL. For Firebase Auth settings, add the exact Vercel domain under Authorized domains if required.
6. Sign in with the same email/password as the Samsung app. When the camera is enabled and connected, the dashboard shows Online. Press Start live view. Stop when done; the camera stops capturing.
7. Save the site to your iPhone Home Screen via Safari Share → Add to Home Screen.

## 6. Test worldwide access (no public camera port)
1. Test the iPhone on the same Wi-Fi first. Verify video, stop, start again, and snapshot.
2. Keep the J7 on Wi-Fi. Turn Wi-Fi OFF on the iPhone and use mobile data. Open dashboard and start video.
3. If it works, direct or relayed WebRTC connectivity works for that network pair. If it times out, a TURN relay may be required. STUN alone cannot guarantee worldwide access, regardless of Firebase/Vercel availability.
4. Obtain a trusted TURN service account with an appropriately limited quota. Check that it supports browser + native WebRTC and that credentials will be valid for the viewing period. In dashboard → Configure TURN relay, enter its URL (for example, `turns:YOUR-RELAY:443?transport=tcp`), dedicated username and credential. Save, then start a new viewing session. A TLS/TCP relay on port 443 can help on restrictive networks but isn't universally guaranteed. Your own provider gives the actual URL and credentials.
5. This project does not automatically mint or refresh short-lived TURN credentials; if they expire, generate new limited credentials in your provider and update settings. Never enter your provider's administrative API key. Do not expose RTSP or HTTP camera ports to the internet.

## 7. Samsung reliability settings
- Settings → Battery / Device maintenance (names vary by software version): exclude J7 IP Camera from sleeping apps / battery optimization if this option exists. Keep Wi-Fi enabled during sleep if the device offers it.
- Keep the phone ventilated; avoid direct sunlight, closed boxes and damaged batteries. If the phone gets unusually hot or the battery swells, unplug and stop using it.
- No unattended reboot or force-stop recovery is promised. After reboot manually unlock, open app and enable camera.
- Camera notification has a Disable action. Use it to immediately stop the service. No hidden surveillance or microphone access.
- Browser tabs suspend in background on iOS; stay on the live-view page. A heartbeat timeout ends capture when a viewer disappears. If connectivity drops, start a new session after it recovers.

## 8. Cost
- Firebase Spark Realtime Database: limited free tier, currently 1 GB storage and 10 GB downloads/month documented. Signaling is small; live video is not stored there.
- Vercel Hobby: eligible personal non-commercial hosting, subject to allowances.
- GitHub Actions and Codespaces: limited included usage, private repository minute/storage quotas; stop idle Codespaces.
- Direct media: your own internet data and electricity; no video server needed. TURN relays consume bandwidth and may charge. At 1 Mbps, streaming uses ~450 MB/hour of video per transmitting/receiving endpoint, plus protocol overhead; actual bitrate varies with network/encoder.
- There is no paid server required **to try** the project; guaranteed free access from every network is not possible.

## Reference links
- Firebase Android: https://firebase.google.com/docs/android/setup
- Firebase rules: https://firebase.google.com/docs/database/security/
- Firebase costs: https://firebase.google.com/docs/database/usage/billing
- Android camera foreground services: https://developer.android.com/about/versions/14/changes/fgs-types-required
- GitHub Actions artifacts: https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-workflow-runs/downloading-workflow-artifacts
- Vercel Vite: https://vercel.com/docs/frameworks/frontend/vite
- WebRTC library: https://github.com/webrtc-sdk/android
