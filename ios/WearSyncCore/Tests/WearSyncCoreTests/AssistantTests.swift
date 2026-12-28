import Foundation
import Testing
@testable import WearSyncCore

@Suite struct AssistantTests {
    private let claude = AssistantService(.claude, key: " sk-ant-x\n", model: nil, searchesWeb: true)!
    private let chat = AssistantService(.chatGPT, key: "sk-x", model: "gpt-6.2-sol", searchesWeb: true)!
    private let turns = [AssistantTurn(question: "Un", answer: "Deux")]

    private func text(_ service: AssistantService, _ json: String) throws -> String? {
        if case .text(let text) = try service.read(Data(json.utf8)) { text } else { nil }
    }

    @Test func requestsFollowEachService() throws {
        let request = claude.request("messages")
        #expect(request.url?.absoluteString == "https://api.anthropic.com/v1/messages" && request.value(forHTTPHeaderField: "x-api-key") == "sk-ant-x")
        let body = claude.body("Trois ?", after: turns, now: .now, extras: true)
        #expect(body["model"] as? String == "claude-opus-5-6" && body["fallbacks"] as? String == "default" && body["tools"] != nil)
        #expect((body["messages"] as? [[String: String]])?.map { $0["role"] } == ["user", "assistant", "user"])
        #expect(claude.body("?", after: [], now: .now, extras: false)["tools"] == nil)
        #expect(JSONSerialization.isValidJSONObject(body))

        #expect(chat.request("responses").value(forHTTPHeaderField: "Authorization") == "Bearer sk-x")
        let other = chat.body("Trois ?", after: turns, now: .now, extras: true)
        #expect(other["model"] as? String == "gpt-6.2-sol" && other["store"] as? Bool == false && (other["input"] as? [Any])?.count == 3)
        #expect(JSONSerialization.isValidJSONObject(other))
        #expect(AssistantService(.home, key: "x", model: nil, searchesWeb: false) == nil && AssistantService(.claude, key: "é", model: nil, searchesWeb: false) == nil)
    }

    @Test func answersAreRead() throws {
        #expect(try text(claude, #"{"content":[{"type":"thinking","thinking":""},{"type":"text","text":"Il fait "},{"type":"text","text":"**beau**."}],"stop_reason":"end_turn"}"#) == "Il fait beau.")
        #expect(try text(chat, #"{"status":"completed","output":[{"type":"web_search_call"},{"type":"message","content":[{"type":"output_text","text":"Oui ([lemonde.fr](https://lemonde.fr/a)). Voir [ici](https://x.fr)."}]}]}"#) == "Oui. Voir ici.")
        guard case .paused(_, let container) = try claude.read(Data(#"{"content":[{"type":"server_tool_use"}],"stop_reason":"pause_turn","container":{"id":"c1"}}"#.utf8)) else { throw CocoaError(.coderInvalidValue) }
        #expect(container == "c1")
        #expect(throws: AssistantFailure.declined) { try claude.read(Data(#"{"content":[],"stop_reason":"refusal"}"#.utf8)) }
        #expect(throws: AssistantFailure.declined) { try chat.read(Data(#"{"output":[{"type":"message","content":[{"type":"refusal","refusal":"no"}]}]}"#.utf8)) }
        #expect(throws: AssistantFailure.unreachable) { try chat.read(Data("<html>".utf8)) }
    }

    @Test func failuresAreToldApart() {
        func failure(_ status: Int, _ json: String = "") -> AssistantFailure { chat.failure(status, Data(json.utf8)) }
        #expect(failure(401) == .refusedKey && failure(402) == .noCredit && failure(404) == .unknownModel && failure(529) == .busy)
        #expect(failure(429, #"{"error":{"type":"insufficient_quota","code":"credit_balance_exhausted"}}"#) == .noCredit)
        #expect(failure(429, #"{"error":{"type":"rate_limit_error","code":"rate_limit_exceeded"}}"#) == .busy)
    }

    @Test func homeAssistantTalks() throws {
        let json = #"{"response":{"response_type":"action_done","language":"fr","data":{},"speech":{"plain":{"speech":"Lumière allumée","extra_data":null}},"card":{}},"conversation_id":"c","continue_conversation":false}"#
        let answer = try HomeAssistant.conversation(Data(json.utf8))
        #expect(answer.answer == "Lumière allumée" && answer.conversation == "c")
    }

    @Test func messagesOfTheWatch() throws {
        #expect(AssistantMessages.list([.claude]) == Data([0, 1, 1, 0, 6]) + Data("Claude".utf8))
        let question = try AssistantMessages.Question(decoding: Data([2, 1, 0, 2]) + Data("Oh".utf8))
        #expect(question.assistant == .chatGPT && question.isNew)
        #expect(AssistantMessages.answer(.failure(.noCredit)) == Data([3, 0, 0]))
    }
}
