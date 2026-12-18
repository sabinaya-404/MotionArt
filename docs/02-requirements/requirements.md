# MotionArt software requirements specification

Status: Draft for my review
Date: 2026-12-14
Basis: `docs/01-project-planning/project-charter.md`, plus my directions recorded in §2.2

## 1. Document information

### 1.1 Purpose

This specification defines what MotionArt must do in v1, in testable terms. It is the contract that architecture and testing are written against. It does not design the system: component structure, IPC protocol choice, and class design belong to the architecture document.

### 1.2 Relationship to the Project Charter

The charter bounds the project (scope, target, risks, success criteria). This SRS refines the charter objectives into numbered requirements. Where the two disagree, the charter wins and the disagreement is reported, not silently resolved here. One sequencing note: charter §15 expected numeric thresholds to be set here; my direction defers exact cache and performance limits until architecture constraints are understood. Thresholds are therefore marked TBD in §5, by my decision, not by omission.

### 1.3 Scope of this specification

In scope: functional behaviour, non-functional qualities, external interfaces at requirements level, constraints, use cases, acceptance conditions, priorities, traceability, and open questions for v1.

Out of scope: detailed design, IPC protocol selection, cache format and limits, provider selection, immersive presentation, MP4/HLS rendering, and support for HyperOS versions other than the target. Items the charter lists as future possibilities appear here only as DEFERRED requirements, so they cannot silently enter v1.

### 1.4 Directions I approved and applied

1. Pipeline-first development: synthetic artwork validates the integration before any third-party provider work.
2. Cache size and expiration values: deferred until cache architecture is understood (TBD, §5). Implemented values are recorded with FR-034 and FR-035.
3. Repository home: the existing local MotionArt repository, confirmed.
4. Initial rendering experiment: native Android `AnimatedImageDrawable` with animated GIF/WebP. Approved as an experiment, not as the final rendering architecture.
5. Target: Redmi Note 11 4G (`spes`), Xiaomi.eu HyperOS 1, Android 13/API 33, build `V816.0.11.0.TGKMIXM`.
6. Initial music client: installed YouTube Music Morphe fork; detection must remain generic.
7. Storage: local-only, app-private, encrypted artwork cache. No server, sync, public library, or export.
8. SystemUI integration: preserve native controls; modify only artwork presentation.
9. No source code or dependencies from GPL/AGPL reference projects. PixelMM untouched.

## 2. Product overview

MotionArt shows matching animated music artwork inside the native HyperOS lock-screen media player. It has two logical parts: a companion application (detection, discovery, cache, settings, diagnostics) and an LSPosed module operating inside SystemUI (artwork replacement only). Single-APK distribution is approved (my decision, 2026-12-17): one APK carries both parts, and all device verification uses this packaging. The intended user is initially me, acting as both developer and user. Operating constraints (target device, LSPosed, notification-listener grant, provider terms) are in §4 and §8. Evidence labels follow the charter Annex A; unverified technical dependencies are marked as such and never written as proven capability.

## 3. Definitions

- **Track key:** a stable identity derived from playback metadata (for example normalized title plus artist), used to match artwork to the playing track. Exact derivation is a design decision.
- **Candidate:** artwork obtained for a track key, not yet verified as belonging to that track.
- **Stock artwork:** the static artwork SystemUI would display without MotionArt.
- **Synthetic artwork:** locally supplied test animation with known metadata, used to validate the pipeline before providers exist.

## 4. Functional requirements

Priorities: MUST = v1 fails without it; SHOULD = important, not a blocker; COULD = optional; DEFERRED = explicitly outside this phase. Every requirement lists its primary verification method (see §7 for method meanings). Unit tests cover the pure logic layers and run in CI-less local builds (`:app:testDebugUnitTest`); Android-boundary behaviour is verified manually on the target device and recorded in `docs/decision.md`. Manual results are labelled as such wherever they appear.

