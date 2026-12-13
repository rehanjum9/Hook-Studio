# Hook Studio 1.2.0 development status

## Implemented

1. Every video opens fully selected. The active clip keeps its own edit when advancing through a batch. The filmstrip has two yellow trim handles, a playhead, tap seeking, pinch zoom, zoom controls and reset. The old duration limits and settings are removed.
2. The selected interval excludes the frame at the end timestamp. By default the last selected frame stays frozen for the duration of the overlay. Preview, progress, output duration, audio and validation use the preset metadata. A static PNG has no timeline and keeps its eight-second default.
3. Launching a new task after a dismissal clears the Editor list. Resuming the existing task and rotating keep the edit. The separate export snapshots, preset library, settings and history survive. Older sessions can still be read.
4. Foreground processing and MediaStore publication continue across task dismissal. Pause stops the next job from starting. Android can still stop the process or impose a service timeout. Check Gallery before retrying an interrupted job.
5. The app works offline on Android 8+ with ARM64 and x86-64 builds. It supports green-screen keying, RGBA animated PNG, overlay positioning and volume, and hardware AVC with x264 fallback.

6. Choose a frame within each trim, step through source samples, zoom from 50% to 300% and pan the frozen image behind the preset. Apply stores this choice in the clip and in subsequent export snapshots. Auto last clears the override. Excluding the chosen time with a trim also clears it.
7. The zoom slider has a wider touch area. Pinch and button zoom reuse the closest available thumbnails while a background decoder requests fresh ones. The filmstrip and trim gestures share a time axis.
8. Imports offer the Android photo picker where available, an older content picker fallback, a local video album browser and Files. The album browser supports scoped video access and Android 14 limited selection.

## Limits and follow-up

- A fresh launch discards any unqueued edits. Source copies stay in private storage until unused imports are cleaned up. Gallery files are separate.
- Output timing is quantized to video frames. The hook uses the nearest output frame and the last partial preset frame rounds up. AAC encoder delay can affect Android movie metadata.
- The still editor previews the first preset frame over the selected still. Later motion can obscure other parts of the picture. Areas uncovered by moving the still are black. Scrubbing decodes the new still after a brief pause. Very long recordings may take time to index. Selections above 1,048,576 samples must be shortened for manual frame selection.
- Device folder counts reflect videos visible to the app in MediaStore. Album names, picker UI, available folders and multi-select limits can vary across devices. The system picker can provide cloud items, subject to the selected provider.
- The editor previews the source. The preset sheet renders the overlay separately at reduced resolution. Actual seek responsiveness depends on the phone and codec.
- Use the physical-device checklist in docs/TESTING.md for ARM64 hardware encoding, Android 15 limits, picker permissions, older storage APIs, interrupted writes, battery restrictions and long queues. No physical device was connected.
- Separate debug builds may have different signatures. Release signing with private credentials remains untested. Review GPL source and signing requirements before distribution.

## Verification for 1.2.0

Linux x86-64 with JDK 17, SDK 35 and Gradle 8.10.2 passed eight session tests and four FFmpeg media tests. The custom still test sampled one red frame from a blue video and checked the unchanged moving section, the independent overlay, exposed black borders and every frame of the hold. Debug and instrumentation APKs assembled. Lint reported zero errors and five warnings about backup configuration, resource qualifiers, storage estimates and Compose offsets. The local APK verified with signature scheme v2, version code 3 and both native binaries.

[GitHub Actions 49143811070](https://github.com/rehanjum9/Hook-Studio/actions/runs/49143811070) built ce6295d, verified the APK signature and passed five Android 12 x86-64 emulator tests. They exercised frame selection, zoom, height adjustment, rendering, Auto last, the import menu, pinch and slider zoom, trim, queue snapshots, scoped album lookup and two Gallery exports across task dismissal. No physical device was attached. Vendor pickers, permission flows, ARM64 performance and on-device gesture frame times remain unverified.

[APK ZIP](https://github.com/rehanjum9/Hook-Studio/actions/runs/49143811070/artifacts/16688054881) · [Native source](https://github.com/rehanjum9/Hook-Studio/actions/runs/49143811070/artifacts/16688573294) · [Emulator reports](https://github.com/rehanjum9/Hook-Studio/actions/runs/49143811070/artifacts/16688756822)

The runner reported SHA-256 `d8fd22a46e6819bb53a5c57a80baf360050658eba61d488e20f26ce644b5a875` for Hook-Studio-v1.2.0-debug.apk before ZIP packaging. Sign into GitHub to download. The artifact is scheduled to expire on March 13, 2027.

## Previous verification for 1.1.0

See docs/TESTING.md for the generated media fixtures and Android checks.

Local Linux x86-64 with OpenJDK 17, Gradle 8.10.2, SDK 35 and FFmpeg 7.1.5 passed all seven session tests and three generated-media tests. Both the debug and instrumentation APKs assembled successfully. Verified APK v2 signing, version code 2 and the two packaged native executables. Offline lint had zero errors and five warnings related to backup policy, SDK qualifiers, storage estimates and Compose offsets.

The media tests cover 7, 8.339, 9 and 10 second video presets, a two-second animated PNG, a one-frame color marker at the cut, keyed video, audio switching and variable-rate inputs. A 60 fps source converted to 25 fps exposed a stall with unbounded padding. The renderer now converts frame rate before a bounded hold. Audio checks sample a full second inside the preset to avoid measuring the AAC splice itself.

[GitHub Actions run 49138889075](https://github.com/rehanjum9/Hook-Studio/actions/runs/49138889075) built revision a21b2d2, verified the APK v2 signature and passed all three Android 12 x86-64 emulator tests. One test dismissed the task during the first of two queued exports, reopened an empty editor with its preset and jobs intact, and verified two readable MediaStore files. Other tests exercised both trim handles, zoom, activity recreation, next-clip selection, settings, native rendering and 240 video timestamps. No physical phone or local emulator was used.

[Debug APK ZIP](https://github.com/rehanjum9/Hook-Studio/actions/runs/49138889075/artifacts/16686289320) · [Native source](https://github.com/rehanjum9/Hook-Studio/actions/runs/49138889075/artifacts/16686825738) · [Emulator reports](https://github.com/rehanjum9/Hook-Studio/actions/runs/49138889075/artifacts/16686293925)

The runner reported SHA-256 `ffd90e33c65faa53a1ee88e0d6c6257064fb14473bbaeb3a7ff73030a527996b` for Hook-Studio-v1.1.0-debug.apk before upload. Artifacts require GitHub sign-in and expire. Use the manual workflow to rebuild if needed.
