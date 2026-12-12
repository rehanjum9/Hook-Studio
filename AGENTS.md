# Working on Hook Studio

Keep user inputs local. Never include real user media or signing keys in the repository. Use generated test media. Keep filter graph construction independent of Android, pass argument lists directly, and update MediaTest for timing changes. Preserve session compatibility or migrate explicitly. Offer a recovery path for interrupted jobs. Build instructions are in docs/BUILD.md. Run the media suite, lint, and both APK assemblies. Record which host, emulator and device checks ran in DEVELOPMENT_STATUS.md.
