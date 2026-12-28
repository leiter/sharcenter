# App Store Connect — submission answers

Prepared for the **first release** of ShareCenter on iOS. Each answer was checked against the code
on `main` (see *Evidence*), not assumed. Where an answer depends on something the code cannot show,
it says so and is listed under *Open items*.

| | |
|---|---|
| App name | ShareCenter (App Store Connect app id `6852423460`) |
| Bundle ID | `cut.the.crap.sharecenter` (+ `.ShareExtension`) |
| Team ID | `K4K982LMZ9` |
| Version | 1.0 — TestFlight builds 2 (expired) and 3; submit whichever build is current |
| Primary category | Productivity |
| Secondary category | Social Networking |
| Copyright | 2026 Marco Leiter — see Open items |
| Listing locale | en-GB only (the record's primary language) — see §8 |

Where each answer lives:

| What | File | Uploaded by |
|---|---|---|
| Name, subtitle, description, keywords, promotional text, URLs | `iosApp/fastlane/metadata/en-GB/` | `fastlane deliver_metadata` |
| Copyright, categories | `iosApp/fastlane/metadata/*.txt` | `fastlane deliver_metadata` |
| App Review contact and notes | `iosApp/fastlane/metadata/review_information/` | `fastlane deliver_metadata` |
| Age rating | `iosApp/fastlane/age_rating.json` | `fastlane deliver_metadata` |
| Export compliance, IDFA, content rights | `submission_information` in the `submit_review` lane | `fastlane submit_review` |
| App Privacy ("nutrition label") | **by hand in App Store Connect** — the API key cannot set it | — |
| Pricing and availability | by hand | — |

There is no "What's New" text: App Store Connect does not offer that field for a first release.

---

## 1. Export compliance

| Question | Answer |
|---|---|
| Does your app use encryption? | **No** (only the OS's HTTPS) |
| Declared in the binary | `ITSAppUsesNonExemptEncryption = false` in `iosApp/iosApp/Info.plist` |

**Needs revisiting — your decision (open item 8).** Since build 4 the identity layer runs on iOS:
Ed25519 signatures (authentication) and AES-256-GCM for the password-protected identity file, both
through Apple's CryptoKit, plus PBKDF2 from CommonCrypto. No own or third-party crypto library is
linked into the iOS app. That is the profile Apple's exemption for "encryption within Apple's
operating system" covers, but the declaration is legal and is left to you; the plist still says
`false` until you decide.

## 2. App Privacy

**Answer: "Yes, we collect data"** — since build 4 an iOS user can create a campaign identity,
register it and create or join campaigns, so the developer's server stores data about them. Set by
hand in App Store Connect (the API key cannot):

| Data type | Collected | Linked to the user | Tracking | Purpose | What it is |
|---|---|---|---|---|---|
| **User ID** | Yes | Yes | No | App Functionality | the random user ID and device public keys of a registered identity |
| **Name** | Yes | Yes | No | App Functionality | the optional display name (and device labels) |
| **Other User Content** | Yes | Yes | No | App Functionality | campaigns the user creates, and memberships |

Everything else — library, drafts, settings, the identity's private key and the exported identity
file — stays on the device and is not "collected". This matches `iosApp/iosApp/PrivacyInfo.xcprivacy`
(the two must agree). The IP address question in *Open items* 2 is still open; if the server keeps
IPs beyond answering the request, add it here.

What leaves the device, and why it is not "collection" by Apple's definition:

| Request | Goes to | Sent | Ours? |
|---|---|---|---|
| Link enrichment when a link is shared in | YouTube / TikTok / Reddit oEmbed, Bluesky and Mastodon public APIs, the link's own host for short links | the shared URL | No — third parties' public endpoints |
| Thumbnails | the image host the link points to | a plain image request | No |
| Campaign list and campaign content | `cutthecrap.link` (developer's server) | anonymous `GET`, no identifiers | **Yes** |
| Identity, creating or joining a campaign | `cutthecrap.link` | signed requests: public key, user ID, optional display name, campaign content — see the table above | **Yes** |
| Posting a campaign post | X (via a web intent) or the app the user picks in the share sheet | only what the user sends, by their own action | No |

- No analytics, crash reporting, advertising or tracking SDK is linked.
- Library, drafts and settings are stored locally (SQLite, DataStore).
- An identity is created only with the user's consent, the first time they create or join a
  campaign (or from Settings). Settings › Identity › **Delete identity** removes it and the
  campaigns it owns from the server (Guideline 5.1.1(v), in-app account deletion).

| Related question | Answer |
|---|---|
| Does this app use the Advertising Identifier (IDFA)? | **No** |
| Tracking (ATT)? | **No** — no `NSUserTrackingUsageDescription`, no tracking |
| Privacy policy URL | https://leiter.github.io/sharcenter/privacy-policy.html (rewritten 2026-12-26, see *Open items* 1) |

## 3. Age rating

**Expected rating: 4+.** Uploaded from `iosApp/fastlane/age_rating.json`.

Content questions — all **None**: cartoon/fantasy violence, realistic violence, prolonged graphic
violence, sexual content, graphic sexual content, profanity, mature/suggestive themes, horror,
medical information, alcohol/tobacco/drugs, simulated gambling, contests, guns or other weapons.

Capability questions (the 2025 questionnaire) — all **No**:

| Question | Answer | Why |
|---|---|---|
| Unrestricted web access | No | No in-app browser. Links open in Safari. The X sign-in WebView is disabled on iOS (`IosLoginFlow.isSupported = false`). |
| User-generated content | No — **revisit, open item 9** | Since build 4 a user can create a campaign on iOS, and the people they invite (by code) see it. There is no public feed and nothing reaches users who were not invited. `age_rating.json` still says `false`. |
| Messaging or chat | No | None. |
| Social media | No | No feed, profiles or contact between users. The app prepares posts; publishing happens in the target app. (Required by App Store Connect since late 2026; `socialMedia` in `age_rating.json`.) |
| Advertising | No | None. |
| Gambling, loot boxes, contests | No | None. |
| Health or wellness topics | No | None. |
| Parental controls, age assurance | No | Not applicable. |

Judgement call, recorded: the bundled campaign is **political advocacy** (posts calling for the
release of a detained doctor, Dr. Hussam Abu Safiya). It contains no depictions of violence, so
"Realistic violence" and "Mature themes" are answered None. If review disagrees, "Infrequent/Mild
mature themes" is the fallback and would still rate 4+ or 9+.

## 4. Content rights

| Question | Answer |
|---|---|
| Does your app contain, show, or access third-party content? | **Yes** |
| Do you have the necessary rights? | **Yes** |

Link previews show titles, captions and thumbnails from YouTube, Bluesky, Mastodon, TikTok and
Reddit, fetched from their public oEmbed / preview endpoints — interfaces those platforms publish
precisely so other apps can display this. Campaign texts are the developer's own.

## 5. App Review information

| Field | Value |
|---|---|
| Name | Marco Leiter |
| Email | sharecare@cutthecrap.link (the address on the support and privacy pages) |
| Phone | **Open items 4** |
| Sign-in required | **No** — no account, password or login; a campaign identity is a key pair made on the device |
| Notes | `iosApp/fastlane/metadata/review_information/notes.txt` |

The notes walk the reviewer through the Share Extension (the one feature a reviewer can miss,
since it lives in other apps' share sheets) and explain the Campaigns tab before they ask: whose
content it is, where it comes from, and that the app never posts on the user's behalf.

## 6. URLs

| Field | Value | Status |
|---|---|---|
| Support | https://leiter.github.io/sharcenter/support.html | Live (HTTP 200), many languages |
| Marketing | https://leiter.github.io/sharcenter/ | Live |
| Privacy policy | https://leiter.github.io/sharcenter/privacy-policy.html | Live; rewritten 2026-12-26 |

## 7. Pricing and availability

| Question | Suggested answer |
|---|---|
| Price | Free — there are no in-app purchases in the binary |
| Availability | All territories |
| Release | Manual release, so you choose the launch moment |

## 8. Localization

The listing is **en-GB only**, deliberately. en-GB is the app record's primary language, so it is shown in every storefront without its own localization; an en-US localization named "ShareCenter" is refused because another app holds that name there. The iOS app's UI is English-only: its strings come
from `shared/src/commonMain/composeResources/values/`, and the German and Spanish translations
exist only in the Android module (`app/src/main/res/values-{de,es}/`). A German listing for an
English-only app would mislead. Once those translations move into `composeResources`, add
`metadata/de-DE/` and `metadata/es-ES/`.

---

## Open items — these need you

1. ~~Update the privacy policy.~~ **Done 2026-12-26** (`docs/privacy-policy.{md,html}`, plus the
   "Does the app collect data?" answer in all 22 languages of `docs/support.html`). It now covers
   both platforms: the campaign server, what an optional campaign identity stores server-side
   (`doc/IDENTITY_SPEC.md` §2), deletion on request, and marks Android-only features as such.
   Goes live when `main` is pushed (GitHub Pages serves `docs/`).
2. **Confirm what `cutthecrap.link` keeps** (plan R4). If the server stores request IP addresses (access
   logs) beyond what is needed to answer the request, Apple may count that as collected data, and
   the App Privacy answer in §2 changes. The policy now says the IP address "is used to limit
   abuse (rate limiting). It is not linked to your identity" — taken from `IDENTITY_SPEC.md`
   (D5, "no IP logging on signed routes"). Confirm the deployed server matches, and correct the
   sentence if it does not.
3. ~~Hide or fix Import/Export and Backup on iOS.~~ **Done in build 4** (plan R1, E5): restore is
   hidden on iOS (`BackupManager.canRestore`), Import/Export uses the working file picker, and
   Create/Join now work because iOS signs requests. Still to check by hand on a device. Original
   text: **Hide or fix Import/Export and Backup on iOS.** Both screens are reachable but do nothing useful
   there: the file picker returns nothing (`FilePicker.ios.kt`) and restore fails
   (`IosBackupManager`). Buttons that do nothing are a common Guideline 2.1 (completeness) rejection.
   The X sign-in row is already hidden the right way (`loginFlow.isSupported`); these need the same.
   The same applies to **Create campaign** and **Join campaign** (`CampaignTabsScreen.kt`): both
   dialogs open on iOS, but those routes need a signed request and iOS sends unsigned ones, so
   they should fail on the server. Hide them where `identityModule` is not loaded, as the Settings
   identity entry already is.
4. ~~App Review phone number.~~ **Done 2026-12-26**, uploaded. It lives in
   `iosApp/fastlane/metadata/review_information/phone_number.txt`, which is gitignored (public
   repo); recreate it on another machine before running `deliver_metadata`.
5. **Copyright holder.** "2026 Marco Leiter" matches the signing identity (an individual account).
   The privacy policy names the developer "Silent Force" — make them agree, or confirm the
   difference is intended.
6. ~~Privacy manifest~~ **Done** (plan R2): `iosApp/iosApp/PrivacyInfo.xcprivacy`, plus an empty one
   for the Share Extension. Original text: **Privacy manifest** (`PrivacyInfo.xcprivacy`) — required for submission. Needs the
   required-reason APIs the app and its dependencies use (UserDefaults, file timestamps — SQLite and
   Okio are likely candidates).
7. **Screenshots** — deferred. Required: iPhone 6.9" (1320×2868) and, because the app is universal,
   iPad 13" (2064×2752).
8. **Export compliance** (§1): decide whether `ITSAppUsesNonExemptEncryption` stays `false` now that
   iOS uses CryptoKit for signatures and the identity file.
9. **User-generated content** (§3): campaigns are now created on iOS and shared with invitees.
   Decide whether that is "user-generated content" for the age rating. If yes, set
   `userGeneratedContent` to `true` in `age_rating.json`, and expect review to ask about
   Guideline 1.2 (a way to report objectionable content and to block abusive users).
10. **App Privacy** (§2): enter the three data types by hand in App Store Connect before
   `fastlane submit_review`.

---

## Evidence

- Platform enrichment: `shared/.../data/rest/` (`YouTubeRepository`, `bluesky/`, `mastodon/`,
  `tiktok/`, `reddit/`); endpoints `www.youtube.com/oembed`, `www.tiktok.com/oembed`,
  `www.reddit.com/oembed`, `public.api.bsky.app`.
- Campaigns: `CampaignRepository.kt` (`/api/campaigns/mine`, `/api/campaigns/{id}`,
  `/api/abu-safiya`); live and answering anonymous requests (checked 2026-12-26).
- Posting: `CampaignPostComposerScreen.kt` uses `TwitterIntent` (web intent URL) and `Sharer`
  (`IosSharer`, the system share sheet) — the app holds no X credentials.
- Draft composer FAB: `PostsScreen.kt` (`FloatingActionButton`, `Icons.Filled.Add`).
- Disabled on iOS: `IosLoginFlow.isSupported = false`, `IosAppRestarter.isSupported = false`,
  `UnsupportedReminderScheduler` / `UnsupportedReminderNotifier` (reminders hidden in the UI).
- Share Extension: `iosApp/ShareExtension/ShareViewController.swift` writes the URL into the App
  Group inbox; `shared/.../share/ShareInbox.kt` drains it when the app opens.
