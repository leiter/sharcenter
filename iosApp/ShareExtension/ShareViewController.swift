import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// The ShareCenter Share Extension.
///
/// It runs in a separate process from the app and does NOT link the shared Kotlin `Shared`
/// framework — that keeps it inside the extension's tight (~120 MB) memory budget and out of a
/// second SQLDelight/Ktor/Koin process. Its job is the part only it can do, because only its own
/// view is visible over the app the user shared from:
///
/// - **"Edit links before saving" off** (the default): write the link to the App Group inbox, show
///   "Saved to ShareCenter" for a moment, close.
/// - **On**: show the edit form (`ShareEditForm`) — link, keywords, comment or campaign text, where
///   the comment goes — then write it all as one inbox entry, confirm, close.
///
/// The app drains the inbox when it next becomes active and does the real save through the same
/// pipeline as Android (`drainShareInbox()` → `ShareCompleter`), opening X if the form asked. The setting, theme, texts and
/// campaign data come from the snapshot the app keeps in the App Group (`ShareModels.swift`).
///
/// `@objc(ShareViewController)` is load-bearing: Info.plist's `NSExtensionPrincipalClass` names the
/// class `ShareViewController`, but Swift registers it under its module-qualified runtime name
/// (`ShareExtension.ShareViewController`). Without the explicit Objective-C name iOS cannot find the
/// class, the extension never starts, and the share sheet dims and hangs (TestFlight builds 2–5).
@objc(ShareViewController)
class ShareViewController: UIViewController {

    /// How long the confirmation stays up — long enough to read, short enough not to be in the way.
    private let confirmationSeconds = 1.0
    /// Longer when the message asks the user to do something next.
    private let handOffSeconds = 2.5

    private let flow = ShareFlow()
    private let snapshot = Snapshot.load()

    // Presented as the system's normal sheet, deliberately. `.overFullScreen` was tried for the
    // quick save: iOS then left the source app's own share sheet visible underneath as an empty
    // white card. The sheet covers it cleanly, and the confirmation is laid out to fill it.

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        switch snapshot.theme {
        case "light": overrideUserInterfaceStyle = .light
        case "dark": overrideUserInterfaceStyle = .dark
        default: break
        }

        let root = ShareRootView(
            flow: flow,
            snapshot: snapshot,
            onSave: { [weak self] entry in self?.save(entry) },
            onCancel: { [weak self] in self?.complete() }
        )
        let host = UIHostingController(rootView: root)
        host.view.backgroundColor = .clear
        addChild(host)
        host.view.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(host.view)
        NSLayoutConstraint.activate([
            host.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            host.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            host.view.topAnchor.constraint(equalTo: view.topAnchor),
            host.view.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
        host.didMove(toParent: self)

        loadSharedText { [weak self] text in
            guard let self else { return }
            guard let text, !text.isEmpty else { return self.complete() }
            if self.snapshot.editBeforeSave {
                self.flow.phase = .form(url: text)
            } else {
                self.save(InboxEntry(url: text))
            }
        }
    }

    /// Prefers a real URL attachment; falls back to plain text (which may itself be a URL — the
    /// app's GenericSharedLinkHandler saves any string as a link, matching Android). Calls back on
    /// the main thread, with nil when there is nothing usable.
    private func loadSharedText(_ done: @escaping (String?) -> Void) {
        let deliver: (String?) -> Void = { text in DispatchQueue.main.async { done(text) } }
        guard let providers = (extensionContext?.inputItems.first as? NSExtensionItem)?.attachments else {
            return deliver(nil)
        }
        let urlType = UTType.url.identifier
        let textType = UTType.plainText.identifier

        if let provider = providers.first(where: { $0.hasItemConformingToTypeIdentifier(urlType) }) {
            provider.loadItem(forTypeIdentifier: urlType, options: nil) { item, _ in
                deliver((item as? URL)?.absoluteString)
            }
        } else if let provider = providers.first(where: { $0.hasItemConformingToTypeIdentifier(textType) }) {
            provider.loadItem(forTypeIdentifier: textType, options: nil) { item, _ in
                deliver((item as? String)?.trimmingCharacters(in: .whitespacesAndNewlines))
            }
        } else {
            deliver(nil)
        }
    }

    /// Hands the entry to the app's inbox, confirms, then closes. If the App Group is unavailable
    /// the share is dropped rather than crashing the sheet — and no confirmation is shown for it.
    private func save(_ entry: InboxEntry) {
        guard entry.write() else { return complete() }
        flow.phase = .saved(message: snapshot.labels.confirmation(for: entry.finish))
        complete(after: entry.finish == .saveOnly ? confirmationSeconds : handOffSeconds)
    }

    private func complete(after seconds: Double = 0) {
        // Captured strongly: if the controller were gone by now, a weak hop would never complete
        // the request and the sheet would hang.
        let context = extensionContext
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds) {
            context?.completeRequest(returningItems: [], completionHandler: nil)
        }
    }
}
