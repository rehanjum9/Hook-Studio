# Troubleshooting

**No artifact.** Check that you are signed into GitHub, select a run for the correct commit and expand Test, lint and assemble. Native compiler and Gradle logs are in build-reports when available. Expired artifacts require a fresh run.

**Cannot install.** Extract the ZIP first. Use Android 8 or later with ARM64 or x86-64. A previous debug key can conflict. Preserve needed work before uninstalling. An uninstall erases all private copies and queued jobs.

**Missing overlay or black background.** A standard MP4 does not store usable alpha. Export RGBA APNG or use a green background. Check opacity, scale and mode, then preview. For fringe artifacts reduce spill or adjust similarity and softness. See [video engine](VIDEO_ENGINE.md).

**Unsupported media.** Try a local SDR MP4 with H.264 and AAC at 30 FPS. Broken timestamps, very large frames and Android decoder incompatibility can cause failures. Reimport from the original if a private copy is damaged. Use Fit to avoid cropping. Try 720p or disable hardware encoding if a device produces bad output.

**Stalled export.** Keep the app open, check queue pause, background settings and free space, and allow notifications. Android can stop foreground work. Reopen the app, check Gallery, then retry interrupted jobs. On Android 8–9 grant storage access. Do not clear app data to free space. Remove old clips, presets and unneeded history, then clear unused imports in Settings. Files newer than a minute are protected.
