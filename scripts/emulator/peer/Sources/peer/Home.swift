import Foundation
import WearSyncCore

struct Unexpected: Error { let what: String }

/// Uses a Home Assistant as the watch would.
func testHome(_ address: String, _ token: String) async throws {
    let home = try HomeAssistant(address: address, token: token)

    func item(_ start: String) async throws -> HomeItem {
        guard let found = try await home.items().first(where: { $0.id.hasPrefix(start) }) else { throw Unexpected(what: "no \(start)") }
        return found
    }

    /// Demonstration devices take a moment, as real ones do.
    func expect(_ what: String, _ id: String, _ condition: (HomeItem) -> Bool) async throws {
        for _ in 0..<40 {
            let now = try await item(id)
            if condition(now) { return say("ok: \(what), \(now.name) is \(now.state)") }
            try await Task.sleep(for: .milliseconds(500))
        }
        throw Unexpected(what: what)
    }

    let all = try await home.items()
    say("\(all.count) items:", all.prefix(60).map { "\($0.id)=\($0.state)" }.joined(separator: ", "))

    for start in ["input_boolean.lampe", "light."] {
        let light = try await item(start)
        try await home.perform(.main, on: light)
        try await expect("turned \(light.isOn ? "off" : "on")", light.id) { $0.isOn != light.isOn }
        try await home.perform(.main, on: light)
        try await expect("and back", light.id) { $0.isOn == light.isOn }
    }
    if let lamp = all.first(where: { $0.id.hasPrefix("light.") && $0.kind == .level && $0.isOn }) {
        try await home.perform(.down, on: lamp)
        try await expect("less light", lamp.id) { $0.state != lamp.state }
    } else { throw Unexpected(what: "no lamp with a level") }
    guard let heating = all.first(where: { $0.kind == .climate && $0.target != nil && $0.target! < $0.range.upperBound }), let target = heating.target else { throw Unexpected(what: "no thermostat") }
    try await home.perform(.up, on: heating)
    try await expect("warmer", heating.id) { ($0.target ?? 0) > target }
    let cover = try await item("cover.")
    try await home.perform(cover.isOn ? .down : .up, on: cover)
    try await expect(cover.isOn ? "closing" : "opening", cover.id) { $0.state != cover.state }
    if let door = all.first(where: { $0.kind == .lock && $0.state == "unlocked" }) {
        try await home.perform(.main, on: door)
        try await expect("locked", door.id) { $0.state == "locked" }
    }

    // Its own assistant, which then goes on with the same conversation.
    let (hello, conversation) = try await home.converse("turn off the lights", language: "en", conversation: nil)
    say("ok: Assist says « \(hello) »")
    let (again, _) = try await home.converse("what time is it", language: "en", conversation: conversation)
    say("ok: then « \(again) »")

    do {
        _ = try await HomeAssistant(address: address, token: "wrong").items()
        throw Unexpected(what: "a wrong token was accepted")
    } catch HomeAssistant.Failure.refused { say("ok: a wrong token is refused") }
    do {
        _ = try await HomeAssistant(address: "http://127.0.0.1:9", token: token).items()
        throw Unexpected(what: "nobody answered")
    } catch HomeAssistant.Failure.unreachable { say("ok: an absent one is told apart") }
}
