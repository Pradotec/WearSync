import Foundation

/// The user's day in Apple Health, all sources together, as shown on the watch. A missing value was not measured, or
/// is not shared with WearSync: HealthKit does not tell which.
public struct HealthSummary: Equatable, Sendable {
    public struct Heart: Equatable, Sendable {
        public var beatsPerMinute: Int
        public var date: Date

        public init(beatsPerMinute: Int, date: Date) {
            self.beatsPerMinute = beatsPerMinute
            self.date = date
        }
    }

    public var date: Date
    public var steps: Int?
    /// In metres, on foot.
    public var distance: Int?
    /// In kilocalories.
    public var activeEnergy: Int?
    public var heart: Heart?
    public var restingHeartRate: Int?
    public var sleep: Night?

    public init(date: Date, steps: Int? = nil, distance: Int? = nil, activeEnergy: Int? = nil, heart: Heart? = nil, restingHeartRate: Int? = nil, sleep: Night? = nil) {
        self.date = date
        self.steps = steps
        self.distance = distance
        self.activeEnergy = activeEnergy
        self.heart = heart
        self.restingHeartRate = restingHeartRate
        self.sleep = sleep
    }

    /// Erases the previous one from the watch.
    public static let none = Data([0])

    public func encoded() -> Data {
        var writer = ByteWriter()
        let present = [steps != nil, distance != nil, activeEnergy != nil, heart != nil, restingHeartRate != nil, sleep != nil]
        writer.u8(1 | present.enumerated().reduce(0) { $0 | ($1.element ? 2 << $1.offset : 0) })
        writer.time(date)
        for value in [steps, distance, activeEnergy] {
            if let value { writer.u32(UInt32(clamping: value)) }
        }
        if let heart {
            writer.u16(heart.beatsPerMinute)
            writer.time(heart.date)
        }
        if let restingHeartRate { writer.u16(restingHeartRate) }
        if let sleep {
            writer.time(sleep.start)
            writer.time(sleep.end)
            for duration in [sleep.asleep, sleep.deep, sleep.rem] { writer.u16(Int(duration / 60)) }
        }
        return writer.data
    }
}

/// The longest sleep among what one source recorded.
public struct Night: Equatable, Sendable {
    public struct Segment: Equatable, Sendable {
        public enum Stage: Sendable { case asleep, deep, rem }

        public var source: String
        public var stage: Stage
        public var start: Date
        public var end: Date

        public init(source: String, stage: Stage, start: Date, end: Date) {
            self.source = source
            self.stage = stage
            self.start = start
            self.end = end
        }
    }

    public var start: Date
    public var end: Date
    /// Without the time awake.
    public var asleep: TimeInterval
    /// Zero when the source does not tell stages.
    public var deep: TimeInterval
    public var rem: TimeInterval

    public init(start: Date, end: Date, asleep: TimeInterval, deep: TimeInterval = 0, rem: TimeInterval = 0) {
        self.start = start
        self.end = end
        self.asleep = asleep
        self.deep = deep
        self.rem = rem
    }

    /// A longer time awake separates a night from a nap.
    private static let gap: TimeInterval = 3 * 3600

    /// Two devices worn the same night must not add up, so only the source that saw the most sleep counts.
    public init?(_ segments: [Segment]) {
        let nights = Dictionary(grouping: segments.filter { $0.end > $0.start }, by: \.source).values.flatMap(Self.sleeps)
        guard let longest = nights.max(by: { $0.asleep < $1.asleep }) else { return nil }
        self = longest
    }

    private static func sleeps(_ segments: [Segment]) -> [Night] {
        var groups: [[Segment]] = []
        var end = Date.distantPast
        for segment in segments.sorted(by: { $0.start < $1.start }) {
            if groups.isEmpty || segment.start.timeIntervalSince(end) > gap { groups.append([]) }
            groups[groups.count - 1].append(segment)
            end = max(end, segment.end)
        }
        return groups.map { group in
            Night(
                start: group[0].start, end: group.map(\.end).max() ?? group[0].end, asleep: covered(group),
                deep: covered(group.filter { $0.stage == .deep }), rem: covered(group.filter { $0.stage == .rem })
            )
        }
    }

    /// The time covered by segments sorted by start, counting overlaps once.
    private static func covered(_ segments: [Segment]) -> TimeInterval {
        var end = Date.distantPast
        return segments.reduce(0) { total, segment in
            defer { end = max(end, segment.end) }
            return total + max(0, segment.end.timeIntervalSince(max(end, segment.start)))
        }
    }
}

private extension ByteWriter {
    mutating func time(_ date: Date) { u64(UInt64(max(0, date.timeIntervalSince1970 * 1000))) }
}
