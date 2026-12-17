# MotionArt project charter

Status: accepted baseline (owner directions applied 2026-12-14; see SRS §1.4)
Date: 2026-12-14
Owner: Sabinaya Khadka

## 1. Purpose and status of this document

This charter authorizes and bounds the MotionArt project. It records what the project is, what it is not, where it must work first, and how the team will know whether it succeeded. It is a planning document, not a requirements specification and not a design. Detailed requirements, architecture, and implementation plans are separate documents, produced later and reviewed before build work starts.

Every statement that depends on evidence carries a confidence label (see Annex A). Statements marked PROPOSED are recommendations that need owner approval. Nothing in this charter should be read as an approved design decision unless it says `Accepted`.

## 2. Project overview

MotionArt is an independent Android project with the tagline "Bring motion to your lock screen." It aims to display matching animated music artwork inside the native Xiaomi HyperOS lock-screen media player, while leaving native playback controls, metadata, and lock-screen behaviour intact.

The finished system has two logical parts (single-APK distribution approved by owner decision, 2026-12-17: one APK carries both the companion app and the module; packaging decision closed):

- A companion application for settings, provider configuration, previews, and diagnostics.
- An LSPosed module that integrates with HyperOS SystemUI (`com.android.systemui`) to replace only the album-artwork presentation.

Between them sit three subsystems: generic playback detection, artwork discovery and matching, and a local encrypted artwork cache. Communication between the companion and SystemUI is a design topic for a later document, not a decision made here.

MotionArt is not a fork of any existing project. Reference projects informed the feasibility investigation (§13). Their code, dependencies, and licences do not transfer to MotionArt.

## 3. Background and problem statement

HyperOS shows static album artwork in its lock-screen media player. Some music services also publish animated artwork (looping video covers) for some releases, but the native player cannot show it: SystemUI loads a static bitmap into an `ImageView` and never animates it.

Two gaps follow. First, there is no mechanism to bring animated artwork to the native player without replacing the whole player, which would risk breaking playback controls. Second, there is no legitimate, well-understood pipeline that goes from "track now playing" to "matching animated artwork" without scraping, credential abuse, or persistent unprotected artwork storage. MotionArt exists to close the first gap safely, and to handle the second honestly: where no suitable artwork can be obtained legitimately, the original static artwork remains.

## 4. Motivation

The owner wants Apple Music-style motion artwork on a HyperOS device, in the native player, without sacrificing stability. A SystemUI modification that crashes can soft-brick the lock screen, so the project values reversibility and failure containment as highly as the visual result. The project is also an engineering exercise in doing a SystemUI integration with evidence, small verified steps, and explicit uncertainty handling, rather than by trial and error on a daily driver.

## 5. Vision

MotionArt makes the HyperOS lock-screen player feel alive: when a track with matching animated artwork plays, the artwork animates in place; in every other case, the phone behaves exactly as stock. The user never loses controls, never sees blank artwork, and can disable the module instantly, returning to stock behaviour.

## 6. Objectives

Objectives are stated as outcomes. Requirement-level detail belongs in the requirements document.

1. Detect active media playback generically, without hardcoding one music application's package.
2. Identify the current track well enough to request matching artwork, and verify any candidate against the playing track before using it.
3. Display animated artwork inside the native HyperOS media player, replacing only the artwork presentation.
4. Preserve native playback controls, seekbar, metadata text, and normal lock-screen behaviour in all modes.
5. Fall back to the original static artwork whenever animated artwork is unavailable, unsuitable, or MotionArt is disabled.
6. Handle track changes, pause, screen-off, and SystemUI recreation without blank artwork, crashes, or boot loops.
7. Cache artwork locally, encrypted at rest in app-private storage, with bounded size and automatic eviction.
8. Give the user a companion app to configure behaviour and diagnose why artwork did or did not animate.

## 7. Scope

### 7.1 In scope for v1

