import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// A device, scene or measurement of the user's Home Assistant, as shown on the watch.
public struct HomeItem: Equatable, Sendable, Codable, Identifiable {
    /// The values are those of the protocol.
    public enum Kind: Int, Sendable, Codable {
        /// Turned on and off, played and paused.
        case toggle = 1
        /// A scene, a script or a button.
        case action
        case cover
        case climate
        /// Only locks: opening a door from a wrist is left to Home Assistant's own app.
        case lock
        case sensor
        /// A toggle with more and less: the light of a lamp, the speed of a fan, the volume of a player.
        case level
    }

    /// Home Assistant's name for it, such as `light.kitchen`.
    public var id: String
    public var name: String
    public var kind: Kind
    /// As Home Assistant gives it, with its unit.
    public var state: String
    public var isOn: Bool
    /// What a thermostat aims at, and the limits it accepts.
    public var target: Double?
    public var step: Double
    public var range: ClosedRange<Double>

    static func kind(of id: String) -> Kind? {
        switch id.prefix(while: { $0 != "." }) {
        case "light", "switch", "input_boolean", "fan", "media_player", "humidifier", "vacuum", "siren": .toggle
        case "scene", "script", "button", "input_button": .action
        case "cover": .cover
        case "climate": .climate
        case "lock": .lock
        case "sensor", "binary_sensor", "weather", "person": .sensor
        default: nil
        }
    }
}

/// What the watch asks for.
public enum HomeCommand: Int, Sendable {
    /// Turn on or off, run, open or close, lock.
    case main = 1
    case up, down, stop

    /// The payload of HOME_COMMAND.
    public static func decode(_ payload: Data) throws -> (id: String, command: HomeCommand) {
        var reader = ByteReader(payload)
        guard let command = HomeCommand(rawValue: try reader.u8()) else { throw WireError("unknown home command") }
        return (try reader.string(), command)
    }
}

/// How the last exchange with Home Assistant went. The values are those of the protocol.
public enum HomeStatus: Int, Sendable { case off = 0, connected, unreachable, refused }

public enum HomeItems {
    public static let maxCount = 40

    /// Replaces what the watch shows.
    public static func encode(_ status: HomeStatus, _ items: [HomeItem]) -> Data {
        var writer = ByteWriter()
        let kept = status == .off ? [] : Array(items.prefix(maxCount))
        func short(_ text: String) -> String { String(String.UnicodeScalarView(text.unicodeScalars.prefix(60))) }
        writer.u8(status.rawValue)
        writer.u16(kept.count)
        for item in kept {
            writer.string(item.id)
            writer.string(short(item.name))
            writer.u8(item.kind.rawValue)
            writer.string(short(item.state))
            writer.u8(item.isOn ? 1 : 0)
        }
        return writer.data
    }
}

/// Home Assistant's own interface over HTTP (https://developers.home-assistant.io/docs/api/rest).
public struct HomeAssistant: Sendable {
    public enum Failure: Error, Equatable { case address, unreachable, refused, answer }

    public let address: URL
    private let token: String

    /// Without encryption, the token may only travel inside the home: elsewhere the address must be https.
    public init(address text: String, token: String) throws {
        var text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.contains("://") { text = "http://" + text }
        guard var parts = URLComponents(string: text), let host = parts.host, !host.isEmpty, parts.user == nil,
              parts.scheme == "https" || (parts.scheme == "http" && Self.isLocal(host)) else { throw Failure.address }
        parts.path = ""
        parts.query = nil
        parts.fragment = nil
        if parts.port == nil, parts.scheme == "http" { parts.port = 8123 }
        let token = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let address = parts.url, !token.isEmpty, token.utf8.allSatisfy({ $0 > 32 && $0 < 127 }) else { throw Failure.address }
        (self.address, self.token) = (address, token)
    }

