# TODO List - BasicStateCodelab

> Last updated: 2026-08-01

## Critical / High Priority

### Clipboard between iPhone and Mac misbehaved — PRIORITY, take up next (2026-12-30)
Found in the build 6 hand test (`doc/IDENTITY_IOS_PLAN.md`, T13): moving the User ID and the
pairing code between the iPhone (TestFlight) and the desktop app on the Mac via the shared
clipboard did not work as expected. **Suspected cause: a setup or permission issue, not the app**
(the developer's view). Both sides copy to the plain system clipboard — `IosClipboard` uses
`UIPasteboard.generalPasteboard`, Compose's `LocalClipboardManager` the same; the desktop uses the
AWT system clipboard — so Universal Clipboard should carry it if the setup allows.
- [ ] Get the details: which direction (iPhone → Mac, Mac → iPhone), what was copied (in-app copy
      button or selected text), what arrived (nothing, old content, a paste prompt).
- [ ] Rule out the setup: same Apple ID on both, Bluetooth and Wi-Fi on, Handoff enabled on both
      (iPhone: Settings › General › AirPlay & Continuity; Mac: System Settings › General › AirDrop &
      Handoff), and on the iPhone the app's paste permission (Settings › ShareCenter › Paste from
      Other Apps: Ask / Allow).
- [ ] Then test each direction with a non-app source (Notes) to separate setup from app.
- [ ] If the app is at fault, fix it and note it in T13.

- [x] ~~**Campaign list 401s on a fresh install — release blocker**~~ — FIXED (step 2a).
  Both campaign reads now use `signed_user_optional`, so an install with no identity sees the
  `featured` campaigns and can open them; a **bad** signature is still 401. Spec:
  `CAMPAIGN_SCHEMA_SPEC.md` §4.1 and `IDENTITY_SPEC.md` §4.5. No client code changed.
  Covered by 9 new checks in `test_campaigns.py` plus a no-`register()` case in
  `CampaignIntegrationTest` that was confirmed to fail against the pre-fix routes.
  **Ships only once the server is deployed** — see below.

### Deploy the campaign/identity server
The app changes for identity and campaigns are all merged, but the server they talk to is not
deployed. Until it is, a new build's campaign screen talks to routes that do not exist yet.

- [ ] `./deploy.sh` (PyNaCl is already installed on the host as `python3-nacl`).
- [ ] `python3 scripts/import_abu_safiya.py --owner <user_id>` so the campaign exists in the store.
- [ ] Verify with curl that the anonymous path works on the live host:
      `GET /api/campaigns/mine` and `GET /api/campaigns/abu-safiya` both **200 without a signature**,
      and `GET /api/abu-safiya` still byte-identical for shipped installs.

### Campaign screens have never run on a device
`campaign_list` and `campaign_detail` are covered by headless render tests only. The spec asks for a
desktop + Android runtime check that has not happened.
- [ ] Open both screens on Android and on the desktop app at least once.

### Production Deployment
- [ ] **Update production API URL** - `app/build.gradle.kts:41`
  - Current: `http://192.168.1.100:8080`
  - Needs: Production server URL before deploying

### iOS Share Extension — verification (code landed, commit `cc4afc6`)
Needs a Mac/Xcode; the Kotlin side is compile-verified but the Swift/Xcode side is unbuilt off-macOS.
- [ ] **Register `group.cut.the.crap.sharecenter` App Group in the Apple Developer account** for device builds
  (the simulator is lenient without it). Must match the entitlements on both targets and
  `APP_GROUP_ID` in `shared/src/iosMain/.../share/ShareInbox.kt`.
- [ ] **Regenerate the Xcode project**: `cd iosApp && xcodegen generate`, then build both targets.
- [ ] **Simulator smoke-tests** (per `~/.claude/plans/plan-the-share-extension-parsed-bee.md`):
  - [ ] Extension shows in the share sheet (Safari → Share → ShareCenter) and dismisses.
  - [ ] Link appears on next app open (snackbar + in the links list).
  - [ ] Foreground case: share while app is open, switch back → inbox drains.
  - [ ] Queue case: share 3 URLs while app closed → all 3 saved, no duplicates.
  - [ ] Handle case: share an X/Twitter profile URL → lands in the keyword/handle pool, not links.

### Crash Risk
- [ ] **ExportLinks dialog** - `MyEditDialog.kt:144`
  - `MyEditDialogStyle.ExportLinks -> TODO()` throws exception if triggered
  - Needs: Implement export links dialog UI (or remove this dialog style if unused)

## Medium Priority

### Incomplete Implementations

