import Darwin
import Foundation

enum PayloadKind: String, Codable {
    case web = "Web link"
    case text = "Plain text"
    case wifi = "Wi-Fi network"
    case contact = "Contact card"
    case phone = "Phone number"
    case sms = "Text message"
    case email = "Email"
    case other = "Other QR action"
}

enum Severity: Int {
    case info, caution, warning

    var label: String {
        switch self {
        case .info: "Information"
        case .caution: "Caution"
        case .warning: "Warning"
        }
    }
}

struct Fact: Equatable {
    let label: String
    let value: String

    init(_ label: String, _ value: String) {
        self.label = label
        self.value = value
    }
}

struct Finding: Identifiable {
    let id: String
    let severity: Severity
    let explanation: String
    let why: String
    let detail: String?

    init(_ id: String, _ severity: Severity, _ explanation: String, _ why: String, detail: String? = nil) {
        self.id = id
        self.severity = severity
        self.explanation = explanation
        self.why = why
        self.detail = detail
    }
}

enum WifiSecurity: Equatable {
    case open, wpa2, wpa3
}

// Candidates are rule-engine results. The iOS interface decides which actions it can offer.
enum Handoff: Equatable {
    case web(URL)
    case dial(String)
    case sms(number: String, body: String?)
    case email(address: String, subject: String?, body: String?)
    case wifi(ssid: String, security: WifiSecurity, password: String, hidden: Bool)
}

struct Report {
    let raw: String
    let kind: PayloadKind
    let facts: [Fact]
    let findings: [Finding]
    let action: Handoff?

    var summary: String {
        let highest = findings.map(\.severity).max { $0.rawValue < $1.rawValue }
        if let highest, highest != .info { return highest.label }
        return findings.contains { $0.id == "clean" } ? "No common risk patterns found" : "Information"
    }
}

enum Payload {
    private static let shorteners: Set<String> = [
        "bit.ly", "t.co", "tinyurl.com", "tiny.cc", "goo.gl", "ow.ly", "buff.ly", "is.gd",
        "cutt.ly", "rebrand.ly", "rb.gy", "shorturl.at", "lnkd.in", "amzn.to", "youtu.be",
        "s.id", "t.ly", "dub.sh", "adf.ly", "bitly.com", "trib.al", "surl.li", "linktr.ee"
    ]
    private static let cautionTLDs: Set<String> = ["zip", "mov", "top", "tk", "ml", "ga", "cf", "gq", "rest", "click"]
    private static let trackingKeys: Set<String> = [
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "ttclid", "twclid",
        "igshid", "igsh", "mc_cid", "mc_eid", "_ga", "_gl", "yclid", "li_fat_id"
    ]
    private static let lookalikeTLDs: Set<String> = ["corn", "c0m", "coｍ", "nеt", "оrg"]

    static func inspect(_ raw: String) -> Report {
        let (prefix, rest) = split(raw, at: ":")
        if raw.uppercased().hasPrefix("BEGIN:VCARD") || prefix.lowercased() == "mecard" && rest != nil {
            return information(raw, .contact, "This code contains a contact card.",
                               "A contact card can hold a name, phone numbers and other personal details. Review the text before copying it.")
        }
        if let rest, matches(prefix, "[A-Za-z][A-Za-z0-9+.-]*") {
            switch prefix.lowercased() {
            case "http", "https": return web(raw, scheme: prefix.lowercased(), rest: rest)
            case "wifi": return wifi(raw, rest: rest)
            case "tel": return dial(raw, rest: rest)
            case "sms": return sms(raw, rest: rest, isSMSTO: false)
            case "smsto": return sms(raw, rest: rest, isSMSTO: true)
            case "mailto": return email(raw, rest: rest)
            default:
                return information(raw, .other, "This code asks an app to handle a special address.",
                                   "Special addresses can tell another app to do something. QRCheck leaves this one as text.",
                                   severity: .caution)
            }
        }
        return information(raw, .text, "This code contains plain text.", "Read it like a note. It may still ask you to do something.")
    }

    private struct WebAddress {
        let originalHost: String
        let host: String
        let port: String
        let tail: String
        let numeric: Bool
        let canOpen: Bool
    }

