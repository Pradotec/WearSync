import SwiftUI
import WearSyncCore

struct VoiceNotesView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let voiceNotes = model.voiceNotes
        List {
            Section {
                ForEach(voiceNotes.notes) { note in
                    VStack(alignment: .leading) {
                        HStack {
                            Button {
                                if voiceNotes.playing == note.id { voiceNotes.stop() } else { voiceNotes.play(note) }
                            } label: {
                                Label {
                                    VStack(alignment: .leading) {
                                        Text(note.date, format: .dateTime.day().month().hour().minute()).foregroundStyle(Color.primary)
                                        Text(note.duration, format: .time(pattern: .minuteSecond)).font(.subheadline).foregroundStyle(.secondary)
                                    }
                                } icon: {
                                    Image(systemName: voiceNotes.playing == note.id ? "stop.fill" : "play.fill")
                                }
                            }
                            .accessibilityHint(voiceNotes.playing == note.id ? Text("Stop") : Text("Play"))
                            Spacer()
                            ShareLink(item: note.file) { Label("Share", systemImage: "square.and.arrow.up").labelStyle(.iconOnly) }
                        }
                        if let text = note.text {
                            Text(text).textSelection(.enabled)
                        } else if voiceNotes.transcribing == note.id {
                            ProgressView()
                        } else {
                            Button("Write it down") { voiceNotes.transcribe(note) }.font(.subheadline).disabled(voiceNotes.transcribing != nil)
                        }
                    }
                    .buttonStyle(.borderless)
                }
                .onDelete { offsets in offsets.map { voiceNotes.notes[$0] }.forEach(voiceNotes.delete) }
                if let problem = voiceNotes.problem { ErrorBanner(message: problem) }
            } footer: {
                Text("Record on the watch, even away from this iPhone. The notes come here when both are connected. Share one to keep it in Files or send it.")
            }
        }
        .navigationTitle("Voice notes")
        .onAppear { voiceNotes.refresh() }
        .onDisappear { voiceNotes.stop() }
    }
}
