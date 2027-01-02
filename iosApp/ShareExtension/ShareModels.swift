import Foundation

/// The two files the extension shares with the app through the App Group. Both formats are
/// defined in Kotlin, which owns them; these mirror them field for field:
///
/// - `share-extension.json`, read here: `ShareExtensionSnapshot.kt`. The app writes it whenever
///   the "edit before saving" setting, the theme or the campaign data changes, with the countries
///   already sorted and labelled — nothing is ranked or translated on this side.
/// - `inbox/<uuid>.json`, written here: `SharedDraftEntry` in `SharedDraft.kt`. The app drains
///   the inbox when it becomes active and saves each entry exactly as Android's share dialog does.
///
/// `appGroupId` MUST match `APP_GROUP_ID` in `ShareInbox.kt` and both targets' entitlements.
enum AppGroup {
    static let id = "group.cut.the.crap.sharecenter"

    static var container: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: id)
    }
}

// MARK: - Snapshot (app → extension)

struct Snapshot: Decodable {
    var editBeforeSave = false
    var theme = "system"
    var labels = Labels()
    var countries: [Country] = []
    /// Indices into `countries`, in the picker's order (most recently / most often used first).
    var order: [Int] = []

    /// The countries in display order. Falls back to file order if `order` does not fit.
    var orderedCountries: [Country] {
        let indices = order.filter { countries.indices.contains($0) }
        return indices.count == countries.count ? indices.map { countries[$0] } : countries
    }

    /// What the app last wrote, or the defaults (quick save, English texts) when it has not run
    /// yet or the file is unreadable. A share must never fail because of this file.
    static func load() -> Snapshot {
        guard
            let url = AppGroup.container?.appendingPathComponent("share-extension.json"),
            let data = try? Data(contentsOf: url),
            let snapshot = try? JSONDecoder().decode(Snapshot.self, from: data)
        else { return Snapshot() }
        return snapshot
    }
}

extension Snapshot {
    enum CodingKeys: String, CodingKey { case editBeforeSave, theme, labels, countries, order }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        editBeforeSave = try c.decodeIfPresent(Bool.self, forKey: .editBeforeSave) ?? false
        theme = try c.decodeIfPresent(String.self, forKey: .theme) ?? "system"
        labels = try c.decodeIfPresent(Labels.self, forKey: .labels) ?? Labels()
        countries = try c.decodeIfPresent([Country].self, forKey: .countries) ?? []
        order = try c.decodeIfPresent([Int].self, forKey: .order) ?? []
    }
}

/// The form's texts, from the app's strings.xml. The defaults here only cover a share made before
/// the app has ever run, when the form cannot be switched on anyway — only `saved` is shown then.
struct Labels: Decodable {
    var title = "Save link"
    var link = "Link"
    var keywords = "Keywords (comma-separated)"
    var comment = "Comment / quote (optional)"
    var pickCampaignText = "Use campaign text…"
    var saveAsPost = "Save as Post"
    var saveToLink = "Save to link"
    var copyText = "Copy text"
    var pickerTitle = "Pick a campaign post"
    var pickerEmpty = "No campaign posts available"
    var searchHint = "Find a country"
    /// Contains `%1$s` for the query.
    var searchEmpty = "No country matches “%1$s”."
    var backToCountries = "Back to countries"
    var save = "Save"
    var cancel = "Cancel"
    var saved = "Saved to ShareCenter"
    var replyOnX = "Reply on X"
    var quoteOnX = "Quote on X"
    var replyReady = "Reply ready. Open ShareCenter to continue on X."
    var quoteReady = "Quote ready. Open ShareCenter to continue on X."
}

extension Labels {
    /// Every text is optional in the file. After an update the snapshot is still the old app's
    /// until the app next runs; a text it lacks must not fail the whole snapshot, which would
    /// silently turn the form off.
    init(from decoder: Decoder) throws {
        let texts = try decoder.singleValueContainer().decode([String: String].self)
        func read(_ key: String, _ fallback: String) -> String { texts[key] ?? fallback }
        let d = Labels()
        title = read("title", d.title)
        link = read("link", d.link)
        keywords = read("keywords", d.keywords)
        comment = read("comment", d.comment)
        pickCampaignText = read("pickCampaignText", d.pickCampaignText)
        saveAsPost = read("saveAsPost", d.saveAsPost)
        saveToLink = read("saveToLink", d.saveToLink)
        copyText = read("copyText", d.copyText)
        pickerTitle = read("pickerTitle", d.pickerTitle)
        pickerEmpty = read("pickerEmpty", d.pickerEmpty)
        searchHint = read("searchHint", d.searchHint)
        searchEmpty = read("searchEmpty", d.searchEmpty)
        backToCountries = read("backToCountries", d.backToCountries)
        save = read("save", d.save)
        cancel = read("cancel", d.cancel)
        saved = read("saved", d.saved)
        replyOnX = read("replyOnX", d.replyOnX)
        quoteOnX = read("quoteOnX", d.quoteOnX)
        replyReady = read("replyReady", d.replyReady)
        quoteReady = read("quoteReady", d.quoteReady)
    }

