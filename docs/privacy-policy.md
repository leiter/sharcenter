# Privacy Policy for ShareCenter

**Last Updated: December 28, 2026**

## Overview

ShareCenter ("the App") is a personal social-content manager: you share links into it,
it builds a curated library, and you compose posts from what you saved. It also lets you
take part in action campaigns. The App is developed by **Silent Force** and is available
for iOS, iPadOS and Android. This policy explains what the App stores, what it sends, and
to whom.

## Data Collection

**Your library, your drafts and your settings never leave your device.**

There is no ShareCenter account, no analytics, no advertising and no tracking. The only
server we operate is the campaign server at `cutthecrap.link`, and it is used only for the
Campaigns feature described below.

## Information Stored Locally

The App stores the following information **locally on your device only**:

- **Links library**: the links you share into the App, together with the titles, authors, descriptions and thumbnails it fetched for them
- **Handles, hashtags and keywords**: the tags you attach to links, and the accounts saved when you share a profile
- **Post drafts**: the posts you compose, including their order
- **App preferences**: theme, accent color, display formats, default filters and sort orders
- **Backups and exports**: files the App writes, either at your request or as an automatic daily backup on your device
- **Campaign identity key**: if you create a campaign identity, its private key is kept in the device's secure storage (the Keychain on iOS and iPadOS) and is never sent anywhere
- **Identity file**: if you export your campaign identity, the App writes a file protected by a password you choose. The file stays wherever you save it; it is never sent to us
- **Optional X session cookies (Android)**: if you choose to sign in to X inside the App, the resulting session cookies are stored on your device by the system WebView

This data is not accessible to us or to any third party.

## Campaigns and the Campaign Server

The Campaigns tab loads action campaigns from our server at `cutthecrap.link`.

**Viewing campaigns** requires nothing from you. The App downloads the campaign content;
the request carries no personal data.

**Campaign identity (optional).** To create, join or manage campaigns, you need a campaign
identity. The App asks before creating one the first time you create or join a campaign,
and you can also create it in Settings. It is a cryptographic key pair, not an account: no
email address, phone number or password is involved. When you register it, the server
stores:

- a random user ID that the server generates,
- the public key of each device you link,
- an optional display name and device label, if you enter them,
- the dates the identity and its devices were created, last seen or revoked.

Requests made with an identity are signed with its key, so the server can tell which
identity made them.

**Campaigns you create or join.** If you create a campaign, the server stores the campaign
content you submit and records you as its owner. If you join one with an invite code, the
server records your membership. Campaign content is visible to the people you invite.

**Your IP address.** Like any web server, the campaign server receives your IP address with
each request. It is used to limit abuse (rate limiting). It is not linked to your identity.

**Deleting your data.** "Delete identity" in Settings (Settings › Identity) deletes your
identity from the server: your user ID, display name, every linked device and the campaigns
you own. Campaigns you joined stay for their other members. The key is then removed from
your device as well. "Reset identity" only removes the key from this device and leaves the
server untouched. If you can no longer use the App, write to the address under *Contact Us*
and we will delete your data for you.

## Other Network Requests

The App also contacts **third-party servers directly from your device**:

| When | Where the request goes | What is sent |
|------|------------------------|--------------|
| You share a link into the App | The public endpoint of the platform the link belongs to (e.g. YouTube, X, Bluesky, Mastodon, TikTok, Reddit), and the link's own host when a short URL has to be resolved | The shared URL |
| A saved link shows a thumbnail | The image host referenced by that link | A plain image request |
| You open the ECI statistics | The European Citizens' Initiative portal (`register.eci.ec.europa.eu`) | A request for public signature statistics |
| You sign in to X in the App (optional, Android) | X | Whatever you enter in X's own login page, which is displayed in a WebView |

These requests use each platform's **public** endpoints and are made only in response to
something you do. As with any network request, the receiving platform can see your IP
address and handles it under **its own privacy policy**, not ours.

## Device Permissions

| Permission | Platform | Purpose |
|------------|----------|---------|
| **Internet** | iOS, Android | To fetch titles, authors and thumbnails for the links you share, to load campaigns, and to load public ECI statistics |
| **Notifications** | Android | To show the reminders you set |
| **Read storage** | Android 9 and older | To import a library, restore a backup, and read images you share into the App |
| **Write storage** | Android 9 and older | To export your library and write backups |

On iOS, links reach the App through its Share Extension. The extension stores what you
share in a container that only ShareCenter can read.

## Publishing

When you publish a draft, the App hands it to the system share sheet, or opens the target
platform's own compose page, and you choose where it goes. The App does not post on your
behalf and does not send your draft anywhere until you choose a target.

## Third-Party Services

The App does not use any analytics, advertising, crash-reporting or tracking services, and
it contains no third-party SDKs that collect data.

## Data Sharing

We do not sell or share any data with third parties. Campaign data is used only to run the
Campaigns feature.

## Data Security

Your library stays on your device and is protected by your device's built-in security
(screen lock, encryption). Connections to the campaign server use HTTPS. The server holds no
passwords: your identity is proven by signatures that only your device can produce.

## Children's Privacy

The App does not knowingly collect any information from children. It does not require any
personal information to function.

## Changes to This Policy

We may update this Privacy Policy from time to time. Any changes will be reflected in the
"Last Updated" date above.

## Contact Us

If you have questions about this Privacy Policy, or want your server-side data deleted,
please contact us at:

**Email**: [sharecare@cutthecrap.link](mailto:sharecare@cutthecrap.link)

**Developer**: Silent Force

---

## Summary

- No account, no tracking, no analytics, no ads
- Your library and drafts stay on your device
- Links you share are enriched using the platforms' public endpoints
- Campaigns are loaded from our server; an optional, password-free campaign identity stores only what is listed above
