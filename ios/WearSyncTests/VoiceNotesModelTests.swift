import SwiftUI
import Testing
import WearSyncCore
@testable import WearSync

/// `note.m4a` is a second of a plain tone, in the format of the watch.
@Suite struct VoiceNotesModelTests {
    @MainActor @Test func aNoteArrivesAndPlays() async throws {
        let place = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: place) }
        let audio = try Data(contentsOf: #require(Bundle(for: Marker.self).url(forResource: "note", withExtension: "m4a")))
        var sent: [MessageType] = []
        let model = VoiceNotesModel(folder: place, log: DiagnosticsLog()) { type, _ in sent.append(type) }

        let id = Data([0, 0, 1, 0x9B, 0, 0, 0, 0])
        func number(_ value: Int) -> Data { withUnsafeBytes(of: UInt32(value).bigEndian) { Data($0) } }
        try model.offered(id + number(1000) + number(audio.count))
        try model.received(id + number(0) + audio.prefix(1000))
        #expect(model.notes.isEmpty)
        try model.received(id + number(1000) + audio.dropFirst(1000))
        #expect(sent == [.voiceNoteRequest, .voiceNoteRequest, .voiceNoteSaved])

        let note = try #require(model.notes.first)
        model.play(note)
        #expect(model.playing == note.id)
        for _ in 0..<100 where model.playing != nil { try await Task.sleep(for: .milliseconds(100)) }
        #expect(model.playing == nil, "it does not end")
        model.delete(note)
        #expect(model.notes.isEmpty)
    }

    /// The list as the user sees it, among the pictures of the screens.
    @MainActor @Test func notesAreListed() async throws {
        let model = AppModel()
        let audio = try Data(contentsOf: #require(Bundle(for: Marker.self).url(forResource: "note", withExtension: "m4a")))
        func number(_ value: Int) -> Data { withUnsafeBytes(of: UInt32(value).bigEndian) { Data($0) } }
        for id in [Data([0, 0, 1, 0x9B, 0, 0, 0, 0]), Data([0, 0, 1, 0x9B, 2, 0, 0, 0])] {
            try model.voiceNotes.offered(id + number(83_000) + number(audio.count))
            try model.voiceNotes.received(id + number(0) + audio)
        }
        defer { model.voiceNotes.notes.forEach(model.voiceNotes.delete) }
        #expect(model.voiceNotes.notes.count == 2)
        try VoiceNoteFolder(.applicationSupportDirectory.appending(path: "VoiceNotes")).keep("Acheter du pain et rappeler Camille avant midi.", for: model.voiceNotes.notes[0])
        model.voiceNotes.refresh()

        let scene = try #require(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        window.overrideUserInterfaceStyle = .dark
        window.rootViewController = UIHostingController(rootView: NavigationStack { VoiceNotesView() }.environment(model))
        window.makeKeyAndVisible()
        try await Task.sleep(for: .seconds(2))
        let picture = UIGraphicsImageRenderer(bounds: window.bounds).pngData { _ in window.drawHierarchy(in: window.bounds, afterScreenUpdates: true) }
        window.isHidden = true
        Attachment.record([UInt8](picture), named: "25-voice-notes.png")
    }

    private final class Marker {}
}
