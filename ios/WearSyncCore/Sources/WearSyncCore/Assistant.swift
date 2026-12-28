import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Who answers the questions asked on the watch. The values are those of the protocol.
public enum Assistant: Int, CaseIterable, Sendable, Codable {
    case claude = 1, chatGPT, home

    public var name: String {
        switch self {
        case .claude: "Claude"
        case .chatGPT: "ChatGPT"
        case .home: "Home Assistant"
        }
    }

    /// Those of which the user may choose, the first by default. Home Assistant decides by itself.
    public var models: [String] {
        switch self {
        case .claude: ["claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5"]
        case .chatGPT: ["gpt-6.1-terra", "gpt-6.2-sol", "gpt-6.3-astra", "gpt-6-luna"]
        case .home: []
        }
    }
}

public struct AssistantTurn: Equatable, Sendable {
    public let question: String
    public let answer: String

    public init(question: String, answer: String) { (self.question, self.answer) = (question, answer) }
}

/// Why there is no answer. The values are those of the protocol, where 1 is an answer.
public enum AssistantFailure: Int, Error, Sendable {
    case refusedKey = 2, noCredit, busy, unreachable, declined, unknownModel
}

public enum AssistantMessages {
    public static func list(_ assistants: [Assistant]) -> Data {
        var writer = ByteWriter()
        writer.u16(assistants.count)
        for assistant in assistants {
            writer.u8(assistant.rawValue)
            writer.string(assistant.name)
        }
        return writer.data
    }

    public struct Question: Equatable, Sendable {
        /// Nil for one of a newer version.
        public let assistant: Assistant?
        public let isNew: Bool
        public let text: String

        public init(decoding data: Data) throws {
            var reader = ByteReader(data)
            assistant = Assistant(rawValue: try reader.u8())
            isNew = try reader.u8() & 1 == 1
            text = try reader.string()
        }
    }

    public static func answer(_ result: Result<String, AssistantFailure>) -> Data {
        var writer = ByteWriter()
        switch result {
        case .success(let text):
            writer.u8(1)
            writer.string(String(text.prefix(6_000)))
        case .failure(let failure):
            writer.u8(failure.rawValue)
            writer.string("")
        }
        return writer.data
    }
}

/// Claude or ChatGPT, over their official interfaces and with the user's own key.
public struct AssistantService: Sendable {
    private let assistant: Assistant
    private let key: String
    private let model: String
    private let searchesWeb: Bool

    public init?(_ assistant: Assistant, key: String, model: String?, searchesWeb: Bool) {
        let key = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let usual = assistant.models.first, !key.isEmpty, key.utf8.allSatisfy({ $0 > 32 && $0 < 127 }) else { return nil }
        self.assistant = assistant
        self.key = key
        self.model = model.flatMap { assistant.models.contains($0) ? $0 : nil } ?? usual
        self.searchesWeb = searchesWeb
    }

    /// Costs nothing, and fails if the key is wrong.
    public func check() async throws {
        let (data, status) = try await Web.send(request("models"))
        guard status == 200 else { throw failure(status, data) }
    }