    private static func web(_ raw: String, scheme: String, rest: String) -> Report {
        var findings: [Finding] = []
        var facts: [Fact] = []
        var action: Handoff?
        var query: String?

        if let address = webAddress(rest) {
            let host = address.host.hasSuffix(".") ? String(address.host.dropLast()) : address.host
            let labels = host.components(separatedBy: ".")
            let ending = labels.last ?? ""
            let original = address.originalHost.replacingOccurrences(of: "[。．｡]", with: ".", options: .regularExpression)
            let originalEnding = original.trimmingCharacters(in: CharacterSet(charactersIn: "."))
                .components(separatedBy: ".").last?.lowercased() ?? ""
            let candidate = "\(scheme)://\(address.host)\(address.port)\(address.tail)"
            if address.canOpen, let url = URL(string: candidate, encodingInvalidCharacters: false),
               url.absoluteString.utf8.elementsEqual(candidate.utf8), url.user == nil, url.password == nil {
                action = .web(url)
            }
            facts.append(Fact("Website address", address.host + address.port))
            query = split(split(address.tail, at: "#").0, at: "?").1
            if shorteners.contains(where: { host == $0 || host.hasSuffix("." + $0) }) {
                findings.append(Finding("shortener", .caution,
                    "This link is shortened. You can't see where it really goes unless you check it.",
                    "Short links hide the next address. If you expected a specific website, ask for its full address."))
            }
            if labels.contains(where: { $0.hasPrefix("xn--") }) || !isASCII(address.originalHost) ||
                lookalikeTLDs.contains(ending) || lookalikeTLDs.contains(originalEnding) {
                findings.append(Finding("idn", .caution,
                    "This web address may be pretending to be a site you know.",
                    "Some letters look alike across languages. Names starting with xn-- are written in a form browsers may display with those letters. Check the whole address. Many genuine sites use these names."))
            }
            if address.numeric {
                findings.append(Finding("ip", .warning, "This link uses a number as its web address.",
                    "A numbered address (an IP address) gives you no site name to check. Some home networks and work tools use them."))
            }
            if cautionTLDs.contains(ending) {
                findings.append(Finding("tld", .caution, "The web address ends in .\(ending).",
                    "This ending can be used by genuine sites. It can also make a link look familiar or like a file name. Check who gave you the code."))
            }
            if action == nil {
                findings.append(Finding("web-copy-only", .caution, "You can copy this address as text.",
                    "Some browsers may read this address differently. Check the full text and where the code came from."))
            }
        } else {
            findings.append(Finding("web-format", .warning, "This web address is hard to read safely.",
                "The address uses a format that can hide or change the destination. QRCheck offers this one as text."))
        }

        var seen: Set<String> = []
        let tracking = (query ?? "").split(whereSeparator: { $0 == "&" || $0 == ";" }).compactMap { field -> String? in
            guard let name = split(String(field), at: "=").0.removingPercentEncoding else { return nil }
            let key = name.lowercased()
            guard key.hasPrefix("utm_") || trackingKeys.contains(key), seen.insert(key).inserted else { return nil }
            return name
        }
        if !tracking.isEmpty {
            findings.append(Finding("tracking", .info, "This link has tracking tags.",
                "Tracking tags can tell a site which poster, ad or message brought you there.", detail: tracking.joined(separator: ", ")))
        }
        if scheme == "https" {
            findings.append(Finding("https", .info, "This address uses HTTPS.",
                "Encryption means the connection is private. It does not mean the website is trustworthy."))
        } else {
            findings.append(Finding("http", .caution, "This address starts with HTTP.",
                "An HTTP connection may have no encryption. Keep passwords and payment details out of it."))
        }
        findings.append(Finding("redirects", .info,
            "The app can't see where this address goes after redirects.",
            "A site can send your browser to another address. Check the address again before entering personal details."))
        if findings.allSatisfy({ $0.id == "https" || $0.id == "redirects" }) {
            findings.insert(Finding("clean", .info,
                "No common risk patterns found. Still check the address yourself before opening it.",
                "QRCheck checks patterns in the text. Anyone can make a QR code, so check where it came from."), at: 0)
        }
        return Report(raw: raw, kind: .web, facts: facts, findings: findings, action: action)
    }