- [ ] **Import & Export — not implemented, entry HIDDEN on all platforms (2026-12-28)**
  Search the code for `IMPORT-EXPORT-HIDDEN`.
  - State: `ImportExportScreen.kt` is a "coming soon" placeholder with both buttons disabled, on
    Android, desktop and iOS alike. Found while hand-testing iOS build 4; an App Store reviewer
    would reject a placeholder screen (Guideline 2.1, completeness).
  - Done for now: the Settings entry is hidden (`IMPORT_EXPORT_READY = false` in
    `SettingsScreen.kt`). Route `"import_export"` and the screen are kept.
  - The links import/export via the Links FAB is **not** available either: those two menu items
    are commented out in `LinksScreen.kt` (~line 370). Backup Database works on all platforms;
    Restore is hidden on iOS (`BackupManager.canRestore`).
  - To ship it: implement export/import (posts and/or links — `LinksImportExport.kt` has the links
    logic), using `rememberFilePicker` for import and the `FileAccess` seam for export (iOS saves to
    Documents, visible in Files › On My iPhone › ShareCenter), then set `IMPORT_EXPORT_READY = true`
    and test on an iPhone: on iOS a picker must not be opened in the same tap that closes a dialog
    (see `UIKitHelpers.kt`).

- [ ] **Link URL edit action** - `MyEditDialog.kt:109`
  - `onValueChange = { /* TODO: Add link edit action */ }`
  - The UI exists, needs to dispatch an action to update the link field in state

- [ ] **Description edit action** - `MyEditDialog.kt:118`
  - `onValueChange = { /* TODO: Add description edit action */ }`
  - The UI exists, needs to dispatch an action to update the description field in state

### Ideas — noted 2027-01-02, not yet specified

- [ ] **Import a Jami key pair** as the ShareCenter identity, so someone with a Jami account does not
  need a second one.
  - Today an identity is an Ed25519 key pair made from a 32-byte seed (`IDENTITY_SPEC.md`); import
    takes ShareCenter's own identity file only (§6.4).
  - Check first: Jami accounts are, as far as we know, **RSA** keys with X.509 certificates, in an
    account archive that may be password-protected. If so the key cannot simply become our seed.
    Ways round it: the server accepts a second key type, or the Jami key signs a one-time statement
    that links it to a ShareCenter identity. `../jami-kmp` is the place to look.
  - **Decided 2027-01-02: link the two identities**, do not import the key itself — losing it in one
    app would compromise it in the other. So: the Jami key signs a statement naming the ShareCenter
    identity, and the other way round.

- [ ] **Automatic campaign text roller** — offer the same message in different words each time, with
  a different focus and the current state of things, so posts do not all read alike.
  - Exists already: several posts per country with a variant label, and `kind='target'` campaigns
    get a per-user rotated order (`CAMPAIGN_SCHEMA_SPEC.md`). The share picker sorts countries by
    use, but nothing picks a *text* in turn.
  - Possible steps: (1) roll through the existing variants, skipping ones this user has posted;
    (2) tag texts with a focus and a valid-until date, so outdated ones drop out; (3) generate new
    variants from current developments.
  - **Direction 2027-01-02:** a cron job on the main system checks when a campaign was last updated;
    if an update is due it starts a Claude Code run that follows a written concept (what to change
    and how).
  - **Concept: [`CAMPAIGN_TEXT_ROLLER.md`](CAMPAIGN_TEXT_ROLLER.md)** — opt-in per campaign, the
    campaign holder approves. Writing rules and overview: `campaign-roller/`. Next: its "Order", on
    the Linux machine.

### Links Screen Keyword Dialog
- [ ] **Parse keywords from description** - `LinksScreen.kt:238`
  - `selectedItems = emptySet(), // TODO: Parse from currentEditingLink.description`

- [ ] **Handle keyword toggle** - `LinksScreen.kt:240`
  - Callback not implemented

- [ ] **Save keywords to description** - `LinksScreen.kt:243`
  - onDismiss/onConfirm doesn't save selected keywords back to the link

### Drag-and-Drop Reordering
- [ ] **Drag reorder logic commented out** - `LinksScreen.kt:358`
  - `// onMove(currentDraggingItemIndex, targetIndex)` is commented out
  - Visual drag animation works, but items don't actually reorder in the list
  - Needs: Wire up move action to persist reorder to database (via `sortByListPosition`)

### Test Infrastructure
- [ ] **Fix @Ignored tests** - `LinksViewModelTest.kt`
  - Several tests marked `@Ignore("Test causes coroutine leakage due to handleListFlow using Dispatchers.Default")`
  - Affected: `toggle selection`, `select all`, `delete all`, `fire job` tests
  - Root cause: `handleListFlow` uses `Dispatchers.Default` preventing test coroutine control
  - Fix: Inject dispatcher or use `withContext` with an injectable dispatcher

### UI/UX Improvements
- [ ] **SnackBar positioning** - `LinksScreen.kt:431`
  - Comment: "TODO there is a better fix using correct insets"
  - Needs: Proper `WindowInsets` handling for bottom-positioned SnackBar

