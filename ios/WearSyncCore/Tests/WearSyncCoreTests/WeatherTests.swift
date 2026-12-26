import Foundation
import Testing
@testable import WearSyncCore

@Suite struct WeatherTests {
    private func at(_ seconds: Double) -> Date { Date(timeIntervalSince1970: seconds) }

    /// The same bytes as in WeatherTest.kt.
    @Test func encodesWhatTheWatchDecodes() {
        let hours: [Weather.Hour] = [
            Weather.Hour(start: at(3600), temperature: -1, code: 3, rain: 40), Weather.Hour(start: at(7200), temperature: 1.2, code: 0, rain: nil, isDay: false),
        ]
        let days: [Weather.Day] = [Weather.Day(noon: at(43_200), code: 61, low: -2, high: 8.5, rain: 90)]
        let weather = Weather(date: at(1), temperature: -0.5, apparent: -4.2, code: 71, isDay: false, hours: hours, days: days)
        let hex: String = weather.encoded().map { String(format: "%02x", $0) }.joined()
        let expected = "0100000000000003e8fffbffd6470002000000000036ee80fff6032800000000006ddd00000c80ff010000000002932e003dffec00555a"
        #expect(hex == expected)
    }

    @Test func readsAnAnswerAndLeavesOutWhatIsMissing() throws {
        let answer = """
            {"latitude":48.9,"utc_offset_seconds":3600,
             "current":{"time":10800,"interval":900,"temperature_2m":7.4,"apparent_temperature":4,"weather_code":3,"is_day":1},
             "hourly":{"time":[0,3600,7200,10800,14400],"temperature_2m":[1,2,3,4.5,null],"weather_code":[0,1,2,3,3],"precipitation_probability":[0,5,null,80,90],"is_day":[0,0,0,0,1]},
             "daily":{"time":[0,86400],"weather_code":[61,null],"temperature_2m_min":[2.5,1],"temperature_2m_max":[9,8],"precipitation_probability_max":[70,10]}}
            """
        let weather = try Weather(openMeteo: Data(answer.utf8), now: at(10_900))
        #expect(weather.temperature == 7.4 && weather.apparent == 4 && weather.isDay)
        #expect(weather.hours == [.init(start: at(10_800), temperature: 4.5, code: 3, rain: 80, isDay: false)])
        #expect(weather.days == [.init(noon: at(43_200), code: 61, low: 2.5, high: 9, rain: 70)])
        #expect(throws: (any Error).self) { try Weather(openMeteo: Data(#"{"error":true,"reason":"limit"}"#.utf8), now: at(0)) }
    }

    @Test func onlyARoundedPlaceLeavesThePhone() throws {
        let url = try #require(Weather.request(latitude: 48.85661, longitude: -2.35222)).absoluteString
        #expect(url.contains("latitude=48.9&") && url.contains("longitude=-2.4&") && url.hasPrefix("https://"))
        #expect(!url.contains("48.85") && Weather.request(latitude: .nan, longitude: 0) == nil)
    }
}
