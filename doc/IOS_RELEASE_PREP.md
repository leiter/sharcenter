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

### 2. Production API URL
`shared/src/iosMain/kotlin/cut/the/crap/MainViewController.kt` hardcodes
`DEV_API_BASE_URL = "http://192.168.1.100:8080"` and `isDebug = true`. A shipped build would point
at a LAN address that does not exist on a user's device. `doc/TODO.md` tracks the same problem for
Android at `app/build.gradle.kts:41`.

Once the URL is `https://`, the `NSAppTransportSecurity` / `NSAllowsLocalNetworking` exception in
`Info.plist` can go — one less thing for review to ask about.

### 3. Signing identity
Nothing in the project selects a team: no `DEVELOPMENT_TEAM`, no `CODE_SIGN_STYLE`. Needed: the
10-character Team ID, and a decision between automatic signing (Xcode manages profiles; simplest)
and manual (`match`/named profiles; reproducible on CI).

### 4. App Group registration
`group.cut.the.crap` must exist in the developer account and be enabled on **both** App IDs, or
device builds fail to sign. The simulator is lenient, which is why this has not surfaced yet.

### 5. App icon
A single 1024×1024 PNG, no alpha, square corners. See
`iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/README.md`. The existing
`playstore/hi_res_icon_512.png` is not usable: 512px, alpha, a 3D mockup rather than a flat icon,
and it still says "ShareCare".

### 6. Export compliance
`ITSAppUsesNonExemptEncryption` is unset, so TestFlight asks on every single upload. Setting it once
in `Info.plist` ends that. The app is HTTPS-only on iOS today — the Ed25519 identity layer is
Android/desktop-only, since iOS has no `CryptoProvider`/`IdentityKeyStore` — which is the standard
exempt case, but the declaration is yours to make, not mine.

## Not blocking iteration 1

- **Privacy manifest** (`PrivacyInfo.xcprivacy`) — required for App Store *submission*, not for
  TestFlight. Needs an audit of which required-reason APIs the app and its dependencies touch.
- **Screenshots** — App Store listing only. 6.9" iPhone and 13" iPad are the two mandatory sizes.
- **Fastlane** — `fastlane` is already installed on this machine. Worth adding once the first
  manual upload has proven the signing setup.
- **Privacy + support URLs** — already written: `docs/privacy-policy.html` and `docs/support.html`.
  Confirm GitHub Pages is actually serving them before submission.

## Known functional gaps on iOS

Not release blockers by themselves, but they decide what the first build can honestly claim:

- **Identity is absent.** `identityModule` is not loaded on iOS (`CryptoProvider` and
  `IdentityKeyStore` have no iOS implementation), so requests go out unsigned. Campaign features
  that need an identity will not work, and `doc/TODO.md` already records a fresh-install 401 on the
  campaign list.
- **File picker** yields nothing; **backup/restore** and **WebView X-login** are capability-flagged
  off (`iosApp/README.md`).
