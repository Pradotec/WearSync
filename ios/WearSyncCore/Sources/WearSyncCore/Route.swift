import Foundation
#if canImport(FoundationXML)
import FoundationXML
#endif

/// A way to follow during a workout, from a GPX file.
public struct Route: Equatable, Sendable, Codable, Identifiable {
    public struct Point: Equatable, Sendable, Codable {
        public var latitude, longitude: Double
        public init(_ latitude: Double, _ longitude: Double) { (self.latitude, self.longitude) = (latitude, longitude) }
    }

    public var id: UUID
    public var name: String
    public var points: [Point]

    public init(id: UUID = UUID(), name: String, points: [Point]) { (self.id, self.name, self.points) = (id, name, points) }

    public var metres: Double { zip(points, points.dropFirst()).reduce(0) { $0 + Self.distance($1.0, $1.1) } }

    /// The tracks of a GPX file, or its routes when it has no track. Nil when it has neither.
    public init?(gpx: Data, name fallback: String) {
        let reader = GPXReader()
        let parser = XMLParser(data: gpx)
        parser.delegate = reader
        // A file cut short still has a beginning, but following half a way would mislead.
        guard parser.parse() else { return nil }
        let found = reader.track.count >= 2 ? reader.track : reader.route
        guard found.count >= 2 else { return nil }
        let name = reader.name.trimmingCharacters(in: .whitespacesAndNewlines)
        self.init(name: name.isEmpty ? fallback : name, points: Self.simplified(found))
    }

    static let maxPoints = 500

    /// The same way with fewer points: those a straight line would miss by a few metres stay.
    static func simplified(_ points: [Point]) -> [Point] {
        var tolerance = 3.0
        var kept = reduced(points, tolerance)
        while kept.count > maxPoints {
            tolerance *= 1.5
            kept = reduced(points, tolerance)
        }
        return kept
    }

    /// Douglas and Peucker's algorithm.
    private static func reduced(_ points: [Point], _ tolerance: Double) -> [Point] {
        var keep = Array(repeating: false, count: points.count)
        keep[0] = true
        keep[points.count - 1] = true
        var parts = [(0, points.count - 1)]
        while let (first, last) = parts.popLast() {
            guard last - first > 1 else { continue }
            var (worst, index) = (tolerance, -1)
            for i in (first + 1)..<last {
                let away = distance(points[i], from: points[first], to: points[last])
                if away > worst { (worst, index) = (away, i) }
            }
            guard index > 0 else { continue }
            keep[index] = true
            parts += [(first, index), (index, last)]
        }
        return zip(points, keep).filter(\.1).map(\.0)
    }

    private static func offset(_ point: Point, _ origin: Point) -> (x: Double, y: Double) {
        var east = point.longitude - origin.longitude
        if east > 180 { east -= 360 } else if east < -180 { east += 360 }
        return (east * 111_320 * cos(origin.latitude * .pi / 180), (point.latitude - origin.latitude) * 111_320)
    }

    private static func distance(_ a: Point, _ b: Point) -> Double {
        let gap = offset(b, a)
        return hypot(gap.x, gap.y)
    }

    private static func distance(_ point: Point, from start: Point, to end: Point) -> Double {
        let (p, line) = (offset(point, start), offset(end, start))
        let square = line.x * line.x + line.y * line.y
        let part = square == 0 ? 0 : min(max((p.x * line.x + p.y * line.y) / square, 0), 1)
        return hypot(p.x - part * line.x, p.y - part * line.y)
    }
}

public enum Routes {
    public static let maxCount = 10

    /// Replaces those of the watch.
    public static func encode(_ routes: [Route]) -> Data {
        var writer = ByteWriter()
        let kept = routes.prefix(maxCount)
        writer.u16(kept.count)
        for route in kept {
            writer.string(String(String.UnicodeScalarView(route.name.unicodeScalars.prefix(60))))
            writer.u16(route.points.count)
            for point in route.points {
                for value in [point.latitude, point.longitude] { writer.u32(UInt32(bitPattern: Int32((value * 1e6).rounded()))) }
            }
        }
        return writer.data
    }
}

private final class GPXReader: NSObject, XMLParserDelegate {
    var name = ""
    var track: [Route.Point] = []
    var route: [Route.Point] = []
    private var path: [String] = []

    func parser(_ parser: XMLParser, didStartElement element: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String]) {
        path.append(element.split(separator: ":").last.map(String.init) ?? element)
        guard path.last == "trkpt" || path.last == "rtept", let latitude = attributes["lat"].flatMap(Double.init), let longitude = attributes["lon"].flatMap(Double.init),
              abs(latitude) <= 90, abs(longitude) <= 180 else { return }
        if path.last == "trkpt" { track.append(.init(latitude, longitude)) } else { route.append(.init(latitude, longitude)) }
    }

    func parser(_ parser: XMLParser, didEndElement element: String, namespaceURI: String?, qualifiedName: String?) { path.removeLast() }

    /// Of the track, the route or the file, whichever comes first; never of a point.
    func parser(_ parser: XMLParser, foundCharacters text: String) {
        guard path.last == "name", let parent = path.dropLast().last, ["trk", "rte", "metadata"].contains(parent) else { return }
        if owner == nil || owner == parent { owner = parent; name += text }
    }

    private var owner: String?
}
