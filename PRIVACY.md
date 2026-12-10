# Privacy

KArchiver is an offline archive manager. This document states what the app
does with your data — and, more usefully, what it cannot do.

## What KArchiver collects: nothing

- **No network access.** The app does not request the `INTERNET` or
  `ACCESS_NETWORK_STATE` permissions. There is no HTTP client, no analytics
  SDK, no crash reporter, no update checker, no ad SDK — in gradle, in the
  manifest, anywhere. Verify with: `grep -ri "firebase\|sentry\|crashlytics\|analytics" .`
- **No identifiers.** No install ID, no device ID, no advertising ID.
- **No telemetry, ever.** No events, no pings, no background reporting.
- **History stays on your device.** Recents/history live in a local database
  inside the app's private storage; erasing app data erases history.

## What the app can see

- **All files access (`MANAGE_EXTERNAL_STORAGE`)** is what lets an archive
  manager browse anywhere — it is the whole point of the app. You may deny
  it: the app falls back to SAF and works inside a storage tree you grant.
- **Shizuku / root** are optional elevation engines for restricted paths
  (`/Android/data`, system folders). They run on your device, activated by you.
- **Installing APKs** commits a `PackageInstaller` session; Android always
  shows its own confirmation sheet. Nothing is installed without your approval.

## What leaves the device, and when

Only when you explicitly ask for it, and only through the app you picked:
the share sheet (you choose the destination app), "Open with" (you pick the
handler), or saving a log file to `Downloads/KArchiver` (About → Save logs,
written to your storage, never sent anywhere).

## The commitments for future work

1. No `INTERNET` permission without an explicit, documented, user-facing
   decision — and even then, opt-in only.
2. No telemetry SDKs, ever.
3. All processing (checksums, ISO creation, APK parsing, archive handling)
   happens on this device.
4. If any local measurement were ever added, it would be opt-in, stored
   locally, contain no identifiers or file paths, and be erasable on demand —
   and it would be documented here first.

## Verify it yourself

The code is public and builds reproducibly. The manifest and the gradle
files are the evidence for every claim above. Questions or findings:
open an issue on the repository.
