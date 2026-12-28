import Foundation

/// The part of Internet messages (RFC 5322, MIME) that reading and answering mail needs.
struct MailMessage {
    /// Names in lower case, values unfolded and still encoded.
    private(set) var headers: [(name: String, value: String)] = []
    private(set) var body = Data()

    init(_ data: Data) {
        let bytes = [UInt8](data)
        var lines: [String] = []
        var at = 0
        while at < bytes.count {
            let end = bytes[at...].firstIndex(of: 10) ?? bytes.count
            var line = bytes[at..<end]
            if line.last == 13 { line = line.dropLast() }
            at = min(end + 1, bytes.count)
            if line.isEmpty { break }
            let text = String(bytes: line, encoding: .utf8) ?? String(bytes: line, encoding: .isoLatin1) ?? ""
            if let first = text.first, first == " " || first == "\t", !lines.isEmpty { lines[lines.count - 1] += " " + text.trimmingCharacters(in: .whitespaces) } else { lines.append(text) }
        }
        headers = lines.compactMap { line in
            guard let colon = line.firstIndex(of: ":") else { return nil }
            return (line[..<colon].lowercased(), line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces))
        }
        body = Data(bytes[at...])
    }

    subscript(name: String) -> String? { headers.first { $0.name == name }?.value }

    /// What a person would read: the plain text, or the HTML without its tags. Nil when there is neither.
    var text: String? { found(depth: 0)?.text }

    private func found(depth: Int) -> (text: String, isPlain: Bool)? {
        let (type, parameters) = Self.parameters(self["content-type"] ?? "text/plain")
        if self["content-disposition"]?.lowercased().hasPrefix("attachment") == true { return nil }
        if type.hasPrefix("multipart/"), let boundary = parameters["boundary"], depth < 8 {
            var best: (text: String, isPlain: Bool)?
            for part in Self.parts(body, boundary) {
                guard let next = MailMessage(part).found(depth: depth + 1) else { continue }
                if next.isPlain, !next.text.isEmpty { return next }
                best = best ?? next
            }
            return best
        }
        guard type == "text/plain" || type == "text/html" else { return nil }
        let decoded = switch (self["content-transfer-encoding"] ?? "").lowercased() {
        case "base64": Data(base64Encoded: body, options: .ignoreUnknownCharacters) ?? Self.cutBase64(body)
        case "quoted-printable": Self.quotedPrintable(body, underscores: false)
        default: body
        }
        let text = Self.string(decoded, parameters["charset"])
        return type == "text/html" ? (Self.plain(html: text), false) : (Self.tidy(text), true)
    }

    // MARK: Pieces

    static func parameters(_ value: String) -> (String, [String: String]) {
        var pieces = [""]
        var isQuoted = false
        for character in value {
            if character == "\"" { isQuoted.toggle() } else if character == ";", !isQuoted { pieces.append("") } else { pieces[pieces.count - 1].append(character) }
        }
        let pairs = pieces.dropFirst().compactMap { piece -> (String, String)? in
            guard let equals = piece.firstIndex(of: "=") else { return nil }
            return (piece[..<equals].trimmingCharacters(in: .whitespaces).lowercased(), piece[piece.index(after: equals)...].trimmingCharacters(in: .whitespaces))
        }
        return (pieces[0].trimmingCharacters(in: .whitespaces).lowercased(), Dictionary(pairs, uniquingKeysWith: { first, _ in first }))
    }

    private static func parts(_ body: Data, _ boundary: String) -> [Data] {
        let mark = Data("--\(boundary)".utf8)
        var parts: [Data] = []
        var start: Data.Index?
        var at = body.startIndex
        while let found = body.range(of: mark, in: at..<body.endIndex) {
            // Only at the beginning of a line.
            let isLine = found.lowerBound == body.startIndex || body[found.lowerBound - 1] == 10
            at = found.upperBound
            guard isLine else { continue }
            if let start, start < found.lowerBound { parts.append(body[start..<found.lowerBound]) }
            if body[found.upperBound...].starts(with: Data("--".utf8)) { return parts }
            start = body[found.upperBound...].firstIndex(of: 10).map { $0 + 1 }
        }
        // Only the beginning of a long message is read, so the last part may have no end.
        if let start, start < body.endIndex { parts.append(body[start...]) }
        return parts
    }

    private static func cutBase64(_ data: Data) -> Data {
        let clean = data.filter { $0 > 32 }
        return Data(base64Encoded: clean.prefix(clean.count / 4 * 4), options: .ignoreUnknownCharacters) ?? Data()
    }

    static func quotedPrintable(_ data: Data, underscores: Bool) -> Data {
        let bytes = [UInt8](data)
        var result = Data()
        var at = 0
        while at < bytes.count {
            defer { at += 1 }
            if underscores, bytes[at] == 95 { result.append(32); continue }
            guard bytes[at] == 61 else { result.append(bytes[at]); continue }
            if at + 2 < bytes.count, let value = UInt8(String(bytes: bytes[at + 1...at + 2], encoding: .ascii) ?? "", radix: 16) {
                result.append(value)
                at += 2
            } else if at + 1 < bytes.count, bytes[at + 1] == 10 { at += 1 } else if at + 2 < bytes.count, bytes[at + 1] == 13 { at += 2 } else { result.append(61) }
        }
        return result
    }

    static func string(_ data: Data, _ charset: String?) -> String {
        let encoding: String.Encoding = switch (charset ?? "utf-8").lowercased() {
        case "iso-8859-1", "iso-8859-15", "latin1": .isoLatin1
        case "windows-1252", "cp1252": .windowsCP1252
        case "iso-8859-2": .isoLatin2
        case "windows-1250": .windowsCP1250
        case "windows-1251": .windowsCP1251
        case "utf-16": .utf16
        case "iso-2022-jp": .iso2022JP
        case "shift_jis": .shiftJIS
        case "euc-jp": .japaneseEUC
        default: .utf8
        }
        // Only the beginning of the message may have been read, and end in the middle of a letter.
        return String(data: data, encoding: encoding) ?? String(decoding: data, as: UTF8.self)
    }

    /// Words such as `=?utf-8?Q?=C3=89t=C3=A9?=` in headers.
    static func decoded(_ header: String) -> String {
        var result = ""
        var rest = Substring(header)
        var afterWord = false
        while let start = rest.range(of: "=?") {
            let before = rest[..<start.lowerBound]
            let pieces = rest[start.upperBound...].split(separator: "?", maxSplits: 3, omittingEmptySubsequences: false)
            guard pieces.count == 4, pieces[3].hasPrefix("="), ["b", "q"].contains(pieces[1].lowercased()) else {
                result += rest[..<start.upperBound]
                rest = rest[start.upperBound...]
                afterWord = false
                continue
            }
            // Spaces between two such words do not count.
            if !(afterWord && before.allSatisfy(\.isWhitespace)) { result += before }
            let content = Data(pieces[2].utf8)
            let bytes = pieces[1].lowercased() == "b" ? Data(base64Encoded: content, options: .ignoreUnknownCharacters) ?? cutBase64(content) : quotedPrintable(content, underscores: true)
            result += string(bytes, String(pieces[0].split(separator: "*").first ?? ""))
            rest = pieces[3].dropFirst()
            afterWord = true
        }
        return result + rest
    }

    /// `Élodie <elodie@example.org>`: the name, if any, and the address.
    static func person(_ header: String) -> (name: String, address: String) {
        guard let open = header.lastIndex(of: "<"), let close = header[open...].firstIndex(of: ">") else {
            let address = header.trimmingCharacters(in: .whitespaces)
            return (address, address)
        }
        let address = header[header.index(after: open)..<close].trimmingCharacters(in: .whitespaces)
        let name = decoded(header[..<open].trimmingCharacters(in: CharacterSet(charactersIn: "\" \t"))).trimmingCharacters(in: CharacterSet(charactersIn: "\" \t"))
        return (name.isEmpty ? address : name, address)
    }

    static func plain(html: String) -> String {
        func remove(_ pattern: String, in text: String, with new: String = "") -> String {
            text.replacingOccurrences(of: pattern, with: new, options: [.regularExpression, .caseInsensitive])
        }
        var text = remove(#"<!--[\s\S]*?-->"#, in: html)
        text = remove(#"<(script|style|head|title)\b[\s\S]*?</\1\s*>"#, in: text)
        text = remove(#"\s+"#, in: text, with: " ")
        text = remove(#"<br\s*/?>|</(p|div|tr|li|h[1-6]|table|blockquote)\s*>"#, in: text, with: "\n")
        text = remove(#"<[^>]*>?"#, in: text)
        return tidy(entities(text))
    }

    private static func entities(_ text: String) -> String {
        let names = ["amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ", "eacute": "é", "egrave": "è", "ecirc": "ê", "agrave": "à", "acirc": "â", "ccedil": "ç",
                     "ugrave": "ù", "ucirc": "û", "ocirc": "ô", "icirc": "î", "iuml": "ï", "euml": "ë", "Eacute": "É", "Agrave": "À", "oelig": "œ", "euro": "€", "rsquo": "’", "lsquo": "‘",
                     "ldquo": "“", "rdquo": "”", "laquo": "«", "raquo": "»", "hellip": "…", "ndash": "–", "mdash": "—", "zwnj": "", "copy": "©"]
        var result = ""
        var rest = Substring(text)
        while let mark = rest.firstIndex(of: "&") {
            result += rest[..<mark]
            let after = rest.index(after: mark)
            guard let end = rest[after...].prefix(12).firstIndex(of: ";") else {
                result += "&"
                rest = rest[after...]
                continue
            }
            let name = rest[after..<end]
            let number = name.hasPrefix("#x") || name.hasPrefix("#X") ? UInt32(name.dropFirst(2), radix: 16) : name.hasPrefix("#") ? UInt32(name.dropFirst()) : nil
            if let letter = number.flatMap(Unicode.Scalar.init).map(String.init) ?? names[String(name)] {
                result += letter
                rest = rest[rest.index(after: end)...]
            } else {
                result += "&"
                rest = rest[after...]
            }
        }
        return result + rest
    }

    /// Without the invisible letters and empty lines that newsletters are full of.
    private static func tidy(_ text: String) -> String {
        let invisible: Set<Unicode.Scalar> = ["\u{200B}", "\u{200C}", "\u{200D}", "\u{034F}", "\u{FEFF}", "\u{00AD}", "\u{2007}"]
        let clean = String(String.UnicodeScalarView(text.unicodeScalars.filter { !invisible.contains($0) }))
        var lines: [String] = []
        for line in clean.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
            let line = line.trimmingCharacters(in: .whitespaces)
            if !line.isEmpty || lines.last?.isEmpty == false { lines.append(line) }
        }
        return lines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
