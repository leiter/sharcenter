# Handoff: share-to-X on iOS

Written 2026-12-26 on Linux, at the end of the Android share-to-X work, so the next session on
macOS can pick this up without re-deriving it. **Revised 2027-01-01** against branch
`desktop-integration`, after the share dialog was lifted into `commonMain` and the desktop client
was finished and verified by hand; §2 in particular said something that is no longer true. Still
written from Linux, so every claim about Swift below is read from the source, not from a run.
Companion to
[`IOS_IMPLEMENTATION_PLAN.md`](IOS_IMPLEMENTATION_PLAN.md) (overall iOS state) and
[`CAMPAIGN_UX_REVIEW.md`](CAMPAIGN_UX_REVIEW.md) (why this feature exists).

> **Status 2027-01-02: built on the Mac, verified in the Simulator, not yet on an iPhone.**
> Option (3) in its inbox-field form (§2). §2 and §6 below are kept as the reasoning that led
> there; where they describe the gap as open, this box supersedes them.
>
> - **`extensionContext.open` does not work from a share extension.** Called with the reply URL
>   from `ShareEditForm` (iPhone 17 Simulator), it reported `false` and nothing opened. The Swift
>   comment was right; only the device is untested.
> - **What happens now:** the form offers "Reply on X" / "Quote on X" for a post link, enabled once
>   there is text. It writes `InboxEntry.finish` and confirms with "Reply ready. Open ShareCenter to
>   continue on X." When the app next becomes active, `drainShareInbox()` saves through
>   `ShareCompleter` and X opens. So it is two gestures, not the single one "done" in §6 describes.
> - **Several waiting shares:** `drainPlan` (`ShareDrain.kt`) saves everything first and hands only
>   the newest reply/quote to X; older ones are saved with their text on the link.
> - **Also needed, and missing from §6's four steps:** the button texts in `ShareExtensionSnapshot`
>   / `ShareExtensionMirror`; `Labels` decoding that tolerates a snapshot written by the older app
>   (otherwise the form silently turns off after an update); `IosUrlOpener` hopping to the main
>   thread, since the drain runs off it.
> - **Checked in the Simulator:** share from Safari → form → confirmation → app → Safari history
>   shows `intent/tweet?in_reply_to=20&text=…` for a reply and `…&url=…/i/status/20` for a quote;
>   with two waiting, only the newer opened and both links were saved with their text.
> - **Still owed, on an iPhone signed in to X:** that the X app shows the composer with the text and
>   the original post. Turn on "Edit links before saving" first and use a real post (§3).
> - The App Group is registered and in both App Store profiles (`IOS_RELEASE_PREP.md`), so the
>   blocker named in §6 no longer applies.

---

## The question this answers

> Does it make sense to start with integrating the other platforms?

Partly yes — but **not as a port**. The porting work is already done: `shared/build.gradle.kts`
declares `iosX64`/`iosArm64`/`iosSimulatorArm64`, `iosApp/` is a generated XcodeGen project, and the
real Compose UI has been runtime-verified on the Simulator (WP7). What is *not* done is anything that
needs a Mac to build, sign or run — which now includes everything below.

A correction to an earlier read of this: the iOS Share Extension is **not** missing. It exists
(`iosApp/ShareExtension/ShareViewController.swift`, inbox hand-off, §6.1 of the plan). The gap is
narrower and more specific than "iOS has no share sheet", and it is described next.

---

## 0. Setting the Mac up

```sh
git clone git@github.com:leiter/sharcenter.git   # or https://github.com/leiter/sharcenter.git
cd sharcenter
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
./gradlew :shared:desktopTest
```

Gradle 8.14.3 arrives via the wrapper, so the only prerequisites are a JDK (17 or 21; the modules
target JVM 11 bytecode), the Android SDK, and — for the iOS half — Xcode with a Simulator plus
`brew install xcodegen`.

Two things the clone does **not** bring, both gitignored on purpose:

1. **`local.properties`.** It pins `sdk.dir` to the Linux SDK path, so it is not in the repo; write
   the line above, or just open the project in Android Studio once and let it do so.
2. **The release keystore.** `app/build.gradle.kts` reads its signing properties from a hardcoded
   `/home/mandroid/Videos/AA_FILES/sharecare_signature_prop`. The lookup is guarded by `.exists()`,
   so debug builds are unaffected and a release build on the Mac silently produces an *unsigned*
   APK — it does not fail, which is the part that misleads. To build a signed release there, copy
   the keystore and its properties file across and point that path at them. Making the path
   configurable (an env var or a gitignored `keystore.properties` beside the module, falling back to
   unsigned) would be a small, worthwhile cleanup the first time this actually gets in the way.

