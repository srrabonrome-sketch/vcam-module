# VCam Module (LSPosed / LSPatch)

An Android virtual camera Xposed module that replaces `Camera1` / `Camera2` preview feeds with a selected local MP4 video or image.

## Building the APK via GitHub Actions

1. Push this repository to GitHub (`main` or `master` branch).
2. Open the **Actions** tab in your GitHub repository.
3. Click the **Build VCam APK** workflow run and download the `VCamModule-debug-apk` artifact.

## Usage (Non-Root Android 13–15 via LSPatch)

1. Install the built `app-debug.apk` on your Android device.
2. Open **VCam Module**, pick a video (`.mp4`) or image, and toggle **Enable Virtual Camera** on.
3. Open **LSPatch Manager**, select your target app, and patch it with **VCam Module** embedded/linked.
4. Install and launch the patched target app.
