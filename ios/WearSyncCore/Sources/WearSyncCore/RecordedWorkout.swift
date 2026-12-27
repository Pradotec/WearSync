import Foundation

/// A place on the way. Altitude is NaN when unknown, accuracy a radius; both in metres.
public struct TrackPoint: Equatable, Sendable {
    public var time: UInt64
    public var latitude: Double
    public var longitude: Double
    public var altitude: Double
    public var accuracy: Double
}

public struct Pause: Equatable, Sendable {
    public var start: UInt64
    public var end: UInt64
}

/// A workout recorded by WearSync on the watch.
public struct RecordedWorkout: Equatable, Sendable {
    public var id: String
    public var activity: WorkoutActivity
    public var isIndoor: Bool
    public var start: UInt64
    public var end: UInt64
    public var pauses: [Pause]
    /// Kilocalories, including those the body burns at rest: see `activeEnergy(weight:)`.
    public var energy: [Quantity]
    /// Metres.
    public var distance: [Quantity]
    /// Beats per minute, instantaneous.
    public var heartRate: [Quantity]
    public var route: [TrackPoint]
    /// Metres climbed in all, 0 when the watch did not measure it.
    public var ascent: Double = 0

    init(reading reader: inout ByteReader) throws {
        id = try reader.string()
        activity = WorkoutActivity(rawValue: try reader.u8()) ?? .other
        isIndoor = try reader.u8() & 1 != 0
        let origin = try reader.u64()
        start = origin
        end = try reader.u64()

        func many<T>(_ read: (inout ByteReader) throws -> T) throws -> [T] {
            let count = try reader.u16()
            var items: [T] = []
            for _ in 0..<count { items.append(try read(&reader)) }
            return items
        }
        func time(_ reader: inout ByteReader) throws -> UInt64 {
            let (sum, overflow) = origin.addingReportingOverflow(UInt64(try reader.u32()))
            guard !overflow else { throw WireError("time out of range") }
            return sum
        }
        func float(_ reader: inout ByteReader) throws -> Double { Double(Float(bitPattern: try reader.u32())) }
        func degrees(_ reader: inout ByteReader) throws -> Double { Double(Int32(bitPattern: try reader.u32())) / 1e7 }
        func sum(_ reader: inout ByteReader) throws -> Quantity {
            Quantity(start: try time(&reader), end: try time(&reader), value: try float(&reader))
        }

        pauses = try many { Pause(start: try time(&$0), end: try time(&$0)) }
        energy = try many(sum)
        distance = try many(sum)
        heartRate = try many {
            let at = try time(&$0)
            return Quantity(start: at, end: at, value: try float(&$0))
        }
        route = try many {
            TrackPoint(
                time: try time(&$0), latitude: try degrees(&$0), longitude: try degrees(&$0),
                altitude: try float(&$0), accuracy: try float(&$0)
            )
        }
        if reader.remaining >= 4 { ascent = try float(&reader) }
    }

    /// The energy above rest, by the usual definition of rest: one kilocalorie per kilogram and hour.
    public func activeEnergy(weight: Double) -> [Quantity] {
        energy.compactMap { part in
            guard part.end > part.start else { return nil }
            let hours = Double(part.end - part.start) / 3_600_000
            let active = part.value - weight * hours
            return active > 0 ? Quantity(start: part.start, end: part.end, value: active) : nil
        }
    }
}
