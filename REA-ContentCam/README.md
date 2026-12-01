# REA ContentCam — Dual-Camera & Simultaneous 9:16 + 16:9 Android Recorder

Target device: **Xiaomi Mi 11i** (Snapdragon 888 / Adreno 660 / Android 11+ MIUI, `minSdk 30`, `targetSdk 34`).

## Architecture Overview
- **Single-Activity MVVM + Jetpack Compose**: `MainActivity` -> `ContentCamViewModel` -> `CameraScreen` & `GalleryScreen`
- **OpenGL ES 3.0 Compositor (`GlCompositorEngine`)**: Draws the selected layout (Single, PiP, Top/Bottom Split, Side-by-Side) once into a `1920x1920` master FBO texture, then blits twice with independent crop matrices (`portraitHorizontalBias`, `landscapeVerticalBias`) into `MediaCodec` input surfaces.
- **Dual MediaCodec + MediaMuxer + Shared AudioRecord (`DualMediaRecorder`, `SharedAudioCapturer`)**: Single `AudioRecord` + AAC-LC encoder feeds both MP4 muxers with unified `elapsedRealtimeNanos` pause-compensated timestamps. Saves paired outputs to `Movies/REA ContentCam` (`REA_yyyyMMdd_HHmm_portrait.mp4`, `REA_yyyyMMdd_HHmm_landscape.mp4`).
- **Thermal & Concurrent Fallback (`ThermalMonitor`, `CameraCapabilityDetector`)**: Queries CameraX `availableConcurrentCameraInfos` and Camera2 `getConcurrentCameraIds()`, monitors `PowerManager` thermal status, and steps down automatically: `1080p30 Dual+Dual` -> `720p30 Dual+Dual` -> `1080p30 Single+Dual` -> `1080p30 Single+Single`.

## Build Signed Release APK in Android Studio
1. Open `/REA-ContentCam` in **Android Studio Koala / Ladybug / Meerkat** (JDK 17).
2. Let Gradle sync (`AGP 8.6.1`, `Kotlin 2.0.21`, `CameraX 1.3.4`).
3. Go to **Build > Generate Signed App Bundle / APK...** -> select **APK** -> **Next**.
4. Click **Create new...** to create a `.jks` keystore (fill alias, passwords, validity >= 25 years).
5. Select **release** build variant, enable **V2 (Full APK Signature)** (and V3 if available), and click **Create**.
6. Output APK path: `app/release/app-release.apk`.

## Sideload on Xiaomi Mi 11i (USB Debugging + ADB)
1. On Mi 11i: **Settings > About phone** -> tap **MIUI version** (or **OS version**) 7 times to unlock Developer Options.
2. **Settings > Additional settings > Developer options**:
   - Enable **USB debugging**
   - Enable **Install via USB** (requires Mi Account sign-in on MIUI)
   - Enable **USB debugging (Security settings)** if prompting permissions via ADB
3. Connect USB-C cable, select **File Transfer (MTP)**, and accept the RSA fingerprint prompt.
4. Run:
   ```bash
   adb devices
   adb install -r app/release/app-release.apk
   ```
5. First launch on MIUI: open **Settings (gear icon) > Xiaomi Mi 11i / MIUI Battery & Autostart Setup** to disable Battery Saver restrictions and enable Autostart.
