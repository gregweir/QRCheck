import Foundation
import XCTest

final class ScannerUITests: XCTestCase {
    @MainActor
    func testScanStopsAtVerdictUntilUserOpensLink() {
        let raw = "https://example.org/field-guide?utm_source=demo"
        let app = launch(raw)
        app.buttons["Load test QR code"].tap()
        XCTAssertTrue(app.staticTexts["Review this QR code"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["decoded-text"].label, raw)
        XCTAssertTrue(app.staticTexts["This link has tracking tags."].exists)
        let target = app.alerts.staticTexts[raw]
        XCTAssertFalse(target.exists)

        let open = app.buttons["Open link"]
        for _ in 0..<4 where !open.isHittable { app.swipeUp() }
        XCTAssertTrue(open.isHittable)
        open.tap()
        XCTAssertTrue(target.waitForExistence(timeout: 5))
    }

    @MainActor
    func testWiFiReviewPresentsDetailsAndCopy() {
        let app = launch("WIFI:T:WPA;S:Club Net;P:practice123;;")
        app.buttons["Load test QR code"].tap()
        XCTAssertTrue(app.staticTexts["Review this QR code"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Wi-Fi network"].exists)
        let copy = app.buttons["Copy text"]
        for _ in 0..<4 where !copy.isHittable { app.swipeUp() }
        XCTAssertTrue(copy.isHittable)
        XCTAssertTrue(app.staticTexts["You can use these details in Settings → Wi-Fi."].exists)
        XCTAssertFalse(app.buttons["Join this Wi-Fi network"].exists)
    }

    @MainActor
    func testHistoryPersistsAndCanBeDisabled() {
        let raw = "Synthetic QRCheck history entry"
        let app = launch(raw)
        app.buttons["open-recent-scans"].tap()
        let historyOff = app.staticTexts["History is off. You can turn it on in Settings."]
        guard historyOff.waitForExistence(timeout: 10) else {
            XCTFail("Recent scans did not show the history-off state. \(app.debugDescription)")
            return
        }
        app.buttons["Back to scan"].tap()
        app.buttons["open-settings"].tap()
        let toggle = app.switches["Save recent scans"]
        XCTAssertEqual(toggle.value as? String, "0")
        toggle.tap()
        XCTAssertEqual(toggle.value as? String, "1")
        app.buttons["Back to scan"].tap()
        app.buttons["Load test QR code"].tap()
        let done = app.buttons["Nothing — done"]
        for _ in 0..<4 where !done.isHittable { app.swipeUp() }
        done.tap()

        app.terminate()
        app.launch()
        app.buttons["open-recent-scans"].tap()
        let saved = app.buttons["recent-scan"].firstMatch
        XCTAssertTrue(saved.waitForExistence(timeout: 5))
        saved.tap()
        XCTAssertEqual(app.staticTexts["decoded-text"].label, raw)
        let back = app.buttons["Nothing — done"]
        for _ in 0..<4 where !back.isHittable { app.swipeUp() }
        back.tap()
        app.buttons["Back to scan"].tap()
        app.buttons["open-settings"].tap()
        app.switches["Save recent scans"].tap()
        app.buttons["Back to scan"].tap()
        app.buttons["open-recent-scans"].tap()
        XCTAssertTrue(historyOff.waitForExistence(timeout: 10))
    }

    @MainActor
    private func launch(_ raw: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["QRCHECK_UI_TEST_FIXTURE"] = raw
        app.launchEnvironment["QRCHECK_UI_TEST_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["Load test QR code"].waitForExistence(timeout: 5))
        return app
    }
}
