# Verification

Use the [build instructions](BUILD.md). Set MEDIA_TESTS=1 so the FFmpeg tests run. Add --rerun-tasks if the previous test invocation skipped them. Results appear in app/build/reports/tests/testDebugUnitTest. Lint writes app/build/reports/lint-results-debug.html.

SessionTest checks full imports, independent handles, editor reset, old sessions, clamping, preset validation, serialized state, snapshots, job ordering and recovery, retry limits, dimensions, unique names and the automatic next selection.

MediaTest invokes the app's Kotlin argument builder against host FFmpeg. The generated source switches from red to blue to white. A 1–4 second hook must end on blue. Every one of the following 60 frames at 30 FPS is checked away from the overlay and at its center. The tests exercise keyed green, partially transparent animated PNG, full preset playback, 440 and 880 Hz tones, silence, AVC/AAC track identity, frame count, dimensions and duration. A separate silent variable-frame-rate fixture has a deliberately sparse region near the seek and turns white at the exclusive end. Its 3.1 second hook is exercised at 24, 25 and 60 fps. A single blue frame before the cut checks the freeze with 7, 8.339, 9 and 10 second presets, including audio and color checks near the end. A single red source sample on blue tests manual selection, translation, zoom, uncovered black edges, an unchanged final moving frame, independent preset placement and total frame count. Host testing does not prove Android codec availability.

### Android checks

For a clean emulator use API 32 x86_64. Connect it with adb and run:

    ./gradlew connectedDebugAndroidTest

The manual Actions workflow provisions an emulator. DeviceTest uses the packaged binary and generated test fixtures under app/src/androidTest/assets. It exercises the import options, frame stepping, scrubbing, zoom, repositioning, custom render, reset, device album query, native inspection, composition, Android metadata reading, timeline gestures, selection length, paused queue advance, a settings change, foreground processing and two scoped-storage exports across task dismissal and relaunch. Use a disposable session. The test sets temporary session data and removes its own Gallery export. The video test checks all 240 AVC presentation timestamps independently of overall movie metadata. For the 6-second source it requires 180 hook samples and 60 subsequent samples at 30 fps. Android movie metadata may include one AAC packet (1024 samples at 48 kHz, about 21.3 ms). It does not drive the system document picker. On other API levels grant notifications or legacy storage access if prompted.

### Physical device checklist

- Check Photos and Files with video permission denied. On Android 14+ check limited access and selection expansion. Compare album counts, ordering across folders and video thumbnails on a Pixel and a second vendor device.
- Move and zoom a still under a keyed preset. Hide the preset and show it again. Compare the preview with the first exported frozen frame. Trim away the chosen sample and confirm automatic selection.
- Import 1, 10 and 100 local clips. Include portrait rotation metadata, a sub-three-second clip, missing audio, 60 FPS, variable frame rate and corrupt media. Check the reason for each rejection.
- Drag to either boundary, scroll, zoom, change duration and revisit a previous clip. Check current position and source aspect ratio. Rotate and switch tabs.
- Preview and save keyed and RGBA presets. Check soft edges, position, scale, opacity, volume and duration. Duplicate, edit and delete a preset while its snapshot is queued.
- Queue several jobs. Minimize and verify the edit remains. Remove the task from Recents and reopen to verify an empty Editor with background jobs intact. Pause, cancel, retry and force-stop during processing. Confirm snapshot isolation, one active encoder and safe recovery. Repeat with restricted storage, insufficient space and thermal load.
- Inspect Movies/Hook Studio and share a completed MP4. Pull the file and inspect it with ffprobe -show_streams -show_frames. Check last hook frame, first and last overlay frames, audio boundary, color and output orientation. Compare software and hardware results. Measure battery, throughput, memory and gesture frame times before making performance claims.
