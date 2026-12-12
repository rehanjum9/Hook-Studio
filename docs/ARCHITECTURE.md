# Architecture

MainActivity hosts four Compose sections. StudioModel owns screen selection, preset drafts and import coroutines. ACTION_OPEN_DOCUMENT returns content URIs. The importer streams each source once into a UUID file, probes it and makes a PNG thumbnail. Files do not rely on long-lived provider permissions. Storage grows with the batch.

Model.kt holds immutable session values. Studio serializes the current session with Gson via one conflated channel and AtomicFile. Revisions allow ExportService to wait until the snapshot is on disk before encoding. A process death can lose very recent unsaved input. Interrupted active jobs require manual retry. Waiting jobs resume on opening the app unless paused. Clearing history never deletes a Gallery video. Cleanup excludes all files referenced by clips, presets and job snapshots.

ExportService is a single sequential foreground consumer. Android 15 uses mediaProcessing, Android 10–14 use dataSync, and older devices use the basic foreground service API. Android may limit runtime. Disabling background starts lets the current job finish. Forced stops and shutdowns interrupt work. A crash during publication may leave an unpublished row or a completed file before the queue records success. Check Gallery before retrying.

Renderer implements RenderEngine. Graph constructs the same arguments used by the host tests. Each export runs in an isolated child process with file and pipe protocols only. Cancellation terminates that process. Files are validated privately before MediaStore publication. Android 8–9 use a hidden temporary file, rename and media scan.