### 4.1 Playback detection

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-001 | MotionArt shall detect active media sessions through generic Android media-session mechanisms, without hardcoding any single music application's package name. | MUST | On-device test with two different players |
| FR-002 | MotionArt shall obtain, for the active session, the metadata needed to identify the track: at minimum title and artist, plus album and duration when the player provides them. | MUST | On-device test; diagnostics inspection |
| FR-003 | MotionArt shall handle missing or incomplete metadata (blank title or artist, missing album) by treating the track as unmatchable and keeping stock artwork, without errors reaching the user. | MUST | On-device test with incomplete-metadata track; failure injection |
| FR-004 | MotionArt shall react to session changes (new, ended, switched player) and to playback-state changes (playing, paused, stopped) for the active session. | MUST | On-device test |
| FR-005 | MotionArt shall use only the playback-detection access the platform grants (notification-listener grant for the current user, or the system `MEDIA_CONTENT_CONTROL` permission, which the platform may grant to privileged callers) and shall report absence of access as a diagnosable state, not a crash or silent failure. | MUST | On-device test with grant revoked |
| FR-006 | MotionArt shall not require any specific player to be installed; with no active session, MotionArt stays idle and invisible. | MUST | On-device test (no playback) |

### 4.2 Artwork discovery and matching

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-007 | MotionArt shall resolve artwork candidates for the current track key through a provider abstraction, so sources can be added or removed without changing detection or rendering. | MUST (structure); provider contents DEFERRED per FR-034 | Static inspection; unit test with fake provider |
| FR-008 | MotionArt shall validate every candidate against the current track's metadata before use. A candidate whose title or artist does not match the playing track shall be rejected. | MUST | Unit test (matching rules); on-device test with wrong candidate |
| FR-009 | MotionArt shall reject uncertain matches: when metadata is insufficient to verify a candidate (FR-003), no animated artwork is shown for that track. | MUST | Unit test; on-device test |
| FR-010 | MotionArt shall support synthetic artwork: locally supplied animated artwork with known metadata, usable end-to-end (discovery, validation, cache, display) without network access. Superseded for publishing: synthetic payloads are no longer published — a cache miss leaves stock artwork in place until a real cover arrives (see `docs/decision.md`, 2026-12-16). Synthetic data remains in tests only. | MUST | On-device test in offline/synthetic mode |
| FR-011 | MotionArt shall fall back to stock artwork whenever no valid animated candidate exists, validation fails, retrieval fails, or the candidate format cannot be rendered. Fallback is a normal path, not an error state. | MUST | On-device test; failure injection |
| FR-012 | MotionArt shall validate candidate format and bounds (decodable animated image within configured size limits: 2048 px per dimension, 600 frames, 16 MB per payload) before transfer to SystemUI. Oversized or undecodable candidates are rejected in the companion, never inside SystemUI. | MUST | Unit test; failure injection |
| FR-013 | MotionArt shall not fetch artwork whose provider terms prohibit the intended retrieval or caching. A provider becomes usable only after its terms are recorded as permitting download, local caching, and display (see `docs/03-architecture/provider-terms.md`). Cover Art Archive (static) is recorded and adopted; animated sources remain unadopted. | MUST | Static inspection of provider-terms record |