- One target environment (§10), verified before any hook is trusted.
- A guarded SystemUI integration that replaces only the album-art drawable, after the native `setArtwork()` path has run.
- Initial rendering experiment with native Android animated images (GIF / animated WebP via platform `AnimatedImageDrawable`). This is a PROPOSED starting point, to be validated by a spike, not an approved decision.
- Generic MediaSession-based playback detection, with the notification-listener grant flow (see §11).
- Companion app: settings, diagnostics, provider configuration.
- Local encrypted artwork cache with eviction and expiry (exact limits are a later design decision, §16).
- Diagnostics logging sufficient to explain failures without exposing artwork or credentials.

### 7.2 Out of scope for v1

- Immersive (enlarged, Apple Music-style) presentation.
- MP4/HLS video artwork rendering.
- Support for HyperOS versions other than the target in §10.
- Provider integrations whose terms have not been reviewed (§14, risk R4).
- User-facing artwork download, export, or library management.
- Any server, backend, account system, or cloud sync.

### 7.3 Future possibilities (not commitments)

Immersive presentation, additional music services, additional HyperOS versions, and MP4/HLS rendering may be considered after v1. None of these is approved, scheduled, or promised by this charter.

## 8. Out-of-scope items and project boundaries

MotionArt will not introduce:

- A backend server, cloud storage, or synchronization of any kind.
- A conventional database, unless a concrete requirement emerges and is recorded as a decision.
- An artwork redistribution platform, public artwork directory, or remote artwork storage.
- A downloadable extension-APK architecture for v1.
- Scraping, credential harvesting, or bypassing a provider's access controls.
- Copying source code from BitChord (GPL-3.0), HyperMusicCover Enhanced (AGPL-3.0), or HyperCanvas (AGPL-3.0). These are conceptual references only, investigated for behaviour and risks.
- Modifications to PixelMM or any other existing project. PixelMM is the owner's separate Apache-2.0 project and a pattern reference only.

## 9. Intended users and stakeholders

| Role | Interest |
|---|---|
| Owner (Sabinaya Khadka) | Project direction, approvals, manual release and push of Git changes |
| Developer (same person, initially) | Implementation, testing on the target device |
| End user (initially: the owner) | Animated lock-screen artwork with zero loss of stock behaviour |

There is one user and one developer at project start. Roles are separated in documents so decisions remain reviewable if contributors join later.

## 10. Target environment

v1 targets exactly one environment. Compatibility elsewhere is a future, evidence-gated concern.

| Property | Target | Evidence |
|---|---|---|
| Device | Redmi Note 11 4G, model `2201117TG`, codename `spes` | VERIFIED (device properties) |
| ROM | Xiaomi.eu HyperOS 1, build `V816.0.11.0.TGKMIXM` | VERIFIED (device properties) |
| Android | 13, API 33 | VERIFIED (device properties) |
| SystemUI | `com.android.systemui`, `MiuiMediaControlPanel`, `MediaDataManager`, `MediaViewHolder`; `album_art` view is an `ImageView` | VERIFIED (target APK, hash-matched to device) |
| Plugin | `miui.systemui.plugin` (may host some panel components; verify per feature) | VERIFIED (package present) |
| Initial music service | YouTube Music as installed on the device, which is a Morphe fork, **not** Google's package | OBSERVED (`pm list packages`) |

Playback detection must not hardcode the Morphe package, the Google package, or any single player. Spotify, BitChord, and other MediaSession publishers are candidates for later verification, not assumed support.

## 11. Technical constraints

