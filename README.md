# ClearPulse

**A free, offline Android storage cleaner.** Clean recognized junk in one tap, invoke Android's own cache cleanup, review unused apps, and see measured results.

## Download

[**ClearPulse v1.0.0 APK**](downloads/ClearPulse-v1.0.0.apk) · Android 11 (API 30) and newer

This is an initial development-signed sideload build, not a Google Play release. The SHA-256 checksum is provided in [downloads/SHA256SUMS](downloads/SHA256SUMS). The app has no network permission, advertisements, trackers, subscriptions, or external dependencies.

## Use

1. Install the APK. Android may require you to allow installation from your chosen file manager.
2. Open ClearPulse and grant **All files access** in Android Settings.
3. Optionally enable **Cache size insights** (usage access). It enables aggregate cache size estimates and unused-app review, not telemetry.
4. Tap **Clean now**. Local eligible junk is deleted directly, not sent to a trash folder. If the system supports it, Android displays a separate confirmation for system-managed cache clearing.
5. Read the cleanup report. Use **Find unused apps** to review user-installed launcher apps with no recorded use in the past 30 days. App removal requires Android confirmation. Never uninstall an app you still need.

## What it cleans

- ClearPulse's own internal and external cache files.
- Shared-storage `.tmp` and `.temp` files older than 48 hours, outside protected and unrecognized hidden paths.
- Recognized thumbnail-cache artifacts inside `DCIM/.thumbnails`, `Pictures/.thumbnails`, and `Movies/.thumbnails`, at least 10 minutes old.
- Old cache/log artifacts inside designated root hidden cache folders (`.cache`, `.tmp`, `.temp`).
- Android-managed external app cache using the official `StorageManager.ACTION_CLEAR_APP_CACHE` flow, if supported, with the user's system confirmation.

The scanner avoids symbolic links, validates canonical paths and metadata immediately before deletion, limits traversal, refuses protected directories, and reports successful deletions only. Unknown files, app data, backups, original photos, ordinary documents, archives, APKs, incomplete downloads, and game assets are not blanket-deleted. Deletion is normal filesystem unlinking, not verifiable forensic erasure of flash memory. Hidden does not mean useless.

## What the report means

- **Recognized junk deleted:** sum of file sizes for direct successful deletes.
- **Device free space change:** before-and-after filesystem free bytes, which can also change due to unrelated background activity.
- **Estimated cache reduction:** Android's aggregate cache estimate before versus after, when optionally permitted and available.
- **Free-space headroom:** measured storage change in percentage points. This is not a CPU, RAM, speed, or FPS boost percentage.
- **Unused apps:** heuristic based on available usage data and installed launcher apps; system apps, recently installed/updated apps, and ClearPulse are excluded. It will not silently uninstall apps.

Android's sandbox prevents a normal app from directly reading or deleting every other app's private cache and data, even with all-files access. The operating system's cache-clearing dialog may be limited or absent on some manufacturers' builds. Individual app caches may have to be cleared in Android Settings. Rebuilding caches can temporarily increase load, and no cleaner can guarantee improved game FPS.

Official Android references:
- [Android 11 storage restrictions](https://developer.android.com/about/versions/11/privacy/storage)
- [StorageManager.ACTION_CLEAR_APP_CACHE](https://developer.android.com/reference/android/os/storage/StorageManager#ACTION_CLEAR_APP_CACHE)

## Build from source

Requires Android SDK platform 35, build-tools 35.0.0, JDK 17 or newer, and Bash + zip.

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
./test.sh
./build-apk.sh
```

The script compiles Java, creates Android resources and DEX, aligns and signs the APK using local SDK tools. Output: `out/ClearPulse-v1.0.0.apk`. You can also open the project in Android Studio and use its Gradle build.

For a build intended for ongoing distribution, use a persistent private signing key:
```bash
export SIGNING_KEYSTORE=/secure/path/release.jks
export SIGNING_ALIAS=your_alias
export SIGNING_STORE_PASSWORD=your_secret
export SIGNING_KEY_PASSWORD=your_secret
./build-apk.sh
```
Never commit signing credentials or keys. The default development signer is generated locally; independently signed APKs cannot update an existing installation without first uninstalling or using the original signer.

## Tests and limitations

`./test.sh` exercises actual deletion in temporary fixture directories: age thresholds, successful byte accounting, known thumbnail paths, hidden cache paths, protected app/media/document/backup paths, and symbolic-link handling. APK signature and manifest are validated in the build environment. This initial build has not been installed on a physical Motorola device; manufacturer-specific cache and permission screens still need a smoke test.

License: MIT.
