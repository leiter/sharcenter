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

Revisit when the Ed25519 identity layer ships on iOS — it does not today (`identityModule` is not
loaded on iOS).

## 2. App Privacy

**Proposed answer: "No, we do not collect data from this app."** It holds for everything the app
does on the device, but it depends on one server-side fact — see *Open items* 2.

What leaves the device, and why it is not "collection" by Apple's definition:

| Request | Goes to | Sent | Ours? |
|---|---|---|---|
| Link enrichment when a link is shared in | YouTube / TikTok / Reddit oEmbed, Bluesky and Mastodon public APIs, the link's own host for short links | the shared URL | No — third parties' public endpoints |
| Thumbnails | the image host the link points to | a plain image request | No |
| Campaign list and campaign content | `cutthecrap.link` (developer's server) | anonymous `GET`, no identifiers — iOS has no identity layer, so requests are unsigned | **Yes** |
| Posting a campaign post | X (via a web intent) or the app the user picks in the share sheet | only what the user sends, by their own action | No |

- No analytics, crash reporting, advertising or tracking SDK is linked.
- Library, drafts and settings are stored locally (SQLite, DataStore).
- On iOS, creating or joining a campaign (which would send user content to `cutthecrap.link`)
  needs the identity layer, which the iOS build does not load. The Create and Join dialogs are
  still shown, though — see *Open items* 3.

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
| User-generated content | No | Users cannot publish anything to other users from the app. Campaigns are curated by the developer; creating/joining one is not available on iOS. |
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
| Sign-in required | **No** — the app has no accounts |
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
2. **Confirm what `cutthecrap.link` keeps.** If the server stores request IP addresses (access
   logs) beyond what is needed to answer the request, Apple may count that as collected data, and
   the App Privacy answer in §2 changes. The policy now says the IP address "is used to limit
   abuse (rate limiting). It is not linked to your identity" — taken from `IDENTITY_SPEC.md`
   (D5, "no IP logging on signed routes"). Confirm the deployed server matches, and correct the
   sentence if it does not.
3. **Hide or fix Import/Export and Backup on iOS.** Both screens are reachable but do nothing useful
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
6. **Privacy manifest** (`PrivacyInfo.xcprivacy`) — required for submission. Needs the
   required-reason APIs the app and its dependencies use (UserDefaults, file timestamps — SQLite and
   Okio are likely candidates).
7. **Screenshots** — deferred. Required: iPhone 6.9" (1320×2868) and, because the app is universal,
   iPad 13" (2064×2752).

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
