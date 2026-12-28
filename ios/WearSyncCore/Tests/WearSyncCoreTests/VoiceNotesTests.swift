import Foundation
import Testing
@testable import WearSyncCore

@Suite struct VoiceNotesTests {
    private func offer(_ id: UInt64, _ size: Int) -> Data {
        var writer = ByteWriter()
        writer.u64(id)
        writer.u32(1500)
        writer.u32(UInt32(size))
        return writer.data
    }

    private func part(_ id: UInt64, _ offset: Int, _ bytes: Data) -> Data {
        var writer = ByteWriter()
        writer.u64(id)
        writer.u32(UInt32(offset))
        writer.raw(bytes)
        return writer.data
    }

    @Test func aNoteArrivesInPartsAndResumes() throws {
        let place = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: place) }
        let audio = Data((0..<25).map { UInt8($0) })
        #expect(try VoiceNoteFolder(place).offered(offer(7000, 25)) == .next(id: 7000, offset: 0))
        #expect(try VoiceNoteFolder(place).received(part(7000, 0, audio[0..<10])) == .next(id: 7000, offset: 10))
        #expect(VoiceNoteFolder(place).notes().isEmpty)

        // The link was lost, and the app restarted.
        let folder = VoiceNoteFolder(place)
        #expect(try folder.offered(offer(7000, 25)) == .next(id: 7000, offset: 10))
        #expect(try folder.received(part(7000, 0, audio[0..<10])) == nil, "repeated")
        #expect(try folder.received(part(8000, 10, audio[10..<20])) == nil, "another note")
        #expect(try folder.received(part(7000, 10, audio)) == nil, "too long")
        #expect(try folder.received(part(7000, 10, audio[10..<25])) == .saved(id: 7000))
        let note = try #require(folder.notes().first)
        #expect(note.id == 7000 && note.durationMs == 1500)
        #expect(try Data(contentsOf: note.file) == audio)

        #expect(note.text == nil)
        try folder.keep("Acheter du pain", for: note)
        #expect(folder.notes().first?.text == "Acheter du pain" && folder.notes().count == 1)

        // The watch missed the answer.
        #expect(try folder.offered(offer(7000, 25)) == .saved(id: 7000))
        try folder.delete(note)
        #expect(try FileManager.default.contentsOfDirectory(atPath: place.path).isEmpty)
    }

    @Test func aNoteDeletedOnTheWatchLeavesNothing() throws {
        let place = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: place) }
        let folder = VoiceNoteFolder(place)
        _ = try folder.offered(offer(1, 9))
        _ = try folder.offered(offer(2, 9))
        #expect(try FileManager.default.contentsOfDirectory(atPath: place.path) == ["2-1500-9.part"])
        #expect(throws: WireError.self) { try folder.offered(offer(3, 0)) }
        #expect(throws: WireError.self) { try folder.offered(offer(3, 100_000_000)) }
    }
}
