import AVFoundation
import MessageUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

@main
struct QRCheckApp: App {
    var body: some Scene {
        WindowGroup {
            ScannerView()
                .tint(Color("LeafTint"))
        }
    }
}

struct ScannerView: View {
    private enum Page: Equatable { case scan, recent, settings, result }

    @AppStorage("introSeen") private var introSeen = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL
    @AccessibilityFocusState private var resultFocused: Bool
    @State private var page: Page = .scan
    @State private var returnPage: Page = .scan
    @State private var permission = AVCaptureDevice.authorizationStatus(for: .video)
    @State private var cameraFailed = false
    @State private var report: Report?
    @State private var previousText: String?
    @State private var historyEnabled = false
    @State private var historyUnreadable = false
    @State private var entries: [RecentScan] = []
    @State private var draft: Draft?
    @State private var showPrivacy = false
    @State private var confirmClear = false
    @State private var notice: String?

    private let history: HistoryStore
    private let testFixture: String?

    init() {
        #if DEBUG
        let environment = ProcessInfo.processInfo.environment
        if let fixture = environment["QRCHECK_UI_TEST_FIXTURE"],
           let id = environment["QRCHECK_UI_TEST_ID"], let uuid = UUID(uuidString: id) {
            testFixture = fixture
            history = HistoryStore(directory: FileManager.default.temporaryDirectory
                .appendingPathComponent("QRCheckUITest-" + uuid.uuidString, isDirectory: true))
            return
        }
        #endif
        testFixture = nil
        history = HistoryStore(directory: URL.applicationSupportDirectory
            .appendingPathComponent("QRCheckHistory", isDirectory: true))
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                switch page {
                case .scan:
                    if introSeen || testFixture != nil { scan } else { intro }
                case .recent: recent
                case .settings: settings
                case .result: result
                }
            }
            .frame(maxWidth: 680)
            .padding(20)
            .frame(maxWidth: .infinity)
        }
        .background(Color(uiColor: .systemBackground))
        .accessibilityHidden(scenePhase != .active)
        .overlay { privacyCover }
        .task { reloadHistory() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { permission = AVCaptureDevice.authorizationStatus(for: .video) }
        }
        .sheet(item: $draft) { value in
            SystemComposer(draft: value) { draft = nil }
                .accessibilityHidden(scenePhase != .active)
                .overlay { privacyCover }
        }
        .sheet(isPresented: $showPrivacy) { privacy }
        .alert("Clear recent scans?", isPresented: $confirmClear) {
            Button("Clear history", role: .destructive) { clearHistory() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This removes all the scans saved in QRCheck on this device.")
        }
        .alert("QRCheck", isPresented: Binding(
            get: { notice != nil }, set: { if !$0 { notice = nil } }
        )) {
            Button("OK") { notice = nil }
        } message: {
            Text(verbatim: notice ?? "")
        }
    }

    @ViewBuilder
    private var privacyCover: some View {
        if scenePhase != .active {
            Color(uiColor: .systemBackground)
                .ignoresSafeArea()
                .overlay { Text("QRCheck").font(.largeTitle.bold()) }
                .transaction { $0.animation = nil }
        }
    }

    private var intro: some View {
        VStack(alignment: .leading, spacing: 20) {
            heading("QRCheck")
            Text("This app shows you what a QR code does before anything happens. Nothing is uploaded, ever.")
            Button("Start scanning") { introSeen = true }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
            Button("Skip") { introSeen = true }
                .controlSize(.large)
        }
    }

    private var scan: some View {
        VStack(alignment: .leading, spacing: 16) {
            heading("QRCheck")
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 20) { scanNavigation }
                VStack(alignment: .leading) { scanNavigation }
            }
            Text("Scan a QR code").font(.title2.bold()).accessibilityAddTraits(.isHeader)
            Text("Point the camera at the code. Review what it contains before you choose what to do.")
                .foregroundStyle(.secondary)
            scanInput
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 20) { footer }
                VStack(alignment: .leading) { footer }
            }
        }
    }

    @ViewBuilder
    private var scanNavigation: some View {
        Button {
            page = .recent
        } label: {
            Text("Recent scans")
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.bordered)
        .accessibilityIdentifier("open-recent-scans")

        Button {
            page = .settings
        } label: {
            Text("Settings")
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.bordered)
        .accessibilityIdentifier("open-settings")
    }

    @ViewBuilder
    private var scanInput: some View {
        if let testFixture {
            #if DEBUG
            Button("Load test QR code") { didScan(.text(testFixture)) }
                .buttonStyle(.borderedProminent)
            #endif
        } else if permission == .authorized, !cameraFailed {
            if scenePhase == .active, !showPrivacy {
                CameraPreview(previousText: previousText, onResult: didScan, onUnavailable: { cameraFailed = true })
                    .aspectRatio(4.0 / 3.0, contentMode: .fit)
                    .frame(maxHeight: 420)
                    .background(.black)
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    .accessibilityHidden(true)
            }
            Text("Camera frames and scan checks stay on this device.").font(.footnote).foregroundStyle(.secondary)
        } else if permission == .notDetermined {
            Text("QRCheck uses the camera to read QR codes on this device.")
            Button("Allow camera") {
                Task {
                    _ = await AVCaptureDevice.requestAccess(for: .video)
                    permission = AVCaptureDevice.authorizationStatus(for: .video)
                }
            }.buttonStyle(.borderedProminent)
        } else if permission == .denied {
            Text("Camera access is off. You can allow it in Settings.")
            Button("Open camera settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            }
        } else if permission == .restricted {
            Text("This device restricts camera access.")
        } else {
            Text("The camera couldn’t start. Check that the camera is available and try again.")
            Button("Try camera again") { cameraFailed = false }
        }
    }

    @ViewBuilder
    private var footer: some View {
        Button {
            if let url = URL(string: "https://www.tartanleaf.com/") { openLink(url) }
        } label: {
            HStack(spacing: 7) {
                Image("Tartanleaf").resizable().scaledToFit().frame(width: 20, height: 20).accessibilityHidden(true)
                Text("Made by Tartanleaf")
            }
            .frame(minHeight: 44)
        }
        .accessibilityHint("Opens tartanleaf.com")
        Button {
            showPrivacy = true
        } label: {
            Text("Privacy policy").frame(minHeight: 44)
        }
    }

    private var result: some View {
        VStack(alignment: .leading, spacing: 20) {
            heading("Review this QR code")
                .accessibilityFocused($resultFocused)
                .onAppear { resultFocused = true }

            if let report {
                Text(report.kind.rawValue).foregroundStyle(.secondary)
                VStack(alignment: .leading, spacing: 8) {
                    Text("Decoded text").font(.headline).accessibilityAddTraits(.isHeader)
                    Text(verbatim: report.raw)
                        .font(.system(.body, design: .monospaced))
                        .accessibilityIdentifier("decoded-text")
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                        .background(.quaternary, in: RoundedRectangle(cornerRadius: 12))
                }
                ForEach(report.facts.indices, id: \.self) { index in
                    let fact = report.facts[index]
                    VStack(alignment: .leading, spacing: 4) {
                        Text(verbatim: fact.label).font(.headline)
                        Text(verbatim: fact.value)
                    }
                    .accessibilityElement(children: .combine)
                }

                Text("What to check").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                ForEach(report.findings) { finding in
                    VStack(alignment: .leading, spacing: 8) {
                        Text(finding.severity.label).font(.caption.weight(.semibold))
                            .foregroundStyle(severityColor(finding.severity))
                        Text(verbatim: finding.explanation).fontWeight(.semibold)
                        if let detail = finding.detail { Text(verbatim: detail).foregroundStyle(.secondary) }
                        DisclosureGroup("Why this matters") { Text(verbatim: finding.why).padding(.top, 6) }
                            .accessibilityHint(finding.explanation)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(.quaternary, in: RoundedRectangle(cornerRadius: 12))
                }

                Text("Your options").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                handoffAction(for: report)
                Button("Copy text") {
                    UIPasteboard.general.setItems([[UTType.plainText.identifier: report.raw]], options: [.localOnly: true])
                    notice = "Copied to this device’s clipboard."
                }.buttonStyle(.bordered).controlSize(.large)
            } else {
                Text("This QR code could not be read as text.")
                Text("Try another code.").foregroundStyle(.secondary)
            }
            Button("Nothing — done") { finishReview() }.controlSize(.large)
        }
    }

    @ViewBuilder
    private func handoffAction(for report: Report) -> some View {
        switch report.action {
        case .some(.web(let url)):
            Button("Open link") { openLink(url) }.buttonStyle(.borderedProminent).controlSize(.large)
        case .some(.sms(let number, let body)):
            if MFMessageComposeViewController.canSendText() {
                Button("Compose text message") { draft = .sms(number: number, body: body) }
                    .buttonStyle(.borderedProminent).controlSize(.large)
            } else {
                Text("Text messages are unavailable on this device. You can copy the text.")
            }
        case .some(.email(let address, let subject, let body)):
            if MFMailComposeViewController.canSendMail() {
                Button("Compose email") { draft = .email(address: address, subject: subject, body: body) }
                    .buttonStyle(.borderedProminent).controlSize(.large)
            } else {
                Text("The mail composer is unavailable on this device. You can copy the text.")
            }
        case .some(.dial(_)):
            Text("You can read or copy the number and use your phone app yourself.")
        case .some(.wifi(_, _, _, _)):
            Text("You can use these details in Settings → Wi-Fi.")
        case nil:
            if report.kind == .wifi { Text("Check these details before entering them in Settings → Wi-Fi.") }
        }
    }

    private var recent: some View {
        VStack(alignment: .leading, spacing: 16) {
            backToScan
            heading("Recent scans")
            if historyUnreadable {
                Text("Saved scans couldn’t be read. You can clear them in Settings.")
            } else if !historyEnabled {
                Text("History is off. You can turn it on in Settings.").foregroundStyle(.secondary)
            } else if entries.isEmpty {
                Text("No scans saved yet.").foregroundStyle(.secondary)
            }
            ForEach(entries) { entry in
                Button {
                    show(Payload.inspect(entry.raw), from: .recent)
                } label: {
                    VStack(alignment: .leading, spacing: 5) {
                        Text(entry.date.formatted(date: .abbreviated, time: .shortened))
                        Text(verbatim: entry.raw).font(.system(.body, design: .monospaced)).lineLimit(2)
                        Text("\(entry.kind.rawValue) • \(entry.verdict)").font(.subheadline)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(.quaternary, in: RoundedRectangle(cornerRadius: 12))
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("recent-scan")
            }
        }
    }

    private var settings: some View {
        VStack(alignment: .leading, spacing: 16) {
            backToScan
            heading("Settings")
            Toggle("Save recent scans", isOn: Binding(get: { historyEnabled }, set: setHistory))
                .disabled(historyUnreadable)
            Text("Keeps up to 50 scans on this device. Turning this off clears the list.")
                .foregroundStyle(.secondary)
            Button("Clear history", role: .destructive) { confirmClear = true }
                .disabled(entries.isEmpty && !historyUnreadable)
                .controlSize(.large)
        }
    }

    private var privacy: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("QRCheck uses the camera to read QR codes on this device. It does not save camera images, look up addresses, or collect analytics.")
                    Text("Recent scans are off by default. If enabled, the last 50 stay in app storage and can be cleared in Settings. Turning history off also clears it. QRCheck marks its history for exclusion from iOS backups.")
                    Text("A link or message draft goes to the system only when you choose that action. Copy uses this device’s clipboard. The Tartanleaf credit opens the homepage without including anything you scanned.")
                    Text("Take care with screenshots. iOS can capture the text you see, including Wi-Fi passwords.")
                }.padding(20)
            }
            .navigationTitle("Privacy policy")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showPrivacy = false } } }
        }
    }

    private var backToScan: some View {
        Button {
            page = .scan
        } label: {
            Text("Back to scan")
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.bordered)
    }

    private func heading(_ label: String) -> some View {
        Text(label).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
    }

    private func severityColor(_ severity: Severity) -> Color {
        switch severity {
        case .info: Color("LeafTint")
        case .caution: Color("Caution")
        case .warning: Color("Warning")
        }
    }

    private func didScan(_ scan: CameraResult) {
        guard page == .scan, scenePhase == .active, !showPrivacy else { return }
        switch scan {
        case let .text(raw):
            let decoded = Payload.inspect(raw)
            show(decoded, from: .scan)
            if historyEnabled {
                let updated = Array(([RecentScan(report: decoded)] + entries).prefix(HistoryStore.limit))
                do {
                    try history.save(updated)
                    entries = updated
                } catch {
                    notice = "QRCheck couldn’t save this scan to history."
                }
            }
        case .unreadable:
            show(nil, from: .scan)
        }
    }

    private func show(_ review: Report?, from origin: Page) {
        report = review
        returnPage = origin
        page = .result
    }

    private func finishReview() {
        previousText = returnPage == .scan ? report?.raw : nil
        report = nil
        page = returnPage
    }

    private func openLink(_ url: URL) {
        #if DEBUG
        if testFixture != nil {
            notice = url.absoluteString
            return
        }
        #endif
        openURL(url) { accepted in
            if !accepted { notice = "This device couldn’t open the link." }
        }
    }

    private func reloadHistory() {
        do {
            let loaded = try history.load()
            historyEnabled = loaded != nil
            entries = loaded ?? []
            historyUnreadable = false
        } catch {
            historyEnabled = false
            entries = []
            historyUnreadable = true
        }
    }

    private func setHistory(_ enabled: Bool) {
        do {
            if enabled { try history.save([]) } else { try history.disable() }
            reloadHistory()
        } catch {
            notice = "QRCheck couldn’t change the history setting."
            reloadHistory()
        }
    }

    private func clearHistory() {
        do {
            if historyEnabled { try history.save([]) } else { try history.disable() }
            reloadHistory()
        } catch {
            notice = "QRCheck couldn’t clear history."
            reloadHistory()
        }
    }
}
