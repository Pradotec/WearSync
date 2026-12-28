import Observation
import UIKit
import WearSyncCore

/// Questions from the watch, answered by the assistants the user connected with their own keys.
@MainActor @Observable
final class AssistantModel {
    /// Those with a key.
    private(set) var connected: [Assistant]
    private(set) var isAsking = false
    var models: [Int: String] { didSet { storage.assistantModels = models } }
    var searchesWeb: Bool { didSet { storage.assistantsSearchWeb = searchesWeb } }

    @ObservationIgnored private let storage: Storage
    @ObservationIgnored private let log: DiagnosticsLog
    @ObservationIgnored private let home: () -> HomeAssistant?
    @ObservationIgnored private let send: (MessageType, Data) -> Void
    /// In memory only, and for a while.
    @ObservationIgnored private var turns: [Assistant: [AssistantTurn]] = [:]
    @ObservationIgnored private var homeConversation: String?
    @ObservationIgnored private var lastAnswer = Date.distantPast
    private static let memory: TimeInterval = 900
    private static let maxTurns = 8

    init(storage: Storage, log: DiagnosticsLog, home: @escaping () -> HomeAssistant?, send: @escaping (MessageType, Data) -> Void) {
        self.storage = storage
        self.log = log
        self.home = home
        self.send = send
        connected = storage.assistants
        models = storage.assistantModels
        searchesWeb = storage.assistantsSearchWeb
    }

    /// Home Assistant's own assistant comes with it.
    func sync() { send(.assistants, AssistantMessages.list(connected + (home() == nil ? [] : [.home]))) }

    /// Keeps the key only if the service accepts it. Nil when it does.
    func connect(_ assistant: Assistant, key: String) async -> AssistantFailure? {
        guard let service = AssistantService(assistant, key: key, model: nil, searchesWeb: false) else { return .refusedKey }
        do { try await service.check() } catch { return error as? AssistantFailure ?? .unreachable }
        storage.setAssistantKey(key.trimmingCharacters(in: .whitespacesAndNewlines), assistant)
        if !connected.contains(assistant) { connected = Assistant.allCases.filter { connected.contains($0) || $0 == assistant } }
        storage.assistants = connected
        sync()
        return nil
    }

    func disconnect(_ assistant: Assistant) {
        storage.setAssistantKey(nil, assistant)
        connected.removeAll { $0 == assistant }
        storage.assistants = connected
        turns[assistant] = nil
        sync()
    }

    func answer(_ question: AssistantMessages.Question) {
        guard let assistant = question.assistant, !question.text.isEmpty else { return }
        guard !isAsking else { return reply(.failure(.busy)) }
        if question.isNew || Date.now.timeIntervalSince(lastAnswer) > Self.memory {
            turns = [:]
            homeConversation = nil
        }
        isAsking = true
        // The watch may have woken the app only for this: ask for the time to finish.
        let task = UIApplication.shared.beginBackgroundTask(withName: "assistant")
        Task {
            do {
                reply(.success(try await ask(assistant, question.text)))
            } catch {
                let failure = error as? AssistantFailure ?? ((error as? HomeAssistant.Failure) == .refused ? .refusedKey : .unreachable)
                log.add("assistant: \(failure)")
                reply(.failure(failure))
            }
            isAsking = false
            lastAnswer = .now
            UIApplication.shared.endBackgroundTask(task)
        }
    }

    private func ask(_ assistant: Assistant, _ text: String) async throws -> String {
        if assistant == .home {
            guard let home = home() else { throw AssistantFailure.unreachable }
            let (answer, conversation) = try await home.converse(text, language: Locale.current.language.languageCode?.identifier, conversation: homeConversation)
            homeConversation = conversation
            return answer
        }
        guard let key = storage.assistantKey(assistant),
              let service = AssistantService(assistant, key: key, model: models[assistant.rawValue], searchesWeb: searchesWeb) else { throw AssistantFailure.refusedKey }
        let before = turns[assistant] ?? []
        let answer = try await service.ask(text, after: before)
        turns[assistant] = (before + [AssistantTurn(question: text, answer: answer)]).suffix(Self.maxTurns)
        return answer
    }

    private func reply(_ result: Result<String, AssistantFailure>) { send(.assistantAnswer, AssistantMessages.answer(result)) }
}
