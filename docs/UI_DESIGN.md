# Editor design

Graphite surfaces and mint actions separate the editor from yellow timing controls. A white play glyph in selection corners identifies the app. The system splash uses the icon without a timer. The app uses Android system typography and dark mode.

The timeline displays only visible thumbnail cells, with a 96-entry in-memory cache and two simultaneous decoders. Every clip starts with both yellow edges visible. Each edge trims independently in 0.1 s steps. Tap to seek. Drag a selection narrower than the viewport to move it. Drag outside the selection or across a fully covered viewport to pan. Pinch to zoom around your fingers or use the zoom slider and buttons. Manage opens a sheet for volume, reordering and removal.

Presets use a representative keyed frame on a slate background. Pinch to size, drag within available space, or adjust normalized sliders. A fitted layer spanning the whole width has no horizontal travel until resized. Preview renders the current preset to a low-resolution clip. The editor itself previews source playback, not the final composite. Reduced animations removes the section crossfade and progress interpolation.
