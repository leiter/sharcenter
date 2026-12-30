# Handover: confirm on the server that the identity deletions of 2026-12-30 took

**For:** a session on the machine with the campaign server (Flask, `run_server.py`) and access to
its data on production (`https://cutthecrap.link`). Written on the Mac, 2026-12-30, after the build 6
hand test (`doc/IDENTITY_IOS_PLAN.md`, T13). The apps can only see the server's answers
(`401 unknown_key`); whether the data is really gone has to be checked where it is stored.

## What happened (all against production, 2026-12-30, roughly 11:30–12:45 UTC)

Two devices: an iPhone (TestFlight build 6) and the desktop app on the Mac.

1. **iPhone identity** ("A"). Existed since build 4, owned the campaign **"iOS test"**
   (`{"title":"iOS test","items":[]}`). During the test it joined **"Desktop test"** as a member,
   was reset and restored by phrase (still the same user), then got the desktop as a second device.
2. **Desktop identity** ("B"). Created during the test; owned the campaign **"Desktop test"**
   (`{"title":"Desktop test","items":[]}`), to which A was invited and joined as a member.
   **B was deleted from the desktop** (Settings › Identity › Delete identity, "1 campaign") so the
   desktop could join A.
3. **Desktop linked to A** by pairing code. The desktop's device key, now no longer valid:
   `u5pPg-UFjxlVo_2n4pUnQlHwmIYxMvLqpfU5yvkQKOU` (a public key, not a secret).
4. **A was deleted from the iPhone** (same path, "1 campaign" = "iOS test"). Afterwards the desktop
   reported its key as unknown ("Not registered"), which is the expected `401 unknown_key`.
5. **Orphan ("C")** — expected to *still exist*. During the reset/restore round the app offered no
   phrase restore without an identity (fixed since, `0715068`), so a throw-away identity was created
   on the iPhone first and then replaced by A's phrase. C has no display name, one key, no
   campaigns. Its key is no longer on any device, so nothing can delete it through the API.

The User IDs are not recorded here. The developer may still have A's (it was shown on both
devices); otherwise find the records by the campaign titles, the key above and the time window.

## What to check

- [ ] **A is gone:** no user record, none of its keys, in particular not
      `u5pPg-UFjxlVo_2n4pUnQlHwmIYxMvLqpfU5yvkQKOU`.
- [ ] **"iOS test" is gone** (owned by A) — campaign record and items.
- [ ] **B is gone**, and with it **"Desktop test"** (owned by B). A's membership in it went with
      the campaign.
- [ ] **No memberships of A remain** in any other campaign (it joined none besides "Desktop test",
      but check the membership store for its user ID).
- [ ] **Invite codes** created for "Desktop test" are gone or at least dead.
- [ ] **The featured campaign** (abu-safiya) is untouched; neither A nor B owned it.
- [ ] **Probe from outside** if useful: a request signed with any key of A or B answers
      `401 unknown_key` (the desktop already showed this for the key above).
- [ ] **Orphan C:** find it (created in the window above, no display name, no campaigns, one key)
      and decide whether to remove it by hand on the server. Harmless either way; it holds nothing
      but a random user ID and a public key.

Anything left behind that should not be is a bug in the server's `DELETE /api/users/me` (DEL1):
note it in `doc/IDENTITY_IOS_PLAN.md` next to T13 and fix it there.

## When done

Tick the boxes above, add a line to T13 in `doc/IDENTITY_IOS_PLAN.md` ("server side confirmed
<date>, <commit>"), and delete this file in the same commit.
