# Identity on iOS, first-use identity, export/import and deletion — implementation plan

Status: **planned 2026-12-26**; batches 1 and 2 done (2026-12-27, up to `3599c7d`), **batch 3 done
and deployed** (2026-12-27, `d8632af` here + `7469612` in the server repo), **batch 4 docs done**
(2026-12-28, `5bb8fb1`, `263c174`). TestFlight: build 4 hand-tested on an iPhone 2026-12-28 — two
bugs found and fixed in **build 5** (`c54e348`, uploaded); Import & Export hidden for build 6
(`d7227ea`). **Build 6** (`8b6bcb0`, 2026-12-30) fixed the share-extension hang and added its
confirmation and edit form (`17475f7`, `fced2ea`), and was hand-tested end to end on the iPhone with
the desktop app as second device: share, identity file, Join, reset/restore, linking, delete — all
pass (T10, E5, T13, R1). Four small findings are fixed for build 7 (see T13). **Next:** build 7, the
developer's decisions (export compliance, user-generated content, R4, R5), App Privacy by hand, then
R7 screenshots and R8. Work top to bottom; each task lists the files it
touches, what "done" means, and the command that proves it. Tick the box and add the commit hash
when a task lands.

Background: `doc/IDENTITY_SPEC.md` (protocol, §3.1 key storage, §3.2 crypto choice),
`doc/CAMPAIGN_SCHEMA_SPEC.md` §4 (which endpoints need a signature),
`iosApp/appstore/app_store_connect_answers.md` (release open items).

---

## 0. The problem in one paragraph

Creating (`POST /api/campaigns`) and joining (`POST /api/campaigns/join`) a campaign need a signed
request. An identity is only ever created from Settings → Identity, and iOS cannot create one at
all: it has no `CryptoProvider` or `IdentityKeyStore`, so `identityModule` is not loaded there.
The Create (FAB) and Join (top bar) buttons are shown regardless, the request goes out unsigned,
the server answers `401`, and the dialogs say "Check the JSON" / "That code didn't work". On iOS
this fails every time (an App Review Guideline 2.1 risk); on Android it fails until the user has
visited Settings → Identity.

## 1. Decisions

| # | Decision | Why |
|---|---|---|
| P1 | **Port identity to iOS now with CryptoKit; do not wait for Kotlin 2.3.20 / cryptography-kotlin.** | The toolchain migration is open-ended and coupled to AGP 9 / Gradle 9. The wire format is fixed by `IDENTITY_SPEC.md` §4.2, not by the library, so swapping later changes no bytes. |
| P2 | **Signing in Swift (CryptoKit), key storage in Kotlin (Keychain via `platform.Security`).** | CryptoKit has no Objective-C API, so Kotlin/Native cannot call it; the Security framework is C and reachable from Kotlin directly. SHA-256 and random bytes also stay in Kotlin (`CC_SHA256`, `SecRandomCopyBytes`), so the Swift part is only the two Ed25519 operations. |
| P3 | **The Swift signer is injected through `setupKoin(...)`.** | The Kotlin `CryptoProvider` interface is exported to Swift as a protocol; a Swift class conforms to it and is passed in at startup. Standard KMP pattern, no cinterop. |
| P4 | **Identity is created on first use** — the first Create or Join — after one explanatory screen. Never at app launch. | Viewing campaigns stays anonymous (matches the privacy policy); the user is told what is registered before it happens. |
| P5 | **Keychain item `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`; wiped on the first launch after a fresh install.** | iOS keeps Keychain items across uninstall; without the wipe a reinstall silently resurrects the old identity and "reset identity" is not honest. The recovery phrase is the way back (`IDENTITY_SPEC.md` D3). |
| P6 | **iOS crypto is tested by verification, not by byte comparison.** | CryptoKit's Ed25519 signatures are randomised (valid, but not RFC 8032-deterministic), so `CtcSignatureTest`'s fixed `sig=` vectors cannot hold on iOS. Public-key derivation *is* deterministic and must match RFC 8032 exactly. Confirm the randomisation in T5 rather than assuming it. |
| P7 | **A `401` gets its own message**, distinct from "bad JSON" / "bad code". | So any remaining identity problem says what it is. |
| P8 | **Identity export = a password-encrypted file**, importable on any platform. The 24-word phrase stays as is. | A file can be kept in Files/Drive/mail; the phrase is for paper. `IDENTITY_SPEC.md` D6/§6.2 (no key in plain backups or Import/Export) still holds: the key only ever leaves the key store encrypted, and only by explicit user action. |
| P9 | **File crypto: PBKDF2-HMAC-SHA256 (600 000 iterations) → AES-256-GCM**, platform-provided only. | `javax.crypto` on Android (API 26 has `PBKDF2WithHmacSHA256`) and desktop; iOS: `CCKeyDerivationPBKDF` (CommonCrypto, callable from Kotlin) + CryptoKit `AES.GCM` (Swift bridge of P3). No new dependency. Deterministic for fixed salt/nonce → one cross-platform test vector proves interoperability. Argon2 would be stronger but needs a library on every platform. |
| P10 | **In-app account deletion** (`DELETE /api/users/me` + Settings action) on all platforms. | App Store Guideline 5.1.1(v): an app that lets users create an account must let them delete it in the app. A registered identity with an optional display name is an account in Apple's sense. "Reset identity" only forgets the key locally. |
| P11 | **Deleting an identity deletes the campaigns it owns** (with their invites, memberships and open claims) and removes its memberships elsewhere. Completion counters stay — they are aggregates with no user in them (`CAMPAIGN_SCHEMA_SPEC.md` §2.1). | An owned campaign without an owner is unmanageable forever (`IDENTITY_SPEC.md` §6.3). The confirmation screen names how many campaigns will go. |

