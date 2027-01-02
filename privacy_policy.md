# Privacy Policy for UniCanta

## Introduction
This Privacy Policy describes this UniCanta fork of Canta ("we", "our", or "app").
UniCanta is a FOSS (Free and Open Source Software) debloater powered by Shizuku. It also provides community, account, chat and diagnostic features backed by Cloudflare Workers, Pages, D1 and Durable Objects.

## Information Collection and Use
Package operations and device safety-rule matching run on your device. Network features process the data described below.
The optional package-analytics switch controls package event and operation-failure reporting. It does not control community identity, chat, updater diagnostics, tool diagnostics or crash reporting.

### Network connections
The app requests package descriptions, removal-level corrections, update metadata, catalogs and public snapshots from this project's published sources, including GitHub and configured mirrors. If you change a source URL in Settings, requests use that source instead. Downloading images, attachments, APKs or opening catalog links can also contact their hosting providers.
GitHub requests are subject to [GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement). Cloudflare hosts the current community and telemetry APIs and can process request metadata, including IP addresses, under [Cloudflare's privacy policy](https://www.cloudflare.com/privacypolicy/).

### Community, identity and chat
The service uses an installation token and device key to establish an identity, associate contributions and manage device sessions. Identity credentials are processed by the service; credential fingerprints are stored for authentication and abuse controls. Email or recovery credentials supplied for account features are also processed for those features.

Device and profile requests can include model, codename, brand, ROM/version/build, app version, Android ID and a shortened device-key value when provided by the client. The service also records the region supplied by Cloudflare. Some device/profile fields are exposed through community profile APIs.

Plans, posts, comments, votes, recommendations, sponsorship submissions and other contributions send the content and metadata needed by their respective features. Published content and associated public profile fields can be visible to other users. Chat messages and attachments are processed for delivery to the relevant conversation. These features use the service identity and are separate from optional package analytics.

Current request handlers and access rules are published under [`edge/src/`](edge/src/) and [`edge-pages/functions/`](edge-pages/functions/).

### Research Assistant applications (optional)
The service checks your account's check-in history and application status to determine whether you can apply for or open Research Materials. On Android, you can preview the names and package names of installed non-system apps in your current profile. The preview stays on your device until you consent and submit the application.

Submitting sends the displayed list to UniCanta for authorized administrators to check for relevant international apps. Cloudflare D1 stores the list with your account while the application is pending. Approval or rejection clears the list from the application record. The service retains the account, decision and timestamps. Applying again requires a new preview and consent.

### Package analytics (optional, opt-in)
Package analytics is **off** unless you choose "Contribute" during onboarding or enable it in Settings.
When enabled, Canta sends the following to this project's [Cloudflare Workers](https://workers.cloudflare.com/) service, which stores the analytics in Cloudflare D1:

- For **system package events only**: the package name, the event (*uninstalled*, *survived a reboot*, *reinstalled*, *voided*, or *restored*), the uninstall cohort week, and a coarse batch-size bucket (1, 2-10 or 11+ packages uninstalled together).
- The platform Canta runs on (android, desktop or web).
- A coarse **device description**, sent once per request: phone brand, ROM family and major version, and Android API level. Example: `{"brand":"xiaomi","rom":"hyperos","romVersion":1,"sdk":34}`. For uninstalls reported after a reboot, the description recorded at uninstall time is used.

This package-event payload does not include an identity token, install ID, model, build fingerprint, serial number or user-installed app list. The separate diagnostic and community payloads described in this policy can contain more device information. Operation-failure reports are also gated by the analytics switch and can contain the affected package, operation/channel/status, error details and device description, including model and codename.

When analytics is enabled, package events can be sent after uninstall/reinstall operations and after reboot, including through Android's boot-completed background callback. The app compares build fingerprints locally to distinguish system updates from other causes; that fingerprint is not included in the package-event payload. With analytics off, this package-event background reporting does nothing.

What the server stores:

- D1 stores the validated package-event fields above together with a receipt time. Public package scores are derived from the recorded events and existing aggregate data.
- The telemetry routes use proof-of-work challenges and request limits. Their rate-limit records use a hash of the source IP rather than its plaintext value. These records remain operational data and are not a guarantee of anonymity.
- The current Cloudflare service does not promise a fixed automatic deletion period for event or diagnostic rows.

Requests also include a small proof-of-work computation (anti-spam) that is done on your device.

Aggregate package scores and available ROM-specific score snapshots are public. Their current fields and publication rules are defined by the Cloudflare handlers and snapshot implementation under [`edge/`](edge/).

You can disable package analytics at any time in Settings. Disabling it also deletes any locally queued data that has not been sent yet.

The protocol this feature uses is documented in this repository, and a standalone implementation of
it is published under [`server/node/`](server/node). The current Cloudflare implementation and D1
migrations are published under [`edge/`](edge/).

### Diagnostics and crash reports
Updater and tool-operation reports can be sent independently of the package-analytics switch. They can include app/platform/OS versions, stage, outcome, error details, timing/progress and device information such as brand, ROM, SDK, model and codename. Tool reports can also contain configuration paths, diagnostic output and operation counts.

After a crash, the app stores a local report containing the time, app/platform/OS versions and stack trace. On a later startup, it attempts to upload that report with a crash signature and device description to the Cloudflare crash-report endpoint. This upload is independent of the package-analytics switch. A confirmed successful upload deletes the local pending report; a failed upload leaves it for a later attempt. You can also choose to copy a report or open a prefilled GitHub issue.

## App Permissions
Canta requires the following permissions:

- **Shizuku API access**: Required to perform app uninstallation functions without root access. The Shizuku API allows Canta to execute commands with elevated privileges.
- **Package visibility**: Required to see and interact with other installed applications on your device.

The package data available through these permissions supports local package operations, user-submitted plans and the optional package reporting described above.

## Third-Party Libraries & Data Sources
Canta uses the following third-party libraries:

- **Shizuku**: An API that enables apps to perform operations that typically require elevated permissions. We do not share any data with Shizuku developers. For more information about Shizuku's privacy practices, please visit [https://shizuku.rikka.app/](https://shizuku.rikka.app/).

Canta also uses **Universal Android Debloater**'s information about apps (app descriptions and badges), downloaded from GitHub as described above.

Community, identity, chat and diagnostic data are processed by the project's **Cloudflare Workers, Pages, D1 and Durable Objects** services, as described above. External hosting and catalog services process requests made to them.

## Data Storage
Canta stores app descriptions, versions, settings, presets, identity credentials, queued analytics events and pending crash reports on your device. Network features also send and store the data described in this policy on the service.
Public community content and aggregate snapshots can be copied into this repository and public backup mirrors. Deleting a current service record does not necessarily remove earlier public copies.

## Changes to This Privacy Policy
If needed, we may update our Privacy Policy from time to time.
Thus, you are advised to review this page periodically for any changes.
We will notify you of any changes by posting the new Privacy Policy on this page.

## Contact Us
If you have any questions or suggestions about this Privacy Policy, do not hesitate to contact us through our GitHub repository at [https://github.com/303562915/unicanta](https://github.com/303562915/unicanta).