Also absent for the same reason: `.secrets/` and `skills-lock.json`. Nothing in the build reads
them.

## 1. What of the new work is already cross-platform

All of it that *can* be, is in `commonMain` and is covered by `desktopTest`:

| Piece | Where | Shared? |
|---|---|---|
| `TwitterIntent.commentOn` / `.quote` | `commonMain/intent/TwitterIntent.kt` | yes |
| `String.tweetIdOrNull()` | same | yes |
| `CampaignPostPickerBody` (searchable country list) | `commonMain/ui/content/campaign/CampaignPostPicker.kt` | yes |
| `CampaignCountryHistoryRepository` (last-used country) | `commonMain/data/preferences/` | yes — DataStore, iOS path already wired |
| `SharedUrlProcessor` (resolve → save → handle pool) | `commonMain/share/` | yes |

So the *logic* of "answer an X post with campaign text" is platform-free. `TwitterIntent` returns a
URL; every platform already has a `UrlOpener` actual (`openURL` on iOS).

## 2. What *was* Android-only, and is the actual iOS gap

> **This section was wrong, and is rewritten.** It previously said the iOS extension is
> "deliberately capture-only" with "no dialog". That has not been true for some time: the
> extension renders a full native edit form. The gap is real but much narrower than the old text
> claimed, and the three options it listed were partly answered by work already done in Swift.

### What exists on each platform now

| | Android | iOS | Desktop |
|---|---|---|---|
| Way in | `ACTION_SEND` share sheet | Share Extension | drop / Ctrl+L / toolbar button |
| Edit form | `ShareEditDialog` (commonMain) | `ShareEditForm` (native SwiftUI) | `ShareEditDialog` (commonMain) |
| Campaign picker | shared `CampaignPostPickerBody` | reimplemented in Swift | shared |
| Reply / Quote on X | yes | yes, when the app is next opened (since 2027-01-02) | yes |
| Save path | `ShareCompleter` | `ShareCompleter`, from the inbox drain | `ShareCompleter` |

The extension is `iosApp/ShareExtension/` — `ShareViewController.swift` (host, theme, confirmation)
and `ShareViews.swift` (`ShareEditForm`: link, keywords, comment, campaign pick, save
destinations). It deliberately does **not** link `Shared.framework`, to stay inside the extension's
~120 MB budget; it reads labels, theme and campaign data from a snapshot the app keeps in the App
Group, and writes one `InboxEntry` back. `drainShareInbox()`
(`shared/src/iosMain/.../share/ShareInbox.kt:128`) does the real save on next foreground.

### The actual gap: the X hand-off, and only that

`ShareViews.swift:73-75` states it plainly:

> Android's "Reply on X" / "Quote on X" are absent because an extension may not open another app;
> "Copy text" stands in for them.

So commenting on an X post from an iPhone costs four steps — share, write or pick the text, **Copy
text**, then switch to X by hand, open the post, reply, paste — against Android's single chain. The
comment survives; the reply *context* does not.

**An unresolved contradiction to settle on the Mac.** `ShareViews.swift` says an extension may not
open another app. §2 option 2 below says it needs `extensionContext.open(_:)` rather than
`UIApplication.shared.open` — i.e. that it *is* possible. Both cannot be right. `extensionContext.open`
does exist; whether it reliably opens `https://x.com/intent/tweet?...` from a *share* extension is
the open question, and it decides between the options. Ten minutes on a Mac settles what no amount
of reading from Linux will.

### The three options, re-scored

1. **Dialog in the app, on drain.** The extension keeps capturing; when `drainShareInbox()` finds a
   post link, the app shows the shared `ShareEditDialog` and finishes through `ShareCompleter`.
   **Now much cheaper than when this was written**, because the dialog and the hand-off are both
   already shared code, runtime-verified on Android and desktop. No Swift changes at all. Cost: the
   user shares, then opens the app — two gestures, not one. Also means two edit forms exist (Swift
   in the extension, Compose in the app), which is the main argument against.
2. **Full UI in the extension.** Link `Shared.framework` in and render the shared dialog there.
   One gesture, matches Android, and deletes the Swift form. Cost: the Kotlin stack
   (SQLDelight/Ktor/Koin) in a memory-limited extension process, which the plan deliberately
   avoided; plus the `extensionContext.open` question above.
3. **Add the X action to the Swift form.** The smallest change by far: the form already exists and
   already has the comment and the campaign pick. Either call `extensionContext.open` directly if
   that works, or write the chosen action into the inbox entry beside the URL and let the app open
   X on drain — which needs no new Swift UI, only a field and a branch in `drainShareInbox()`.