    /// What the confirmation says for an entry that finishes this way.
    func confirmation(for finish: InboxEntry.Finish) -> String {
        switch finish {
        case .saveOnly: return saved
        case .commentOnX: return replyReady
        case .quoteOnX: return quoteReady
        }
    }
}

struct Country: Decodable, Identifiable {
    let campaignId: String
    let campaignTitle: String
    let countryCode: String
    let countryName: String
    let flag: String
    let posts: [Post]
    let subtitle: String
    let used: Bool
    let postsLabel: String
    let searchName: String
    let searchCode: String

    var id: String { campaignId + "/" + countryCode }
}

struct Post: Decodable {
    let id: String
    let language: String
    let text: String
}

// MARK: - Inbox entry (extension → app)

struct InboxEntry: Encodable {
    /// Kotlin's `ShareFinish`, by constant name. An extension cannot open X
    /// (`extensionContext.open` reports false here), so the app does it when it drains the inbox.
    enum Finish: String, Encodable {
        case saveOnly = "SaveOnly"
        case commentOnX = "CommentOnX"
        case quoteOnX = "QuoteOnX"
    }

    var url: String
    var keywords: [String] = []
    var comment: String? = nil
    var saveAsPost = false
    var saveToLink = false
    /// Set only when `comment` is a campaign post taken unchanged.
    var campaignId: String? = nil
    var countryCode: String? = nil
    var finish = Finish.saveOnly

    /// Writes one file per share (`<uuid>.json`) into `<AppGroup>/inbox/`. One file per item avoids
    /// cross-process append races and is crash-safe; `.atomic` means the app never reads half a
    /// file. Returns false when the App Group container is unavailable (entitlement missing).
    @discardableResult
    func write() -> Bool {
        guard let container = AppGroup.container else { return false }
        let inbox = container.appendingPathComponent("inbox", isDirectory: true)
        try? FileManager.default.createDirectory(at: inbox, withIntermediateDirectories: true)
        guard let data = try? JSONEncoder().encode(self) else { return false }
        let file = inbox.appendingPathComponent(UUID().uuidString + ".json")
        return (try? data.write(to: file, options: .atomic)) != nil
    }
}

/// Whether the link is a post on X — Kotlin's `tweetIdOrNull() != null`, same pattern.
func isPostLink(_ link: String) -> Bool {
    let link = link.trimmingCharacters(in: .whitespacesAndNewlines)
    return link.range(of: "^[0-9]+$", options: .regularExpression) != nil
        || link.range(of: "(x|twitter)\\.com/[^/\\s]+/status/[0-9]+",
                      options: [.regularExpression, .caseInsensitive]) != nil
}

// MARK: - Search

/// The same folding as Kotlin's `foldForSearch`, which produced `searchName` / `searchCode`:
/// lowercase, trimmed, accents dropped. `diacriticInsensitive` covers the accented letters; the
/// three that are separate letters rather than accented ones are mapped by hand, as in Kotlin.
func foldForSearch(_ text: String) -> String {
    text.trimmingCharacters(in: .whitespacesAndNewlines)
        .lowercased()
        .folding(options: .diacriticInsensitive, locale: nil)
        .replacingOccurrences(of: "ı", with: "i")
        .replacingOccurrences(of: "ø", with: "o")
        .replacingOccurrences(of: "ł", with: "l")
}

/// The countries answering `query`, best match first — Kotlin's `CountryMatch` tiers: exact code,
/// name prefix, code prefix, name contains. Within a tier the given (usage) order is kept.
func filterCountries(_ countries: [Country], query: String) -> [Country] {
    let needle = foldForSearch(query)
    if needle.isEmpty { return countries }
    func tier(_ c: Country) -> Int? {
        if c.searchCode == needle { return 0 }
        if c.searchName.hasPrefix(needle) { return 1 }
        if c.searchCode.hasPrefix(needle) { return 2 }
        if c.searchName.contains(needle) { return 3 }
        return nil
    }
    return countries.enumerated()
        .compactMap { index, country in tier(country).map { (tier: $0, index: index, country: country) } }
        .sorted { ($0.tier, $0.index) < ($1.tier, $1.index) }
        .map { $0.country }
}
