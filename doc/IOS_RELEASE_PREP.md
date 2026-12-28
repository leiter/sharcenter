# iOS release preparation — iteration 1

Target: a **universal iPhone + iPad** build that can be archived, uploaded, and put on TestFlight.
App Store submission proper (screenshots, listing text, review) is iteration 2.

Verified on this branch: `xcodegen generate` + a full simulator build of both targets succeeds, the
Share Extension embeds and passes `ValidateEmbeddedBinary`, and both bundles report
`UIDeviceFamily = [1, 2]`.

## Done here (no input needed)

| Change | Why |
|---|---|
| `TARGETED_DEVICE_FAMILY: "1,2"` on both targets | iPad support. Was unset, so the app was iPhone-only. |
| `UISupportedInterfaceOrientations~ipad` incl. upside-down | Review expects an iPad app to rotate freely. |
| Both `Info.plist`s read `$(MARKETING_VERSION)` / `$(CURRENT_PROJECT_VERSION)` | They held literals `1.0` / `1`, duplicating the values in `project.yml`. The version now lives in exactly one place. |
| Extension pinned to the same version settings | App Store Connect rejects a bundle whose extension version differs from its host app. |
| `Assets.xcassets/AppIcon.appiconset` scaffolded, deliberately **empty** | There was no asset catalog at all. Left empty rather than stubbed — see its README. |

## Blocked on a decision or an asset

### 1. Bundle identifier — settled
`cut.the.crap.sharecenter`, with the extension at `cut.the.crap.sharecenter.ShareExtension`. Set on
both targets and verified in a built bundle. The old `cut.the.crap.iosApp` was a scaffold leftover.

**Still to do in the developer portal**, and it must match exactly — App Store Connect binds the
identifier to the app record permanently, so this is the last moment it is free to change:

- register both App IDs
- enable the App Group (§4) on both
- create/refresh the provisioning profiles against them

### 2. API URL — kept as-is, deliberately
`DEV_API_BASE_URL = "http://192.168.1.100:8080"` in
`shared/src/iosMain/kotlin/cut/the/crap/MainViewController.kt` is a dead relic pointing at a LAN
job-queue server that no longer answers. It stays for now, unchanged, so the wiring and the seam
remain visible. Nothing was removed.

Why it is safe to carry into a build, and the conditions that must keep holding:

- The address is in a private range (RFC 1918), and the ATS exception in `Info.plist` is
  `NSAllowsLocalNetworking` — cleartext to loopback, `.local` and private ranges only. It is **not**
  `NSAllowsArbitraryLoads`, which would open cleartext to the whole internet and is a review flag.
  That was already the narrow form; it was left alone.
- Cleartext means it must never carry anything worth intercepting. Today it carries nothing: since
  build 4 iOS signs requests, but `CtcSignature` is installed for the campaign host
  (`https://cutthecrap.link`) only, so nothing signed or secret goes to this address.
- The failure mode is a connection timeout, not a leak.

When a real endpoint arrives it must be `https://`, and the ATS exception should then be **deleted**
rather than widened. `doc/TODO.md` tracks the same relic for Android at `app/build.gradle.kts:41`.

### 3. Signing identity — credentials found, account state confirmed
Recovered from the sibling `newverse` project and verified against a live read-only App Store
Connect query:

| | |
|---|---|
| Team ID | `K4K982LMZ9` |
| ASC API key | `~/.appstoreconnect/private_keys/AuthKey_M4S9AWXXL7.p8` (outside any repo — keep it there) |
| Key ID | `M4S9AWXXL7` |
| Issuer ID | `e3c717d8-00fc-4ff7-8a05-65f96d2b1562` |

What the account already has:

- **Distribution certificate** — valid to 2027-05-03 ✅
- **Development certificate** — valid to 2027-05-03 ✅
- Six other apps (QR Everywhere, KuckMal, Jami-KMP, …) on the same team

What does **not** exist yet, and has to be created:

- no App Store Connect app record for ShareCenter
- no `cut.the.crap.sharecenter` bundle ID, and none for the extension
- no provisioning profiles for either

So the earlier uncertainty is settled: the certificates are in place, everything ShareCenter-specific
is not.

**Signing style — decided: manual for Release, automatic for Debug** (KMP_PLAYBOOK §9.2).
`DEVELOPMENT_TEAM = K4K982LMZ9` on both targets. Release uses `Apple Distribution` with the named
profiles `ShareCenter AppStore` and `ShareCenter ShareExtension AppStore`; the same names are in
`iosApp/ExportOptions.plist` and `iosApp/fastlane/Fastfile` and must stay in step.

**Fastlane** is set up in `iosApp/fastlane/` from the qreverywhere template. Two deviations: version
bumps edit `project.yml` (the `.xcodeproj` is generated and gitignored) and every lane runs
`xcodegen generate` first. Order for the first upload:

1. ~~`fastlane register`~~ — **done 2026-12-26**: both bundle IDs exist with the App Groups capability
   enabled. The lane is idempotent (API key, no login)
2. ~~developer portal~~ — **done**: `group.cut.the.crap.sharecenter` created and assigned to both IDs.
   Pitfall: ticking the group under *Configure* stores nothing until **Save** is pressed on the
   identifier page. The API cannot show the assignment; a profile's `application-groups` list can