    private static func webAddress(_ rest: String) -> WebAddress? {
        guard rest.hasPrefix("//"), !rest.contains("\\"),
              !rest.unicodeScalars.contains(where: { isControl($0) || CharacterSet.whitespacesAndNewlines.contains($0) }),
              !matchesAny(rest, "%(?![0-9A-Fa-f]{2})") else { return nil }
        let body = rest.dropFirst(2)
        let end = body.firstIndex { "/?#".contains($0) } ?? body.endIndex
        let authority = String(body[..<end])
        let tail = String(body[end...])
        guard !authority.isEmpty, !authority.contains("@"), !authority.contains("%") else { return nil }

        if authority.hasPrefix("[") {
            guard let close = authority.firstIndex(of: "]") else { return nil }
            let host = String(authority[...close]).lowercased()
            let port = String(authority[authority.index(after: close)...])
            var address = in6_addr()
            let inside = String(host.dropFirst().dropLast())
            guard inside.withCString({ inet_pton(AF_INET6, $0, &address) }) == 1, validPort(port) else { return nil }
            return WebAddress(originalHost: host, host: host, port: port, tail: tail, numeric: true, canOpen: true)
        }

        let (original, portDigits) = split(authority, at: ":")
        let port = portDigits.map { ":" + $0 } ?? ""
        guard !original.isEmpty, validPort(port) else { return nil }
        let ascii = isASCII(original)
        let international = ascii ? nil : URL(string: "https://" + original)?.host(percentEncoded: true)
        let asciiSpelling = international?.lowercased()
        let host = asciiSpelling.flatMap { isDNSHost($0) ? $0 : nil } ?? original.lowercased()
        if ascii, !isDNSHost(host) { return nil }
        let labels = (host.hasSuffix(".") ? String(host.dropLast()) : host).components(separatedBy: ".")
        let numeric = matches(labels.last ?? "", "(?:[0-9]+|0x[0-9a-f]*)")
        let dottedDecimal = labels.count == 4 && labels.allSatisfy {
            matches($0, "0|[1-9][0-9]{0,2}") && (Int($0) ?? 256) <= 255
        }
        let canOpen = ascii && labels.count >= 2 && !host.hasSuffix(".") && (!numeric || dottedDecimal)
        return WebAddress(originalHost: original, host: host, port: port, tail: tail, numeric: numeric, canOpen: canOpen)
    }

