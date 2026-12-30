@preconcurrency import AVFoundation
import SwiftUI

enum CameraResult {
    case text(String)
    case unreadable
}

struct CameraPreview: UIViewRepresentable {
    let previousText: String?
    let onResult: @MainActor (CameraResult) -> Void
    let onUnavailable: @MainActor () -> Void

    func makeCoordinator() -> Scanner {
        Scanner(previousText: previousText, onResult: onResult, onUnavailable: onUnavailable)
    }

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        let scanner = context.coordinator
        view.preview.session = scanner.session
        view.preview.videoGravity = .resizeAspectFill
        scanner.start { [weak view] camera in
            view?.trackRotation(of: camera)
        }
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    static func dismantleUIView(_ view: PreviewView, coordinator: Scanner) {
        view.stopTrackingRotation()
        coordinator.stop()
    }
}

final class PreviewView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

    var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
    private var angleObservation: NSKeyValueObservation?

    func trackRotation(of camera: AVCaptureDevice) {
        guard preview.session != nil else { return }
        let coordinator = AVCaptureDevice.RotationCoordinator(device: camera, previewLayer: preview)
        rotationCoordinator = coordinator
        angleObservation = coordinator.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) {
            [weak self] coordinator, _ in
            let angle = coordinator.videoRotationAngleForHorizonLevelPreview
            DispatchQueue.main.async {
                guard let connection = self?.preview.connection,
                      connection.isVideoRotationAngleSupported(angle) else { return }
                connection.videoRotationAngle = angle
            }
        }
    }

    func stopTrackingRotation() {
        angleObservation = nil
        rotationCoordinator = nil
    }
}

final class Scanner: NSObject, AVCaptureMetadataOutputObjectsDelegate {
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "com.tartanleaf.qrcheck.camera")
    private let onResult: @MainActor (CameraResult) -> Void
    private let onUnavailable: @MainActor () -> Void
    private let previousText: String?
    private var lastPreviousDetection: TimeInterval?
    private var accepting = false
    @MainActor private var visible = false

    init(previousText: String?, onResult: @escaping @MainActor (CameraResult) -> Void,
         onUnavailable: @escaping @MainActor () -> Void) {
        self.previousText = previousText
        self.onResult = onResult
        self.onUnavailable = onUnavailable
    }

    @MainActor
    func start(onCamera: @escaping @MainActor (AVCaptureDevice) -> Void) {
        visible = true
        queue.async {
            guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
                ?? AVCaptureDevice.default(for: .video), self.configure(camera) else {
                self.reportUnavailable()
                return
            }
            self.session.startRunning()
            guard self.session.isRunning else {
                self.reportUnavailable()
                return
            }
            self.lastPreviousDetection = ProcessInfo.processInfo.systemUptime
            self.accepting = true
            DispatchQueue.main.async {
                if self.visible { onCamera(camera) }
            }
        }
    }

    @MainActor
    func stop() {
        visible = false
        queue.async {
            self.accepting = false
            if self.session.isRunning { self.session.stopRunning() }
        }
    }

    private func configure(_ camera: AVCaptureDevice) -> Bool {
        guard let input = try? AVCaptureDeviceInput(device: camera) else { return false }
        let output = AVCaptureMetadataOutput()
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        guard session.canAddInput(input) else { return false }
        session.addInput(input)
        guard session.canAddOutput(output) else { return false }
        session.addOutput(output)
        guard output.availableMetadataObjectTypes.contains(.qr) else { return false }
        output.setMetadataObjectsDelegate(self, queue: queue)
        output.metadataObjectTypes = [.qr]
        return true
    }

    private func reportUnavailable() {
        DispatchQueue.main.async {
            if self.visible { self.onUnavailable() }
        }
    }

    func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject],
                        from connection: AVCaptureConnection) {
        guard accepting else { return }
        for case let code as AVMetadataMachineReadableCodeObject in metadataObjects where code.type == .qr {
            if let text = code.stringValue, let previousText, text.utf8.elementsEqual(previousText.utf8) {
                let now = ProcessInfo.processInfo.systemUptime
                let elapsed = now - (lastPreviousDetection ?? now)
                lastPreviousDetection = now
                if elapsed < 0.8 { continue }
            }
            accepting = false
            let result = code.stringValue.map(CameraResult.text) ?? .unreadable
            DispatchQueue.main.async {
                if self.visible { self.onResult(result) }
            }
            return
        }
    }
}
