import SwiftUI
import UIKit

/// What the extension is showing. Driven by `ShareViewController`.
final class ShareFlow: ObservableObject {
    enum Phase {
        case loading
        case form(url: String)
        case saved(message: String)
    }

    @Published var phase: Phase = .loading
}

struct ShareRootView: View {
    @ObservedObject var flow: ShareFlow
    let snapshot: Snapshot
    let onSave: (InboxEntry) -> Void
    let onCancel: () -> Void

    var body: some View {
        switch flow.phase {
        case .loading:
            Color.clear
        case .form(let url):
            ShareEditForm(snapshot: snapshot, initialUrl: url, onSave: onSave, onCancel: onCancel)
        case .saved(let message):
            SavedConfirmation(text: message)
        }
    }
}

/// The confirmation shown over the app the user shared from — iOS's counterpart of Android's
/// Toast, which this extension's own sheet is the only way to draw. Shown briefly, then the
/// extension closes (see `ShareViewController.save`). Laid out for the sheet it sits in: the app's
/// icon and the message, centred, the way share extensions that need no input usually confirm.
struct SavedConfirmation: View {
    let text: String

    var body: some View {
        VStack(spacing: 16) {
            // The app's own icon, so it is clear which app took the link — what the app name in
            // a Toast does on Android. A copy lives in this target's asset catalog (an extension
            // cannot read the app's AppIcon); re-derive it from
            // iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png if the icon changes.
            Image("AppIconImage")
                .resizable()
                .frame(width: 72, height: 72)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .shadow(color: .black.opacity(0.15), radius: 6, y: 2)
                .accessibilityHidden(true)
            Text(text)
                .font(.title3.weight(.semibold))
                .multilineTextAlignment(.center)
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(uiColor: .systemBackground))
        .accessibilityElement(children: .combine)
    }
}

/// A campaign post chosen in the picker. Its country is reported to the app only while the comment
/// still holds this exact text — once edited by hand it is no longer that country's post (the same
/// rule as Android's dialog).
struct CampaignPick {
    let campaignId: String
    let countryCode: String
    let text: String
}

/// The edit form — Android's `ShareEditDialog` as a native form: link, keywords, comment (typed
/// or taken from a campaign), and where the comment goes. "Reply on X" / "Quote on X" save like the
/// Save button and record the choice; an extension may not open another app, so ShareCenter opens X
/// the next time it becomes active. "Copy text" is the way to post without that detour.
struct ShareEditForm: View {
    let snapshot: Snapshot
    let onSave: (InboxEntry) -> Void
    let onCancel: () -> Void

    @State private var url: String
    @State private var keywords = ""
    @State private var comment = ""
    @State private var saveAsPost = true
    @State private var saveToLink = true
    @State private var pick: CampaignPick?
    @State private var showPicker = false
    @State private var copied = false

    init(snapshot: Snapshot, initialUrl: String, onSave: @escaping (InboxEntry) -> Void, onCancel: @escaping () -> Void) {
        self.snapshot = snapshot
        self.onSave = onSave
        self.onCancel = onCancel
        _url = State(initialValue: initialUrl)
    }

    private var labels: Labels { snapshot.labels }
    private var trimmedComment: String { comment.trimmingCharacters(in: .whitespacesAndNewlines) }

    /// As on Android: offered only for an actual post, enabled only once there is something to say.
    private func postButton(_ title: String, _ finish: InboxEntry.Finish) -> some View {
        Button(title) { save(finish) }.disabled(trimmedComment.isEmpty)
    }

