# Editor design

Graphite surfaces and mint actions separate the editor from yellow timing controls. A white play glyph in selection corners identifies the app. The system splash uses the icon without a timer. The app uses Android system typography and dark mode.

The filmstrip draws the visible portion of a clip on a canvas. A single retriever samples visible times off the UI thread. Each cell draws the nearest available frame from a cache of up to 96 samples plus the import poster. Pinching and scrolling keep drawing while the decoder catches up. Every clip starts with both yellow edges visible. Each edge trims independently in 0.1 s steps. Tap to seek. Drag a selection narrower than the viewport to move it. Drag outside the selection or across a fully covered viewport to pan. Pinch to zoom around your fingers or use the zoom slider and buttons. Manage opens a sheet for volume, reordering and removal.

Freeze frame opens a separate canvas that follows the export aspect ratio. It shows the selected still under the preset’s first frame. Drag, pinch, zoom or adjust height. Exposed areas are black. Center resets placement and zoom. Auto last also clears the frame override. Apply stores the new setting on this clip.

Presets use a representative keyed frame on a slate background. Pinch to size, drag within available space, or adjust normalized sliders. A fitted layer spanning the whole width has no horizontal travel until resized. Preview renders the current preset to a low-resolution clip. The editor itself previews source playback, not the final composite. Reduced animations removes the section crossfade, zoom button easing and progress interpolation.