### 4.3 SystemUI integration

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-014 | MotionArt shall integrate with the target native media player by replacing only the album-artwork presentation, after the native artwork path has run. | MUST | On-device test |
| FR-015 | MotionArt shall preserve all native player functions: playback controls, seekbar and scrubbing, title/artist text, app icon, seamless/cast affordances, and lock-screen widgets. | MUST | On-device test (operate every control) |
| FR-016 | MotionArt shall never leave the artwork view blank or removed. While the native player still represents the previous track, its existing presentation may remain. Once the native player updates to a new track, that track's native stock artwork shall be displayed until its own validated animation is ready (see FR-024). At no point shall artwork be blank. | MUST | On-device test (track-change transitions) |
| FR-017 | MotionArt shall restore native presentation safely when it is disabled, its module is inactive, or its data is unavailable. Two disable paths are distinguished. (a) Disabling through companion settings while the module is running shall stop animated presentation and return to stock artwork without requiring a restart; this behaviour shall be verified on the target device. (b) Disabling the module through LSPosed takes effect only through the framework's module lifecycle (which may require a SystemUI restart or another lifecycle action); MotionArt shall not promise immediate restoration or any specific restart behaviour for this path until that lifecycle is verified on the target device. In both cases, the safe expected outcome is full restoration of native presentation once the disable takes effect. | MUST | On-device test (companion-setting disable mid-playback; LSPosed-disable behaviour observed and recorded, per Q6) |
| FR-018 | MotionArt shall perform no network requests inside SystemUI. All retrieval happens in the companion process. | MUST | Static inspection; network monitor on device |
| FR-019 | MotionArt shall install SystemUI hooks defensively: each hook is independent, a failed lookup or installation disables only that hook, and a runtime failure never propagates into SystemUI code paths. | MUST | Failure injection (simulate missing class/method) |
| FR-020 | MotionArt shall work only in `com.android.systemui` and on the verified HyperOS 1 build profile in v1. On any other build, it shall remain inactive rather than guess. | MUST | On-device test on target; static inspection of profile gate |

### 4.4 Animation behaviour

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-021 | MotionArt shall animate artwork while playback is active and the artwork is visible. | MUST | On-device test |
| FR-022 | MotionArt shall suspend animation when the screen is off and resume correctly on wake if the same track is still playing. | MUST | On-device test |
| FR-023 | MotionArt shall freeze the current artwork frame while paused (implemented default, verified on device in Milestone 8). My decision (2026-12-17): pause behaviour is fixed freeze-frame for v1; no user setting (Q3 closed). Animation shall not continue consuming decode work while paused beyond holding a still frame. | MUST | On-device test (pause/resume) |
| FR-024 | MotionArt shall handle track changes consistently with FR-016: while the native player still represents the previous track, its existing presentation may remain; once the native player updates to a new track, that track's native stock artwork shall be shown until the new track's own validated animation is ready, then switch once to that animation. The previous track's animation shall never be displayed as the new track's artwork, late or stale artwork for a previous track shall never be displayed, and no transition shall show blank artwork. | MUST | On-device test (rapid skip, slow synthetic fetch) |
| FR-025 | MotionArt shall release animation resources when playback ends, the session terminates, or the media player is destroyed. | MUST | On-device test; memory inspection |
| FR-026 | MotionArt shall recover safely from SystemUI recreation: after restart, it re-establishes state from current playback rather than assuming prior state, and never crashes or loops on startup. | MUST | On-device test (kill/restart SystemUI repeatedly) |
| FR-047 | On the lock screen surface, MotionArt shall animate artwork by default whenever FR-021 applies. No user toggle gates lockscreen animation in v1. | MUST | On-device test (locked device, track playing) |
| FR-048 | On the notification shade surface, MotionArt shall keep stock static artwork by default. The companion shall offer a toggle (default off); when the user enables it, shade artwork animates like the lockscreen. Disabling shade animation, or moving from lockscreen to shade with it off, shall restore the stock drawable and stop our animation on the shared player view. | MUST | On-device test (shade with toggle off and on) |
| FR-049 | For v1, motion on static artwork shall be procedural (renderer-generated zoom/pan of the still image). Genuine animated artwork from the community canvas index is also in v1 scope by owner decision (2026-12-18, see `docs/decision.md`): when the index has a clip for the track or its album, that live artwork is shown instead, with procedural motion as the fallback. Other animated sources remain deferred until a legitimate provider is recorded. | MUST | On-device test (procedural motion on static cover; live clip on indexed track) |

