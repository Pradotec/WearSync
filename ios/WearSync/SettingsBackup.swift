import SwiftUI
import UniformTypeIdentifiers
import WearSyncCore

/// What the user typed or chose, for another iPhone or after deleting the app. Nothing that opens an account is in it:
/// no login code, key or password, and nothing of the pairing.
struct SettingsBackup: Codable, Equatable {
    var version = 1
    var notifications: NotificationSettings
    var quickReplies: [String]
    var cards: [PassCard]
    var routes: [Route]
    var homeItems: [String]
}

struct SettingsBackupFile: FileDocument {
    static let readableContentTypes = [UTType.json]
    let backup: SettingsBackup

    init(_ backup: SettingsBackup) { self.backup = backup }

    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        backup = try JSONDecoder().decode(SettingsBackup.self, from: data)
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: try JSONEncoder().encode(backup)) }

    /// Nil when it is not one of ours.
    static func read(_ file: URL) -> SettingsBackup? {
        let isOurs = file.startAccessingSecurityScopedResource()
        defer { if isOurs { file.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: file) else { return nil }
        return try? JSONDecoder().decode(SettingsBackup.self, from: data)
    }
}

extension AppModel {
    var backup: SettingsBackup { SettingsBackup(notifications: settings, quickReplies: quickReplies, cards: cards, routes: routes, homeItems: home.chosen) }

    /// Replaces what the backup holds, on the watch as well.
    func restore(_ backup: SettingsBackup) {
        settings = backup.notifications
        quickReplies = backup.quickReplies
        cards = backup.cards
        routes = Array(backup.routes.prefix(Routes.maxCount))
        home.chosen = backup.homeItems
    }
}

struct BackupSection: View {
    @Environment(AppModel.self) private var model
    @State private var isSaving = false
    @State private var isChoosing = false
    @State private var found: SettingsBackup?
    @State private var isUnreadable = false
    @State private var isRestored = false

    var body: some View {
        Section {
            Button("Save my settings") { isSaving = true }
                .fileExporter(isPresented: $isSaving, document: SettingsBackupFile(model.backup), contentType: .json, defaultFilename: "WearSync") { _ in }
            Button("Restore my settings") { isChoosing = true }
                .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.json]) { result in
                    guard case .success(let file) = result else { return }
                    isRestored = false
                    found = SettingsBackupFile.read(file)
                    isUnreadable = found == nil
                }
            // In the page itself: iOS may drop a window that opens while its list of files closes.
            if let found {
                Text("Replace the present settings?")
                Button("Replace", role: .destructive) {
                    model.restore(found)
                    self.found = nil
                    isRestored = true
                }
                Button("Cancel") { self.found = nil }
            }
            if isRestored { Label("Settings restored", systemImage: "checkmark.circle.fill").foregroundStyle(.green) }
            if isUnreadable { Text("This file is not a WearSync backup.").foregroundStyle(.orange) }
        } header: {
            Text("Backup")
        } footer: {
            Text("Notifications, short answers, cards, routes and the devices of the home. Never login codes, keys or passwords. Keep the file private: it holds the codes of your cards.")
        }
    }
}
