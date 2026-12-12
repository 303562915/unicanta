# TelemetryCleaner embedded module

This module embeds the Android application experience from [Eynnzerr/TelemetryCleaner](https://github.com/Eynnzerr/TelemetryCleaner), pinned to upstream commit `1c32a45` for this import. Its MIT license is kept in [`LICENSE`](LICENSE).

The original screens, package directory, Shizuku/Root/Dhizuku operations, scheduled cleanup, history, settings and resources remain in this module. Integration-only changes are limited to:

- hosting its original `MainActivity` inside UniCanta instead of declaring it as the launcher;
- sharing UniCanta's existing Android application/process and initializing the feature's Koin graph there;
- keeping UniCanta release/debug package IDs in the destructive-operation protection list.