    static func isLocal(_ host: String) -> Bool {
        let host = host.lowercased().trimmingCharacters(in: ["[", "]"])
        if host == "localhost" || host.hasSuffix(".local") || host.hasSuffix(".lan") || host.hasSuffix(".home.arpa") { return true }
        if host.contains(":") { return host == "::1" || host.hasPrefix("fe80:") || host.hasPrefix("fc") || host.hasPrefix("fd") }
        let numbers = host.split(separator: ".", omittingEmptySubsequences: false).map { UInt8($0) }
        guard numbers.count == 4, !numbers.contains(nil) else { return !host.contains(".") }
        let (first, second) = (numbers[0]!, numbers[1]!)
        return first == 10 || first == 127 || (first == 192 && second == 168) || (first == 172 && (16...31).contains(second)) || (first == 169 && second == 254)
    }

    /// Everything the watch could show.
    public func items() async throws -> [HomeItem] { try Self.items(try await send(request("api/states"))) }

    /// Does what the watch asks, for an item it was sent.
    public func perform(_ command: HomeCommand, on item: HomeItem) async throws {
        guard let (service, data) = Self.service(command, item) else { return }
        var request = request("api/services/\(service)")
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: data.merging(["entity_id": item.id]) { $1 }, options: .sortedKeys)
        _ = try await send(request)
    }

    /// Asks its own assistant, which controls the home. Returns what it says, and the conversation to go on with.
    public func converse(_ text: String, language: String?, conversation: String?) async throws -> (answer: String, conversation: String?) {
        var body = ["text": text]
        body["language"] = language
        body["conversation_id"] = conversation
        var request = request("api/conversation/process")
        request.httpMethod = "POST"
        request.timeoutInterval = 30 // it may use a language model
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(body)
        return try Self.conversation(try await send(request))
    }

    static func conversation(_ data: Data) throws -> (answer: String, conversation: String?) {
        struct Answer: Decodable {
            struct Response: Decodable { let speech: Speech }
            struct Speech: Decodable { let plain: Plain? }
            struct Plain: Decodable { let speech: String }
            let response: Response
            let conversation_id: String?
        }
        guard let answer = try? JSONDecoder().decode(Answer.self, from: data), let speech = answer.response.speech.plain?.speech, !speech.isEmpty else { throw Failure.answer }
        return (speech, answer.conversation_id)
    }

    static func service(_ command: HomeCommand, _ item: HomeItem) -> (String, [String: Any])? {
        let domain = String(item.id.prefix { $0 != "." })
        if domain == "vacuum" { return command == .main ? (item.isOn ? "vacuum/return_to_base" : "vacuum/start", [:]) : nil }
        switch (item.kind, command) {
        case (.level, .up), (.level, .down):
            let isMore = command == .up
            switch domain {
            case "light": return ("light/turn_on", ["brightness_step_pct": isMore ? 20 : -20])
            case "fan": return (isMore ? "fan/increase_speed" : "fan/decrease_speed", [:])
            case "media_player": return (isMore ? "media_player/volume_up" : "media_player/volume_down", [:])
            default: return nil
            }
        case (.toggle, .main), (.level, .main): return (domain == "media_player" ? "media_player/media_play_pause" : "homeassistant/toggle", [:])
        case (.action, .main): return (domain.hasSuffix("button") ? "\(domain)/press" : "\(domain)/turn_on", [:])
        case (.cover, .main): return ("cover/toggle", [:])
        case (.cover, .up): return ("cover/open_cover", [:])
        case (.cover, .down): return ("cover/close_cover", [:])
        case (.cover, .stop): return ("cover/stop_cover", [:])
        case (.climate, .main): return ("climate/toggle", [:])
        case (.climate, .up), (.climate, .down):
            guard let wanted = target(command, item) else { return nil }
            return ("climate/set_temperature", ["temperature": wanted])
        case (.lock, .main): return ("lock/lock", [:])
        default: return nil
        }
    }

    /// What a thermostat will aim at after the command.
    public static func target(_ command: HomeCommand, _ item: HomeItem) -> Double? {
        guard item.kind == .climate, command == .up || command == .down, let target = item.target else { return nil }
        return min(max(target + (command == .up ? item.step : -item.step), item.range.lowerBound), item.range.upperBound)
    }

    static func items(_ data: Data) throws -> [HomeItem] {
        guard let states = try? JSONDecoder().decode([Lenient<Entity>].self, from: data) else { throw Failure.answer }
        return states.compactMap(\.value).compactMap(\.item)
    }

    private func request(_ path: String) -> URLRequest {
        var request = URLRequest(url: address.appendingPathComponent(path), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 8)
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        return request
    }

    private func send(_ request: URLRequest) async throws -> Data {
        // Never follows a redirection, which could carry the token elsewhere.
        let session = URLSession(configuration: .ephemeral, delegate: NoRedirection(), delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }
        let answer: (Data, URLResponse)
        do { answer = try await session.data(for: request) } catch { throw Failure.unreachable }
        switch (answer.1 as? HTTPURLResponse)?.statusCode ?? 0 {
        case 200...299: return answer.0
        case 401, 403: throw Failure.refused
        default: throw Failure.answer
        }
    }
}