    public func ask(_ question: String, after turns: [AssistantTurn], now: Date = .now) async throws -> String {
        var body = body(question, after: turns, now: now, extras: true)
        var hasExtras = true
        // The service may stop in the middle of a long search, and go on when it gets back what it said.
        for _ in 0..<5 {
            var request = request(assistant == .claude ? "messages" : "responses")
            request.httpMethod = "POST"
            request.timeoutInterval = 60
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body, options: .sortedKeys)
            let (data, status) = try await Web.send(request)
            if status == 400, hasExtras {
                // Searching the web, for one, may be turned off for an account.
                body = self.body(question, after: turns, now: now, extras: false)
                hasExtras = false
                continue
            }
            guard status == 200 else { throw failure(status, data) }
            switch try read(data) {
            case .text(let text): return text
            case .paused(let content, let container):
                body["messages"] = (body["messages"] as? [Any] ?? []) + [["role": "assistant", "content": content]]
                if let container { body["container"] = container }
            }
        }
        throw AssistantFailure.busy
    }

    func request(_ path: String) -> URLRequest {
        let base = assistant == .claude ? "https://api.anthropic.com/v1/" : "https://api.openai.com/v1/"
        var request = URLRequest(url: URL(string: base + path)!, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        if assistant == .claude {
            request.setValue(key, forHTTPHeaderField: "x-api-key")
            request.setValue("2026-10-21", forHTTPHeaderField: "anthropic-version")
            if hasFallback { request.setValue("server-side-fallback-2026-07-01", forHTTPHeaderField: "anthropic-beta") }
        } else {
            request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        }
        return request
    }

    /// Another model answers when a safeguard stops this one by mistake.
    private var hasFallback: Bool { assistant == .claude && !model.contains("haiku") }

    /// `extras`: what the answer can do without.
    func body(_ question: String, after turns: [AssistantTurn], now: Date, extras: Bool) -> [String: Any] {
        let instructions = """
            You answer on the small screen of a smartwatch, and the answer may be read aloud. Reply in the language of the question, in at most \
            three short sentences unless more is asked for, as plain text: no Markdown, no lists, no links. It is \(now.formatted(.iso8601.timeZone(separator: .colon))) \
            in UTC; the time zone of the wearer is \(TimeZone.current.identifier).
            """
        let messages = turns.flatMap { [["role": "user", "content": $0.question], ["role": "assistant", "content": $0.answer]] } + [["role": "user", "content": question]]
        var body: [String: Any] = ["model": model]
        if assistant == .claude {
            body["max_tokens"] = 16_000
            body["system"] = instructions
            body["messages"] = messages
            body["output_config"] = ["effort": "low"]
            if extras, hasFallback { body["fallbacks"] = "default" }
            if extras, searchesWeb { body["tools"] = [["type": "web_search_20260318", "name": "web_search", "max_uses": 3] as [String: Any]] }
        } else {
            body["max_output_tokens"] = 16_000
            body["instructions"] = instructions
            body["input"] = messages
            body["store"] = false
            if extras { body["reasoning"] = ["effort": "low"] }
            if extras, searchesWeb { body["tools"] = [["type": "web_search"]] }
        }
        return body
    }

    enum Reply { case text(String), paused(content: Any, container: String?) }

    func read(_ data: Data) throws -> Reply {
        guard let answer = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw AssistantFailure.unreachable }
        var blocks: [[String: Any]]
        if assistant == .claude {
            blocks = answer["content"] as? [[String: Any]] ?? []
            switch answer["stop_reason"] as? String {
            case "refusal": throw AssistantFailure.declined
            case "pause_turn": return .paused(content: blocks, container: (answer["container"] as? [String: Any])?["id"] as? String)
            default: break
            }
            blocks = blocks.filter { $0["type"] as? String == "text" }
        } else {
            let messages = (answer["output"] as? [[String: Any]] ?? []).filter { $0["type"] as? String == "message" }
            blocks = messages.flatMap { $0["content"] as? [[String: Any]] ?? [] }.filter { $0["type"] as? String == "output_text" }
        }
        let text = Self.plain(blocks.compactMap { $0["text"] as? String }.joined())
        guard !text.isEmpty else { throw AssistantFailure.declined }
        return .text(text)
    }

    func failure(_ status: Int, _ data: Data) -> AssistantFailure {
        let error = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? [String: Any]
        let reasons = [error?["type"], error?["code"]].compactMap { $0 as? String }
        switch status {
        case 401, 403: return .refusedKey
        case 402: return .noCredit
        case 404: return .unknownModel
        case 429 where reasons.contains { $0 == "insufficient_quota" || $0 == "credit_balance_exhausted" || $0.hasSuffix("limit_exceeded") && $0 != "rate_limit_exceeded" }: return .noCredit
        case 429, 500...: return .busy
        default: return .unreachable
        }
    }

    /// They are asked for plain text, and mostly obey.
    static func plain(_ text: String) -> String {
        text.replacingOccurrences(of: #"\s*\(\[[^\]]*\]\([^)]*\)\)"#, with: "", options: .regularExpression) // a source in brackets
            .replacingOccurrences(of: #"\[([^\]]*)\]\(https?:[^)]*\)"#, with: "$1", options: .regularExpression)
            .replacingOccurrences(of: #"(?m)^#{1,6} "#, with: "", options: .regularExpression)
            .replacingOccurrences(of: "**", with: "").replacingOccurrences(of: "`", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

/// Requests with a key in them: no cookie, no cache, and no redirection, which could carry the key elsewhere.
enum Web {
    /// One for all: a second request is answered sooner on the same connection.
    static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        return URLSession(configuration: configuration, delegate: NoRedirection(), delegateQueue: nil)
    }()

    static func send(_ request: URLRequest) async throws -> (Data, Int) {
        guard let (data, response) = try? await session.data(for: request), let answer = response as? HTTPURLResponse else { throw AssistantFailure.unreachable }
        return (data, answer.statusCode)
    }
}