- Java 17, native Android SDK, Gradle Wrapper. Android Views/XML for the initial companion UI. No Kotlin, Flutter, React Native, or other framework without a recorded, justified decision.
- LSPosed modern (libxposed) API as a compile-only dependency, exact version to be verified at build time. The module must never attempt to install or activate the LSPosed framework itself.
- Minimal dependencies. Each dependency needs a stated reason, a licence check, and a pinned version verified against the chosen Android Gradle Plugin and JDK.
- No server infrastructure. All artwork fetching happens on-device, from the companion side; SystemUI performs no network requests.
- SystemUI process safety dominates every other concern: hooks are installed defensively, one failure never blocks remaining hooks, runtime failures route to a circuit breaker, and stock behaviour is the fallback in every error path.
- Playback detection through `MediaSessionManager` requires `MEDIA_CONTENT_CONTROL` (unavailable to a normal app) or an enabled `NotificationListenerService` for the current user (VERIFIED, official Android reference). The companion must therefore guide the user through the system notification-access grant and show detection state in diagnostics. This is a product constraint, not an implementation detail.
- Artwork bytes cross from companion to SystemUI only through a design that satisfies §12. Binder and `SharedMemory` are candidates; their behaviour across the app/SystemUI security domains on this target is UNVERIFIED until an on-device spike.

## 12. Security and privacy considerations

- Artwork is cached locally only, in app-private storage, encrypted with Android Keystore-managed keys (AES-256-GCM is PROPOSED; exact format and limits are a later design decision). Cache entries are bounded, expire, and are evicted automatically. Cached artwork is excluded from Android backup.
- Encryption protects cached files against casual browsing and extraction by other apps or by a user browsing files. It does **not** protect against a rooted or compromised device, process instrumentation, or memory extraction, and project documents must never claim otherwise (VERIFIED limitation of the platform mechanism).
- Encryption does not override provider terms. A provider that prohibits downloading or caching makes its artwork ineligible for the cache, however it is stored (§14, R4).
- No artwork uploads, remote storage, analytics containing artwork, or user accounts. Diagnostics must not log artwork bytes, provider credentials, tokens, or signing secrets.
- The companion-to-SystemUI channel must authenticate its caller (for example, only `com.android.systemui` may deliver or request artwork payloads). Exact mechanism is a design decision.
- Signing credentials live outside the repository. No plaintext secrets in any tracked file.

## 13. Feasibility assessment

Feasibility is **partially established, not proven**. The distinction matters and this charter does not overstate it.

VERIFIED facts:

- The exact target SystemUI and plugin APKs were pulled from the target device and hash-matched to the copies previously decompiled. The media pipeline in that code is: MediaSession metadata → `MediaDataManager` (artwork resolution order: `ALBUM_ART_URI` → `ART_URI` → `DISPLAY_ICON_URI`, then `METADATA_KEY_ART`, then `METADATA_KEY_ALBUM_ART`, then notification large icon) → `MediaCarouselController` → `MiuiMediaControlPanel.bindPlayer()/setArtwork()` → `album_art` `ImageView`.
- `album_art` in this build is itself the `ImageView` (not a container), `centerCrop`, fixed square size. Replacing its drawable touches nothing else in `MediaViewHolder` (title, seekbar, actions are siblings).
- This SystemUI already starts and stops `AnimatedImageDrawable` instances in notification handling (`AnimatedImageNotificationManager`), so platform animated drawables are an in-use, supported pattern in the target process.
- No Media3/ExoPlayer exists in the target SystemUI. A video renderer would be new code inside SystemUI, with surface-lifecycle risk that both investigated reference projects document extensively.
- Playback detection via MediaSession is possible with a user-granted notification listener (VERIFIED, §11). Track title/artist/album are what SystemUI itself displays, so detection data exists.

INFERRED, not yet demonstrated:

- A hook after `setArtwork()` that swaps only the album drawable is the least invasive integration point. It has **not** been run on the device. Class and method names are verified in the APK; behaviour under real playback, recreation, and failure is UNVERIFIED until a guarded spike (§15, milestone gate in the roadmap document).
- Encoded-bytes transfer (companion validates, SystemUI decodes) is expected to be cheaper and safer than transferring decoded frames, based on payload sizes. The IPC mechanism itself is UNVERIFIED across these process domains (§11).

UNVERIFIED / open:

- Whether any legitimate provider supplies matching *animated* artwork by track metadata under terms that permit MotionArt's caching. Reference projects obtain animated artwork only through unofficial endpoints (scraped tokens, embed tokens, session cookies, in-app hooks). None is endorsed here.
- Morphe-fork YouTube Music metadata quirks (title formats, missing album), and behaviour of other players.
- HyperOS 2, 3, and 4 internals. Reference project HyperMusicCover Enhanced targets HyperOS 4 (minSdk 35) and hooks classes that do not exist in the HyperOS 1 target; its hooks do not transfer, only its lifecycle discipline does (INFERRED).

