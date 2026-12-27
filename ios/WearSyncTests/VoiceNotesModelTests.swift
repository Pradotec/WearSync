import Foundation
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

    private final class Marker {}
}