3. ~~App Store Connect app record~~ — **done** (New App, not New App Bundle), bound to
   `cut.the.crap.sharecenter`
4. ~~`fastlane profiles`~~ — **done**: both App Store profiles exist, carry the App Group, valid to
   2027-05-03 (the distribution certificate's expiry). If a profile is regenerated, delete the old
   same-named copy from `~/Library/Developer/Xcode/UserData/Provisioning Profiles/`
5. `./gradlew :shared:linkReleaseFrameworkIosArm64` from the CLI first (see the memory section)
6. `fastlane beta` — bump, archive, upload to TestFlight, commit + tag `ios/<version>+<build>`

### 4. App Group registration
`group.cut.the.crap.sharecenter` must exist in the developer account and be enabled on **both** App IDs, or
device builds fail to sign. The simulator is lenient, which is why this has not surfaced yet.

### 5. App icon — original artwork, kept by decision
`playstore/1024x1024.jpeg` is converted to PNG and wired into the asset catalog (1024×1024, sRGB, no
alpha). Xcode derives `AppIcon60x60@2x.png` and `AppIcon76x76@2x~ipad.png`, so iPhone and iPad are
covered.

It reads "ShareCare" while the app is ShareCenter. **Decided 2026-12-26: keep it** — it is the
established icon, matching the Android launcher. A redrawn text-free icon shipped in TestFlight
build 3 and was reverted. Build 4 and later carry the original again.

### 6. Export compliance — declared
`ITSAppUsesNonExemptEncryption = false` is now set in `Info.plist`, so TestFlight no longer asks on
every upload. Accurate for this build: the only encryption is OS-provided HTTPS/TLS, and the Ed25519
identity layer does not ship on iOS (no `CryptoProvider`/`IdentityKeyStore`).

**Revisit now — identity landed on iOS in build 4** (2026-12-27). The app now uses CryptoKit for
Ed25519 signatures and AES-GCM (the password-protected identity file), and CommonCrypto for
PBKDF2 — all Apple's own, no crypto library linked. Whether the declaration stays `false` is a legal
decision for the developer (`app_store_connect_answers.md` §1, open item 8); the plist is unchanged
until then.

## Not blocking iteration 1

- **Listing texts and questionnaire answers** — prepared: `iosApp/appstore/app_store_connect_answers.md`
  (the answers and their open items), `iosApp/fastlane/metadata/` (texts, uploaded by
  `fastlane deliver_metadata`), `iosApp/fastlane/age_rating.json`, and the `submit_review` lane's
  declarations. Not uploaded yet.
- **Privacy manifest** — done (`iosApp/iosApp/PrivacyInfo.xcprivacy`, plus an empty one for the
  Share Extension): collected User ID, Name, Other User Content; required-reason APIs file
  timestamps `C617.1` and UserDefaults `CA92.1`, found with `nm`/`strings` on `Shared.framework`.
- **Screenshots** — App Store listing only. 6.9" iPhone and 13" iPad are the two mandatory sizes.
- **Fastlane** — `fastlane` is already installed on this machine. Worth adding once the first
  manual upload has proven the signing setup.
- **Privacy + support URLs** — already written: `docs/privacy-policy.html` and `docs/support.html`.
  Confirm GitHub Pages is actually serving them before submission.

## Known functional gaps on iOS

Not release blockers by themselves, but they decide what the first build can honestly claim:

- ~~Identity is absent.~~ **Closed in build 4** (`3599c7d`): Keychain + CryptoKit, identity
  created with consent on first Create/Join, export/import of the identity file, in-app deletion.
  See `doc/IDENTITY_IOS_PLAN.md`. Not yet checked by hand on a device.
- **Import & Export** is not implemented on any platform (a "coming soon" placeholder); its
  Settings entry is hidden since build 6 (`IMPORT_EXPORT_READY`, `doc/TODO.md`).
- **Restore** and **WebView X-login** are capability-flagged off (`BackupManager.canRestore`,
  `IosLoginFlow.isSupported`). The file picker works since build 4 (`asCopy`), so library
  Import/Export and identity-file import use it.

## Release build memory — fixed, and it is not the setting you would expect

The Release Kotlin/Native framework link fails with `java.lang.OutOfMemoryError: Java heap space`
during whole-program devirtualization. Debug links fine, so it only appears when building for
release or archiving.

`kotlin.native.jvmArgs` — the setting the playbook records from `jami-kmp` — has **no effect here**.
On this toolchain (Kotlin 2.2.20) the Native compiler runs *inside the Gradle daemon* rather than a
child process; `--info` shows no spawned compiler process for the flag to apply to. The real knob is
`org.gradle.jvmargs`, now `-Xmx5g` (was `-Xmx2048m`).

Verified: `:shared:linkReleaseFrameworkIosArm64` succeeds, in ~13 minutes.

This machine has 8 GB of RAM, so a 5 GB daemon heap is close to the ceiling. Archiving from the
Xcode GUI adds Xcode's own 2–3 GB on top. Run the link from the command line first — Gradle is
incremental, so the archive then reuses it instead of redoing the expensive step under memory
pressure.
