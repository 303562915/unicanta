# TelemetryCleaner embedded module

This module embeds the Android application experience from [Eynnzerr/TelemetryCleaner](https://github.com/Eynnzerr/TelemetryCleaner), synced to upstream **v1.7**, commit `c057ec15de7626c2913a57e571efd32ca1feffce` (2026-12-16). Its MIT license is kept in [`LICENSE`](LICENSE).

The original screens, package directory, Shizuku/Root/Dhizuku operations, scheduled cleanup, history, settings and resources remain in this module. Integration-only changes are limited to:

- hosting its original `MainActivity` inside UniCanta instead of declaring it as the launcher;
- sharing UniCanta's existing Android application/process and initializing the feature's Koin graph there;
- keeping UniCanta release/debug package IDs in the destructive-operation protection list.

## v1.7 automatic cleanup behavior

Automatic cleanup now follows successful manual uninstalls recorded per Android profile serial number, instead of the v1.6 fixed package list. Restoring or disabling a component removes its automatic-cleanup record. Pre-v1.7 manual uninstalls have no such record and are not inferred during upgrade; the monitoring switch alone does not enroll those components.
