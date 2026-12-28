import AVFoundation
import Observation
import WearSyncCore

/// The notes recorded on the watch: copies them here, then plays them.
@MainActor @Observable
final class VoiceNotesModel: NSObject {
    private(set) var notes: [VoiceNote] = []
    private(set) var playing: UInt64?
    private(set) var transcribing: UInt64?
    /// Why the last note was not written down.
    var problem: String?

    @ObservationIgnored private let folder: VoiceNoteFolder
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    @ObservationIgnored private var player: AVAudioPlayer?

    init(folder: URL = .applicationSupportDirectory.appending(path: "VoiceNotes"), log: DiagnosticsLog, send: @escaping (MessageType, Data) -> Void) {
        // Like every file of an app, encrypted by iOS until the first unlock.
        self.folder = VoiceNoteFolder(folder)
        self.log = log
        self.send = send
        super.init()
        refresh()
    }

    /// iOS may have started the app before the first unlock, when nothing could be read.
    func refresh() { notes = folder.notes() }

    func offered(_ payload: Data) throws { answer(try folder.offered(payload)) }
    func received(_ payload: Data) throws { answer(try folder.received(payload)) }

    private func answer(_ answer: VoiceNoteFolder.Answer?) {
        guard let answer else { return }
        if case .saved = answer {
            log.add("voice note received")
            refresh()
        }
        let (type, payload) = answer.message
        send(type, payload)
    }

    func delete(_ note: VoiceNote) {
        if playing == note.id { stop() }
        try? folder.delete(note)
        refresh()
    }

    func transcribe(_ note: VoiceNote) {
        guard transcribing == nil else { return }
        transcribing = note.id
        problem = nil
        Task {
            defer { transcribing = nil }
            do {
                let text = try await Transcriber.text(of: note.file)
                // It may have been deleted meanwhile.
                guard notes.contains(where: { $0.id == note.id }) else { return }
                try folder.keep(text, for: note)
                refresh()
            } catch Transcriber.Problem.notAllowed {
                problem = String(localized: "Allow speech recognition for WearSync in iOS Settings.")
            } catch Transcriber.Problem.nothingHeard {
                problem = String(localized: "No words were recognized in this note.")
            } catch {
                problem = String(localized: "This iPhone cannot write down your language without sending it to a server, which WearSync does not do.")
            }
        }
    }

    func play(_ note: VoiceNote) {
        stop()
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .spokenAudio)
        try? session.setActive(true)
        guard let player = try? AVAudioPlayer(contentsOf: note.file), player.play() else { return log.add("voice note not played") }
        player.delegate = self
        self.player = player
        playing = note.id
    }

    func stop() {
        guard playing != nil else { return }
        player?.stop()
        player = nil
        playing = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

extension VoiceNotesModel: AVAudioPlayerDelegate {
    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        let finished = ObjectIdentifier(player)
        Task { @MainActor in
            guard let current = self.player, ObjectIdentifier(current) == finished else { return }
            stop()
        }
    }
}