## 14. Major project risks

| ID | Risk | Impact | Mitigation direction (detail in later documents) |
|---|---|---|---|
| R1 | SystemUI crash or boot loop from a faulty hook | Device unusable until module disabled; highest-severity risk | Defensive install, per-hook isolation, circuit breaker, post-`proceed()` mutations only, instant disable path, spike before features |
| R2 | Target-specific names drift (HyperOS updates, plugin-hosted panel) | Hook silently no-ops or fails | Reflection only, named lookup failures, version profile gating, verify on the exact build first |
| R3 | No terms-clean animated artwork source | v1 animates nothing real; core promise unmet | Provider abstraction, static fallback as normal path, terms review gate before any provider is implemented |
| R4 | Provider terms prohibit download/cache/reuse | Legal/licence exposure if ignored | Per-provider terms review recorded in documents; encrypted cache never treated as a loophole (§12) |
| R5 | Notification-listener grant friction or OEM battery killing | Detection silently stops | Companion diagnostics with explicit state, onboarding guidance, early on-device test |
| R6 | Memory/CPU/battery cost inside SystemUI | Jank, OOM in a critical process, battery drain | Hard caps on artwork bytes/dimensions, stop on screen-off, bounded cache, no network/decode-heavy work on the main thread |
| R7 | Copyleft contamination from reference projects | MotionArt's Apache-2.0 intent compromised | Reference-only rule (§8); independent implementation; licence check per dependency |
| R8 | Wrong-artwork matches (same title, different song) | Visible wrong animation; trust loss | Normalised matching, candidate verification against playing track, no-match ⇒ stock artwork |

## 15. Success criteria

The project succeeds when all of the following hold on the target environment (§10). Criteria are written to be checkable in a later test plan; numeric thresholds (cache size, match rates, frame budgets) will be set in requirements, not invented here.

- With a known animated artwork available, the lock-screen player shows it animated in the native layout, with working controls, seekbar, and metadata.
- With no artwork available, or MotionArt disabled, the player is indistinguishable from stock.
- Track changes never show blank artwork; the previous or stock artwork stays until a verified replacement is ready.
- Pause, screen-off, track end, and SystemUI recreation leave no stuck animation, leaks, or crashes across repeated cycles and reboots.
- Playback detection works for the installed YouTube Music client without hardcoding its package, and diagnostics explain every miss.
- Cached artwork is found only as encrypted, app-private files, within the configured bound, and never appears in backup or shared storage.
- Killing or disabling the module at any point returns the device to stock lock-screen behaviour.

Explicit non-criteria for v1: immersive presentation, MP4/HLS playback, and support for other HyperOS versions or players. Their absence does not make v1 unsuccessful.

## 16. Assumptions and unresolved questions

Assumptions (each needs confirmation where noted):

- A1. The owner tests on the physical target device. (Needs owner confirmation of testing cadence.)
- A2. LSPosed (modern libxposed API) is available and permitted on the target ROM. Resolved: verified on the target device during Milestone 3 (module loads in SystemUI on the SDK 33 baseline).
- A3. The user (owner) accepts granting notification-listener access to the companion app. (Owner decision.)

Unresolved questions requiring owner decision (full list in the final report of this job):

- Q1. v1 artwork source direction, given R3/R4: static-only enhancement first, user-configured provider endpoint, or pipeline-first with synthetic assets until a terms-clean provider is approved. (Resolved by owner direction: pipeline-first with synthetic assets.)
- Q2. Cache limits: maximum total size, per-entry size cap, and expiry period.
- Q3. Repository location and remote: this repository is currently empty with no remote; confirm it is the permanent home before the first commit (no commit is made by this job). (Resolved: this repository was confirmed as the project home and published on GitHub.)
- Q4. Rendering direction for the first spike: native animated images (PROPOSED, §7.1) versus deferring all rendering until a video provider decision exists. (Resolved by owner direction: native animated-image experiment approved for the initial spike.)