## 2. Before starting — needs you

- [x] **B1. The campaign server code.** The Flask server (`run_server.py`,
  `routes/identity.py`, `utils/ctc_sig.py`) is **not on this Mac**. Needed to *implement* DEL1 and
  to run the integration tests (`CTC_SERVER=http://127.0.0.1:5099`). Where is it? (Testing against
  production `cutthecrap.link` instead would leave throw-away identities to clean up, and DEL1
  must exist there before any client ships the delete button.)
  **Answered (2026-12-27): the server code is on the Linux machine**, at
  `~/Musik/git_2025/server/cut.the.crap` — a **separate git repo (branch `master`) with no remote**,
  so it is never carried by this repo's pull or push. Two corrections to the steps below, found on
  arrival: there is **no `run_server.py`** (the entry point is `__init__.py`, host and port from
  `FLASK_HOST`/`FLASK_PORT`, default `192.168.178.26:5000`), and the server tests are standalone
  scripts (`python3 test_campaigns.py`), not a pytest suite. Batch 3 runs there:
  1. `git pull` this repo next to the server; read DEL1 below and `IDENTITY_SPEC.md` §5/§6.3.
  2. Implement `DELETE /api/users/me` with server tests; mind `deploy.sh`'s allowlist (§3.2).
  3. Start it locally on port 5099 and run the client suite against it:
     `CTC_SERVER=http://127.0.0.1:5099 ./gradlew :shared:desktopTest` (the 6 otherwise-skipped
     tests in `IdentityIntegrationTest`/`CampaignIntegrationTest`; the campaign one needs the
     Abu-Safiya campaign imported — see its doc comment).
  4. Deploy to `cutthecrap.link` before any build with the Delete button ships (Play or App Store).
  5. Shared-code changes made on Linux are not compiled for iOS there — run
     `./gradlew :shared:iosSimulatorArm64Test` on the Mac afterwards.
  The iOS end of T13 (simulator/device against that server) stays on the Mac.
- [x] **B2. A physical iPhone/iPad for T13** — an iPhone (iPhone11,2, iOS 18.7) with TestFlight; the desktop app is the second device., or accept simulator-only testing for the Keychain
  part (the simulator Keychain behaves the same for this use, but App Store builds are only
  proven on a device / TestFlight).
- [x] **B3. Wording sign-off** for the first-use screen (T3) — draft text is in T3. **Signed off 2026-12-28** on build 4.

Everything up to T12 can be done without B1/B2.

---

## 3. Track A — identity everywhere

### Shared (commonMain) — testable on desktop, benefits Android immediately

