import Foundation
import XCTest
@testable import QRCheck

final class PayloadTests: XCTestCase {
    func testCleanHTTPSPreservesRawTextAndCanonicalAction() throws {
        let raw = "HTTPS://Example.com/guide?topic=radio#page"
        let report = Payload.inspect(raw)
        XCTAssertEqual(Array(report.raw.utf8), Array(raw.utf8))
        XCTAssertEqual(report.kind, .web)
        XCTAssertEqual(ids(report), ["https", "redirects", "clean"])
        let destination = try XCTUnwrap(URL(string: "https://example.com/guide?topic=radio#page"))
        XCTAssertEqual(report.action, .web(destination))
    }

    func testTrackingInventoryAndExactHostBoundaries() {
        let raw = "https://bit.ly.example.org/?%75tm_source=poster&FBCLID=123&gclid=x&topic=radio"
        let report = Payload.inspect(raw)
        XCTAssertEqual(Array(report.raw.utf8), Array(raw.utf8))
        XCTAssertFalse(ids(report).contains("shortener"))
        XCTAssertEqual(report.findings.first { $0.id == "tracking" }?.detail, "utm_source, FBCLID, gclid")
        XCTAssertFalse(ids(report).contains("clean"))
    }

    func testShortenersAndTLDs() {
        XCTAssertTrue(ids(Payload.inspect("http://www.tinyurl.com/abc")).contains("shortener"))
        XCTAssertTrue(ids(Payload.inspect("http://poster.zip/")).isSuperset(of: ["tld", "http", "redirects"]))
        XCTAssertEqual(Payload.inspect("https://example.top/").findings.first?.severity, .caution)
        XCTAssertTrue(ids(Payload.inspect("https://example.cоm/")).contains("idn"))
    }

    func testPunycodeMixedScriptsAndIPAddresses() {
        let ascii = Payload.inspect("https://xn--pple-43d.com/")
        XCTAssertEqual(ascii.facts, [Fact("Website address", "xn--pple-43d.com")])
        XCTAssertTrue(ids(ascii).contains("idn"))
        let mixed = Payload.inspect("https://pаypal.example/")
        XCTAssertTrue(ids(mixed).contains("idn"))
        XCTAssertNil(mixed.action)
        XCTAssertTrue(ids(Payload.inspect("http://192.0.2.1/")).contains("ip"))
        XCTAssertTrue(ids(Payload.inspect("http://[2001:db8::1]/")).contains("ip"))
        for raw in ["https://127.1/", "https://0x7f000001/", "https://0177.0.0.1/", "https://example.com./"] {
            XCTAssertNil(Payload.inspect(raw).action, raw)
        }
    }

    func testAmbiguousAuthoritiesAndUnknownSchemesCannotOpen() {
        for raw in ["https://example.com@other.test/", "https://example.com\\@other.test/",
                    "https://good.test%2f.evil.test/", "https:///no-host", "https://example.test:99999/",
                    "https://example.test:/", "https://example.test/?q=%", "https://example.test/ a",
                    "javascript:alert(1)", "intent://open", "file:///sdcard/example"] {
            XCTAssertNil(Payload.inspect(raw).action, raw)
        }
    }

    func testTextContactsAndBareDomains() {
        let raw = "free text e\u{301}\n "
        let report = Payload.inspect(raw)
        XCTAssertEqual(report.kind, .text)
        XCTAssertEqual(Array(report.raw.utf8), Array(raw.utf8))
        XCTAssertNil(Payload.inspect("example.org").action)
        for raw in ["BEGIN:VCARD\nFN:Sam Example\nEND:VCARD", "MECARD:N:Example,Sam;;"] {
            XCTAssertEqual(Payload.inspect(raw).kind, .contact)
            XCTAssertNil(Payload.inspect(raw).action)
        }
    }

    func testSMSDraftAndExactDecodedBody() {
        let report = Payload.inspect("sms:+15550123456?body=%20Hi%2Bthere+friend%0AAgain%20")
        XCTAssertEqual(report.action, .sms(number: "+15550123456", body: " Hi+there+friend\nAgain "))
        XCTAssertEqual(report.facts, [Fact("To", "+15550123456"), Fact("Message", " Hi+there+friend\nAgain ")])
        XCTAssertEqual(Payload.inspect("SMSTO:+15550123456:Bring: radio").action,
                       .sms(number: "+15550123456", body: "Bring: radio"))
        for raw in ["sms:123?body=one&body=two", "sms:123?body=%FF", "sms:123,456?body=Hi", "sms:123?body=Hi&subject=Hidden"] {
            XCTAssertNil(Payload.inspect(raw).action, raw)
        }
    }

    func testPhoneAndEmailFacts() {
        XCTAssertEqual(Payload.inspect("tel:+15550123456").action, .dial("+15550123456"))
        XCTAssertNil(Payload.inspect("tel:*123%23").action)
        let mail = Payload.inspect("mailto:hello@example.org?subject=Field%20day&body=Meet%20at%20noon")
        XCTAssertEqual(mail.kind, .email)
        XCTAssertEqual(mail.action, .email(address: "hello@example.org", subject: "Field day", body: "Meet at noon"))
        XCTAssertTrue(mail.facts.contains(Fact("Subject", "Field day")))
        XCTAssertNil(Payload.inspect("mailto:hello@example.org?bcc=hidden@example.org").action)
    }

    func testWiFiEscapesAndUnsupportedConfigurations() {
        let report = Payload.inspect("WIFI:T:WPA;S:Club\\; guest;P:pass\\:word;H:true;;")
        XCTAssertEqual(report.kind, .wifi)
        XCTAssertEqual(report.action, .wifi(ssid: "Club; guest", security: .wpa2, password: "pass:word", hidden: true))
        XCTAssertTrue(report.facts.contains(Fact("Network name (SSID)", "Club; guest")))
        XCTAssertTrue(ids(report).contains("wifi-password"))
        for raw in ["WIFI:S:Old;T:WEP;P:1234567890;;", "WIFI:S:One;S:Two;T:nopass;;", "WIFI:S:Club;T:nopass;P:secret;;"] {
            XCTAssertNil(Payload.inspect(raw).action, raw)
        }
    }

    private func ids(_ report: Report) -> Set<String> { Set(report.findings.map(\.id)) }
}
