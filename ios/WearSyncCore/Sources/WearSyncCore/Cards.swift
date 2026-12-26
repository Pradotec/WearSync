import Foundation

/// A loyalty card or ticket: what its code says, and how it is drawn. Never a payment card.
public struct PassCard: Equatable, Sendable, Codable, Identifiable {
    /// The values are those of the protocol.
    public enum Format: Int, Sendable, Codable, CaseIterable {
        case qr = 1, aztec, pdf417, dataMatrix, code128, ean13, ean8, code39, itf
    }

    public var id: UUID
    public var name: String
    public var format: Format
    public var value: String

    public init(id: UUID = UUID(), name: String, format: Format, value: String) {
        (self.id, self.name, self.format, self.value) = (id, name, format, value)
    }

    /// Whether a code of this format can say this value.
    public var isValid: Bool {
        guard !value.isEmpty, value.utf8.count <= Self.maxValue else { return false }
        let digits = value.utf8.allSatisfy { (48...57).contains($0) }
        return switch format {
        case .qr, .aztec, .pdf417, .dataMatrix: true
        case .code128: value.utf8.count <= 80 && value.utf8.allSatisfy { $0 < 128 }
        case .code39: value.count <= 80 && value.allSatisfy { "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. $/+%".contains($0) }
        case .itf: digits && value.count.isMultiple(of: 2) && value.count <= 80
        case .ean13: digits && value.count == 13 && Self.hasCheckDigit(value)
        case .ean8: digits && value.count == 8 && Self.hasCheckDigit(value)
        }
    }

    /// What a number typed by hand most likely is: shops print EAN codes, which have a check digit.
    public static func likelyFormat(of value: String) -> Format? {
        [.ean13, .ean8].first { PassCard(name: "", format: $0, value: value).isValid }
    }

    static let maxValue = 1_000
    static let maxName = 40

    private static func hasCheckDigit(_ value: String) -> Bool {
        let weighted = value.reversed().enumerated().map { ($1.wholeNumberValue ?? 0) * ($0.isMultiple(of: 2) ? 1 : 3) }
        return weighted.reduce(0, +).isMultiple(of: 10)
    }
}

public enum PassCards {
    public static let maxCount = 30

    /// Replaces those of the watch.
    public static func encode(_ cards: [PassCard]) -> Data {
        let kept = cards.filter(\.isValid).prefix(maxCount)
        var writer = ByteWriter()
        writer.u16(kept.count)
        for card in kept {
            writer.u8(card.format.rawValue)
            writer.string(String(String.UnicodeScalarView(card.name.unicodeScalars.prefix(PassCard.maxName))))
            writer.string(card.value)
        }
        return writer.data
    }
}