final class NoRedirection: NSObject, URLSessionTaskDelegate, Sendable {
    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) { completionHandler(nil) }
}

/// One odd entity must not hide the others.
private struct Lenient<Value: Decodable>: Decodable {
    let value: Value?
    init(from decoder: Decoder) throws { value = try? Value(from: decoder) }
}

private struct Entity: Decodable {
    struct Attributes: Decodable {
        var name, unit: String?
        var current, target, step, low, high, brightness, percentage: Double?
        var modes: [String]

        private enum Keys: String, CodingKey {
            case name = "friendly_name", unit = "unit_of_measurement", current = "current_temperature", target = "temperature"
            case step = "target_temp_step", low = "min_temp", high = "max_temp"
            case brightness, percentage, modes = "supported_color_modes"
        }

        init(from decoder: Decoder) throws {
            let values = try decoder.container(keyedBy: Keys.self)
            func text(_ key: Keys) -> String? { (try? values.decodeIfPresent(String.self, forKey: key)) ?? nil }
            func number(_ key: Keys) -> Double? { (try? values.decodeIfPresent(Double.self, forKey: key)) ?? nil }
            (name, unit) = (text(.name), text(.unit))
            (current, target, step, low, high) = (number(.current), number(.target), number(.step), number(.low), number(.high))
            (brightness, percentage) = (number(.brightness), number(.percentage))
            modes = ((try? values.decodeIfPresent([String].self, forKey: .modes)) ?? nil) ?? []
        }
    }

    var entity_id: String
    var state: String
    var attributes: Attributes

    var item: HomeItem? {
        guard var kind = HomeItem.kind(of: entity_id) else { return nil }
        let hasLevel = entity_id.hasPrefix("media_player.") || (entity_id.hasPrefix("light.") && attributes.modes.contains { $0 != "onoff" && $0 != "unknown" })
            || (entity_id.hasPrefix("fan.") && attributes.percentage != nil)
        if kind == .toggle, hasLevel { kind = .level }
        var text = attributes.unit.map { "\(state) \($0)" } ?? state
        if kind == .climate, state != "unavailable" {
            let degrees = [attributes.current, attributes.target].map { $0.map { String(format: "%.1f°", $0) } }
            text = [degrees[0], degrees[1].map { "→ \($0)" }].compactMap { $0 }.joined(separator: " ")
            if text.isEmpty { text = state }
        }
        if kind == .level, state == "on", let share = attributes.brightness.map({ $0 / 255 }) ?? attributes.percentage.map({ $0 / 100 }) { text = "\(Int((share * 100).rounded())) %" }
        if kind == .action { text = state == "unavailable" ? state : "" } // otherwise the date it last ran
        let off = ["docked", "returning", "error", "off", "closed", "unlocked", "paused", "idle", "standby", "unavailable", "unknown", "not_home", ""]
        let (low, high) = (attributes.low ?? 5, attributes.high ?? 35)
        return HomeItem(
            id: entity_id, name: attributes.name ?? entity_id, kind: kind, state: text, isOn: kind != .action && kind != .sensor && !off.contains(state),
            target: attributes.target, step: max(attributes.step ?? 0.5, 0.1), range: min(low, high)...max(low, high)
        )
    }
}