**Revised recommendation: (3), in its inbox-field form.** The old text recommended (1) because the
dialog was Android-only and promoting it was worth doing for its own sake. That promotion has since
happened for other reasons, so (1)'s main benefit is already banked — and (1) would leave the user
sharing into a form and then meeting a *second*, different form in the app. (3) keeps the one form
the user already sees, needs no framework in the extension, and reuses `ShareCompleter` for the
hand-off. Prefer the inbox-field variant over `extensionContext.open` even if that call works: the
app opening X is a path already proven on two platforms.

## 3. Still owed from the Android side

- **Logged verification of the built X URL.** The reply/quote flow was confirmed working on the
  device by eye, but the owed check — `Log.d` the intent URL, run reply and quote, confirm it
  matches what `ShareUrlTest` asserts — was never run. Do this on Android before building the iOS
  equivalent, so the shared `TwitterIntent` is known-good first.
  **Discharged in test 2027-01-01:** `ShareCompleterTest` asserts the exact URL handed to the
  opener for a reply and for a quote, draft in, URL out, and `ShareActivity.insertAndFinish` now
  delegates to `ShareCompleter` rather than building its own intent — so Android, desktop and any
  future iOS caller all go through the path that test pins. A device run is still worth doing once
  for the parts a JVM test cannot see (that X accepts the URL and shows the right post), but it is
  no longer the only thing standing between this feature and a known-good `TwitterIntent`.
  **Discharged on device 2027-01-01:** run on a Pixel 2 (API 30) with a real post,
  `https://x.com/jack/status/20`. X opened showing jack's actual post as the parent, "Antwort an
  @jack", and the drafted campaign text. An earlier attempt with a *synthetic* tweet id opened X
  in reply mode but rendered no parent, which looks like success and proves nothing — use a real
  post when repeating this on iOS. The desktop half was verified the same day: the browser opens a
  signed-in composer at x.com. So `TwitterIntent` is now known-good on two platforms.
- The share dialog only appears when Settings → **"Edit links before saving"** is on. It read
  `false` on the test device. Anyone reproducing the flow must turn it on first.

## 4. Pre-existing macOS-only items (from the iOS plan, unchanged)

Carried here so one Mac session can clear them together:

- Register the App Group `group.cut.the.crap.sharecenter` in the Apple developer account + provisioning, then
  `cd iosApp && xcodegen generate` and verify the extension appears in the iOS share sheet and the
  link lands on next open.
- Verify iOS local backup on a simulator (file appears under Files, WAL checkpoint produced a
  readable copy, retention prunes to N).
- Verify `LocaleFormat` number/date output on a running screen (the known compiles-but-wrong class).
- ~~Push `.github/workflows/ci.yml`~~ — **done, and green.** Both `ci.yml` and `ios.yml` are
  committed. `ios.yml` runs on `macos-latest` (pinning `macos-15` was tried and made no
  difference to runner wait times) and only when iOS-relevant paths change. It passed on the
  merge commit `dd2d211`, taking about 13 minutes.