## Annex A. Documentation conventions

These conventions are PROPOSED by this charter and take effect on owner approval. They are deliberately small.

- **Format:** Markdown, GitHub-flavoured. One topic per file. Sentence-case headings. Short paragraphs, lists where three or more items would otherwise be a paragraph. Code fences tagged by language. No em dashes as punctuation; use a colon, comma, or period.
- **Layout:** numbered phase folders under `docs/` (`01-project-planning/`, `02-requirements/`, …) holding phase documents, plus `docs/adr/` for decision records (Annex B). Files are created when a phase actually starts. No empty placeholder documents.
- **Identifiers:** requirements `FR-n` (functional) and `NFR-n` (non-functional), defined only in the requirements document. Risks `R-n`. Decisions are ADR numbers (Annex B), never renumbered. Milestones `M-n` in planning documents.
- **Evidence labels:** `VERIFIED` (directly confirmed by source, device output, or official documentation), `OBSERVED` (directly seen, not independently validated), `INFERRED` (conclusion from available evidence), `PROPOSED` (recommendation awaiting approval), `UNVERIFIED` (insufficient evidence). Labels attach to claims, not to whole documents, and a PROPOSED item must never be written as if accepted.
- **Versioning:** each document carries `Status` (draft / review / accepted) and `Date`. Accepted documents change only by a superseding document or a dated amendment note. Project documents and code change together when behaviour changes; a stale document is corrected or deleted, not left to mislead.
- **Diagrams:** Mermaid in Markdown (flowcharts, sequence diagrams) when a picture genuinely shortens explanation. No diagram files, image exports, or modelling artefacts unless a later phase justifies them.
- **Language:** active voice, address the reader as "you" where instructions are given, present tense, contractions allowed. State limits and unknowns explicitly. Match the precision of the claim to the strength of the evidence.

## Annex B. Proposed documentation structure

Each document exists because a later decision needs it. Nothing is created ahead of its phase.

| Document | Phase | Why it earns its place |
|---|---|---|
| `docs/01-project-planning/project-charter.md` (this file) | Planning | Bounds scope, targets, risks, and success before requirements exist |
| `docs/01-project-planning/roadmap.md` | Planning | Ordered, small, testable milestones with dependencies; dropped by owner decision (2026-12-17) — milestone history lives in `docs/decision.md` |
| `docs/02-requirements/requirements.md` | Requirements | Numbered FR/NFR requirements with acceptance criteria per requirement; the contract tests are written against |
| `docs/03-architecture/architecture.md` | Architecture | Companion/SystemUI split, IPC choice, cache design, lifecycle, with diagrams where they help |
| `docs/03-architecture/provider-terms.md` | Architecture | Per-provider terms verdicts (download/cache/reuse); gates milestone "provider integration" |
| `docs/adr/NNNN-title.md` | Architecture | One record per expensive-to-reverse decision (MADR-style: context, options, decision, consequences; statuses proposed/accepted/superseded). First candidates: SystemUI hook point, IPC mechanism, cache encryption design, rendering format |
| `docs/04-testing/test-plan.md` | Testing | On-device test cases mapped to requirements, failure-injection cases (bad artwork, killed module, SystemUI recreation), pass/fail record |
| `docs/05-release/release-checklist.md` | Release | Build, sign, install, and rollback steps; created when the first release is actually prepared |
| `README.md` (root) | Maintenance | What MotionArt is, target, install outline, links into `docs/`. Created when there is something installable to describe, not before |
| `ARTWORK_POLICY.md` (root) | Maintenance | The storage/licence rules of §12 in user-facing form, once caching exists |

Explicitly not planned: ER diagrams, database documents (no database, §8), server deployment plans (no server), and process paperwork beyond the small set above. If a future phase needs a document not listed here, it is added by amending this annex, with a one-line reason.
