import Foundation

/// Kinds of health data. The unit is part of the definition; see protocol/specification.md.
public enum HealthKind: Int, CaseIterable, Sendable, Codable {
    case heartRate = 1, steps, distance, floors, activeEnergy, restingHeartRate, oxygenSaturation, sleep, workout
    /// Recorded by WearSync itself, with its details.
    case recordedWorkout
    case vo2Max, respiratoryRate
    /// In minutes, and in millilitres: what the wearer told the watch.
    case mindfulness, water

    var bit: UInt32 { 1 << UInt32(rawValue - 1) }

    static func mask(_ kinds: Set<HealthKind>) -> UInt32 { kinds.reduce(0) { $0 | $1.bit } }
    static func from(mask: UInt32) -> Set<HealthKind> { Set(allCases.filter { mask & $0.bit != 0 }) }
}

/// A measurement, instantaneous when both dates are equal.
public struct Quantity: Equatable, Sendable {
    public var start: UInt64
    public var end: UInt64
    public var value: Double

    public init(start: UInt64, end: UInt64, value: Double) {
        self.start = start
        self.end = end
        self.value = value
    }
}

public enum SleepStage: Int, Sendable { case asleep, awake, light, deep, rem }

public struct SleepSegment: Equatable, Sendable {
    public var stage: SleepStage
    public var start: UInt64
    public var end: UInt64
}

/// `detailed` is true for a session recorded by a sleep tracker, false when the watch only knows whether
/// its wearer sleeps. The first replaces the second.
public struct SleepSession: Equatable, Sendable {
    public var id: String
    public var version: UInt64
    public var detailed: Bool
    public var segments: [SleepSegment]
}

public enum WorkoutActivity: Int, Sendable {
    case other, walking, running, cycling, swimming, strength, yoga, hiking, elliptical, rowing, hiit, stairs
    case dancing, pilates, tennis, football, basketball
}

public struct Workout: Equatable, Sendable {
    public var id: String
    public var version: UInt64
    public var activity: WorkoutActivity
    public var start: UInt64
    public var end: UInt64
}

/// Records of one kind, saved and acknowledged together.
public struct HealthBatch: Equatable, Sendable {
    public enum Records: Equatable, Sendable {
        case quantities(HealthKind, [Quantity])
        case sleep([SleepSession])
        case workouts([Workout])
        case recorded(RecordedWorkout)
    }

    /// Given by the watch, returned in the acknowledgement.
    public let id: UInt64
    public let records: Records

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        id = try reader.u64()
        guard let kind = HealthKind(rawValue: try reader.u8()) else { throw WireError("unknown health kind") }
        let count = try reader.u16()
        switch kind {
        case .sleep:
            records = .sleep(try (0..<count).map { _ in
                let id = try reader.string()
                let version = try reader.u64()
                let detailed = try reader.u8() == 1
                let segments = try (0..<(try reader.u16())).map { _ in
                    SleepSegment(stage: SleepStage(rawValue: try reader.u8()) ?? .asleep, start: try reader.u64(), end: try reader.u64())
                }
                return SleepSession(id: id, version: version, detailed: detailed, segments: segments)
            })
        case .workout:
            records = .workouts(try (0..<count).map { _ in
                Workout(
                    id: try reader.string(), version: try reader.u64(),
                    activity: WorkoutActivity(rawValue: try reader.u8()) ?? .other,
                    start: try reader.u64(), end: try reader.u64()
                )
            })
        case .recordedWorkout:
            guard count == 1 else { throw WireError("one workout per batch") }
            records = .recorded(try RecordedWorkout(reading: &reader))
        default:
            records = .quantities(kind, try (0..<count).map { _ in
                Quantity(start: try reader.u64(), end: try reader.u64(), value: Double(bitPattern: try reader.u64()))
            })
        }
    }

    public var acknowledgement: Data {
        var writer = ByteWriter()
        writer.u64(id)
        return writer.data
    }

    /// Asks the watch for the kinds that can be written to Apple Health.
    public static func request(_ kinds: Set<HealthKind>) -> Data {
        var writer = ByteWriter()
        writer.u32(HealthKind.mask(kinds))
        return writer.data
    }
}

/// What the watch can and may measure, and how many batches wait on it.
public struct HealthStatus: Equatable, Sendable {
    public enum SleepSource: Int, Sendable { case none, systemState, sessions }

    public var available: Set<HealthKind>
    public var permitted: Set<HealthKind>
    public var sleep: SleepSource
    public var pending: Int

    public init(decoding data: Data) throws {
        var reader = ByteReader(data)
        available = HealthKind.from(mask: try reader.u32())
        permitted = HealthKind.from(mask: try reader.u32())
        sleep = SleepSource(rawValue: try reader.u8()) ?? .none
        pending = Int(try reader.u32())
    }
}
