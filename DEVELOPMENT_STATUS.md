# Hook Studio 1.0.0 development status

## Implemented

1. Android 8+ Kotlin/Compose project with adaptive icon, system splash, Gradle wrapper and separate debug and release workflows.
2. SAF multi-selection, private copies, one restored working session, ExoPlayer hook playback, thumbnail filmstrip, zoom controls, draggable selection, 0.1 s steps, clip management and volume.
3. Standalone FFmpeg build for ARM64 and x86-64. Trim before padding, CFR frame count, exact eight-second hold, timed compositing, 48 kHz audio switch and MP4 validation. Hardware AVC when a compatible Android 10+ encoder is advertised, with x264 fallback.
4. Named presets with search, ordering, favorites, duplication, deletion, preview, alignment, direct manipulation, opacity, volume, green detection and adjustable keying. RGBA APNG provides animated alpha. Short videos support hold or loop. Long layers use the first eight seconds.
5. Immutable snapshots, serial foreground queue, measured progress, pause, cancel, retry, recovery on reopening, automatic next clip and Gallery save.
6. Dark four-tab UI, storage management, naming, quality, aspect, haptics and motion controls.

## Limits and follow-up

- The physical-device checklist in docs/TESTING.md remains required before production use. No measured throughput, thermal or 60 FPS guarantee. Test multiple real phones, older storage APIs, interrupted Gallery writes, vendor hardware encoders, low space and long queues.
- One active editing session, English dark theme, button-based timeline zoom, system splash and source-only editor playback. The preset sheet renders a separate low-resolution preview. No full-composition playback before export. Preview and scrub timing depend on device decoding.
- Video inputs require Android-readable metadata and compatible codecs. No direct WebM alpha or PNG sequence import. Use the documented APNG conversion. No dedicated HDR handling, GPU key shader, custom bitrate, active thermal controller or preset thumbnail regeneration for every key change.
- Processing stays on-device. It can be slow. Active jobs interrupted by a process kill require manual retry. Review Gallery before retrying if a save was interrupted. File copies may require substantial free space. Debug signing keys from different machines can differ.
- The release-signing workflow has not been exercised with private credentials. Review native dependencies, GPL source distribution and signing before public distribution.

## Verification

Local Linux x86-64, OpenJDK 17, Gradle 8.10.2, SDK 35 and NDK r27c:

- Built both native executables, assembled debug and Android test APKs, verified the debug APK v2 signature and inspected package, API and ABI metadata.
- Six JVM unit tests plus two generated-media tests passed, zero skipped. FFmpeg 7.1.5 host checks cover real MP4 frames, audio, green key, animated partial alpha, 24/25/30/60 fps and a variable-rate input. The new VFR test exposed a final clone with duration zero at 25 fps. Setting explicit CFR output fixed the duration.
- Local lint finished with zero errors and 14 warnings (dependency versions, backup rules, API resource qualifier, storage estimates and Compose offset optimization).
- No local KVM or connected Android device. No physical device tests run.

[GitHub Actions run 49000519044](https://github.com/rehanjum9/Hook-Studio/actions/runs/49000519044) built revision 507b9e9. The workflow verified the v2 APK signature before upload. All three Android 12 x86-64 emulator tests passed. These covered the packaged binary and 360 video timestamps, timeline drag and duration, paused queue advance, a settings change and a foreground export to MediaStore. A previous test observed 12,021 ms at the container level for the 12-second fixture. The updated check accounts for one AAC packet of padding while independently verifying every video timestamp. The workspace was denied HTTP access to the artifact blob, so the uploaded ZIP was not independently downloaded here.

[Download the debug ZIP](https://github.com/rehanjum9/Hook-Studio/actions/runs/49000519044/artifacts/16627802178) while signed in. The SHA-256 of the extracted APK reported by the runner is `df71720eed801f7d1f88f05641ab392633817a2870add3c9f01a089e69f3d456`. If expired, run Android APK again. Future debug builds have their own checksum.

Next, use the physical device checklist with the real picker and representative media. Verify Android 15 service limits, ARM64 hardware acceleration, background interruption and queue recovery, and profile large batches. Upgrade deprecated GitHub Action versions on a tested branch before the older runtimes are retired.
