# Hook Studio

Select. Create. Export. Repeat.

A portrait-first offline Android editor for producing batches of short MP4s. The app copies source media into private storage, then combines a selected hook with an overlay that plays over the last frame or a still you choose for the full preset duration. No account, ads, network upload or watermark.

**Development build** · Android 8+ · ARM64 phones and x86-64 emulators · com.hookstudio.editor

### Get the APK from a phone

Open [Android APK runs](https://github.com/rehanjum9/Hook-Studio/actions/workflows/android-build.yml) in a browser while signed into GitHub. Choose a successful run. Under Artifacts, download **Hook-Studio-APK** and extract the ZIP. Open **Hook-Studio-v1.2.0-debug.apk**. If prompted, temporarily allow installs from your file manager. Disable that access after installation. See [Build](docs/BUILD.md) for manual runs and signing.

### First edit

1. Tap **Import videos**. Select clips using **Photos & Gallery**, **Device folders** or **Files**. Device folders shows local video albums with counts and thumbnails. Tap videos in the order you want, then Add. Only this browser needs library access. For best compatibility use SDR H.264/AAC MP4. Each clip starts fully selected, including clips under three seconds.
2. Tap **+ Preset**. Import a green-screen video or RGBA animated PNG. Check Auto detection, position the layer and preview it before saving.
3. Drag either yellow handle to trim. Pinch the filmstrip or use the zoom slider for precision. Drag a smaller selection to move it. Reset restores the entire clip. The hook playback loops until you disable Loop.
4. Open **Freeze frame**. Scrub within the trimmed selection or step one frame at a time. Drag or pinch the still under the preset, or use Zoom and Height. **Hide preset** temporarily removes the preset from the preview. **Auto last** restores the original behavior. Tap **Apply**. Trimming away the chosen frame returns to Auto last.
5. Tap **Add to Export Queue**. Each tap snapshots one edit and advances to the next unqueued clip. Repeat for each source. Use Exports to pause after the current job, cancel or retry. Look under Movies/Hook Studio in Gallery.

Minimizing keeps the edit. After you dismiss the app from Recents, the next launch opens an empty Editor. Queue your clips before closing. Presets, settings and export history stay saved. The foreground service continues exporting and saving queued videos unless paused or stopped by Android. Check Gallery before retrying interrupted jobs.

Read [status](DEVELOPMENT_STATUS.md) before relying on a batch. Debug builds from separate runners may have different signing keys. Uninstalling clears the private session, presets and queue.

[Architecture](docs/ARCHITECTURE.md) · [Video engine](docs/VIDEO_ENGINE.md) · [Design](docs/UI_DESIGN.md) · [Testing](docs/TESTING.md) · [Troubleshooting](docs/TROUBLESHOOTING.md)
