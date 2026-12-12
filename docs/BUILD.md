# Build and delivery

A phone only needs GitHub in a browser. In Actions select **Android APK**, then **Run workflow** on main, or open an existing push run. The initial native compile takes several minutes. Open the run summary and download **Hook-Studio-APK**. Extract and install **Hook-Studio-v1.0.0-debug.apk**. If the mobile site hides Artifacts, request desktop mode. You need read access and a signed-in account. A manual run also runs device tests after uploading the APK. Read logs and reports before relying on a build.

For local development use Linux x86-64, JDK 17, curl, make, pkg-config, standard archive utilities and Android command-line tools. Install FFmpeg with libx264 and ffprobe for host tests. Set ANDROID_HOME and accept Android SDK licenses. From the root:

    sdkmanager "platforms;android-35" "build-tools;34.0.0" "build-tools;35.0.0" "ndk;27.2.12479018"
    export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
    scripts/native.sh arm64-v8a x86_64
    MEDIA_TESTS=1 ./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
    adb install -r app/build/outputs/apk/debug/app-debug.apk

The native step is required for real exports. Gradle alone does not generate the executable. No external credentials are required for debug. Do not use an APK missing libhook.so. Keep original files outside the app when testing fresh installs.

### Separate release workflow

Create a protected GitHub environment named release. Require trusted reviewers. Generate and back up a private signing key on a secure computer. Set environment secrets KEYSTORE_BASE64 (base64-encoded keystore with no line breaks), STORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD. Never paste keys in workflow files or commit them. In Actions, select Sign release and dispatch from main. The workflow aligns the unsigned APK, decodes the store only in runner temporary storage, signs and verifies with apksigner, removes the key and uploads a signed ZIP. It does not publish a release. Keep the same key for updates and increment versionCode.

### Redistribution

The standalone FFmpeg/x264 executable is GPLv2 or later. Preserve copyright notices, license texts, build commands and complete corresponding source, including both exact archives, when conveying binaries. Download the native-source artifact alongside the APK and retain it beyond Actions expiration. The release ZIP includes those files. Review applicable licensing and H.264 patent obligations for your distribution. This project does not grant rights in user overlays or footage.
