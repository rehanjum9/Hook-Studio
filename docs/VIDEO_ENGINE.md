# Offline renderer

The app starts a stripped, position-independent FFmpeg executable extracted from the APK's ABI-specific native library directory. It runs under the app UID. There is no FFmpegKit dependency. The build pins FFmpeg 7.1.5 and the 2019-12-17 stable x264 snapshot with SHA-256. The script uses NDK r27c, API 26, 16 KiB page alignment, and a reduced set of local protocols and codecs. Reassess dependency security before wider distribution. The child uses software decoding and CPU filters. On Android 10+ it can try a hardware AVC encoder advertised for the size, rate and NV12 layout. If unsupported, timed out or invalid, the export uses two x264 threads. This is more portable across codecs but can be slow, especially for 1080p60.

### Timing

Input seeking uses the hook start in seconds. Source trimming discards frames at and after the selected duration before padding or frame-rate conversion. Padding supplies frames for sparse input. The hook is rounded to the nearest output frame. The last selected source frame is mapped into the last hook tick and cloned for the full preset. A fractional final video frame is rounded up to include the end of the preset. At 24 or 25 FPS, 0.1 s steps sometimes require rounding by part of a frame. The overlay is offset to the cut, with compositing disabled before it. Output uses square pixels, H.264 yuv420p, AAC stereo at 48 kHz, and MP4 fast start. The two audio segments are individually resampled, padded or replaced with silence, volume scaled and trimmed to sample counts before concatenation. Preset audio uses its original duration. A shorter audio track ends in silence.

### Custom freeze

An optional per-clip still stores the source presentation time in microseconds, scale and offsets in output canvas units. Older clips have no override. MediaExtractor supplies the sorted presentation times inside the half-open selection. The preview and export both seek with the same FFmpeg input arguments. The extra input supplies one frame, cropped to the visible area, scaled and padded with black. A frame-count gate composites that canvas at the first tick after the hook. The preset is composited last. Audio and total duration remain independent of this choice.

### Media compatibility

Use SDR square-pixel H.264/AAC MP4. MOV, MKV and WebM require both Android metadata/playback support and FFmpeg decoder support. The reduced build includes HEVC, MPEG-4, VP8/9 and selected audio decoders. Import probes the metadata and decodes a frame. Later damage, unsupported audio or a missing Android decoder may still fail. HDR tone mapping, unusual edit lists, nonsquare pixels, arbitrary timestamp gaps and exotic rotations are unverified.

Use 8-bit RGBA PNG or animated PNG (APNG) for alpha. PNG headers and frame delays are read directly, then FFmpeg decodes pixels to RGBA. Alpha survives scaling and opacity multiplication through yuva420p compositing. Still PNG lasts eight seconds. Animated PNG plays once for the summed frame delays. No APNG audio. Standard Android WebM playback does not establish alpha availability. The built-in VP8/VP9 video path is treated as opaque. For example, convert a transparent VP9 video on a computer with a libvpx-enabled FFmpeg:

    ffmpeg -c:v libvpx-vp9 -i layer.webm -vf fps=30,format=rgba -plays 1 -f apng layer.png

Check the result against the slate preview. A PNG sequence can be converted with:

    ffmpeg -framerate 30 -i frame%04d.png -vf format=rgba -plays 1 -f apng layer.png

For a green video, Auto examines a 20 × 20 sample grid on three frames. A green majority of sampled frames enables keying. Increase similarity to remove more colors, softness to blend the edge and spill suppression to reduce green fringes. A six-digit RGB key can replace pure green. Check the preview for legitimate green foreground details.