### 4.5 Companion application

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-027 | MotionArt shall provide a companion application for configuration, including at minimum enable/disable MotionArt. Exposing the paused-animation behaviour as a user setting is conditional on my Q3 decision (FR-023, resolved: fixed behaviour); if Q3 keeps a single fixed behaviour, no such setting is required. | MUST | Manual usability test |
| FR-028 | The companion shall explain why notification access is required, guide the user to the system grant screen, and reflect the current grant state accurately. | MUST | Manual usability test |
| FR-029 | The companion shall display diagnostics: detection state (access, active session, current track), and for the current track why animated artwork is or is not displayed (no candidate, rejected match, undecodable, disabled, and similar reason codes). | MUST | Manual usability test; on-device test |
| FR-030 | The companion shall provide a settings-based disable that stops animated presentation while the module is running (FR-017a). Disabling through LSPosed remains available to the user but is governed by the framework lifecycle described in FR-017b; the companion shall describe it accurately without promising immediate effect. | MUST | On-device test; manual usability test (wording accuracy) |
| FR-031 | The companion may show artwork previews for the current track. Previews use the same validated, cached data as rendering; no separate unvalidated fetch path. | COULD | Manual usability test |

### 4.6 Artwork cache

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-032 | MotionArt shall cache artwork locally on the device, in app-private storage only. No artwork is written to shared/public storage. | MUST | Static inspection; on-device file inspection |
| FR-033 | Cached artwork shall be encrypted at rest with an Android Keystore-managed key. Plaintext artwork bytes shall not be written to disk at any point in the caching path. (Algorithm and format: architecture decision; AES-256-GCM is the charter's PROPOSED candidate.) | MUST | Static inspection; on-device file inspection (ciphertext only) |
| FR-034 | The cache shall be bounded in total size (64 MB) and per-entry size (16 MB payload cap), with automatic eviction. Exceeding a limit evicts older entries; it never fails playback or SystemUI. | MUST | Unit test (eviction logic); on-device test at configured limit |
| FR-035 | Cache entries shall expire after 30 days and expired entries shall be treated as absent and removed. This requirement does not establish a user-facing setting for the period. | MUST | Unit test; on-device test with short expiry |
| FR-036 | Corrupted, undecryptable, truncated, or version-mismatched cache entries shall be discarded safely and treated as cache misses. Corruption must never crash the companion or SystemUI, and must never surface as wrong artwork. | MUST | Failure injection (corrupt entries) |
| FR-037 | Cached artwork shall be excluded from Android backup and device transfer. Restoring a backup shall not restore artwork entries. | MUST | On-device test (backup inspection) |
| FR-038 | The cache shall be keyed so artwork for one track can never be served for a different track without passing FR-008 validation against the stored candidate's metadata. Provider or format changes invalidate affected entries. | MUST | Unit test; failure injection (swapped entries) |

### 4.7 Diagnostics

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| FR-039 | MotionArt shall record structured diagnostics sufficient to explain, for any track, why animated artwork was or was not displayed, using the reason codes of FR-029. | MUST | On-device test; log inspection |
| FR-040 | Diagnostics shall not record artwork bytes, provider credentials or tokens, signing secrets, or unrelated notification content. Track title/artist in diagnostics is permitted (needed for diagnosis); artwork content is not. | MUST | Static inspection; log inspection |
| FR-041 | MotionArt shall provide actionable failure reporting: hook-install failures, IPC failures, cache failures, and detection-access loss each produce a named diagnostic, following the charter's named-failure principle. | SHOULD | Failure injection; log inspection |

### 4.8 Deferred in v1 (recorded so they cannot enter scope silently)

| ID | Requirement | Priority |
|---|---|---|
| FR-042 | Immersive (enlarged, Apple Music-style) lock-screen presentation. | DEFERRED |
| FR-043 | MP4/HLS video artwork rendering. The approved experiment is native animated images (GIF/WebP); video is a separate, later decision. | DEFERRED |
| FR-044 | Support for HyperOS versions other than the target build. | DEFERRED |
| FR-045 | Verified support claims for specific additional players (Spotify, BitChord, others). Detection is generic (FR-001); per-player verification is later work. | DEFERRED |
| FR-046 | Static network provider (Cover Art Archive via MusicBrainz) implemented under FR-013's recorded terms. The animated source is the community canvas index (third-party manifest), adopted by owner decision (2026-12-18): GPL-3.0 code adaptation recorded in `NOTICE`, provider terms in `docs/03-architecture/provider-terms.md`. Other animated providers remain DEFERRED. | MUST (static and community live) | On-device test (real cover applied; live canvas on indexed track) |

## 5. Non-functional requirements

Numeric thresholds that need measurement are marked TBD. None are invented here.

| ID | Requirement | Priority | Verification |
|---|---|---|---|
| NFR-001 | Stability: no MotionArt failure may crash SystemUI, trigger a boot loop, or block the lock screen. Every failure path ends in stock behaviour (FR-011, FR-017, FR-019). | MUST | Failure injection; repeated restart cycles on device |
| NFR-002 | Failure isolation: a failure in detection, discovery, cache, or IPC degrades only that subsystem; hooks already installed keep working, and vice versa. | MUST | Failure injection per subsystem |
| NFR-003 | Responsiveness: normal lock-screen interactions (wake, swipe, controls, scrubbing) shall not be delayed by MotionArt work. Threshold TBD (Q5). | MUST (no added perceptible delay); numeric TBD | On-device test; frame-time measurement (TBD method) |
| NFR-004 | Memory: MotionArt's additional memory inside SystemUI shall be bounded not only in encoded artwork file size (FR-012) but also in decoded artwork memory: decoded frames and drawable buffers held in SystemUI shall have an explicit bound, and shall be released per FR-025. A numeric budget for decoded memory is TBD (Q5). | MUST (bounded/released); numeric TBD | On-device memory inspection over playback cycles |
| NFR-005 | CPU/battery: animation decode shall stop when artwork is not visible (screen off, dismissed) per FR-022/FR-023. No periodic polling loops in SystemUI. Incremental battery budget TBD (Q5). | MUST (stop conditions); numeric TBD | On-device test; battery stats comparison |
| NFR-006 | Security: cached artwork is encrypted at rest (FR-033), app-private (FR-032), excluded from backup (FR-037), and no secrets exist in tracked files. The companion-to-SystemUI channel authenticates its caller (mechanism: architecture). | MUST | Static inspection; on-device file/backup inspection |
| NFR-007 | Privacy: no artwork, credentials, or unrelated notification content leaves the device or enters logs (FR-040). No accounts, analytics, or tracking. | MUST | Static inspection; log and network inspection |
| NFR-008 | Reliability: repeated cycles of track change, pause, screen on/off, SystemUI restart, and reboot shall not accumulate errors, leaks, or stuck animations. | MUST | On-device soak test (cycles defined in test plan) |
| NFR-009 | Compatibility (v1): behaviour is specified and verified only for the §9 target environment. Outside it, MotionArt shall be inactive (FR-020), never partially active. | MUST | Static inspection; (later) per-version tests |
| NFR-010 | Maintainability: SystemUI integration uses reflection with named failures and a version-profile gate, so a renamed class or method degrades to inactivity with a named diagnostic instead of a crash or silent no-op. | MUST | Failure injection; code inspection |
| NFR-011 | Usability: a first-time user can reach a correct detection state (granted or knowingly not granted) from the companion without external instructions, and can tell why artwork is not animating from FR-029 diagnostics. | SHOULD | Manual usability test |
| NFR-012 | Licence hygiene: GPL/AGPL reference code is included only with its copyright notices retained and recorded in `NOTICE`; every dependency carries a recorded licence compatible with GPL-3.0. | MUST | Static inspection (dependency and licence inventory) |
| NFR-013 | Testability: matching rules, cache eviction/expiry, and metadata handling shall be exercisable without a device or network (unit-testable seams), so FR-008/FR-034/FR-035/FR-036 can be verified off-device. | SHOULD | Inspection of test suite once it exists |
| NFR-014 | Performance of discovery: a cache hit shall require no network access. A cache miss shall not block display of stock artwork while retrieval proceeds. End-to-end artwork-ready latency budget TBD (Q5). | MUST (non-blocking); numeric TBD | On-device test (offline cache hit; slow synthetic fetch) |

## 6. External interface requirements

Requirements level only. Protocols and class structures are architecture decisions.

- **Android media-session interfaces.** MotionArt consumes other apps' published sessions: session list and change events, controller metadata (title, artist, album, duration, artwork fields), and playback state. It does not publish sessions of its own in v1. Access uses the user-granted notification-listener path (FR-005).
- **Notification-listener interface.** The companion declares a listener service bound by the system only when the user grants notification access. Callbacks and the grant state are inputs to detection and diagnostics (FR-028, FR-029).
- **LSPosed/SystemUI interface.** The module operates inside `com.android.systemui` through whichever supported LSPosed API and lifecycle integration the architecture phase selects; this specification does not choose an API. It installs hooks by reflection against the verified HyperOS 1 profile and reads companion settings through the framework's settings channel. It must not assume classes beyond the verified target (§9).
- **Companion-to-SystemUI interface.** The two sides exchange: settings (enable/disable, behaviour options), current-track identity and generation, validated artwork payloads or references to them, playback/screen state needed for animation control, and reason codes for diagnostics. The mechanism is UNVERIFIED on target (Q1) and must satisfy FR-018 (no network in SystemUI), FR-024 (stale payloads rejected), and NFR-006 (caller authentication).
- **Provider interface.** A provider receives a track identity (normalized metadata) and returns zero or more candidates with their own metadata, format, and source identity, or nothing. Providers are untrusted input: every candidate passes FR-008, FR-012, and FR-013 before use.
- **Local storage and Android Keystore interfaces.** Storage is app-private files only (FR-032), encrypted with a Keystore-managed key (FR-033), excluded from backup (FR-037). Cache metadata (keys, sizes, timestamps, expiry) is stored separately from artwork bytes and contains no artwork content.
- **User interface.** Companion screens: setup/permission guidance, settings, diagnostics, optional preview (FR-031). Lock-screen UI is entirely SystemUI's; MotionArt adds no controls of its own in v1.

## 7. Verification methods

- **Unit test:** off-device automated test of pure logic (matching, normalization, eviction, expiry, corruption handling).
- **Integration test:** companion subsystems together, with fake providers/sessions, no device.
- **On-device test:** behaviour observed on the physical target (§9), including controls operation and repeated cycles.
- **Failure injection:** deliberately broken inputs (missing classes, corrupt cache, stale payload, revoked grant, undecodable artwork) with required degradation observed.
- **Manual usability test:** a person follows the companion flows without prior instructions.
- **Static inspection:** source, manifests, file locations, logs, or dependency inventory read against the requirement.

## 8. Constraints and dependencies

VERIFIED constraints:

- Target and pipeline facts as recorded in the charter (§13): hash-matched SystemUI APK, `MiuiMediaControlPanel.setArtwork()` → `album_art` ImageView, existing `AnimatedImageDrawable` precedent, no Media3 in target SystemUI.
- MediaSession access for a normal app requires the notification-listener grant (official Android reference; charter §11).
- Installed YouTube Music is a Morphe fork, not Google's package (OBSERVED).
- Platform animated-image support (`AnimatedImageDrawable` via `ImageDecoder`, API 28+) exists on API 33-equivalent targets; its behaviour in this SystemUI's media panel is UNVERIFIED until the spike required by FR-014/FR-021 testing.

UNVERIFIED dependencies (must not be relied on until tested):

- D1. LSPosed modern API availability/activation on the target ROM (charter A2). Gates all SystemUI requirements.
- D2. Companion-to-SystemUI IPC across the app/SystemUI security domains (Q1). Gates end-to-end display (FR-014) with real companion data; synthetic in-process validation (FR-010) does not depend on it.
- D3. Hook behaviour under real playback, recreation, and failure on target (FR-019, FR-026). Gates trust in FR-014.
- D4. Any legitimate animated-artwork provider and its caching terms (Q4). Gates FR-046 only; synthetic path (FR-010) is independent by design. **Resolved 2026-12-18** by owner decision: community canvas index adopted (see `docs/decision.md`).
- D5. Notification-listener survival under HyperOS battery management (risk R5). Affects FR-001 reliability in the field, not correctness of detection when alive.

Hardware constraints: the target device class has modest RAM headroom for a critical system process; NFR-004 caps exist for this reason. Exact figures are TBD (Q5).

## 9. Use cases

Actors: **User** (me, initially), **System** (MotionArt companion + module). Flows are textual and normative at requirement level.

1. **User enables MotionArt.** User installs the companion application and enables the LSPosed module for SystemUI through the supported framework process per setup guidance, then completes companion setup. (Packaging: single APK, my decision 2026-12-17, §2.) System shows module state and detection state. (FR-020, FR-027, FR-028)
2. **User grants notification access.** Companion explains why access is needed, opens the system grant screen, and updates its displayed state from the actual grant when the user returns. If denied, detection remains off and diagnostics say so. (FR-005, FR-028)
3. **A track starts playing.** Player publishes a session; MotionArt detects it, reads title/artist (and album if present), and forms the track key. Incomplete metadata leads to the unmatchable path (use case 5). (FR-001–FR-004)
4. **Matching animated artwork is available.** MotionArt resolves a candidate (cache first, then synthetic/provider source), verifies it against the track, validates format/bounds, transfers it to SystemUI, and the artwork animates in the native player with controls intact. (FR-007–FR-012, FR-014, FR-021)
5. **No matching artwork is available.** No candidate, a rejected candidate, or a retrieval failure leaves stock artwork displayed, animation absent, and a reason code recorded. The player works normally throughout. (FR-011, FR-029, FR-039)
6. **Track changes while artwork is displayed.** While the native player still represents the previous track, its existing presentation may remain. Once the native player updates to the new track, the new track's stock artwork is shown until its own validated animation is ready, then switched to once. A slow or failed fetch never blanks the view and never shows the previous track's animation under the new track. (FR-016, FR-024)
7. **Playback is paused or resumed.** Pause freezes the current frame (FR-023 implemented default) without decode churn; resume restarts animation for the still-current track. (FR-004, FR-023)
8. **Screen turns off and wakes.** Screen-off suspends animation and releases decode resources; wake resumes the correct state for current playback (playing ⇒ animate, paused ⇒ paused behaviour, changed track ⇒ per use case 6). (FR-022)
9. **SystemUI restarts.** MotionArt re-derives state from current playback, re-applies artwork only if still valid for the current track, and otherwise shows stock. No crash, no loop, no stale animation. (FR-026)
10. **MotionArt is disabled.** Via the companion setting, animated presentation stops and stock artwork/behaviour return without a restart. Via the LSPosed module toggle, restoration occurs when the framework lifecycle applies the change, which may involve a SystemUI restart; the exact behaviour is UNVERIFIED on target and must be observed and documented (Q6), not promised in advance. (FR-017, FR-030)
11. **Cached artwork is unavailable or corrupted.** Missing, expired, or corrupt entries are treated as cache misses (and discarded per FR-036); the track resolves again through discovery or falls back to stock. The user sees no error dialog for a cache fault. (FR-034–FR-038)

## 10. Traceability

Charter objectives (§6 of the charter) mapped to requirements and primary verification. `—` means the objective is covered by the listed requirements jointly.

| Charter objective | Requirements | Primary verification |
|---|---|---|
| 1. Generic detection | FR-001–FR-006, FR-041 | On-device (two players); grant-revoked injection |
| 2. Identify + verify candidates | FR-002, FR-007–FR-009, FR-013, FR-038 | Unit (matching); on-device |
| 3. Display in native player | FR-014, FR-018–FR-021 | On-device; static inspection |
| 4. Preserve native player | FR-015, FR-016 | On-device (all controls) |
| 5. Stock fallback | FR-011, FR-017 | On-device; failure injection |
| 6. Lifecycle safety | FR-022–FR-026, FR-047, FR-048, NFR-001, NFR-002, NFR-008 | On-device cycles; failure injection |
| 7. Encrypted bounded cache | FR-032–FR-038, NFR-006 | Unit (eviction/expiry/corruption); file/backup inspection |
| 8. Companion + diagnostics | FR-027–FR-031, FR-039–FR-041, NFR-011 | Manual usability; log inspection |

Cross-cutting: NFR-003–NFR-005 (performance/memory/battery) verify against FR-012, FR-021–FR-023, FR-025; NFR-007 against FR-040; NFR-009/NFR-010 against FR-019/FR-020; NFR-012 against the dependency inventory; NFR-013 against the future test suite structure. Deferred FR-042–FR-046 intentionally trace to no v1 verification.

## 11. Open questions

None of these blocks writing the SRS. Blocking status is noted where a milestone cannot start without an answer.

- Q1. **IPC mechanism** between companion and SystemUI (Binder payloads, SharedMemory, provider stream, or other), including SELinux behaviour on target. Blocks end-to-end milestones after the synthetic in-process proof; the spike is the intended resolution. (Dependency D2.)
- Q2. **Cache limits:** maximum total size, per-entry cap, entry expiry period, and any count cap. Deferred by my direction until cache architecture is understood.
- Q3. **Paused-animation configurability.** Resolved by my decision (2026-12-17): fixed freeze-frame for v1, no user setting. Default behaviour is implemented (freeze frame, Milestone 8, verified on device).
- Q4. **Legitimate animated-artwork availability and terms.** Static covers are resolved and recorded (`docs/03-architecture/provider-terms.md`). Still open: whether any animated-artwork source permits download + local encrypted caching + display. Blocks only animated provider work.
- Q5. **Numeric quality thresholds:** added lock-screen latency budget, SystemUI memory budget, CPU/battery budget, artwork-ready latency. My decision (2026-12-17): measure baselines first (device soak and measurements), then set the budgets from those measurements before tagging v1. Not invented in advance.
- Q6. **LSPosed activation/recovery expectations on target:** confirm availability (D1), and define the supported disable/re-enable path the user follows if SystemUI misbehaves (beyond FR-017/FR-030). Observed on target (2026-12-17): toggling the module in LSPosed manager has no immediate effect on a running SystemUI; the toggle takes effect on the next SystemUI restart or reboot (off + restart → module not loaded, stock only; on + restart → loaded, hooks installed, animation resumes). Documented in the README setup section.
- Q7. **Track-key definition** (which metadata fields, normalization rules) needed by FR-002/FR-008 implementation. Architecture-phase detail; the requirement is only that identity be stable and verifiable.
- Q8. **Morphe-fork metadata quirks** in practice (title suffixes, missing albums). To be recorded from on-device observation during detection testing; FR-003 already defines safe behaviour meanwhile.

## 12. Deferred features register

For the avoidance of scope creep, the following are DEFERRED in v1 and require a charter/SRS amendment to enter scope: immersive presentation (FR-042), MP4/HLS video artwork rendering (FR-043), other HyperOS versions (FR-044), per-player verified support claims (FR-045), animated providers other than the community canvas index (FR-046), artwork export/library features, accounts, backend/sync (charter §8).
