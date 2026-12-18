# MotionArt

Bring motion to your lock screen.

MotionArt is an Android LSPosed module that displays animated music artwork inside the native Xiaomi HyperOS lock-screen media player, while preserving playback controls and stock behaviour. When no suitable artwork is available, the original static artwork stays.

## Status

Version 1.0.0, released 2026-12-18 ([GitHub release](https://github.com/sabinaya-404/MotionArt/releases/tag/v1.0.0)). Verified working on the target device: the guarded SystemUI hook, generic playback detection, real static covers via Cover Art Archive with procedural motion on the lockscreen (notification shade static unless the opt-in toggle is enabled), companion-to-SystemUI payload transfer (Binder plus shared memory for large payloads), and the encrypted local artwork cache. Genuine animated artwork is fetched from the community canvas index (MP4 and HLS clips, transcoded on-device to a looping GIF), shared across an album, and preferred over baked animation and static covers; the companion app shows the reason for each track's artwork. Payloads over 16 MB are rejected. GitHub Actions runs the unit tests and a debug build on every push to `main`. See `docs/01-project-planning/project-charter.md` and `docs/02-requirements/requirements.md` for scope, `docs/decision.md` for the running decision log, and the roadmap below for what comes next.

## Install

Download `app-release.apk` from the [latest release](https://github.com/sabinaya-404/MotionArt/releases/latest), install it, enable MotionArt in LSPosed with scope set to SystemUI, then restart SystemUI (or reboot) so the module loads. In the companion app, grant notification access and allow MotionArt under HyperOS autostart settings; playback detection needs both. Releases are signed by the project owner; updates must be installed over the same signature.

## Target

- Redmi Note 11 4G (`spes`, model `2201117TG`)
- Xiaomi.eu HyperOS 1, build `V816.0.11.0.TGKMIXM`
- Android 13 / API 33
- LSPosed (modern libxposed API), scope `com.android.systemui`

Other devices and HyperOS versions are not supported yet.

## Build

You need JDK 17 and an Android SDK with platform android-36 installed. Point `local.properties` at your SDK (`sdk.dir=your_sdk_dir_here`), then:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

On Linux or macOS, run `./gradlew :app:testDebugUnitTest :app:assembleDebug` instead. In CI, `ANDROID_HOME` replaces `local.properties`.

The debug APK lands in `app/build/outputs/apk/debug/`.

## Setup and disabling

Install the APK, enable MotionArt in LSPosed with scope set to SystemUI, then restart SystemUI (or reboot) so the module loads. In the companion app, grant notification access and allow MotionArt under HyperOS autostart settings; playback detection needs both.

To disable animation without restarting anything, turn off **Enable MotionArt** in the companion. Toggling the module in LSPosed manager has no immediate effect on an already-running SystemUI: it takes effect on the next SystemUI restart or reboot (observed on the target device, 2026-12-17). Re-enabling works the same way.

## Roadmap

Future updates may include, in rough order of intent:

- **MotionArt Studio:** a separate companion app for preparing artwork (community canvas or local video in, MotionArt-ready GIF out) that hands off to MotionArt via file import.
- **Measured budgets:** the soak-derived latency, memory and battery numbers were waived for v1 and will be measured post-release, plus cache-eviction testing at the 64 MB bound.
- **Immersive presentation (FR-042):** enlarged, Apple Music-style lock-screen artwork.
- **Wider device support (FR-044):** HyperOS versions and devices beyond the verified target build.
- **Per-player verified support (FR-045):** claims for specific players beyond generic detection.
- **More artwork sources (FR-046):** additional animated providers only if a legitimate source with defensible terms is recorded; the community canvas index is the current one.
- **Video artwork rendering (FR-043):** only if a real need appears; SystemUI currently renders GIF only.

## Licence

GNU General Public License, version 3. See `LICENSE` and `NOTICE`.
