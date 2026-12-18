<div align="center">
  <img src="docs/logo.svg" width="150" alt="MotionArt icon">
  <h1>MotionArt</h1>
  <hr>
  <p><strong>Bring motion to your lock screen: animated music artwork in HyperOS, powered by LSPosed</strong></p>
  <p>
    <a href="https://github.com/sabinaya-404/MotionArt/releases/latest"><img src="https://img.shields.io/github/v/release/sabinaya-404/MotionArt" alt="Latest release"></a>
    <a href="LICENSE"><img src="https://img.shields.io/github/license/sabinaya-404/MotionArt" alt="License"></a>
    <img src="https://img.shields.io/badge/Platform-Android-green" alt="Platform Android">
    <img src="https://img.shields.io/badge/Framework-LSPosed-7C3AED" alt="Framework LSPosed">
    <img src="https://img.shields.io/badge/ROM-HyperOS%201-E76F51" alt="ROM HyperOS 1">
    <a href="https://github.com/sabinaya-404/MotionArt/actions/workflows/build.yml"><img src="https://github.com/sabinaya-404/MotionArt/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  </p>
</div>

**Status:** Latest release `v1.0.0` (2026-12-18, modern libxposed API). Verified by the maintainer on one device and ROM; reports from other devices are welcome (see below).

## What it does

HyperOS's lock-screen media player shows a static cover. MotionArt hooks SystemUI at runtime and swaps that artwork for an animated one, while the native player and its controls stay exactly as they are:

- Pulls artwork from a companion app over Binder (shared memory for large payloads), validates it (hash, track identity, generation, size bounds) and applies it only to the `album_art` view.
- Shows genuine live artwork from the community canvas index: MP4 and HLS clips are downloaded and transcoded on-device into a looping GIF. Artwork is one per album, so it is fetched once and shared by every track on that album.
- Falls back to procedural zoom/pan motion over the static cover (baked on-device), then to the static cover from Cover Art Archive, and finally to the stock artwork.
- Keeps an encrypted artwork cache (Keystore-backed AES-GCM) and restores stock artwork on every failure path.

Nothing in `/system` is modified, and the module can be switched off at any time.

## Screenshots

### Lock Screen

**Before (stock)**

![Before - Lock Screen](docs/screenshots/before_lockscreen.jpg)

**After (live artwork)**

![After - Lock Screen](docs/screenshots/after_lockscreen.jpg)

### Notification Shade

![Notification Shade](docs/screenshots/after_shade.jpg)

## Tested on

- Redmi Note 11 4G (`spes`, model `2201117TG`)
- Xiaomi.eu HyperOS 1, build `V816.0.11.0.TGKMIXM`
- Android 13 / API 33
- LSPosed (modern libxposed API), scope `com.android.systemui`

Other devices and HyperOS versions have not been tested and may not work. The hook installs only on the verified build profile; anything else stays stock.

### Community reports

Devices and ROMs that users have actually tried (newest first).

| Device | ROM | Android | Result | Notes |
| --- | --- | --- | --- | --- |
| - | - | - | No community reports yet. | - |

## Install

Requires an LSPosed host (Zygisk build recommended) and notification access for the companion.

**Download:** [Latest release](https://github.com/sabinaya-404/MotionArt/releases/latest)

1. Download and install the APK from the Releases page.
2. Open LSPosed Manager.
3. Enable MotionArt and select **System UI** in its scope.
4. Restart SystemUI or reboot the device.
5. In the MotionArt companion, grant **notification access** and allow MotionArt under HyperOS **autostart** settings.
6. Play music and lock the phone.

### Build from source

Requires JDK 17 and the Android SDK (platform 36).

```bash
git clone https://github.com/sabinaya-404/MotionArt.git
cd MotionArt
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

On Windows use `gradlew.bat` instead. The debug APK lands in `app/build/outputs/apk/debug/`.

### Release build

Release builds are signed when a gitignored `keystore.properties` exists in the repo root (never commit it). It must define:

```properties
storeFile=C:/path/to/motionart-release.jks
storePassword=<store password>
keyAlias=<key alias>
keyPassword=<key password>
```

Use forward slashes in `storeFile`: backslashes are escape sequences in `.properties` files. Without the file the release build is unsigned.

```bash
./gradlew :app:assembleRelease
```

The signed APK lands in `app/build/outputs/apk/release/`. Rename it to `MotionArt-v<versionName>.apk` before attaching it to a GitHub release.

## Test on your device and report back

MotionArt is verified only on the device and ROM listed under "Tested on". Failed hooks never crash SystemUI: a hook that cannot attach is skipped and the rest still installs.

1. Install the latest release APK, enable MotionArt in LSPosed with **System UI** in scope, and restart SystemUI or reboot.
2. Grant notification access in the companion, then play music and lock the phone.
3. Check the lock screen: live artwork, baked motion, or stock. The companion shows the reason for the current track ("Artwork: ...").
4. Open the **LSPosed log**, filter by `MotionArt`, and copy the `MotionArt:` lines (the `hook=... ok/failed` and `artwork applied` lines are the important ones).
5. [Open an issue](https://github.com/sabinaya-404/MotionArt/issues/new) and paste the following filled in:

   ```
   Device (name + codename):
   ROM (name + version):
   Android version:
   Working? (yes/no, and where you checked: lock screen / notification shade)
   MotionArt log lines:
   <paste here>
   ```

## Disabling the module

Turn off **Enable MotionArt** in the companion to stop animation immediately, no restart needed. To disable the module itself, turn it off in LSPosed Manager and restart SystemUI (or reboot): the change applies on the next SystemUI start.

## Notes

The design record lives in `docs/decision.md`, requirements in `docs/02-requirements/requirements.md`, and provider terms in `docs/03-architecture/provider-terms.md`.

## Credits and license

The artwork shown belongs to its respective owners. Live artwork comes from the community canvas index, and matching/fetch behavior was adapted from [BitChord](https://github.com/kushagrasinghx/BitChord) (GPL-3.0) as noted in `NOTICE`.

MotionArt is licensed under GPL-3.0 (see `LICENSE`).

This project is not affiliated with Xiaomi, Google, YouTube Music, or any artwork provider. Use it at your own risk.