- [x] ~~**String resources for overflow menu** - `LinksTopBar.kt`~~ — DONE. Overflow items now use
  dedicated resources (`links_bulk_favorite`, `links_bulk_tag_*`, `links_bulk_export`,
  `links_bulk_delete`, `links_bulk_deselect`) instead of the `app_name` placeholder.

## Low Priority / Nice to Have

### Commented-Out Features (Evaluate for Removal or Implementation)

1. ~~**Bulk favorite toggle** - `LinksActionHandlers.kt`~~ — DONE. `ToggleFavoritesForSelected`
   is now fully implemented (group toggle with snackbar) at `LinksActionHandlers.kt:443`.

2. **Legacy preferences** - `PrefsFile.kt:30-40`
   - Old preference methods for page transitions and edge-to-edge
   - Decision needed: Clean up or keep for future use?

3. **Alternative filter chip styling** - `MyFilterChip.kt`, `MyFilterChipRow.kt`
   - Commented theming approaches
   - Decision needed: Clean up

4. **Alternative domain regex** - `StringExtension.kt`
   - Commented regex pattern for domain extraction
   - Decision needed: Clean up or use

### X/Twitter Integration
- [ ] **Extract screen name after login** - `XLoginActivity.kt:240`
  - `val screenName: String? = null // Would need additional API call`
  - Enhancement: Add GraphQL call to fetch screen name after successful login

### Architecture Improvements
- [ ] **Unify filter state management**
  - Posts: In-memory filtering via `ContentItemManager`
  - Links: Database-level + in-memory hidden filters
  - Should be consistent across screens

- [ ] **Refactor activity-level action handlers**
  - `MainActivity.handleAction()` is large
  - Could extract into handler interfaces

- [ ] **Client/server versioning** — see `doc/VERSIONING.md` for the findings and an ordered
  checklist. Two items are cheap now and expensive later: the `X-CTC-Client` telemetry header
  (nothing else is decidable without it) and `v=1` in the `CTC-Sig` params (inert today, but
  a v2 signing string cannot be introduced safely without it).

- [ ] **Add use case/interactor layer**
  - ViewModels directly access repositories
  - Could add intermediate layer for complex business logic

### Testing
- [ ] **Add UI tests**
  - Started: `IdentityScreenTest` (4) and `CampaignScreensTest` (6) render for real via
    `runComposeUiTest` in `desktopTest`, and assert taps reach their destination
  - Still missing: navigation tests, and the older Links/Posts screens have none

### Documentation
- [ ] **Architecture decision records (ADRs)**
- [ ] **Data model schema documentation**
- [ ] **Database migration changelog**
- [ ] **Deployment guide**

### Code Quality
- [ ] **Remove/wrap debug logging**
  - Extensive `Log.d()` usage throughout codebase
  - Should be conditional on `BuildConfig.DEBUG` or use Timber

- [ ] **Extract magic numbers**
  - 5000ms subscription timeouts
  - 300ms debounce delays
  - 120000ms timestamp increments
  - Should be constants with meaningful names

- [ ] **Secrets management**
  - X API bearer token in `UrlResolver.kt`
  - Should use BuildConfig or secrets.properties

### Job Queue Backend
- [ ] **Job persistence** - `job_queue/README_QUEUE.md`
  - Jobs lost on server restart (in-memory only)
- [ ] **Job status tracking** - No way to check if a submitted job succeeded
- [ ] **Job cancellation** - Not implemented

## Completed

- [x] Lower minSdk to 26 for Huawei device compatibility (2026-02-05)
- [x] Links import/export via FAB (file picker for import, MediaStore for export)
- [x] ViewModel unit tests - `LinksViewModelTest`, `LinksViewModelFilterTest`, `PostsViewModelTest`, `SettingsViewModelTest`, `YouTubePreviewViewModelTest`
- [x] Fake repositories for all major dependencies (used in tests)
- [x] YouTube oEmbed metadata fetch on link insert and import
- [x] Handle/tag/keyword selection dialogs in Links screen (dialog structure; save logic still TODO)

---

## Task Categories Summary

| Category | Count |
|----------|-------|
| Critical | 5 |
| Medium | 9 |
| Low/Nice to Have | 15+ |

## Files with Open TODOs

| File | Line(s) | Description |
|------|---------|-------------|
| `app/build.gradle.kts` | 41 | Production URL |
| `MyEditDialog.kt` | 109, 118, 144 | Edit actions, ExportLinks crash |
| `LinksScreen.kt` | 238, 240, 243, 358, 431 | Keywords, drag reorder, SnackBar |
| `ImportExportScreen.kt` | 89, 105 | Import/Export buttons for posts |
| `LinksTopBar.kt` | 240, 245, 250 | String resources |
| `XLoginActivity.kt` | 240 | Screen name extraction |
| `LinksViewModelTest.kt` | multiple | @Ignored tests (Dispatchers issue) |
