# MotionArt decisions

Short log of decisions that cost us time or changed direction. Written plainly so future-me does not repeat the same experiments.

## 2026-12-14: stop fighting the platform GIF decoder, use android-gif-drawable

### What we tried

Milestone 3 needed one thing: decode a tiny synthetic animated GIF inside SystemUI and put it on the `album_art` ImageView. The obvious platform route is `ImageDecoder.decodeDrawable(...)`, which hands back an `AnimatedImageDrawable`. That is the route SystemUI itself uses for animated notification images, so it looked safe.

It failed three times, with three independently produced GIF files:

1. Hand-rolled encoder, 256-colour palette, fixed 9-bit codes. Rejected on device.
2. Hand-rolled encoder, 4-colour palette, clear-code-per-pixel. Rejected on device.
3. Java ImageIO encoder (the JDK's own GIF writer). Rejected on device.

Every attempt produced the same guarded failure in the module log, for example:

```
MotionArt: hook=artwork-swap runtime failure target=callback setArtwork, after: apply synthetic artwork exception=DecodeException: Failed to create image decoder with message 'unimplemented'Input contained an error.
```

Timestamps on the target device (Redmi Note 11 4G, HyperOS 1, API 33): 08:36:15 and 08:39:13, 2026-12-14. A small spec-following GIF decoder on the PC read all three files back perfectly (correct frame count and pixels), so the files were not obviously broken. Three different encoders landing on the identical Skia error points at the platform decode path in this process/context rather than at the assets. We did not pin down the exact Skia-side cause, and after three rounds it stopped being worth it.

The safety design did its job throughout: the failure stayed inside our hook, stock artwork remained on screen, controls kept working, and SystemUI never crashed.

### Decision

Use `pl.droidsonroids.gif:android-gif-drawable` version 1.2.33 (MIT licence, Maven Central) for animated GIF decoding instead of `ImageDecoder`.

Why this one:

- `GifDrawable(byte[])` decodes synchronously, which fits a hook callback. No async loading pipeline to wire into SystemUI.
- It brings its own native GIF decoder, so it does not depend on the platform path that just failed us three times.
- It is a plain `Drawable`, so it drops into the existing `album_art` ImageView with no view-hierarchy changes.
- It is small, old, and boring. Boring is good inside SystemUI.

### Known trade-offs

- GIF only. This library does not decode animated WebP. If a later artwork source is WebP-only, that is a new decision, not a silent extension of this one.
- Native code inside the SystemUI process. One more moving part in a process we really do not want to destabilise. The guarded-hook discipline (decode failure leaves stock artwork alone) is what makes this acceptable.
- One more dependency to track. Licence is MIT, which fits MotionArt's Apache-2.0 intent.

Revisit if: the platform path is ever diagnosed (for example a specific `ImageDecoder` source type turns out to be required), or a future format (animated WebP, video) forces a broader rendering decision anyway.

### Device test workflow (updated from experience)

The cycle that works for on-device hook tests:

1. Build, then `adb install -r` over the previous debug APK. Over-install keeps the LSPosed enablement and scope, so no manager round-trip per build. Uninstall only when the package identity changes.
2. Force-stop and relaunch the test player, YouTube Music Morphe (`app.morphe.android.apps.youtube.music`, activity `.morphe_original_1`). A stale session can otherwise stop the media panel rebinding.
3. Restart SystemUI with `adb shell am crash com.android.systemui`.
4. Capture logs continuously to a file (`adb logcat` redirected). The device log buffer rotates fast; one-shot dumps after a manual trigger lose exactly the lines we need.
5. Trigger on device: play a track, lock the phone, watch the album square. Then read the capture file.

### Correction, same day: the GIFs were fine, our resource lookup was wrong

After switching to android-gif-drawable, the first device test still failed, with a new clue: `GifIOException: GifError 103: Data is not in GIF format`. Error 103 on a file our own checker validated meant the bytes reaching the decoder were not our GIF at all.

Cause: the hook runs in SystemUI and decoded through `albumView.getContext()`, which is SystemUI's context. `openRawResource(R.raw.synthetic_animation)` with that context resolves our resource ID against SystemUI's resources, returning unrelated bytes. All three earlier platform-decoder failures were this same bug wearing different clothes: Skia said "unimplemented" because the input was not an image it recognised, not because the GIFs were broken.

Fix: load the asset through our own package context (`createPackageContext("com.starboii.motionart", CONTEXT_IGNORE_SECURITY)`). With correct bytes, android-gif-drawable decoded on the first try, `synthetic artwork applied` landed in the log, and the animation visibly cycled on the lock screen. SystemUI stayed stable, and the failure guard behaved as designed throughout (an earlier process even auto-disabled the swap after 20 decode failures, exactly the circuit breaker doing its job).

Honest summary for future-me: the platform `ImageDecoder` path was never actually proven broken. It would probably work now with correct resources. We keep android-gif-drawable for now because it works, decodes synchronously, and fits the hook. If we later trim dependencies, retesting the platform path with correct resources is a legitimate small experiment, not a leap of faith.

Lesson worth keeping: inside another app's process, never resolve your own resource IDs through the host's context. Package context first, host context for views only.

## 2026-12-14: Binder pull IPC proven on device

Milestone 4 is done and verified on the target device. The companion `BridgeService` (AIDL, `fetchLatest()` returning a Bundle) serves the newest validated payload; the SystemUI hook binds lazily on first artwork bind and pulls on each bind, applying only newer generations. Log evidence during testing: `bridge connected`, then repeated `artwork applied from ipc gen=3` and `gen=4` as the test button was tapped again. First bind after install used the bundled synthetic fallback, as designed, until the bridge connected.

Decisions taken for this milestone, by my approval: Binder byte[] proof first (SharedMemory deferred until payload sizes demand it), single-APK test build (formal packaging decision still open), manual send button in a minimal companion activity (auto-send comes with playback detection later).

One workflow quirk worth remembering: after an update that adds components, the first SystemUI restart did not inject the updated module; a second restart did. When a hook install line is missing after an update, restart SystemUI once more before debugging the module.

## 2026-12-14: encrypted cache proven, shade is opt-in

Milestone 5 (full design, built in small steps) is verified on device. The companion writes the payload through an encrypted cache (`noBackupFilesDir`, AES-256-GCM, Android Keystore key, hashed filenames, LRU/TTL index). After force-stopping both the companion and Morphe YouTube Music and restarting SystemUI, the lockscreen pulled `ipc gen=7` from a respawned companion process whose memory was empty. The bytes came from disk, decrypted. That was the point of the milestone.

Two bugs found and fixed on the way, both worth remembering:

- `Keystore.getEntry(alias, null)` fails on this Android version once the key exists. Use `getKey(alias, null)` for AndroidKeyStore secret keys.
- The cache deleted entries on *any* decrypt failure, so one transient keystore error destroyed a good entry. Now only authentication failures (tamper, wrong AAD) delete; transient errors keep the entry for the next read.

Surface policy, decided from device testing: lockscreen animates by default (no toggle). The notification shade is static by default, with a companion toggle ("Animate in notification shade", off by default) to opt in. The subtlety: lockscreen and shade share the same player view, so blocking the shade has to actively restore the stock drawable and stop our animation. Just skipping the swap leaves the lockscreen's animated drawable sitting in the shade. Verified on device both ways in logs (`stock restored` on shade entry, `applied from ipc` on lockscreen), with the shade opened remotely via `cmd statusbar expand-notifications`.

## 2026-12-14: post-audit hardening round

A full read-only audit at Milestone 5 produced a ranked fix list. Applied in small commits, each ending green:

- Signing-file patterns added to `.gitignore` as pure precaution.
- Keystore key retrieval hardened: double-checked synchronized generation, explicit GCM IV-length assertion on encrypt.
- Cache index persistence is atomic (rename-over) with an orphan sweep on open, so a lost index no longer strands files forever.
- Bridge fetch moved off the main thread: binds apply the cached drawable instantly (bundled fallback first), a single-flight background fetch posts the IPC upgrade when it lands. Verified on device (`bundled`, then `ipc gen=N` about a second later, no failures).
- Decoded artwork bounds enforced after decode (dimensions and frame count caps), and the envelope cap lowered to a Binder-safe 900 KB until a shared-memory transport exists. That transport is the remaining known limit: real artwork over ~900 KB needs it, or a different channel, before providers arrive.
- Backup/transfer fully excluded via data extraction rules, on top of the no-backup storage location.
- Docs aligned: shade behaviour added to the SRS (FR-047/048), charter status and resolved questions updated, README status refreshed.

Deliberately not changed: the bridge keeps its UID package check instead of a signature permission, because SystemUI is platform-signed and could never hold our signature permission. The check is the mechanism. User-visible hook-health reporting is still log-only; a companion diagnostics surface belongs with playback detection (Milestone 6).

## 2026-12-14: playback detection live, surface transitions solved

Milestone 6 is verified on device. With notification access granted, the listener observed YouTube Music Morphe sessions generically (no package hardcoding): track metadata became `TrackIdentity` keys, playback state transitions showed up in logs, and detected tracks published through the bridge with no manual Send tap. Cache miss published the synthetic payload under the real track key; a later republish of the same track came from cache (`fromCache=true`).

Two operational findings:

- HyperOS autostart policy blocks re-binding the notification listener after force-stop (`AutoStartManagerService: Reject service`). The companion setup flow therefore needs two grants: notification access *and* MIUI autostart. Without autostart, detection silently never reconnects.

## 2026-12-14: shared-memory transport proven and integrated (M7)

The feasibility study concluded NOT PROVEN but feasible with changes, with one open question: does HyperOS 1 SELinux permit memfd transfer from our app to SystemUI? A spike answered it directly. The companion wrote 2 MB of deterministic bytes into a `SharedMemory`, protected it read-only, and handed it over the existing Binder bridge; the hook read it back and verified SHA-256. Log: `shm spike bytes=2097152 hashMatch=true`. No denial, no corruption.

Integrated transport now: payloads up to 900 KB travel inline in the Binder bundle (with SHA-256 verified receiver-side); larger payloads travel as a read-only `SharedMemory` parcelable plus metadata, sender closes its copy after the transaction marshals (post-transact cleanup in the stub), receiver copies out, unmaps, and closes. Envelope sanity cap raised to 16 MB; decoded dimension/frame caps guard the renderer. Verified on device with a generated 3.28 MB noise GIF sent through the normal envelope/cache path: lockscreen applied it as a fresh IPC generation with no Binder size failure and no bundled fallback after the async upgrade.

Lesson: the spike-first order paid off again. The unknown was one log line wide, and we got it before building the integration on sand.

## 2026-12-15: v1 motion is procedural; real animated sources deferred

Provider terms review conclusion: no legitimate source of genuine animated artwork by track was found (Apple editorial video and Spotify Canvas are reachable only through undocumented access and return video; see the audit history in this log). Cover Art Archive via MusicBrainz is the defensible static source.

Decision for v1: real static covers from that source, with **procedural motion** in the renderer (slow zoom/pan of the static bitmap, generated by our own drawable code). This gives a living lockscreen without any provider dependency, and it is honestly labelled as our motion, not the artist's.

If a legitimate animated source is found later, it plugs in as a new format branch behind the existing envelope, cache, and bridge seams. Nothing about the v1 pipeline needs to change for that.

## 2026-12-15: real covers and procedural motion work on device

First legitimate provider landed: MusicBrainz search (strict title/artist/album verification, retries on their frequent "server busy" errors) plus Cover Art Archive front covers, fetched in the background, cached encrypted, and rendered as static artwork. Verified with Timeless by The Weeknd via BitChord: provider published, lockscreen applied it, shade stayed stock. One coverage gap seen live: a release with no front image falls back to synthetic, as designed.

Procedural motion is on top of that: static covers render through a custom drawable that slowly zooms (1.0 to 1.18) and pans on a seven-second reverse cycle (sped up after my feedback). Verified moving on the lockscreen, restored to stock in the shade. It is our motion over a still image, and the UI/docs say so. Genuine animated artwork remains deferred until a legitimate source exists.

## 2026-12-15: playback-state-aware animation (M8)

The bridge bundle now carries the current playing flag from the listener snapshot. The hook caches it from each fetch and combines it with the surface policy: animation runs only when the surface allows artwork and playback is active. Pausing freezes the current frame (artwork stays, motion stops); resuming restarts it. Verified on device for both bundled GIF and procedural covers, across Morphe and BitChord sessions.

Known limitation, accepted for now: state changes (pause, shade toggle) are learned by the hook on the next artwork bind or lock-state change, because the bridge is pull-based. A push callback from companion to hook would make effects immediate, at the cost of a second Binder interface and lifecycle complexity. Revisit if the delay becomes a visible problem in normal use. The shade toggle-on path was verified visually (animation in shade when enabled, static when disabled).

Diagnostics note: libxposed remote preferences are read-only from the module side, so hook health cannot be written through them (first attempt failed with "Read only implementation"). Health now flows hook to companion through the existing bridge as a `reportHealth` call into companion-local preferences, displayed on the companion screen. Verified on device: installed state, last applied generation and time, failure count all read correctly without logcat.
- Surface policy cannot rely on artwork binds alone. Lock/unlock transitions happen without a fresh bind, so the hook also re-evaluates on `attachPlayer` and on keyguard lock-state changes (`addKeyguardLockedStateListener`). Verified flow: lockscreen animates, unlocking restores stock in the shade, relocking animates again. The shade toggle (opt-in animation in the shade) is implemented; its on-device toggle-on check is still pending.

## Direction note: whole-lockscreen presentation is the goal eventually

The small native album square was a proving ground, not the destination. The plan stays: animated artwork across the whole lockscreen as the immersive presentation mode, after the native-mode pipeline (detection, IPC, cache, providers) is proven. That remains deferred in v1 terms (charter §7.2, SRS FR-042), so no immersive work starts until its milestone. Recording it here so the intent is not lost between sessions.

Visual reference saved on 2026-12-14 (`docs/reference/apple-music-immersive/`, stills from a side-by-side clip of Apple Music vs Spotify on iPhone lock screens, same track both sides). What the Apple side shows, and what we want eventually:

- Animated artwork fills the entire lockscreen edge to edge as a living background. The character moves and zooms across frames; it is video, not a looping picture-in-a-box.
- Playback controls sit in a frosted glass card at the bottom, over the artwork. Nothing is boxed off.
- The big lockscreen clock gives way to a small status line. The artwork is the screen.
- Spotify in the same clip keeps its canvas inside the artwork card, with the wallpaper still visible around it. That is the confined look we already have in native mode, and I explicitly want the Apple full-bleed behaviour instead for immersive mode.

The reference video itself stays outside the repository (about 12 MB); the three stills in `docs/reference/apple-music-immersive/` carry the design intent without the weight. The iPhone is a reference device only: recordings are made on-device by me and shared as files. Nothing runs on or is extracted from the iPhone.

## 2026-12-16: independent audit fixes applied

An independent read-only audit at commit 3b20858 found no critical/high exploitable issues, and several medium stale-artwork paths. Reconciled and fixed, each in its own commit: late provider results for previous tracks are dropped; every applied drawable is tracked so restore never resurrects an older track's animation and never captures ours as "stock"; attach and lock-state paths validate against the current track like the bind path; non-Latin titles/artists keep their scripts in track keys instead of colliding on an empty key; procedural pan stays inside the zoom margin (no uncovered strip at cycle start); bridge connect retries the fetch; session selection prefers a playing session; MusicBrainz queries escape quote/backslash and busy detection parses the error field; bridge/keyguard failure breakers actually gate their paths and the fetch slot times out instead of wedging forever; malformed cache entries are deleted while transient keystore failures keep them; cache reads verify the decoded track key; generation guard resets on track change; procedural animators are released when their drawable is discarded; backup exclusion now covers every domain. Also superseded here: the synthetic-payload fallback described in the Milestone 6 entry above. Since that entry, a cache miss publishes nothing and the native stock artwork stays until a real cover arrives (FR-011). Two audit claims did not hold at the reviewed commit and needed no fix: the proof buttons/assets were already removed, and malformed entries already deleted on parse errors.

## 2026-12-16: baked motion assets (own encoder)

Motion is now generated by us end to end: `GifEncoder` (our GIF89a writer, verified against an independent spec-written decoder in tests, including dictionary growth), `GifQuantizer` (median cut; the first uniform-cube version looked noisy on photos and was replaced), and `ArtworkBaker` (ping-pong zoom/pan frames rendered from the static cover). Baked animations are stored as a versioned cache variant (`baked-v2`) beside the track's static cover and served through the existing GifDrawable path; versioning the variant forces a re-bake when the encoder or quantizer changes. The companion shows a preview of the baked animation, which confirmed the GIF animates correctly; the hook reports running=true in SystemUI. Motion design is deliberately not final: I will supply reference videos and artwork, and only the motion inside ArtworkBaker should change, not the pipeline.

## 2026-12-16: full audit cleanup (no-device subset)

A full-tree audit at f4a242e found no critical/high issues. Applied, each in its own commit: the bridge cache fallback now serves the live track's best entry (baked variant first) instead of the most recently accessed one, and the unused newest-entry lookup was removed; a baked variant that fails validation falls through to the static cover instead of leaving the track unpublished; failed provider fetches clear their attempted marker so a replayed track retries; the hook shares the companion's decode limits instead of duplicating them; unsupported payload formats are rejected at envelope creation; the JPEG header check is shared; stock-restore log lines no longer claim a shade cause for every restore. Skipped as needing device verification or negligible: moving cache I/O off the main thread, recycling superseded drawables while still displayed, the shared-memory close race (unreachable behind the hook's single-flight fetch), unknown-MediaData apply paths, bridge rebind timing, and cosmetic churn (legacy prefs name, duplicated .gitignore lines). TrackIdentity.durationMs stays: FR-002 requires obtaining duration when the player provides it, even though matching does not consume it yet. Procedural parameters, superseding the numbers in the 2026-12-15 entry above: zoom to 1.28, cycle currently a temporary 4 seconds for testing (release target 7 to 12 seconds), cyan indicator temporary.

## 2026-12-17: pause behaviour fixed for v1 (Q3)

Decision: pause behaviour is fixed freeze-frame for v1. No companion setting will be added before v1; the behaviour is already device-verified on both renderers, and a setting would need bridge plumbing and re-verification. Revisit post-v1 if a real need appears.

## 2026-12-17: numeric budgets measured before set (Q5)

Decision: measure first, then set. Lockscreen latency, SystemUI memory, battery, and artwork-ready latency budgets will be recorded from measured device baselines (soak and memory readings) before v1 is tagged, not invented in advance. Behavioural requirements (no perceptible added delay, bounded decoded memory, animation stops when not visible) apply until then.

## 2026-12-17: LSPosed disable lifecycle observed (Q6, FR-017b)

Observed on the target device after reboot and fresh install. Toggling MotionArt off or on in the LSPosed manager had no immediate effect on the running SystemUI (pid unchanged, hook kept applying payloads). With the module off, one SystemUI restart left the module unloaded (no loaded/hook lines) and the lockscreen fully stock. With it back on, the next SystemUI restart loaded the hooks again (loaded + artwork-swap/attach ok, bridge connected) and the baked animation resumed (applied gen=9, animate=true running=true). Documented path: use the companion switch to stop animation without a restart; use the LSPosed toggle plus a SystemUI restart or reboot to fully disable or re-enable the module.

## 2026-12-17: packaging formalized as single APK

Decision: single-APK distribution is formalized for v1. One APK carries both the companion app and the LSPosed module entry, matching every device verification to date (including the 2026-12-17 fresh install after reboot). Splitting into separate companion/module APKs is not pursued for v1; it would need new packaging and fresh-install re-verification for no functional gain.

## 2026-12-17: release mechanics (signing, versioning)

Decision: the signing keystore is generated and held by me outside the repository (backed up, never committed; credentials via gitignored local properties at release time). Versioning stays manual: versionCode integer and versionName bumped per release, git tag per release (vX.Y.Z). CI keeps building unsigned debug; release signing is wired locally when the release step is performed. No signing secrets in GitHub.

## 2026-12-17: motion finalization stalled pending references

Decision: motion tuning waits for my reference videos/artwork. Current procedural zoom/pan and baked ping-pong loop are interim, not final. When references arrive, only motion parameters/effects in ArtworkBaker and ProceduralMotionDrawable change; encoder, quantizer, cache, and transport stay as they are. The temporary cyan indicator and 4-second test cycle still need release cleanup before tagging.

## 2026-12-17: relicensed to GPL-3.0

Owner decision: MotionArt moves from Apache-2.0 to GPL-3.0 from this change forward, so GPL-licensed upstream code (BitChord fetchers and similar) may be adapted with per-file copyright notices retained, as upstream practice requires. I am the sole author, so no other contributor consent is needed; versions already released under Apache-2.0 remain Apache-2.0 for their recipients. This changes code-reuse rights only: it grants no rights in provider artwork or API access, and the provider-terms rejections (Apple scraped token, Spotify session cookie, Tidal embed token) are separate decisions that relicensing does not settle.

## 2026-12-17: community live artwork fetched and played (GPL-3.0)

MotionArt now fetches genuine live artwork from the community canvas index (BitChord-style, adapted under GPL-3.0 after relicensing): companion downloads the manifest (187 entries, 30-minute in-memory TTL, no track data leaves the device for matching), finds the track clip, transcodes it companion-side to a looping GIF (MediaMetadataRetriever frame sampling, median-cut palette, own GifEncoder), caches it encrypted as the live-v3 variant ahead of baked/static, and the hook plays it through the existing GifDrawable path. First version sampled a 4-second window; sampling now covers the whole clip at roughly 4-5 fps downscaled to 360px (240-frame cap keeps GIFs under the 16 MB envelope cap), since community clips run about a minute. Verified on device with Dracula (MP4 entry): manifest hit, transcode, publish gen=82 (9.7 MB, 240 frames), lockscreen played through the full clip (screenshots 18s apart show different scenes). HLS (.m3u8) entries, most of the index, are not handled yet and fall back to baked/static. Spotify/Apple/Tidal token routes remain unimplemented and terms-rejected.

## 2026-12-17: live sampling finalized for v1 (adaptive stride)

Owner decision: keep adaptive stride-to-fit sampling for v1. The fetcher samples the whole clip at 8 fps / 320px, then strides frames (doubling delay) until the GIF fits under the payload cap, so frame rate adapts per clip instead of failing (Dracula landed at 236 frames, ~4 fps effective, 9.5 MB). A fixed 256px/8fps variant was considered and rejected for v1; smoothness beyond this needs a real video renderer (FR-043, deferred) or measured decoded-memory headroom to raise caps. Verified on device: gen=91 applied, screenshots show progression through the full clip.

## 2026-12-17: release motion cleanup

The temporary cyan debug indicator is removed and the procedural zoom/pan cycle is slowed from the 4-second test value to 10 seconds (within the recorded 7 to 12 second release target), so the motion reads as ambient rather than distracting. Live clips are unaffected: their timing comes from the sampled GIF.

## 2026-12-18: live pipeline hardened; HLS fMP4 decoded via Annex B; album-level sharing

Three pipeline gaps were closed before end-to-end testing. Failed live fetches now retry with backoff (FetchRetryPolicy: transient/transcode failures 30s doubling to a 5-minute cap, 5 attempts max; no-entry waits the 30-minute manifest TTL), instead of never retrying the same track within a listener session. The bridge gained a one-way publish callback (IMotionArtArtworkCallback via RemoteCallbackList, SystemUI-caller gated) so the hook pulls new artwork as soon as the companion publishes, instead of waiting for the next panel bind; existing pull triggers remain as fallback. The bridge is now authoritative for track identity (it only serves payloads belonging to the companion's current track and sends current_track_key), and the hook's panel check is advisory containment (TrackIdentity.keysCompatible) instead of exact equality against MediaData-derived keys.

Device testing then exposed a worse bug in the HLS path: the remux+retriever route produced non-null but pure-black frames (frame counts looked healthy; the lockscreen showed a black gradient). Root cause: MP4 samples are length-prefixed but this build's OMX H.264 decoder expects Annex B start codes — hand-feeding length-prefixed samples dropped nearly all frames, and the retriever returned black bitmaps. The fMP4 transcode now converts samples to Annex B and feeds MediaCodec directly (600/600 samples output for the Blinding Lights HLS entry; GIF frames verified by pulling the device GIF and inspecting extracted frames). Live cache variant bumped to live-v12 to invalidate black entries. The remux route remains only as a fallback.

Live artwork is album-scoped in effect: the community index carries per-track entries that share one canvas URL per album (e.g. all 14 After Hours tracks point to the same clip). A fetched live GIF is now stored once under an album key (normalized album + primary artist) and rewrapped per track at publish time, instead of duplicating ~9 MB per track against the 64 MB cache cap.

Verified on the target device (Morphe/YouTube Music): HLS regression unchanged; Blinding Lights live canvas applied via callback without any lock toggle (gen=173/178, 240 frames, animating); Heartless live applied after its own fetch; Save Your Tears live fetched and stored the album copy; Faith then published via=live-album in ~5s with no transcode. Still pending: airplane-mode retry proof for transient failures, and the same end-to-end test in the official YouTube Music app.

## 2026-12-18: requirements amended for live artwork (owner decision)

The SRS originally deferred genuine animated providers (FR-046 animated part) and required procedural-only motion for v1 (FR-049). The owner has since approved community-index live artwork, so the requirements are amended rather than left contradicting the shipped code: FR-049 keeps procedural motion as the fallback and adds community live artwork to v1 scope; FR-046 records the community canvas index as the animated source (GPL-3.0 adaptation in NOTICE, provider terms in provider-terms.md); open question D4 is marked resolved; the deferred list now excludes only animated providers beyond the community index. SystemUI still renders GIF only: companion-side MP4/HLS decoding is preparation, so FR-043 (video artwork rendering) stays deferred.

## 2026-12-18: Q5 numeric budgets waived for v1 (owner decision)

Owner decision: v1 is tagged without the soak-derived numeric budgets. The functional and behavioural requirements are verified (device test plan: 21 of 28 tests done, including live MP4/HLS artwork, album sharing, retry, callback, toggles, cache and failure paths), and the remaining soak tests (plan 25-28, plus eviction 23) are deferred to post-v1 measurement. Accepted risk: slow memory growth, battery drain, or a stuck animation over long sessions would only surface in real use. Behavioral requirements remain in force meanwhile (bounded payloads, no added perceptible delay, animation stops when not visible, stock fallback on every failure). Recorded baselines for later comparison: SystemUI PSS 229,984 KB (RSS 245,724 KB), battery 79%, 29.7 C, 2026-12-18. Revisit before any wider release.

## 2026-12-18: v1.0.0 released

Version 1.0.0 (versionCode 2) is tagged and published with the signed APK attached to the GitHub release. The release build was installed over the debug build after an uninstall and verified on the target device: hook loaded on the HyperOS 1 profile, bridge connected, live HLS artwork fetched and applied through the publish callback, and baked animation applied. Signing uses the owner-held keystore outside the repository (SHA-256 2e19558a0c7bb30094996327d9a09db284056098325fe31f5d1c11f6e9410aec); every future update must be signed with the same key. Post-release follow-ups: measure the waived Q5 budgets, test cache eviction, and bump the deprecated setup-java action in CI.

## 2026-12-18: battery-saver pause added (post-v1)

Optional companion toggle "Pause artwork in Battery Saver" (default off). When on and the device is in power-save mode, the hook restores stock artwork instead of applying or animating, checked on every apply/fetch path via `PowerManager.isPowerSaveMode()`. No effect when the toggle is off. A low-battery threshold gate was considered and deferred: the saver-mode signal is the platform's canonical low-power state.