    private static func isDNSHost(_ host: String) -> Bool {
        let name = host.hasSuffix(".") ? String(host.dropLast()) : host
        return host.utf8.count <= 254 && name.components(separatedBy: ".").allSatisfy {
            matches($0, "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
        }
    }

    private static func validPort(_ port: String) -> Bool {
        if port.isEmpty { return true }
        let digits = String(port.dropFirst())
        guard port.hasPrefix(":"), matches(digits, "[0-9]+"), let number = Int(digits) else { return false }
        return (1...65535).contains(number)
    }

    private static func dial(_ raw: String, rest: String) -> Report {
        let number = rest.removingPercentEncoding
        let action = number.flatMap { isPhone($0) ? Handoff.dial($0) : nil }
        return handoff(raw, .phone, number.map { [Fact("Number", $0)] } ?? [], action,
                       "This code contains a phone number.", "Check the number before copying it or placing a call yourself.")
    }

    private static func sms(_ raw: String, rest: String, isSMSTO: Bool) -> Report {
        let (recipient, tail) = split(rest, at: isSMSTO ? ":" : "?")
        let number = recipient.removingPercentEncoding
        let fields = isSMSTO ? nil : headers(tail ?? "", allowed: ["body"])
        let body = isSMSTO ? tail?.removingPercentEncoding : fields?["body"]
        let supported = isSMSTO ? tail == nil || body != nil : fields != nil
        let action = number.flatMap { supported && isPhone($0) && safeBody(body) ? Handoff.sms(number: $0, body: body) : nil }
        let facts = [number.map { Fact("To", $0) }, body.map { Fact("Message", $0) }].compactMap { $0 }
        return handoff(raw, .sms, facts, action, "This code fills in a text message.",
                       "Read the number and message first. You choose whether to send it.")
    }

    private static func email(_ raw: String, rest: String) -> Report {
        let (recipient, tail) = split(rest, at: "?")
        let address = recipient.removingPercentEncoding
        let fields = headers(tail ?? "", allowed: ["subject", "body"])
        let subject = fields?["subject"]
        let body = fields?["body"]
        let action = address.flatMap { address -> Handoff? in
            guard matches(address, "[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}"),
                  fields != nil, !(subject ?? "").unicodeScalars.contains(where: isControl), safeBody(body) else { return nil }
            return .email(address: address, subject: subject, body: body)
        }
        let facts = [address.map { Fact("To", $0) }, subject.map { Fact("Subject", $0) },
                     body.map { Fact("Message", $0) }].compactMap { $0 }
        return handoff(raw, .email, facts, action, "This code fills in an email.",
                       "Read the address and message first. You choose whether to send it.")
    }

    private static func wifi(_ raw: String, rest: String) -> Report {
        let fields = wifiFields(rest)
        let type = fields?["T"] ?? ""
        let password = fields?["P"] ?? ""
        let hidden = fields?["H"] ?? ""
        let security: WifiSecurity?
        switch type.uppercased() {
        case "", "NOPASS": security = .open
        case "WPA", "WPA2": security = .wpa2
        case "SAE", "WPA3": security = .wpa3
        default: security = nil
        }
        let printable = password.utf8.allSatisfy { (32...126).contains($0) }
        let validPassword: Bool
        switch security {
        case .some(.open): validPassword = password.isEmpty
        case .some(.wpa2): validPassword = printable && (8...63).contains(password.utf8.count)
        case .some(.wpa3): validPassword = printable && (1...63).contains(password.utf8.count)
        case nil: validPassword = false
        }
        var facts: [Fact] = []
        var action: Handoff?
        if let fields {
            if let ssid = fields["S"] {
                facts.append(Fact("Network name (SSID)", ssid))
                if let security, validPassword, (1...32).contains(ssid.utf8.count),
                   !ssid.unicodeScalars.contains(where: isControl),
                   ["", "true", "false"].contains(hidden.lowercased()),
                   Set(fields.keys).isSubset(of: ["S", "T", "P", "H"]) {
                    action = .wifi(ssid: ssid, security: security, password: password, hidden: hidden.lowercased() == "true")
                }
            }
            facts.append(Fact("Password type", type.isEmpty || type.uppercased() == "NOPASS" ? "Open (no password)" : type))
        }
        var findings = [Finding("wifi", .caution, "This code contains Wi-Fi settings.",
                               "Check the network name with the person who gave you the code before joining.")]
        if !password.isEmpty || fields == nil && raw.contains("P:") {
            findings.append(Finding("wifi-password", .caution, "The Wi-Fi password is visible in the decoded text.",
                                   "People who can see your screen can read the password. Think before copying or saving it."))
        }
        return Report(raw: raw, kind: .wifi, facts: facts, findings: findings, action: action)
    }

    private static func handoff(_ raw: String, _ kind: PayloadKind, _ facts: [Fact],
                                _ action: Handoff?, _ explanation: String, _ why: String) -> Report {
        let finding = action != nil
            ? Finding("handoff", .info, explanation, why)
            : Finding("handoff-format", .caution, "This code has details QRCheck can't pass to another app.",
                      "Read the decoded text to see everything the code contains. You can copy it if you choose.")
        return Report(raw: raw, kind: kind, facts: facts, findings: [finding], action: action)
    }

    private static func information(_ raw: String, _ kind: PayloadKind, _ explanation: String, _ why: String,
                                    severity: Severity = .info) -> Report {
        Report(raw: raw, kind: kind, facts: [], findings: [Finding("type", severity, explanation, why)], action: nil)
    }

    private static func headers(_ query: String, allowed: Set<String>) -> [String: String]? {
        if query.isEmpty { return [:] }
        var result: [String: String] = [:]
        for field in query.components(separatedBy: "&") {
            let (key, value) = split(field, at: "=")
            guard let name = key.removingPercentEncoding?.lowercased(), let data = value?.removingPercentEncoding,
                  allowed.contains(name), result[name] == nil else { return nil }
            result[name] = data
        }
        return result
    }

    private static func wifiFields(_ raw: String) -> [String: String]? {
        var fields: [String: String] = [:]
        var field = ""
        var escaped = false
        for scalar in raw.unicodeScalars {
            if escaped {
                field.unicodeScalars.append(scalar)
                escaped = false
            } else if scalar == "\\" {
                escaped = true
            } else if scalar == ";" {
                if !field.isEmpty {
                    let (key, value) = split(field, at: ":")
                    guard let value, fields[key] == nil else { return nil }
                    fields[key] = value
                    field.removeAll(keepingCapacity: true)
                }
            } else {
                field.unicodeScalars.append(scalar)
            }
        }
        return !escaped && field.isEmpty ? fields : nil
    }

    private static func split(_ value: String, at separator: Unicode.Scalar) -> (String, String?) {
        let scalars = value.unicodeScalars
        guard let offset = scalars.firstIndex(of: separator) else { return (value, nil) }
        return (String(scalars[..<offset]), String(scalars[scalars.index(after: offset)...]))
    }

    private static func matches(_ value: String, _ pattern: String) -> Bool {
        matchesAny(value, "\\A(?:\(pattern))\\z")
    }

    private static func matchesAny(_ value: String, _ pattern: String) -> Bool {
        value.range(of: pattern, options: .regularExpression) != nil
    }

    private static func isASCII(_ value: String) -> Bool {
        value.utf8.allSatisfy { $0 < 128 }
    }

    private static func isPhone(_ value: String) -> Bool {
        matches(value, "[+]?[0-9][0-9(). -]{0,39}")
    }

    private static func safeBody(_ value: String?) -> Bool {
        !(value ?? "").unicodeScalars.contains { isControl($0) && $0 != "\r" && $0 != "\n" && $0 != "\t" }
    }

    private static func isControl(_ scalar: Unicode.Scalar) -> Bool {
        scalar.value <= 31 || (127...159).contains(scalar.value)
    }
}
