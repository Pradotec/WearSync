import Foundation

/// A recording made on the watch.
public struct VoiceNote: Identifiable, Equatable, Sendable {
    /// When it began, in milliseconds since 1970.
    public let id: UInt64
    public let durationMs: UInt32
    public let file: URL
    /// What was said, once worked out on this iPhone.
    public let text: String?

    public var date: Date { Date(timeIntervalSince1970: Double(id) / 1000) }
    public var duration: Duration { .milliseconds(Int(durationMs)) }
}

/// Where received voice notes are kept, each as an audio file. An unfinished one stays beside them, so that its
/// transfer goes on where it stopped, even after a restart of the app.
public struct VoiceNoteFolder: Sendable {
    public enum Answer: Equatable {
        case next(id: UInt64, offset: UInt32)
        case saved(id: UInt64)

        public var message: (MessageType, Data) {
            var writer = ByteWriter()
            switch self {
            case .next(let id, let offset):
                writer.u64(id)
                writer.u32(offset)
                return (.voiceNoteRequest, writer.data)
            case .saved(let id):
                writer.u64(id)
                return (.voiceNoteSaved, writer.data)
            }
        }
    }

    /// Far more than the five minutes the watch records.
    static let maxSize = 8_000_000

    private let folder: URL

    public init(_ folder: URL) { self.folder = folder }

    /// The latest first.
    public func notes() -> [VoiceNote] {
        files("m4a").compactMap { file, numbers in
            numbers.count == 2 ? VoiceNote(id: numbers[0], durationMs: UInt32(clamping: numbers[1]), file: file, text: try? String(contentsOf: textFile(numbers[0]), encoding: .utf8)) : nil
        }.sorted { $0.id > $1.id }
    }

    public func delete(_ note: VoiceNote) throws {
        try FileManager.default.removeItem(at: note.file)
        try? FileManager.default.removeItem(at: textFile(note.id))
    }

    public func keep(_ text: String, for note: VoiceNote) throws {
        try Data(text.utf8).write(to: textFile(note.id), options: .atomic)
    }

    private func textFile(_ id: UInt64) -> URL { folder.appendingPathComponent("\(id).txt") }

    /// What to answer to a VOICE_NOTE.
    public func offered(_ payload: Data) throws -> Answer {
        var reader = ByteReader(payload)
        let id = try reader.u64()
        let duration = try reader.u32()
        let size = Int(try reader.u32())
        guard (1...Self.maxSize).contains(size) else { throw WireError("voice note size") }
        if notes().contains(where: { $0.id == id }) { return .saved(id: id) }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let unfinished = folder.appendingPathComponent("\(id)-\(duration)-\(size).part")
        // The watch gives up on a note only when its user deleted it.
        for (file, _) in files("part") where file.lastPathComponent != unfinished.lastPathComponent { try FileManager.default.removeItem(at: file) }
        if let length = length(of: unfinished), length < size { return .next(id: id, offset: UInt32(length)) }
        try Data().write(to: unfinished)
        return .next(id: id, offset: 0)
    }

    /// What to answer to a VOICE_NOTE_PART. Nil for one that was not asked for.
    public func received(_ payload: Data) throws -> Answer? {
        var reader = ByteReader(payload)
        let id = try reader.u64()
        let offset = Int(try reader.u32())
        let part = reader.rest()
        guard let (file, numbers) = files("part").first(where: { $0.1.first == id }), numbers.count == 3,
              length(of: file) == offset, !part.isEmpty, offset + part.count <= Int(numbers[2]) else { return nil }
        let handle = try FileHandle(forWritingTo: file)
        defer { try? handle.close() }
        try handle.seekToEnd()
        try handle.write(contentsOf: part)
        guard offset + part.count == Int(numbers[2]) else { return .next(id: id, offset: UInt32(offset + part.count)) }
        try handle.synchronize() // the watch may delete its copy from now on
        try FileManager.default.moveItem(at: file, to: folder.appendingPathComponent("\(id)-\(numbers[1]).m4a"))
        return .saved(id: id)
    }

    /// Files with the numbers their name is made of.
    private func files(_ kind: String) -> [(URL, [UInt64])] {
        let all = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        return all.filter { $0.pathExtension == kind }.map { ($0, $0.deletingPathExtension().lastPathComponent.split(separator: "-").compactMap { UInt64($0) }) }
    }

    private func length(of file: URL) -> Int? {
        (try? FileManager.default.attributesOfItem(atPath: file.path))?[.size] as? Int
    }
}
