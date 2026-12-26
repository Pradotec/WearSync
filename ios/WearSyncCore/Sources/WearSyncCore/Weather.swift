import Foundation

/// The weather as shown on the watch, from Open-Meteo. Temperatures in degrees Celsius, codes of the WMO.
public struct Weather: Equatable, Sendable {
    public struct Hour: Equatable, Sendable {
        public var start: Date
        public var temperature: Double
        public var code: Int
        /// Probability in percent.
        public var rain: Int?
        public var isDay = true
    }

    public struct Day: Equatable, Sendable {
        /// Tells the day whatever the time zone of the watch.
        public var noon: Date
        public var code: Int
        public var low: Double
        public var high: Double
        public var rain: Int?
    }

    public var date: Date
    public var temperature: Double
    public var apparent: Double
    public var code: Int
    public var isDay: Bool
    public var hours: [Hour]
    public var days: [Day]

    public static let maxHours = 24
    public static let maxDays = 7

    /// Erases the previous one from the watch.
    public static let none = Data([0])

    /// To one decimal, about ten kilometres: enough for the weather, and all that ever leaves the iPhone.
    public static func rounded(_ degrees: Double) -> Double { (degrees * 10).rounded() / 10 }

    public static func request(latitude: Double, longitude: Double) -> URL? {
        guard latitude.isFinite, longitude.isFinite, abs(latitude) <= 90, abs(longitude) <= 180 else { return nil }
        var parts = URLComponents(string: "https://api.open-meteo.com/v1/forecast")
        parts?.queryItems = [
            URLQueryItem(name: "latitude", value: "\(rounded(latitude))"),
            URLQueryItem(name: "longitude", value: "\(rounded(longitude))"),
            URLQueryItem(name: "current", value: "temperature_2m,apparent_temperature,weather_code,is_day"),
            URLQueryItem(name: "hourly", value: "temperature_2m,weather_code,precipitation_probability,is_day"),
            URLQueryItem(name: "daily", value: "weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max"),
            URLQueryItem(name: "forecast_days", value: "\(maxDays)"),
            URLQueryItem(name: "timeformat", value: "unixtime"),
            URLQueryItem(name: "timezone", value: "auto"),
        ]
        return parts?.url
    }

    /// The answer to `request`. Hours and days with a missing value are left out.
    public init(openMeteo data: Data, now: Date) throws {
        let answer = try JSONDecoder().decode(Answer.self, from: data)
        date = now
        temperature = answer.current.temperature_2m
        apparent = answer.current.apparent_temperature
        code = answer.current.weather_code
        isDay = answer.current.is_day == 1
        let hourly = answer.hourly
        hours = Array(hourly.time.indices.compactMap { index -> Hour? in
            guard let temperature = hourly.temperature_2m[safe: index] ?? nil, let code = hourly.weather_code[safe: index] ?? nil else { return nil }
            let isDay = (hourly.is_day?[safe: index] ?? nil) != 0
            return Hour(start: Date(timeIntervalSince1970: hourly.time[index]), temperature: temperature, code: code, rain: hourly.precipitation_probability?[safe: index] ?? nil, isDay: isDay)
        }.filter { $0.start > now.addingTimeInterval(-3600) }.prefix(Self.maxHours))
        let daily = answer.daily
        days = Array(daily.time.indices.compactMap { index -> Day? in
            guard let code = daily.weather_code[safe: index] ?? nil, let low = daily.temperature_2m_min[safe: index] ?? nil,
                  let high = daily.temperature_2m_max[safe: index] ?? nil else { return nil }
            return Day(noon: Date(timeIntervalSince1970: daily.time[index] + 12 * 3600), code: code, low: low, high: high, rain: daily.precipitation_probability_max?[safe: index] ?? nil)
        }.prefix(Self.maxDays))
    }

    init(date: Date, temperature: Double, apparent: Double, code: Int, isDay: Bool, hours: [Hour], days: [Day]) {
        (self.date, self.temperature, self.apparent, self.code, self.isDay, self.hours, self.days) = (date, temperature, apparent, code, isDay, hours, days)
    }

    public func encoded() -> Data {
        var writer = ByteWriter()
        func time(_ date: Date) -> UInt64 { UInt64(max(0, date.timeIntervalSince1970 * 1000)) }
        func tenths(_ degrees: Double) -> Int { Int((max(-1000, min(1000, degrees)) * 10).rounded()) }
        func percent(_ value: Int?) -> Int { value.map { max(0, min(100, $0)) } ?? 0xFF }
        writer.u8(1)
        writer.u64(time(date))
        writer.u16(tenths(temperature))
        writer.u16(tenths(apparent))
        writer.u8(code)
        writer.u8(isDay ? 1 : 0)
        writer.u8(hours.count)
        for hour in hours {
            writer.u64(time(hour.start))
            writer.u16(tenths(hour.temperature))
            writer.u8(hour.isDay ? hour.code : hour.code | 0x80) // codes stop at 99
            writer.u8(percent(hour.rain))
        }
        writer.u8(days.count)
        for day in days {
            writer.u64(time(day.noon))
            writer.u8(day.code)
            writer.u16(tenths(day.low))
            writer.u16(tenths(day.high))
            writer.u8(percent(day.rain))
        }
        return writer.data
    }

    /// Named as in the answer.
    private struct Answer: Decodable {
        struct Current: Decodable {
            var temperature_2m: Double
            var apparent_temperature: Double
            var weather_code: Int
            var is_day: Int
        }

        struct Hourly: Decodable {
            var time: [Double]
            var temperature_2m: [Double?]
            var weather_code: [Int?]
            var precipitation_probability: [Int?]?
            var is_day: [Int?]?
        }

        struct Daily: Decodable {
            var time: [Double]
            var weather_code: [Int?]
            var temperature_2m_min: [Double?]
            var temperature_2m_max: [Double?]
            var precipitation_probability_max: [Int?]?
        }

        var current: Current
        var hourly: Hourly
        var daily: Daily
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}
