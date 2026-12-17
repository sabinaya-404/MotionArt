# MotionArt

Bring motion to your lock screen.

MotionArt is an Android LSPosed module that displays animated music artwork inside the native Xiaomi HyperOS lock-screen media player, while preserving playback controls and stock behaviour. When no suitable artwork is available, the original static artwork stays.

## Status

Early development. Verified working on the target device: the guarded SystemUI hook, generic playback detection, real static covers via Cover Art Archive with procedural motion on the lockscreen (notification shade static unless the opt-in toggle is enabled), companion-to-SystemUI payload transfer (Binder plus shared memory for large payloads), and the encrypted local artwork cache. Covers are further turned into looping animated GIFs on-device by MotionArt's own encoder and played in place of the procedural motion; the companion app previews the baked animation for the current track. Not built yet: genuine animated artwork sources, video rendering, and the immersive presentation. Payloads over 16 MB are rejected. GitHub Actions runs the unit tests and a debug build on every push to `main`. See `docs/01-project-planning/project-charter.md` and `docs/02-requirements/requirements.md` for scope, and `docs/decision.md` for the running decision log.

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

## Licence

GNU General Public License, version 3. See `LICENSE` and `NOTICE`.
