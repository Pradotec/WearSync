import Foundation
import Testing
@testable import WearSyncCore

@Suite struct HomeAssistantTests {
    private let states = """
        [{"entity_id":"light.salon","state":"on","attributes":{"friendly_name":"Salon","brightness":120}},
         {"entity_id":"cover.volet","state":"closed","attributes":{"friendly_name":"Volet"}},
         {"entity_id":"climate.chauffage","state":"heat","attributes":{"friendly_name":"Chauffage","current_temperature":19.4,"temperature":20,"target_temp_step":0.5,"min_temp":7,"max_temp":20.2}},
         {"entity_id":"sensor.dehors","state":"4.2","attributes":{"friendly_name":"Dehors","unit_of_measurement":"°C"}},
         {"entity_id":"scene.film","state":"2026-12-27T10:00:00+00:00","attributes":{"friendly_name":"Film"}},
         {"entity_id":"lock.porte","state":"unlocked","attributes":{}},
         {"entity_id":"light.panne","state":"unavailable","attributes":{"friendly_name":12}},
         {"entity_id":"zone.home","state":"0","attributes":{}}, {"state":"on"}]
        """

    @Test func readsWhatTheWatchCanShow() throws {
        let items = try HomeAssistant.items(Data(states.utf8))
        #expect(items.map(\.name) == ["Salon", "Volet", "Chauffage", "Dehors", "Film", "lock.porte", "light.panne"])
        #expect(items.map(\.state) == ["on", "closed", "19.4° → 20.0°", "4.2 °C", "", "unlocked", "unavailable"])
        #expect(items.map(\.isOn) == [true, false, true, false, false, false, false])
        #expect(throws: HomeAssistant.Failure.answer) { try HomeAssistant.items(Data("<html>".utf8)) }
    }

    @Test func asksForTheRightService() throws {
        let items = try HomeAssistant.items(Data(states.utf8))
        func service(_ index: Int, _ command: HomeCommand) -> String? { HomeAssistant.service(command, items[index])?.0 }
        #expect(service(0, .main) == "homeassistant/toggle" && service(0, .up) == nil)
        #expect(service(1, .up) == "cover/open_cover" && service(1, .down) == "cover/close_cover" && service(1, .stop) == "cover/stop_cover")
        #expect(service(4, .main) == "scene/turn_on" && service(3, .main) == nil)
        // A door is never unlocked, and a thermostat stays within its limits.
        #expect(service(5, .main) == "lock/lock")
        #expect(HomeAssistant.service(.up, items[2])?.1["temperature"] as? Double == 20.2)
        #expect(HomeAssistant.service(.down, items[2])?.1["temperature"] as? Double == 19.5)
    }

    @Test func theTokenLeavesTheHomeOnlyEncrypted() throws {
        func address(_ text: String) -> String? { try? HomeAssistant(address: text, token: "abc").address.absoluteString }
        #expect(address(" homeassistant.local ") == "http://homeassistant.local:8123")
        #expect(address("192.168.1.20:8123/lovelace?x=1") == "http://192.168.1.20:8123" && address("http://10.0.0.2") == "http://10.0.0.2:8123")
        #expect(address("https://maison.exemple.fr") == "https://maison.exemple.fr" && address("https://exemple.fr:4443/") == "https://exemple.fr:4443")
        for wrong in ["http://maison.exemple.fr", "http://172.40.0.1", "8.8.8.8", "ftp://homeassistant.local", "https://a:b@exemple.fr", ""] { #expect(address(wrong) == nil, "\(wrong)") }
        #expect(throws: HomeAssistant.Failure.address) { try HomeAssistant(address: "homeassistant.local", token: "a\nb") }
    }

    /// The same bytes as in HomeTest.kt.
    @Test func encodesWhatTheWatchDecodes() throws {
        let item = HomeItem(id: "light.a", name: "Été", kind: .toggle, state: "on", isOn: true, target: nil, step: 1, range: 0...1)
        let hex: String = HomeItems.encode(.connected, [item]).map { String(format: "%02x", $0) }.joined()
        #expect(hex == "01000100076c696768742e610005c38974c3a90100026f6e01")
        #expect(HomeItems.encode(.off, [item]) == Data([0, 0, 0]))
        let (id, command) = try HomeCommand.decode(Data([2, 0, 1, 0x61]))
        #expect(id == "a" && command == .up)
        #expect(throws: WireError.self) { try HomeCommand.decode(Data([9, 0, 1, 0x61])) }
    }

    @Test func levelsGoUpAndDown() throws {
        let items = try HomeAssistant.items(Data("""
            [{"entity_id":"light.a","state":"on","attributes":{"brightness":153,"supported_color_modes":["brightness"]}},
             {"entity_id":"light.b","state":"on","attributes":{"supported_color_modes":["onoff"]}},
             {"entity_id":"fan.c","state":"off","attributes":{"percentage":0}},
             {"entity_id":"media_player.d","state":"playing","attributes":{}},
             {"entity_id":"vacuum.e","state":"docked","attributes":{}}]
            """.utf8))
        #expect(items.map(\.kind) == [.level, .toggle, .level, .level, .toggle] && items[0].state == "60 %")
        func service(_ index: Int, _ command: HomeCommand) -> String? { HomeAssistant.service(command, items[index])?.0 }
        #expect(HomeAssistant.service(.down, items[0])?.1["brightness_step_pct"] as? Int == -20)
        #expect(service(0, .main) == "homeassistant/toggle" && service(2, .up) == "fan/increase_speed" && service(3, .down) == "media_player/volume_down")
        #expect(service(3, .main) == "media_player/media_play_pause" && service(4, .main) == "vacuum/start" && service(4, .up) == nil)
    }
}
