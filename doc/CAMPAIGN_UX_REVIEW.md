# Campaign UX review

Findings from a read of the whole campaign surface on 2026-12-25, at commit `65a87d1`.
Candidates, roughly worst first. Findings 1–9 are unimplemented; the share-sheet work in
[§10](#10-answering-an-x-post-without-leaving-it) is done.

Files read: `CampaignTabsScreen.kt`, `CampaignDetailScreen.kt` (incl. `CampaignDetailContent`
and `Body`), `CampaignPostComposerScreen.kt`, `CampaignCountryList.kt`, `CampaignDialogs.kt`,
`NavigationGraph.kt`, `MySearchBar.kt`.

---

## 1. Three screens show the same campaign, and the navigation is a loop

`CampaignDetailContent` (as a pager page), `CampaignDetailScreen` (route
`campaign_detail/{campaignId}`) and `CampaignPostComposerScreen` all render the same country
list with the same filter/sort/search vocabulary. The paths between them form a cycle:

```
Campaigns tab ──Campaign icon──> composer ──Info badge──> detail ──Campaign icon──> composer ──…
```

Detail reached that way is a second, back-stacked copy of the page the user was already looking
at in the tab: same content, different chrome, a back arrow over a bottom nav bar. This is the
main reason the context reads as murky — nothing says which of three near-identical lists you
are on.

**Candidate:** collapse to one campaign surface. The tab page becomes the only campaign view;
drafting becomes a *selection mode* on that same list (checkboxes appear, bottom bar turns into
"Create N posts") rather than a separate screen with its own copy of the list. The
`campaign_detail/{campaignId}` route then has no reason to exist — remove it with the `Info`
badge, folding the contacts count into the page. If the composer stays a screen, at minimum
remove the composer → detail link so the graph is a tree.

## 2. The top bar changes shape as you swipe

`CampaignTabsScreen` actions: reminders (bundled campaign only), composer (`postCount > 0`
only), join, refresh, search — up to five, three conditional **on the selected tab**. Swiping
from the bundled campaign to another removes two icons and slides the rest right. M3 budgets
three actions plus overflow, and icons that move between sibling pages undermine trust in the
bar.

**Candidate:** search plus one overflow (`⋮`). Join, Refresh and Reminders move into the
overflow, where appearing and disappearing costs nothing visually. Drop the Refresh icon for
`PullToRefreshBox` — the `LinearProgressIndicator` already carries the state.

## 3. The FAB is the rarest action on the screen

Creating a campaign means pasting JSON from a web builder: an author/admin path done roughly
once. It owns the most prominent slot, floats over the country list, and costs the pager page a
72dp `bottomContentPadding` hack. The actual per-campaign primary action (draft posts) is a
24dp icon in a crowded bar.

**Candidate:** the FAB becomes an extended FAB for the shown campaign (`Icon` + "Create posts");
create and join move to the overflow and the empty state. Relatedly,
`campaign_list_empty_body` ("Campaigns you own or have been invited to appear here.") is a dead
end — it should carry the two buttons that resolve it (join with a code / create from JSON).

## 4. Search and filter have different scopes, and none of it survives rotation

`countryQuery` is hoisted into the tab host and shared across every campaign; `filter` and
`sort` are `remember`ed inside `Body`, so they are per-page. Swiping to another campaign keeps
the query but resets the filter. One scope should win.

Bigger: `rememberSaveable` appears **zero** times across all seven files in the campaign
package. Rotation or process death drops `countryQuery`, `searchExpanded`, and in the composer
`selected`, `expanded` and `variant`. Losing a twelve-country selection to a rotation is a bug,
not a nit.

**Candidate:** `rememberSaveable` for query/expanded/filter/sort/variant; lift the composer's
`selected` set into the ViewModel.

## 5. Two pinned chip rows above the list

Top bar (64dp) + tab row (48dp) + filter chips (~44dp) + sort chips (~44dp), each chip row with
its own hidden horizontal scroll, before a single country is visible — and in the composer a
variant row can make it three. The same complaint as the 252dp search header, in slower motion.
Also inconsistent: in `Body` the chips are `item {}`s that scroll away; in the composer they are
pinned in a `Column` above the `LazyColumn`.

**Candidate:** one chip row. Filter chips stay; sort becomes a single trailing-icon chip
("Registry ▾") opening a menu, or moves into the top-bar overflow. Scroll with the list in both
screens.

## 6. The manage row clips on a Pixel 7a

```kotlin
Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton { Text("Replace items…") }
    OutlinedButton { Text("Generate invite") }
    OutlinedButton { Text("Delete campaign") }   // owner only
}
```

Three outlined buttons with those labels need ~380dp+; a Pixel 7a leaves the card about 330dp.
No scroll, no wrap — the owner's Delete button sits partly off-screen. Beyond the clipping, an
irreversible Delete 8dp from "Generate invite" at the *top* of the page is the wrong adjacency.

**Candidate:** management moves into the overflow menu or its own "Manage campaign" sheet rather
than a card every owner sees above the content on every visit. Delete goes at the bottom of that
sheet, visually separated.

## 7. The page no longer says what a campaign is for

With the locate button and both lane cards commented out (`f65eeda`), the page is: description →
manage buttons → two chip rows → 42 country rows. The "publish / reach out" framing is gone and
nothing replaced it.

**Candidate:** if the lane cards were too heavy — two cards of prose for one button — replace
them with one dense stat line that doubles as the filter affordance:
`42 countries · 18 with posts · 7 parliament actions`, each segment tapping through to the
matching filter. Same information, one row.

## 8. Country rows: accessibility and mystery meat

- `"${country.flag} ${country.countryName}"` makes TalkBack announce the flag emoji before every
  country name. Split the flag into its own `Text` with `Modifier.clearAndSetSemantics {}`.
- No `semantics(mergeDescendants = true)` on the row, so name, subtitle, contact chip and the
  `OpenInNew` icon are four traversal stops per country — 160+ on a 42-country list.
- `clickable` without `Role.Button` / `onClick(label = …)`; the only cue that a row opens an
  external page is a small trailing icon.
- `onSurface` vs `onSurfaceVariant` on the name encodes `hasPosts`, while clickability is
  encoded by the icon — two meanings on channels the user cannot separate. Move the `hasPosts`
  signal into the subtitle (which already states it) and let colour mean "tappable".

## 9. Smaller things

- **The search X both clears and closes** (`onClose = { searchExpanded = false; countryQuery = "" }`).
  Convention: X clears the text, a second press or back closes. There is currently no way to
  dismiss the keyboard while keeping the filter.
- **Blank first paint per tab.** `campaigns.isEmpty() -> Box(Modifier.fillMaxSize())`, and each
  pager page loads in its own `init`, so an unvisited tab shows an empty screen with a hairline
  progress bar. A three-row skeleton would read as loading rather than empty.
- **No bulk selection in the composer** — 42 countries, no "select all shown" / "clear", though
  that is exactly what is wanted after filtering to `WITH_POSTS`.
- **Creating drafts ejects you to Home** and pops the campaign stack. A snackbar with a "View
  drafts" action, staying on the campaign, respects someone working through several countries.

---

## 10. Answering an X post without leaving it

**This is the one that actually hurt, and it is now built.** The others are about the campaign
screens; this one is about why the user was in those screens at all.

The real workflow was: browse X → find a post about Abu Safiya → open this app → Campaigns tab →
search the country → expand it → copy the text → back to X → find the post again → reply → paste.
Nine steps, an app switch each way, and the post had to be re-found by hand.

Every piece needed to collapse that already existed:

| Piece | Where |
|---|---|
| App is a share target for `text/plain` | `app/src/main/AndroidManifest.xml` |
| Native reply / quote URL builders | `TwitterIntent.Reply`, `TwitterIntent.QuoteTweet` |
| Tweet id out of a status URL | `String.extractTweetId()` |
| Reply-or-fall-back decision | `AppActions.kt`, `ContentLinkAction.CreateComment`/`CreateQuote` |
| Campaign text into the share dialog | `ShareEditDialog`'s "Use campaign text…" |

Three things kept the existing path from being used:

1. **The share dialog is off by default** — `editSharedLinkBeforeSave` defaults to `false`
   (`SettingsModels.kt`), so sharing a post into the app silently saved a link and the campaign
   picker was never seen. Still the default; it is a user setting, and flipping it changes
   behaviour for every other link type too.
2. **The picker dropped the country.** It flattened every post of every country of every campaign
   into one list labelled `"<campaign> — EN en-1"` — several hundred indistinguishable rows for
   abu-safiya, with no search. The country is the only thing that distinguishes these posts, since
   each is addressed to that country's representatives.
3. **Even used correctly it was a round trip** — save now, compose the reply later from the Links
   screen, by which point you have left the post behind.

### What was built

- **`TwitterIntent.commentOn(link, text)` / `TwitterIntent.quote(link, text)`** — one place that
  decides native-reply-vs-plain-tweet, instead of the same two-part condition
  (`id != input && id.all { isDigit() }`) restated per call site. `AppActions` now calls these.
- **`String.tweetIdOrNull()`** — the honest form of `extractTweetId()`, which answers "not a tweet"
  by handing back its input. `extractTweetId()` is kept, implemented on top of it.
- **Both hosts, and the handle-less form.** `TWEET_ID_PATTERN` matched `x.com` only, so a
  `twitter.com/…/status/…` link silently degraded to a plain tweet. Now
  `(?:x|twitter)\.com/[^/\s]+/status/(\d+)`, which also covers `/i/status/<id>`.
- **"Reply on X" / "Quote on X" in the share dialog** — saves as before, then opens X with the
  campaign text already composed against that post. Shown only when the shared link really is a
  post, so the labels cannot lie; a non-tweet link gets Save, as before.
- **`CampaignPostPickerBody`** (`commonMain`, so a future iOS share extension reuses it) — two
  levels, countries then posts, with the flag and name on screen and the Campaigns tab's own
  accent-insensitive search (`matchesFoldedSearch`, factored out of `applySearch`). A country
  whose posts are all one language picks through in a single tap, so the second level never
  appears in the common case.

- **The remembered country.** `CampaignCountryHistoryRepository` (own DataStore, per campaign,
  following the `CampaignHiddenPostsRepository` precedent) stores which country text was last taken
  from. The picker sorts it first and labels it "Last used"; it is never auto-picked, and it is
  recorded only when the share is actually completed — not when the country is tapped — so "last
  used" means used. Editing the comment by hand clears it, since the text is then no longer that
  country's post.

The flow is now: share → tap the country on top → Quote → post.

### Still to verify, with logging

Confirmed by hand on a Pixel 7a on 2026-12-25: sharing an X post in, picking the country and
tapping Quote/Reply works. **Not yet verified under logging**, which is worth doing once, because
a hand check cannot tell a correct URL that X honoured from a *wrong* URL that X quietly recovered
from — both look like "the composer opened". What to capture:

    adb logcat -c && adb logcat -s ShareReceiver:* ActivityTaskManager:I

and check, for one reply and one quote:

- the `EXTRA_TEXT` that arrived (`ShareReceiver` already logs every extra), against what X's share
  sheet claims to send;
- the intent URL handed to `urlOpener`, specifically that `in_reply_to` carries the id and not the
  whole URL — **this is not currently logged**, so add a one-line `Log.d` in `insertAndFinish`
  before verifying, or the capture proves nothing;
- which activity X resolved it to (`ActivityTaskManager`), to confirm the X app took it and not a
  browser tab — the browser path can round-trip the user through a web login and is the most
  likely way this silently degrades.

Worth re-running against a `twitter.com/…` link too, since that host was broken until this change
and nothing on the device exercises it by default.

Still open, deliberately: finding 1 of this document would let the Campaigns tab reuse this picker
instead of keeping its own country list. And the share dialog could pre-fill the remembered
country's text outright, collapsing the flow to share → Quote — not done, because it would pre-fill
campaign text for every shared link, so it needs gating on the link being a post and a decision
about whether that is wanted at all.

---

## Suggested order

Biggest single win is **1 + 3 together**: one campaign surface with selection mode, extended FAB
as the primary action, create/join demoted to overflow. That removes a screen, a route, a cycle
in the nav graph and the padding hack, and makes the bar legible enough that 2 largely follows.

Cheap and independent of that: 4 (`rememberSaveable`), 6 (clipping), 5 (chip-row collapse),
8 (TalkBack).