    var body: some View {
        NavigationView {
            Form {
                Section(header: Text(labels.link)) {
                    TextField(labels.link, text: $url)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .disableAutocorrection(true)
                }
                Section(header: Text(labels.keywords)) {
                    TextField(labels.keywords, text: $keywords)
                        .textInputAutocapitalization(.never)
                }
                Section(header: Text(labels.comment)) {
                    TextEditor(text: $comment)
                        .frame(minHeight: 110)
                    Button(labels.pickCampaignText) { showPicker = true }
                }
                if !trimmedComment.isEmpty {
                    Section {
                        Toggle(labels.saveAsPost, isOn: $saveAsPost)
                        Toggle(labels.saveToLink, isOn: $saveToLink)
                        Button {
                            UIPasteboard.general.string = trimmedComment
                            copied = true
                        } label: {
                            Label(labels.copyText, systemImage: copied ? "checkmark" : "doc.on.doc")
                        }
                    }
                }
                if isPostLink(url) {
                    Section {
                        postButton(labels.replyOnX, .commentOnX)
                        postButton(labels.quoteOnX, .quoteOnX)
                    }
                }
            }
            .navigationTitle(labels.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(labels.cancel, action: onCancel)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(labels.save) { save(.saveOnly) }
                        .disabled(url.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .onChange(of: comment) { _ in copied = false }
            .sheet(isPresented: $showPicker) {
                CampaignPicker(snapshot: snapshot, onPick: { chosen in
                    comment = chosen.text
                    pick = chosen
                    showPicker = false
                }, onCancel: { showPicker = false })
            }
        }
        .navigationViewStyle(.stack)
    }

    private func save(_ finish: InboxEntry.Finish) {
        let text = trimmedComment
        let picked = pick.flatMap { $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == text ? $0 : nil }
        onSave(InboxEntry(
            url: url.trimmingCharacters(in: .whitespacesAndNewlines),
            keywords: keywords.split(separator: ",")
                .map { $0.trimmingCharacters(in: .whitespaces) }
                .filter { !$0.isEmpty },
            comment: text.isEmpty ? nil : text,
            saveAsPost: saveAsPost,
            saveToLink: saveToLink,
            campaignId: text.isEmpty ? nil : picked?.campaignId,
            countryCode: text.isEmpty ? nil : picked?.countryCode,
            finish: finish
        ))
    }
}

/// Android's `CampaignPostPickerBody`: countries (in the app's usage order), searchable, then that
/// country's posts. A country with a single post picks straight through — the common case.
struct CampaignPicker: View {
    let snapshot: Snapshot
    let onPick: (CampaignPick) -> Void
    let onCancel: () -> Void

    @State private var query = ""

    private var labels: Labels { snapshot.labels }

    var body: some View {
        NavigationView {
            content
                .navigationTitle(labels.pickerTitle)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(labels.cancel, action: onCancel)
                    }
                }
        }
        .navigationViewStyle(.stack)
    }

    @ViewBuilder
    private var content: some View {
        let countries = snapshot.orderedCountries
        if countries.isEmpty {
            Text(labels.pickerEmpty)
                .foregroundColor(.secondary)
                .padding()
        } else {
            let matches = filterCountries(countries, query: query)
            List {
                if matches.isEmpty {
                    Text(labels.searchEmpty.replacingOccurrences(of: "%1$s", with: query))
                        .foregroundColor(.secondary)
                }
                ForEach(matches) { country in
                    if country.posts.count == 1, let only = country.posts.first {
                        Button { onPick(pick(country, only)) } label: { CountryRow(country: country) }
                            .foregroundColor(.primary)
                    } else {
                        NavigationLink(destination: PostList(country: country, onPick: { onPick(pick(country, $0)) })) {
                            CountryRow(country: country)
                        }
                    }
                }
            }
            .listStyle(.plain)
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: labels.searchHint)
        }
    }

    private func pick(_ country: Country, _ post: Post) -> CampaignPick {
        CampaignPick(campaignId: country.campaignId, countryCode: country.countryCode, text: post.text)
    }
}

private struct CountryRow: View {
    let country: Country

    var body: some View {
        HStack(spacing: 8) {
            // Hidden from VoiceOver: it would read the flag's emoji name before every country.
            Text(country.flag).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(country.countryName).font(.body.weight(.medium))
                Text(country.subtitle)
                    .font(.caption)
                    .foregroundColor(country.used ? .accentColor : .secondary)
            }
            Spacer()
            Text(country.postsLabel)
                .font(.caption)
                .foregroundColor(.secondary)
        }
        .padding(.vertical, 4)
    }
}

private struct PostList: View {
    let country: Country
    let onPick: (Post) -> Void

    var body: some View {
        // By position: a variant id like "EN-1" can repeat across languages.
        List(country.posts.indices, id: \.self) { index in
            let post = country.posts[index]
            Button { onPick(post) } label: {
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(post.language.uppercased()) · \(post.id)")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.accentColor)
                    Text(post.text)
                        .font(.footnote)
                        .lineLimit(3)
                        .foregroundColor(.primary)
                }
                .padding(.vertical, 4)
            }
        }
        .listStyle(.plain)
        .navigationTitle("\(country.flag) \(country.countryName)")
        .navigationBarTitleDisplayMode(.inline)
    }
}
