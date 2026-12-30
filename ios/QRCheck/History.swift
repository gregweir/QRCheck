import Darwin
import Foundation

struct RecentScan: Codable, Identifiable {
    let id: UUID
    let date: Date
    let raw: String
    let kind: PayloadKind
    let verdict: String

    init(report: Report, date: Date = .now) {
        id = UUID()
        self.date = date
        raw = report.raw
        kind = report.kind
        verdict = report.summary
    }
}

struct HistoryStore {
    static let limit = 50
    let directory: URL

    private var file: URL { directory.appendingPathComponent("recent.json") }
    private var pending: URL { directory.appendingPathComponent("recent.pending") }

    // An empty file of entries represents enabled history. No file represents disabled history.
    func load() throws -> [RecentScan]? {
        do {
            let data = try Data(contentsOf: file)
            return Array(try JSONDecoder().decode([RecentScan].self, from: data).prefix(Self.limit))
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile {
            return nil
        }
    }

    func save(_ entries: [RecentScan]) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try excludeFromBackup(directory)
        let data = try JSONEncoder().encode(Array(entries.prefix(Self.limit)))
        defer { try? removeIfPresent(pending) }
        // Finish protection and backup attributes before replacing the previous file.
        try data.write(to: pending, options: [.atomic, .completeFileProtection])
        try excludeFromBackup(pending)
        let result = pending.path.withCString { source in
            file.path.withCString { destination in rename(source, destination) }
        }
        guard result == 0 else { throw CocoaError(.fileWriteUnknown) }
    }

    func disable() throws {
        try removeIfPresent(pending)
        try removeIfPresent(file)
    }

    private func removeIfPresent(_ url: URL) throws {
        do {
            try FileManager.default.removeItem(at: url)
        } catch let error as CocoaError where error.code == .fileNoSuchFile {
            return
        }
    }

    private func excludeFromBackup(_ url: URL) throws {
        var resource = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try resource.setResourceValues(values)
    }
}
