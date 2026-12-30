# ClearPulse

**[Windows desktop edition](windows/README.md)** · [Download the 64-bit Windows app](windows/downloads/ClearPulse-Windows-x64.exe?raw=1)

## Android edition

**Free, offline device care for Android.** ClearPulse is an original native Android cleaner designed for transparent, user-controlled cleanup. No ads, subscriptions, trackers, internet permission, root, or remote services.

## Download

[**ClearPulse v1.1.0 APK**](downloads/ClearPulse-v1.1.0.apk) · Android 11 (API 30) and newer

SHA-256 checksums: [downloads/SHA256SUMS](downloads/SHA256SUMS). The v1.1.0 development build uses the same signing certificate as v1.0.0, allowing a normal update of the earlier distributed build. This is a sideload build, not a Google Play release.

## Full cleanup

1. Install the APK and allow **All files access** in Android Settings.
2. Tap **Start full cleanup** for a guided sequence: quick clean → reviewed deeper file removal → Android media trash → optional app cache sweep.
3. Enable optional **Usage access** to see cache estimates and unused-app insights.
4. For app-cache sweeping, enable the optional **ClearPulse cache sweep** accessibility service. Android may restrict accessibility for sideloaded apps; it is a sensitive setting. Enable only if you trust this code.
5. Select apps and confirm the cache sweep while your screen is unlocked. Leave Android Settings to stop. The helper is inactive outside a user-started session.
6. Review actual file deletions, approved system requests, and measured storage changes.

## Cleanup tools

- **Quick clean:** ClearPulse's own cache, recognized stale temporary files, generated thumbnail-cache artifacts, known hidden cache artifacts, and Android's official cache-clearing flow.
- **Deep file scan:** Review candidates in explicit hidden cache directories, stale temporary files, old diagnostic files, incomplete downloads, older APK installers, and conventional shared-storage trash folders. Choose categories and confirm permanent deletion. Unknown hidden/system paths, app data, chat directories, and backups are excluded; ordinary files are not automatically deleted.
- **Recycle bins:** Review files in recognized shared-storage recycle-bin folders, or query Android MediaStore for items explicitly flagged as trashed. MediaStore uses official permanent-delete requests, with Android's confirmation for each batch. Other gallery, cloud or messaging apps may maintain separate inaccessible trash.
- **App cache sweep:** Optional accessibility helper restricted to `com.android.settings`. The app enumerates installed packages locally, opens the selected app's Settings screen, checks the visible app label, searches for exactly the English “Storage & cache” / “Storage” and “Clear cache” controls, requires the separate Clear storage/data control before touching Clear cache, and refuses destructive controls. Unsupported or ambiguous screens time out safely. No gestures, arbitrary taps, hidden APIs, root, background monitoring or screen-data collection. System apps are unselected initially and the Android Settings/system UI and ClearPulse itself are excluded. Use individual app Settings if your OEM's screens are unsupported.
- **Unused apps:** Uses optional Android usage access to review eligible user-installed launcher apps with no recent recorded use. Uninstall is manual and requires Android confirmation.

## Permissions

- All files access: scan and remove explicitly approved shared-storage files.
- Usage access (optional): estimated per-app and aggregate cache sizes and unused-app review.
- Package visibility: enumerate installed apps for the user-selected cache-sweep list.
- Accessibility (optional): the Settings-only cache helper, active only during a user-started session.
- Request delete packages: launch Android's uninstall confirmation.

## Result semantics and limitations

The scanner validates canonical paths, refuses symbolic links, uses age and directory rules, and rechecks reviewed files' metadata before deleting. File deletion is normal filesystem unlinking, not forensic-grade flash erasure. The deep scan is a candidate review, not a guarantee that every file is worthless. Never approve files or categories you need.

Storage change is measured before and after, and can be affected by other apps. The cache sweep reports accepted actions, already-disabled controls, and controls confirmed disabled after action, not invented cache bytes. MediaStore removal is reported as approved requests and, where a complete rescan succeeds, previously trashed items no longer returned by Android. Clearing cache can cause temporary extra load while it rebuilds. ClearPulse does not promise a CPU/RAM or game FPS percentage improvement.

A normal Android app cannot override the OS sandbox. Private app files, system paths, game saves, independent OEM/cloud recycle bins and data protected by other apps may remain inaccessible. Accessibility does not grant filesystem or root privileges. OEM-specific UI automation is best effort and may require manual intervention, especially on non-English Settings screens.

Official Android references:
- [Android storage restrictions](https://developer.android.com/about/versions/11/privacy/storage)
- [StorageManager.ACTION_CLEAR_APP_CACHE](https://developer.android.com/reference/android/os/storage/StorageManager#ACTION_CLEAR_APP_CACHE)
- [MediaStore user-consented deletion](https://developer.android.com/training/data-storage/shared/media)
- [Android restricted settings](https://support.google.com/android/answer/12623953)

## Build from source

Install JDK 17+, official Android SDK platform 35, build-tools 35.0.0, Bash and zip.

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
./test.sh
./build-apk.sh
```

Output: `out/ClearPulse-v1.1.0.apk`. The app is also an Android Studio/Gradle project.

For ongoing distribution, use a persistent private signing key:
```bash
export SIGNING_KEYSTORE=/secure/path/release.jks
export SIGNING_ALIAS=your_alias
export SIGNING_STORE_PASSWORD=your_secret
export SIGNING_KEY_PASSWORD=your_secret
./build-apk.sh
```
Never commit signing credentials or keys. Independently signed APKs cannot update an existing installation without uninstalling or using the original signer.

## Verification

`./test.sh` runs deletion fixture tests for quick and deep scans, protected paths, selection, stale timestamps, changed files, symbolic links, exact byte accounting, and trash classification. The build verifies the Android APK signature. Physical-device tests of the Motorola Settings screen, service, and MediaStore dialogs are still needed.

License: MIT.
