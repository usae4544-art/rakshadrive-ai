# RakshaDrive AI — Smart Driver Suraksha Co-Pilot

Bilingual (**English + Hindi/Hinglish**) driver drowsiness, accident, and fire emergency application with custom brand identity, PWA offline mode, standalone single-file HTML bundle, optional Cloud Relay server, and ready-to-build Native Android APK project.

## Research-Backed Detection Pipeline
1. **Drowsiness / Microsleep & Fatigue (`EAR` + `PERCLOS P80` + `MAR`)**:
   - **MediaPipe 468-pt FaceLandmarker** (`Eye Aspect Ratio` + `Mouth Aspect Ratio` yawning + personalized open-eye calibration at `0.76x` baseline) with an automatic offline YCbCr eye-contrast CV fallback and Virtual HUD demo mode.
   - **Stage 1 (`>= 3.0s` continuous eye closure, customizable)**: Loud Web Audio siren/horn/klaxon, bilingual voice warning, screen flash, and vibration.
   - **Stage 2 (`>= 8.0s`, customizable)**: Cancelable grace countdown followed by auto-calls, **WhatsApp + SMS** alerts with live GPS coordinates to relatives, and call to **Nearby Police**.
   - **PERCLOS P80**: Tracks 60-second rolling eye-closure percentage to warn about progressive fatigue early.
2. **Accident Detection**:
   - Evaluates 3-axis accelerometer linear G-force and jerk (`>= 4.0G`, customizable `1.5G–10G`) with cancelable countdown before calling Police, Ambulance, and Relatives.
3. **Fire / Flame Detection (`RGB + YCbCr + Temporal Flicker`)**:
   - Implements Çelik-style RGB + YCbCr flame chrominance filtering paired with temporal luminance flicker detection to prevent static red-object false alarms, dispatching **Fire Brigade (`101` / nearest GPS station)** and alerting relatives.
4. **Full Customization & Safe Modes**:
   - Every threshold, alarm tone, relative contact, service number, routing rule, message template, language (`EN` / `HI`), and automation mode (**Safe Test Mode**, **Live Device Triggers**, **Cloud Relay API**, or **Android Native Bridge**) is customizable.

## Running & Building
```bash
pnpm run build   # Builds single-file public/rakshadrive-standalone.html & syncs Android assets
pnpm test        # Runs unit & integration test suite
pnpm start       # Starts local PWA + optional Twilio/Webhook server at http://localhost:8765
```

## Native Android APK
The `android-app/` folder contains a complete Gradle Kotlin WebView + native `CALL_PHONE` / `SEND_SMS` / WhatsApp bridge project, along with `.github/workflows/build-apk.yml` to compile an installable `.apk` via GitHub Actions or Android Studio.
