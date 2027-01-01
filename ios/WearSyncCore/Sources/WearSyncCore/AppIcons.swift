import Foundation

/// The App Store tells the icon of an app from its identifier, without an account. iOS itself gives no icon to an accessory.
public enum AppIcons {
    /// What the App Store takes at once.
    public static let maxPerRequest = 100
    public static let maxBytes = 40_000

    public static func request(_ apps: [String], country: String?) -> URL? {
        let known = apps.filter(isIdentifier).prefix(maxPerRequest)
        guard !known.isEmpty else { return nil }
        var parts = URLComponents(string: "https://itunes.apple.com/lookup")
        parts?.queryItems = [URLQueryItem(name: "bundleId", value: known.joined(separator: ",")), URLQueryItem(name: "country", value: country ?? "US"), URLQueryItem(name: "limit", value: "\(maxPerRequest)")]
        return parts?.url
    }

    /// Identifier of each app found, and where its icon is: on Apple's own servers, or nowhere.
    public static func addresses(_ answer: Data) throws -> [String: URL] {
        struct Answer: Decodable {
            struct App: Decodable {
                var bundleId: String?
                var artworkUrl100: String?
            }

            var results: [App]
        }
        var found: [String: URL] = [:]
        for app in try JSONDecoder().decode(Answer.self, from: answer).results {
            guard let name = app.bundleId, let text = app.artworkUrl100, let url = URL(string: text.replacingOccurrences(of: "100x100bb", with: "128x128bb")),
                  url.scheme == "https", url.host()?.hasSuffix(".mzstatic.com") == true else { continue }
            found[name] = url
        }
        return found
    }

    static func isIdentifier(_ text: String) -> Bool {
        !text.isEmpty && text.utf8.count <= 155 && text.unicodeScalars.allSatisfy { $0.isASCII && ($0.properties.isAlphabetic || ("0"..."9").contains($0) || $0 == "." || $0 == "-") }
    }

    /// The payload of APP_ICON_REQUEST.
    public static func requested(_ payload: Data) throws -> String {
        var reader = ByteReader(payload)
        return try reader.string()
    }

    /// Without an image, there is none.
    public static func encode(_ app: String, _ image: Data?) -> Data {
        var writer = ByteWriter()
        writer.string(app)
        return writer.data + (image.flatMap { $0.count <= maxBytes ? $0 : nil } ?? Data())
    }

    /// Erases those of the watch.
    public static let none = Data([0, 0])
}
