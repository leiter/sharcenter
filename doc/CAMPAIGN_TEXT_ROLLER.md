# Campaign text roller — technical design

> Status: **draft 2027-01-02, nothing built.** ✅ = decided by the developer, the rest is proposal.
> How texts are written: [`../campaign-roller/CONCEPT.md`](../campaign-roller/CONCEPT.md). Overview
> for the Claude runs: [`../campaign-roller/CLAUDE.md`](../campaign-roller/CLAUDE.md).

## Decisions

- ✅ Runs on the developer's **Ubuntu laptop**; checks every **3 to 5 days**.
- ✅ Starts with **Abu Safiya**, in **all its countries and languages** (82 countries, 45 languages,
  260 posts when last fetched). More languages possible later.
- ✅ **Mostly small changes** — wording and focus. Research and anniversaries now and then.
- ✅ The timer does preparation and basic checks only. A **desktop notification** reports that a round
  is due, and the holder decides whether it starts. Whether to ask is a **setting**.
- ✅ A **second script checks** the result.
- ✅ **Approval and publishing are always done by a person**, whatever the setting says.
- ✅ **Opt-in per campaign**, by its holder. The developer is the holder of Abu Safiya.
- ✅ German and English are read by the developer; other languages get random checks by machine
  translation.

## Settings, per campaign

| Setting | Default |
|---|---|
| `enabled` (the opt-in) | off |
| `start`: `ask` or `auto` | `ask` |
| `interval_days` | 4 |
| `research`: every n-th round | 4 |
| spending limit per round and per month | to be set after the first rounds |

## Parts

1. **Timer and check script**, no AI. Is a round due, or a date from `facts.md` near? Fetches
   `current.json`. A systemd user timer with `Persistent=true` rather than plain cron, which skips a
   run when the laptop is off or asleep; a user service can also show the desktop notification.
2. **Claude runs**, headless, one per step: draft, critical review, translate. One at a time, with a
   time limit.
3. **Validation script**, no AI: length as X counts it, link present and reachable, sources present
   and open, names/numbers/dates the same in every language, not too similar to existing texts.
   What fails is left out, and that country keeps its old text. For translations, a separate run
   translates back, and three are shown to the holder as the random check.
4. **Approval**: at first a file the holder edits; later a screen in the app.
5. **Publish script**, started by the holder: backup, merge, send, fetch again and compare.

## Safety

- The Claude runs read web pages, which can contain instructions. They may search, read, and write
  to their drafts folder — no shell, no identity, no server access.
- `POST /api/campaigns/{id}/items` **replaces all items** (`CAMPAIGN_SCHEMA_SPEC.md` §8, step 3).
  The publish script must send the full merged list, or it deletes every other text.
- Old app versions keep working: fields are only added, ids of unchanged texts stay the same.
- Nothing is posted to X automatically.

## Campaign ownership — to decide on the Linux machine

The holder publishes with a signed request, so the campaign must belong to an identity the developer
holds there. To find out before choosing:

- Who owns `abu-safiya` in the live store? The spec says "an operator-held identity";
  `scripts/import_abu_safiya.py --owner <user_id>` sets it at import.
- Options: move it to the developer's app identity (probably a migration script); keep the operator
  identity as owner and make the developer an `editor`, who may also change items; or sign on the
  laptop with the operator identity.
- **An identity that owns a featured campaign cannot be deleted** (`409 featured_campaign`,
  `IDENTITY_SPEC.md`). Moving the campaign to a personal identity has that side effect, and losing
  that key means losing the campaign. This speaks for the `editor` option.
- Back up the store before any migration.

## Order

1. On the Linux machine: settle ownership, find the sources, complete `facts.md`.
2. One full round by hand, all languages, starting with the stale texts listed in `facts.md`.
3. Scripts for check, validation and publishing; then the timer and notification.
4. Opt-in, drafts and approval in server and app, for other campaign holders.

## Open

- When other holders join: who pays for their runs, and is a laptop still the right place?
- How many texts per country stay active, and when are old ones retired?
