# Handoff: share-to-X on iOS

Written 2026-12-26 on Linux, at the end of the Android share-to-X work, so the next session on
macOS can pick this up without re-deriving it. Companion to
[`IOS_IMPLEMENTATION_PLAN.md`](IOS_IMPLEMENTATION_PLAN.md) (overall iOS state) and
[`CAMPAIGN_UX_REVIEW.md`](CAMPAIGN_UX_REVIEW.md) (why this feature exists).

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

> **Updated 2027-01-01, on branch `desktop-integration`.** The dialog has since been lifted into
> `commonMain` — recommendation (1) below, minus the Swift-side work. `ShareEditDialog` now lives
> in `shared/.../ui/content/share/ShareEditDialog.kt`, hands back the `SharedDraftEntry` this
> document's §1 already listed as shared, and is covered by six Compose UI tests on the desktop
> target. `ShareCompleter` (`shared/.../share/ShareCompleter.kt`) adds the X hand-off on top of
> `SharedDraftSaver`. So for iOS the remaining work is only to call them from the drain path; the
> rest of this section is kept because the three options and their costs are still the decision.

The **interactive share dialog** was Android-only: `ShareEditDialog`, `ShareDraft` and the whole
decision flow lived in `app/src/main/java/cut/the/crap/ShareActivity.kt`. That was the surface
carrying:

- "Reply on X" / "Quote on X", shown only when the shared link is a real post link
- "Use campaign text…", the picker, and the one-tap pick for single-language countries
- recording the picked country so it sorts to the top next time

iOS's extension is deliberately **capture-only**: it writes the URL into `<AppGroup>/inbox/` and
completes; `drainShareInbox()` later runs the *non-interactive* save path on next foreground. By
design there is no dialog, so there is no place for the X buttons or the picker to appear.

**This is the one real design decision waiting on macOS.** Three options, in the order I'd consider
them:

1. **Dialog in the app, on drain.** The extension keeps capturing silently; when the app next comes
   to the foreground and `drainShareInbox()` finds a post link, the app shows the same dialog (the
   shared `CampaignPostPickerBody` plus Reply/Quote) before saving. Cheapest — the Swift side does
   not change at all, and the dialog becomes shared code that Android can adopt too. Cost: the user
   taps share, then has to open the app, so the reply is not one gesture.
2. **Full UI in the extension.** Link `Shared.framework` into the extension target and render the
   dialog there. One gesture, matches Android. Cost: the extension process is memory-limited and the
   plan deliberately avoided running the Kotlin stack in it; `openURL` from an extension needs
   `extensionContext.open`, not `UIApplication.shared.open`.
3. **Native Swift mini-dialog in the extension**, writing the chosen action into the inbox file
   alongside the URL; the app opens X on drain. Middle ground, but duplicates the picker in Swift.

My recommendation is (1) first — it ships the feature on iOS without touching the extension, and it
promotes the dialog into `commonMain`, which is where it should have been anyway.

The promotion is done (see the note at the top of this section); what is left of (1) is the iOS
half: show the shared dialog when `drainShareInbox()` finds a post link, and complete it through
`ShareCompleter` instead of `SharedDraftSaver`.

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
- Push `.github/workflows/ci.yml` — written and locally validated, never committed; needs a
  `workflow`-scoped token or the GitHub web UI. Until it lands, the macOS CI job that runs
  `iosSimulatorArm64Test` and links the framework has never run.
- Production API base URL: iOS `MainViewController.kt` and `desktopApp/Main.kt` still hardcode the
  dev LAN URL with `isDebug = true`.

## 5. First commands on the Mac

```sh
./gradlew :shared:desktopTest                      # 446 tests, 0 failures as of this commit
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64   # the real portability gate
cd iosApp && xcodegen generate && open iosApp.xcodeproj
```

Linking is a distinct gate from compiling on Kotlin/Native — several dependencies compile fine and
fail only at link (§3.6 of the iOS plan). Run the link task before assuming the new shared code is
iOS-clean; the Linux side cannot prove it.
