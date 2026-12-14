# MotionArt

Bring motion to your lock screen.

MotionArt is an Android LSPosed module that displays animated music artwork inside the native Xiaomi HyperOS lock-screen media player, while preserving playback controls and stock behaviour. When no suitable artwork is available, the original static artwork stays.

## Status

Early development. Verified working on the target device: the guarded SystemUI hook, synthetic animated artwork in the native player (lockscreen by default, notification shade static by default; the shade opt-in toggle is implemented but its on-device check is still pending), companion-to-SystemUI payload transfer, and the encrypted local artwork cache. Not built yet: playback detection and artwork providers. Current limitation: artwork payloads over about 900 KB are rejected until a shared-memory transport exists. See `docs/01-project-planning/project-charter.md` and `docs/02-requirements/requirements.md` for scope, and `docs/decision.md` for the running decision log.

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

The debug APK lands in `app/build/outputs/apk/debug/`.

## Licence

Apache License, Version 2.0. See `LICENSE` and `NOTICE`.