- Production API base URL: **iOS still hardcodes it**, `MainViewController.kt:54`
  (`DEV_API_BASE_URL = "http://192.168.1.100:8080"`, reachable only on the author's LAN). Desktop
  no longer does — `desktopApp/Main.kt` resolves it from the `sharecenter.apiBaseUrl` system
  property, then `SHARECENTER_API_BASE_URL`, then that same constant as fallback, and logs what it
  resolved at startup. Worth copying that shape to iOS (Info.plist key or scheme env var), though
  note the ATS cleartext exception documented above `DEV_API_BASE_URL` must go when a real `https`
  endpoint exists. The project has no production API URL yet: `app/build.gradle.kts:68` still
  carries the TODO in the *release* build type, so Android ships the LAN host too.

## 5. First commands on the Mac

```sh
./gradlew :shared:desktopTest                      # 545 tests, 0 failures as of 2027-01-01
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64   # the real portability gate
cd iosApp && xcodegen generate && open iosApp.xcodeproj
```

Linking is a distinct gate from compiling on Kotlin/Native — several dependencies compile fine and
fail only at link (§3.6 of the iOS plan). Run the link task before assuming the new shared code is
iOS-clean; the Linux side cannot prove it.

---

## 6. Handover: the first session on the Mac

Written for whoever picks this up on macOS, agent or human. Everything above was written from
Linux, where no part of the iOS build can run — so treat the Swift claims as *read*, not *tested*,
and check them before building on them.

### Establish ground truth before changing anything

Run these in order. Each one can fail for reasons that have nothing to do with this feature, and
finding that out after writing code wastes the session.

```sh
./gradlew :shared:desktopTest                           # 545 tests — the shared logic still passes
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64   # the real portability gate
cd iosApp && xcodegen generate && open iosApp.xcodeproj # build + run on a Simulator
```

The link task is the one that matters: Kotlin/Native compiles plenty that fails only at link
(§3.6 of the iOS plan), which no JVM target can catch.

**Good news — CI has already run both of these for you.** `ios.yml` runs
`:shared:iosSimulatorArm64Test` and `:shared:linkDebugFrameworkIosSimulatorArm64` on a macOS
runner, and it **passed on the merge commit `dd2d211`** (2027-01-01, ~13 minutes). That commit
contains all the new shared code — `ShareEditDialog`, `ShareCompleter`, `ShareOutcomeMessage`,
`LinkResolution` — so the portability question this document used to leave open is **settled: it
links, and the iOS unit tests pass.** Run the commands locally anyway to get a warm build and a
Simulator up, but do not expect them to teach you anything; if one fails locally and CI is green,
suspect your toolchain, not the code.

What CI still cannot tell you is anything requiring a signed build, the App Group, or a human
looking at a screen — which is the whole of the feature work below.

### Settle the one open question first

Does `extensionContext.open(URL)` actually open `https://x.com/intent/tweet?...` from a **share**
extension? Write the three lines, run it on a device or Simulator, watch whether X opens. The
answer picks the implementation and takes minutes; the contradiction it resolves is recorded in §2.

### Then implement — the recommended shape

Option (3), inbox-field variant. Four small changes, no new UI:

1. **`iosApp/ShareExtension/ShareModels.swift`** — add a field to `InboxEntry` for the finish
   action, matching `ShareFinish` (`SaveOnly` / `CommentOnX` / `QuoteOnX`). Encode it as a string;
   this file is a wire format shared with Kotlin.
2. **`iosApp/ShareExtension/ShareViews.swift`** — in `ShareEditForm`, show "Reply on X" / "Quote on
   X" when the link is a post link, and set that field. Mirror Android's gating exactly: the
   buttons appear only when the URL parses as a tweet, and are enabled only when the comment is
   non-blank. Keep "Copy text" — it is the fallback when the user is not signed in.
3. **`shared/src/commonMain/.../share/SharedDraft.kt`** — read the new field on
   `SharedDraftEntry`. Two things that file already tells you, both load-bearing:
   - `ShareFinish` is deliberately *not* a field of `SharedDraftEntry`, because that type is a
     file format shared with Swift and "a share extension cannot open another app, so the hand-off
     has no meaning there" (`ShareFinish.kt`). Adding it reverses that reasoning — say so in the
     commit, and delete the stale sentence rather than leaving it to mislead the next reader.
   - **Add the field with a default.** `SharedDraftEntry`'s KDoc makes this a rule: the extension
     writes these as `<uuid>.json` into the App Group inbox, so an entry written by an *older*
     extension must still decode after an app update. `ShareFinish.SaveOnly` is the right default
     — it is exactly the old behaviour.
4. **`shared/src/iosMain/.../share/ShareInbox.kt:128`** — `drainShareInbox()` currently calls
   `saver.save(entry)` directly. Switch to `koin.get<ShareCompleter>().complete(entry, then)`.
   That single swap is what gives iOS the X hand-off, and it is the same call Android's
   `ShareActivity.insertAndFinish` and the desktop `ShareLinkEntry` already make.

Step 4 alone, with `then` hardcoded, is a worthwhile first commit: it proves the hand-off works on
iOS before any Swift changes.

### Repo gotchas that will cost you an hour each

- **`local.properties` is not in the repo.** Write `sdk.dir=$HOME/Library/Android/sdk` or open the
  project in Android Studio once. See §0.
- **The release keystore path is hardcoded** to a Linux path and guarded by `.exists()`, so a
  release build on the Mac silently produces an **unsigned** APK rather than failing. §0 again.
- **The App Group `group.cut.the.crap.sharecenter` may not be registered** in the Apple developer
  account. Until it is, the extension and the app cannot see the same inbox and nothing arrives.
  This is §4's first item and blocks all end-to-end testing.
- **The share dialog is off by default.** Settings → "Edit links before saving" must be ON, on both
  Android and iOS, or the flow saves silently and you will think you broke it.
- **Verify with a real post, never a synthetic tweet id.** `https://x.com/jack/status/20` works. A
  made-up id opens X in reply mode with no parent rendered — indistinguishable from success at a
  glance, and it wasted a device run here. See §3.
- **Android's `debug` build type minifies.** Instrumented tests need the non-minified
  `instrumentation` variant: `connectedInstrumentationAndroidTest`.

### What "done" looks like

Sharing an X post from the X app on an iPhone, writing or picking a comment, tapping "Reply on X",
and landing in a signed-in X composer with the campaign text and the original post shown above it
— the same thing that was verified on a Pixel 2 and in a desktop browser on 2027-01-01.
