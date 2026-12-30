import Foundation
import XCTest
@testable import QRCheck

final class HistoryTests: XCTestCase {
    func testOffByDefaultLimitClearAndDisable() throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let store = HistoryStore(directory: directory)
        defer { try? FileManager.default.removeItem(at: directory) }

        XCTAssertNil(try store.load())
        try store.save([])
        XCTAssertEqual(try store.load()?.count, 0)

        let scans = (0..<56).map { RecentScan(report: Payload.inspect("raw \($0) e\u{301}\n ")) }
        try store.save(scans)
        let reopened = HistoryStore(directory: directory)
        let reloaded = try XCTUnwrap(reopened.load())
        XCTAssertEqual(reloaded.count, 50)
        XCTAssertEqual(Array(reloaded[0].raw.utf8), Array(scans[0].raw.utf8))
        XCTAssertEqual(reloaded.last?.id, scans[49].id)
        XCTAssertEqual(try directory.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup, true)

        try reopened.save([])
        XCTAssertEqual(try store.load()?.count, 0)
        try store.save(scans)
        try reopened.disable()
        try reopened.disable()
        XCTAssertNil(try store.load())
    }
}
