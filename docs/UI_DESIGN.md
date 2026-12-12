# Editor design

Graphite surfaces and mint actions separate the editor from yellow timing controls. A white play glyph in selection corners identifies the app. The system splash uses the icon without a timer. The app uses Android system typography and dark mode.

The timeline displays only visible thumbnail cells, with a 96-entry in-memory cache and two simultaneous decoders. The yellow window is the drag target. Scroll uncovered filmstrip space, or zoom out with minus for long clips. Plus zooms in for fine positioning. Manage opens a sheet for volume, reordering and removal.

Presets use a representative keyed frame on a slate background. Pinch to size, drag within available space, or adjust normalized sliders. A fitted layer spanning the whole width has no horizontal travel until resized. Preview 8s renders the current preset to a low-resolution clip. The editor itself previews source playback, not the final composite. Reduced animations removes the section crossfade and progress interpolation.