- [x] **T1. Classify `401` in the campaign dialogs.**
  `CampaignDialogs.kt` maps every `Result.Error` to the generic message. Distinguish
  `AppError.Client(401, …)` (and the server's `error` codes, e.g. `unknown_key`, `key_revoked`) from
  validation errors. New strings in `composeResources/values/strings.xml` (+ the existing
  translations under `values-*` in composeResources, if any; otherwise English only).
  *Done when:* a `401` from create or join shows "This device's campaign identity was not accepted"
  (or similar) instead of "Check the JSON" / "That code didn't work".
  *Test:* view-model/dialog test in `desktopTest` with a fake `CampaignRepository` returning
  `AppError.Client(401, "unknown_key")`.
  **Done** — `6a61cfd`. `CampaignActionFailure`; the repository keeps the server's `error` code.

- [x] **T2. An "ensure identity" use case.** One function both dialogs call before submitting:
  no seed → needs consent (T3); seed but not registered → `IdentityRepository.register()`;
  registered → proceed. Lives next to `IdentityManager` (e.g. `identity/EnsureIdentity.kt`).
  "Registered" must be knowable offline — store it in settings after a successful `register`, or
  treat `register` as idempotent (it is, server-side: `IDENTITY_SPEC.md` §5.1) and call it once.
  *Done when:* unit tests cover the three states plus "server unreachable" and "register 4xx".
  *Test:* `./gradlew :shared:desktopTest --tests '*EnsureIdentity*'`.
  **Done** — `6a61cfd`. `IdentityGate`; registration state is not cached — `register` is idempotent, so `runSigned` retries once after `401 unknown_key`.

- [x] **T3. First-use consent screen.** Shown by Create/Join when T2 says consent is needed.
  Draft text: *"Creating or joining a campaign needs a campaign identity — a key created on this
  device. There is no account and no password. The server stores a random user ID, this device's
  public key and, if you enter one, a display name. Viewing campaigns does not need it."*
  Optional display-name field; buttons *Create identity* / *Cancel*; link to the privacy policy.
  *Done when:* accepting creates + registers and then continues the original create/join;
  cancelling leaves no seed behind.
  *Test:* headless compose test in `desktopTest` (pattern: `IdentityScreenTest`).
  **Done** — `6a61cfd`. `IdentityConsentDialog`; "I already have an identity" opens Settings → Identity (file import and phrase are there). Create/Join are hidden where no gate is bound.

- [x] **T4. Recovery-phrase nudge after creating a campaign.** After a successful create, if the
  phrase has never been revealed, offer "Save your recovery phrase — it is the only way to keep
  this campaign if you lose the device", linking to Settings → Identity's reveal flow.
  Needs a "phrase revealed" flag (settings).
  *Done when:* shown once, never again after reveal or after "Not now" ×1.
  *Test:* view-model test.
  **Done** — `6a61cfd` + the identity-screen commit. `RecoveryReminderStore`; settled by revealing the phrase, exporting a file or "Not now"; re-armed by reset, restore, import and delete.

### iOS implementation

- [x] **T5. Swift CryptoKit signer.** `iosApp/iosApp/CryptoKitSigner.swift` conforming to the
  exported Kotlin `CryptoProvider` protocol — or, cleaner, a narrow Kotlin interface
  `Ed25519Native { publicKey(seed), sign(seed, msg), verify(pk, msg, sig) }` that Swift implements,
  wrapped by a Kotlin `IosCryptoProvider` that adds `randomBytes`/`sha256` (P2). Prefer the narrow
  one: less bridging, Kotlin keeps the size checks (`ED25519_SEED_SIZE` etc.).
  `Curve25519.Signing.PrivateKey(rawRepresentation: seed)` takes the 32-byte RFC 8032 seed.
  Mind `KotlinByteArray` ↔ `Data` conversion in Swift (one helper).
  Add the file to `iosApp/project.yml` sources if it isn't picked up by the existing glob.
  *Done when:* public key of the RFC 8032 §7.1 seeds matches exactly; sign→verify round-trips;
  signatures from Bouncy Castle (desktop) verify with CryptoKit and vice versa (fixed vectors from
  `JvmCryptoProviderTest`/`CtcSignatureTest` used as verify-inputs). Record in this file whether
  CryptoKit signatures are randomised (P6).
  *Test:* Swift XCTest target, or a Kotlin `iosTest` that receives the Swift implementation — see
  T9 for where it can run.
  **Done** — `iosApp/iosApp/CryptoKitNative.swift` behind the Kotlin `NativeCrypto` interface (NSData in/out; methods named `edSign`/`gcmSeal`… because names shared with `IosCryptoProvider` made Kotlin/Native mangle the Swift labels). **Confirmed: CryptoKit signatures are randomised** (P6). `JvmCryptoProviderTest` verifies a CryptoKit signature with Bouncy Castle; `iosApp/iosAppTests` (new hosted XCTest target in the `iosApp` scheme) checks RFC 8032 keys, BC signatures, GCM TC16, the identity-file vector and the Keychain. **Those XCTests could not run from this session** — the simulator's `testmanagerd` cannot open its XPC listener here ("Operation not permitted"); run them with ⌘U in Xcode.

- [x] **T6. `IosCryptoProvider` (Kotlin, `shared/src/iosMain/.../platform/`).** `randomBytes` via
  `SecRandomCopyBytes`, `sha256` via `CC_SHA256`, Ed25519 delegated to T5's interface; enforce the
  32/32/64 sizes and make `ed25519Verify` return false (never throw) on malformed input, as the
  interface requires.
  *Test:* `./gradlew :shared:iosSimulatorArm64Test` — SHA-256 known-answer ("abc"), sizes,
  malformed-input → false (Ed25519 parts via a fake `Ed25519Native` in Kotlin tests).
  **Done** — `IosCryptoProvider` + `IosSymmetricCrypto` (PBKDF2 via `CCKeyDerivationPBKDF`; its password parameter is bound as `String`, so non-UTF-8 bytes are refused). `IosCryptoTest`: SHA-256, RFC 7914 and the umlaut PBKDF2 vector, size checks, malformed input.

- [x] **T7. `IosIdentityKeyStore` (Kotlin, `platform.Security`).** Generic-password item,
  service `cut.the.crap.sharecenter.identity`, account `seed`,
  `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, not synchronisable. `storeSeed` = delete +
  add (or update), `clear` = delete, `loadSeed` = copy-matching → null on `errSecItemNotFound`.
  Other `OSStatus` → throw with the code in the message. Never log the seed.
  *Test:* `iosSimulatorArm64Test` round-trip (store/load/replace/clear). **Risk:** Keychain calls
  from the bare K/N test runner may fail with `errSecMissingEntitlement (-34018)`; if so, keep the
  logic behind a tiny `KeychainApi` seam unit-tested with a fake, and prove the real thing in T9.
  **Done** — `KeychainItem` behind `SecretItem`; `IosIdentityKeyStore` tested with a fake. The bare K/N test binary gets `errSecNotAvailable` (-25291), so the real-Keychain test returns early there and lives in the XCTest target.

- [x] **T8. Fresh-install wipe (P5).** On startup, if `NSUserDefaults` lacks
  `identity.installMarker`, call `IosIdentityKeyStore.clear()` and set the marker. UserDefaults are
  deleted on uninstall; Keychain items are not — that asymmetry is the detection.
  Must run before anything reads the seed (first thing in `setupKoin`, or in the key store's init).
  *Test:* unit test with fake defaults + fake keychain: no marker → cleared + marker set;
  marker → untouched.
  **Done** — `IosIdentityKeyStore.wipeIfFreshInstall`, first thing in `setupKoin`; a failed wipe leaves the marker unset so the next launch retries.

- [x] **T9. Wire it up.** `setupKoin(ed25519: Ed25519Native)` (required parameter — Kotlin default
  arguments do not bridge, see the `setupKoin` doc comment); `iosPlatformModule` binds
  `CryptoProvider` and `IdentityKeyStore`; load `identityModule` on iOS; `iOSApp.swift` passes
  `CryptoKitSigner()`. Update the doc comments that say iOS does not load it
  (`IdentityModule.kt`, `IdentitySupport.kt`, `NetworkModule.kt`, `CtcSignature.kt`,
  `MainViewController.kt`). Add an iOS Koin graph check like `app/src/test/.../KoinGraphTest.kt`.
  In the simulator app: Settings → Identity appears, create → phrase → reset → restore works.
  *Test:* `./gradlew :shared:iosSimulatorArm64Test`, then build + run in the simulator
  (`fastlane build_simulator` or Xcode), exercised by hand or via UI automation.
  **Done** — `setupKoin(nativeCrypto:)`, `iosIdentityModule`, `identityModule` on iOS; `IosKoinGraphTest`. The simulator app starts with it. Not yet exercised by hand: create → phrase → reset → restore.

- [x] **T10. Settings entry + Create/Join on iOS.** *Build 6 (2026-12-30):* joined a campaign
  created on the desktop with its invite code — no crash, both campaigns as tabs. *Hand test, build 4 (2026-12-28):* reinstall
  wipe ✓ ("No identity yet"), consent dialog ✓, identity created and registered ✓, campaign
  created on the server ✓ — **but the app crashed right after Create**: the campaign pager's key
  lambda held the old one-campaign list while the page count was already two
  (`IndexOutOfBoundsException`, all platforms, reproduced in `CampaignScreensTest`). Fixed for
  build 5. Rename and recovery phrase ✓. Join still to test on build 5 (same crash path).
  Original task: Nothing to change if T9 is right —
  `rememberIdentitySupported()` turns true by construction. Verify; and verify Create/Join now
  go through T2/T3.
  *Implemented by construction (gate and Settings entry resolve now); not yet checked by hand in the simulator.*

### Identity export / import (P8, P9)

- [x] **E1. File format, written down first.** New section in `IDENTITY_SPEC.md` §6.4. Proposal:

  ```jsonc
  {
    "format": "ctc-identity", "v": 1,
    "kdf":    { "alg": "PBKDF2-HMAC-SHA256", "iter": 600000, "salt": "<b64url, 16 bytes>" },
    "cipher": { "alg": "AES-256-GCM", "nonce": "<b64url, 12 bytes>" },
    "ciphertext": "<b64url, includes the 16-byte tag>",
    "created_at": 1767000000
  }
  ```

  Plaintext = JSON `{ "seed": "<b64url 32 bytes>", "user_id": "…", "display_name": "…" }`.
  AAD = the UTF-8 bytes of `"ctc-identity|1|" + salt + "|" + nonce`, so header tampering fails
  decryption. File name `sharecenter-identity-YYYY-MM-DD.ctcid`, MIME `application/json`.
  Unknown `v` → refuse with "made by a newer version". Iterations are read from the file (so they
  can be raised later) but capped on import (e.g. ≤ 10 000 000) to stop a hostile file from hanging
  the app.
  **Done** — `e2cc6e0`. `IDENTITY_SPEC.md` §6.4; iterations are part of the AAD too.

- [x] **E2. `SymmetricCrypto` seam + implementations.** *(JVM half done in `e2cc6e0`: Bouncy Castle, not `javax.crypto` — see §6.4. iOS half done with T5/T6.)* New interface next to `CryptoProvider`
  (keep that one unchanged): `pbkdf2Sha256(password, salt, iterations, length)`,
  `aesGcmSeal(key, nonce, plaintext, aad)`, `aesGcmOpen(key, nonce, ciphertext, aad): ByteArray?`
  (null on auth failure — never throw for a wrong password).
  JVM: `jvmSharedMain` (`SecretKeyFactory` + `Cipher("AES/GCM/NoPadding")`).
  iOS: Kotlin `CCKeyDerivationPBKDF`; AES-GCM through the Swift bridge (extend T5's
  `Ed25519Native` into a `NativeCrypto` interface rather than adding a second bridge).
  *Test:* one fixed vector (password, salt, nonce, seed → exact file bytes) asserted in
  `desktopTest` **and** `iosSimulatorArm64Test`; wrong password → null; flipped header byte → null.
  **Done** — iOS half: `IosSymmetricCrypto` + CryptoKit AES.GCM; PBKDF2 vectors in `IosCryptoTest`, the file vector in the XCTest target (see T5 for why that has not run yet).

- [x] **E3. `IdentityFile` (commonMain): `export(password)` / `import(bytes, password)`.**
  Pure logic over E2 + `IdentityManager`. Password rule: ≥ 10 characters, entered twice on export.
  Import result types: `Ok`, `WrongPassword`, `NotAnIdentityFile`, `UnsupportedVersion`,
  `Corrupt`. After a successful import: store the seed, then `GET /api/users/me` to confirm the
  server knows the key (offline → keep it, mark "not yet verified").
  *Test:* `desktopTest` round-trip, every failure type, import over an existing identity.
  **Done** — `e2cc6e0`. `IdentityFileCodec` + `IdentityFiles`.

- [x] **E4. Settings → Identity: "Export identity file" / "Import identity file".**
  Export sits behind the same confirmation as revealing the phrase, and says plainly: *"Anyone with
  this file and its password can act as you. Keep it private."* Import when an identity already
  exists: *"This replaces the identity on this device. Export the current one first if you still
  need it."* — with an *Export first* button. Also offered on the first-use screen (T3) as
  *"I already have an identity"* → import file or enter phrase.
  *Test:* headless compose test for both confirmations and the replace warning.
  **Done** — identity-screen commit. Export is saved with `FileAccess.saveToDownloads` (Downloads on Android, app Documents on iOS — E5 must make that folder visible in Files). Import uses `rememberFilePicker("*/*")`. No separate *Export first* button: the replace warning says to save the current identity first, and the export button is on the same card.

- [x] **E5. File save/open on iOS.** *Build 6 (2026-12-30):* export to Files ✓, import via
  "Choose file" ✓ (the build 4 failure is gone), same User ID afterwards. *Hand test, build 4 (2026-12-28):* export ✓; **import: "Choose
  file" did nothing** — Compose shows dialogs in a window of its own, and the picker was presented
  from that window as the replace confirmation closed it. Fixed for build 5: `topViewController()`
  uses the highest *visible* window, and the identity import waits two frames after the dialog
  closes. Retest on build 5. Original task: The iOS file seam returns nothing today (`FilePicker.ios.kt`),
  which is why the library Import/Export is broken there (R1). Implement save
  (`UIDocumentPickerViewController(forExporting:)`) and open (`forOpeningContentTypes:`) once, and
  use it for E4. Android/desktop use the existing seam (SAF / file dialog).
  *Test:* simulator — export to Files, import from Files; the same `.ctcid` opens on desktop.
  If this lands, **R1 becomes "fix" instead of "hide"** for the library Import/Export.
  *Mostly already there:* the open picker works on iOS (`asCopy = true`) and `UIFileSharingEnabled` shows Documents in Files. Added: the export notice names the place (`savedFilesLocation` — "Downloads" / "the Files app: On My iPhone › ShareCenter"). Not yet checked by hand.

### Account deletion (P10, P11) — needs B1

- [x] **DEL1. Server: `DELETE /api/users/me`** (signed). ~~In one transaction:~~ delete owned
  campaigns (items, invites, memberships, claims), remove the user's memberships elsewhere, delete
  all `user_key` rows and the `user` row. → `204`. A later request with the deleted key → `401
  unknown_key`. (No preview endpoint needed: the client counts `role == "owner"` in
  `GET /api/campaigns/mine`.)
  Server tests in its own suite; mind `deploy.sh`'s allowlist (`IDENTITY_SPEC.md` §3.2 warning).
  Update `IDENTITY_SPEC.md` §5 and §6.3.
  **Done** — server repo `7469612`, spec and client test `d8632af`, **deployed to
  `cutthecrap.link` 2026-12-27** (`apache2ctl graceful`; the app runs embedded, so the deploy alone
  would have kept serving the old code). `test_campaigns.py` 80 → 108 checks, 0 failures.
  Three things the plan had wrong or left open:
  - **"In one transaction" is impossible.** Identity and campaigns are separate SQLite files
    (`config.IDENTITY_DB` / `config.CAMPAIGN_DB`), and sqlite cannot reference across databases.
    It is two transactions: campaign store first, identity store second, because the other order
    leaves campaigns whose `owner_id` no longer exists — the state P11 exists to prevent. An
    unreachable campaign store is therefore `503` with nothing deleted, not "then just the
    identity". Covered by a test.
  - **New: `409 featured_campaign`.** The curated Abu-Safiya campaign is owned by an ordinary
    `user_id` (production: `4kQs7ryN…`, display name "Operator"). Without a guard, that identity
    tapping "Delete identity" would take the app's only bundled campaign away from everyone,
    anonymous callers included. Deleting is refused until the campaign is transferred. Affects
    only an operator identity. ~~The client shows this as a generic error.~~ **Fixed 2026-12-28:**
    `IdentityNotice.OWNS_FEATURED_CAMPAIGN` says the identity owns a featured campaign that must be
    moved to another owner first; the key stays (view-model test).
  - **Invites created elsewhere go too.** A code whose `created_by` no longer exists would keep
    handing out memberships. `completion_count` stays (user-less aggregate, §2.1).
  No `deploy.sh` change was needed: `routes/identity.py`, `utils/identity_store.py`,
  `utils/campaign_store.py` and `routes/campaigns.py` are all already in its allowlist, and no new
  module was added.
- [x] **DEL2. Client: `IdentityRepository.deleteAccount()`** then `IdentityManager.reset()` and
  clear cached registration state (T2). Server deletion first; the local key is forgotten only
  after `204` (or `401 unknown_key`, which means already gone) — otherwise the user loses the key
  to an account that still exists.
  *Test:* repository + view-model tests for 204, 401, offline (nothing deleted locally).
  **Done** — identity-screen commit. `IdentityRepository.deleteAccount()`; `IdentityViewModel.deleteIdentity()` forgets the key only after 204 or `401 unknown_key`.

- [x] **DEL3. Settings → Identity: "Delete identity"**, separate from "Reset identity" and clearly
  explained: delete = gone from the server, including N owned campaigns; reset = only forget it on
  this device. Typed confirmation ("DELETE") or a two-step confirm. Visible wherever an identity
  exists, all platforms.
  *Test:* headless compose test; integration test against the local server (T13).
  **Done** — identity-screen commit. Shown when the identity is registered. The owned-campaign count comes from `GET /api/campaigns/mine` (role `owner`), so DEL1 needs no preview endpoint.

- [x] **DEL4. Policy:** privacy policy "Deleting your data" → in-app deletion, email as fallback;
  App Review notes mention where the button is.
  **Done 2026-12-28** — `docs/privacy-policy.{md,html}` and `review_information/notes.txt`
  (Settings › Identity › Delete identity). Goes live on GitHub Pages when pushed; the notes reach
  App Store Connect with the next `fastlane deliver_metadata`.

### Cross-cutting

- [x] **T11. Docs.** `IDENTITY_SPEC.md`: §3.1 iOS row → done, §3.2 record the CryptoKit finding
  (P6), step table; `CAMPAIGN_SCHEMA_SPEC.md` if the client flow is described there;
  `IOS_RELEASE_PREP.md`.
  **Done 2026-12-28** — spec §3.1 row, §3.2 "iOS implementation" with the randomised-signature
  finding, §6.4 iOS file location, §9 "iOS signs"; `IOS_RELEASE_PREP.md` §2, §6, the privacy
  manifest and the gaps list. `CAMPAIGN_SCHEMA_SPEC.md` names no platform in the client flow — no
  change.

- [x] **T12. Full regression.** **Done 2026-12-28** — desktop 509 (6 skipped), iOS simulator 20,
  Android 70; `linkReleaseFrameworkIosArm64` linked as part of the build 5 upload. `./gradlew :shared:desktopTest :shared:iosSimulatorArm64Test
  :app:testDebugUnitTest` all green; `./gradlew :shared:linkReleaseFrameworkIosArm64` links
  (~15 min, 8 GB Mac — nothing else heavy running).

- [x] **T13. End-to-end against a server (needs B1, B2).** *iOS half done on build 6 (2026-12-30),
  iPhone + desktop app against production:* Join ✓; reset → restore by phrase → same User ID ✓;
  desktop linked to the iPhone's identity by pairing code, same User ID on both ✓; delete on the
  iPhone → "No identity yet" there, the desktop's key reads "Not registered" ✓. (Export/import was
  done on the iPhone alone, E5; the desktop's own identity was removed with Delete rather than Reset
  so it left no orphan behind.) **Findings, fixed for build 7:**
  1. Without an identity the screen offered no phrase restore — after a Reset the only way back was
     to create a throw-away identity first (which stays on the server). The phrase card now shows
     with no identity too, without the replace warning; the Reset text says how to come back.
  2. The identity screen asked the server only when opened, so a deletion or link done on the other
     device showed only after leaving and re-opening it. It now re-asks on resume
     (`onScreenResumed`, `LifecycleResumeEffect`).
  3. "Not registered" claimed the server had never seen the key; after a deletion it had. Reworded.
  4. Copying on the Posts and Links screens gave no confirmation on iOS and desktop (Android 13+
     shows a system preview, which hid it). Now "Link/Post copied to clipboard" everywhere.
  *Build 7 (`8e2e816`, 2026-12-30) hand-checked:* copy messages on Posts and Links ✓; phrase
  restore from "No identity yet" without a warning ✓ (the phrase of the identity deleted in round 7
  brought its key back, which the server rightly reports as "Not registered" — a phrase cannot undo
  a deletion). Not hand-tested yet: restoring a still-registered identity after Reset gives the same
  User ID (covered by the tests).
  Still open: the clipboard between iPhone and Mac misbehaved — likely setup/permissions; taken up
  with priority in `doc/TODO.md` (top of "Critical / High Priority"). *Desktop half done 2026-12-27; the iOS
  bullets need a Mac or a TestFlight build — and note that `MainViewController.kt:56` hardcodes
  `CAMPAIGN_BASE_URL = "https://cutthecrap.link"` as a `const val` with no runtime override, so
  pointing an iOS build at a local server means editing Kotlin and rebuilding (plus an ATS
  exception for cleartext HTTP). Testing iOS against production works without a rebuild.*
  - [x] desktop: `CTC_SERVER=http://127.0.0.1:5099 ./gradlew :shared:desktopTest` — **497 tests, 0
    failures, 6 skipped** (the skips are the pre-existing `LinksViewModelTest` ones, not the
    integration tests: all 10 ran). The local server was started with
    `FLASK_HOST=127.0.0.1 FLASK_PORT=5099 python3 __init__.py` and `IDENTITY_DIR`/`CAMPAIGN_DIR`
    pointed at a scratch directory, with `scripts/import_abu_safiya.py --owner <id>` run against it.
    Also probed directly against deployed production: register → ping → delete (`204`) → ping
    (`401 unknown_key`) → delete again (`401`), leaving no throw-away identity behind.
  - iOS app pointed at the same server: first-use create → campaign created; join with an invite
    code from the desktop/Android identity; reset; reinstall → old identity gone (T8); restore by
    phrase → same `user_id`;
  - cross-platform: link the iOS device to an Android identity via the pairing code;
  - export an identity file on desktop/Android → import on iOS → same `user_id` (and back);
  - delete identity on one device → the other device's key gets `401 unknown_key`, owned
    campaigns are gone, joined campaigns still exist for their other members.

---

## 4. Track B — App Store release items (independent of Track A)

- [x] **R1. Import/Export and Backup on iOS** *Build 6 (2026-12-30): the entry is gone ✓.* *Hand test, build 4 (2026-12-28):* reinstall wipe ✓,
  Restore hidden ✓, Backup ✓. Import & Export turned out to be a placeholder on every platform —
  entry hidden (`d7227ea`, `doc/TODO.md`). Tick once build 6 shows the entry gone. (`FilePicker.ios.kt` returns nothing,
  `IosBackupManager` restore fails). With E5 done, wire the library Import/Export to the new
  file picker; whatever still does not work is hidden (pattern: `loginFlow.isSupported`).
  *Restore is hidden on iOS* (`BackupManager.canRestore`); library Import/Export uses the same working picker/save path. Not yet checked by hand.

- [x] **R2. Privacy manifest** `iosApp/iosApp/PrivacyInfo.xcprivacy`: no tracking, collected data
  types as in R3, required-reason APIs (UserDefaults `CA92.1`, file timestamp `C617.1`, system
  boot time if used — check the linked framework with `nm`/Xcode's privacy report).
  Also for the Share Extension target.
  **Done** — `iosApp/iosApp/PrivacyInfo.xcprivacy` (User ID, Name, Other User Content — linked, no tracking, app functionality; file timestamps C617.1, UserDefaults CA92.1 — checked with `nm`/`strings` on Shared.framework; no boot-time or disk-space APIs) and an empty one for the Share Extension.

- [ ] **R3. Privacy texts after Track A.** `docs/privacy-policy.{md,html}`: drop "(Android)" from
  the identity parts, describe the identity file (stays with the user, encrypted) and in-app
  deletion (DEL4). App Privacy in App Store Connect (manual): **User ID**, **Name** (optional
  display name), **Other User Content** (campaigns) — linked to the user, not tracking, purpose
  App Functionality. Update `app_store_connect_answers.md` §2 and the age-rating "user-generated
  content" reasoning (campaign creation now exists on iOS; content is shared only with invitees).
  **Texts done 2026-12-28** — policy (identity no longer "Android", identity file, Keychain,
  in-app deletion), `app_store_connect_answers.md` §1 (export compliance flagged), §2 (now "Yes,
  we collect data" with the three types), §3 (UGC flagged), open items 3/6 closed and 8–10 added.
  **Still open:** App Privacy by hand in App Store Connect; the export-compliance (item 8) and
  user-generated-content (item 9) decisions. `docs/support.html`: the "Does the app collect
  data?" answer, which said "No", now describes the campaign identity and in-app deletion in all
  22 languages (2026-12-28).
- [ ] **R4. Confirm server IP handling** matches the policy sentence (you).
- [ ] **R5. Developer name**: Silent Force vs. Marco Leiter (you).
- [x] **R6. Build 4** (`fastlane beta`) once Track A + R1/R2 land; original icon included.
  **Done** — build 4 (`8633855`, tag `ios/1.0+4`, 2026-12-27). Hand testing found a crash after
  Create/Join and a dead "Choose file"; **build 5** (`85a3a55`, tag `ios/1.0+5`, 2026-12-28) carries
  both fixes. Build 6 will carry the hidden Import & Export entry (`d7227ea`) and whatever the build 5
  tests turn up.
- [ ] **R7. Screenshots** — iPhone 6.9" (1320×2868), iPad 13" (2064×2752).
- [ ] **R8. Submit** — `fastlane submit_review` after App Privacy is set by hand.

## 5. Order and parallelism

```
T1 ─┐
T2 ─┼─ T3 ─ T4                            shared; Android benefits on its own
    │
T5 ─ T6 ─┐
T7 ─ T8 ─┴─ T9 ─ T10                      iOS identity
E1 ─ E2 ─ E3 ─ E4 ─ E5                    export/import (E2's iOS half after T5)
DEL1 (B1) ─ DEL2 ─ DEL3 ─ DEL4            deletion
        └──────────────┬──────────────┘
                 T11 ─ T12 ─ T13 (B1, B2) ─ R3 ─ R6 ─ R7 ─ R8
R1 after E5; R2 anytime before R6
```

Suggested batches for long autonomous runs — each ends green and committed:

1. **Shared, no server, no Mac-specific build:** T1, T2, T3, T4, E1, E2 (JVM half), E3, E4,
   DEL2, DEL3 (against a fake repository). `./gradlew :shared:desktopTest :app:testDebugUnitTest`.
2. **iOS:** T5, T6, T7, T8, E2 (iOS half), T9, T10, E5, R1, R2.
   `./gradlew :shared:iosSimulatorArm64Test`, simulator run.
3. **Server (needs B1):** DEL1, then T13 end to end.
4. **Release:** T11, T12, DEL4, R3, R6 → (R7 screenshots) → R8.

Commit per task (`identity: …` / `ios: …` / `server: …`), tests green at every commit. Long
Kotlin/Native links only in batch 2 and T12 — in the background, one at a time.
