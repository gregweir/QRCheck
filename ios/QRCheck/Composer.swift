import MessageUI
import SwiftUI
import UIKit

enum Draft: Identifiable {
    case sms(number: String, body: String?)
    case email(address: String, subject: String?, body: String?)

    var id: String {
        switch self {
        case .sms: "sms"
        case .email: "email"
        }
    }
}

struct SystemComposer: UIViewControllerRepresentable {
    let draft: Draft
    let onFinish: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onFinish: onFinish) }

    func makeUIViewController(context: Context) -> UIViewController {
        switch draft {
        case let .sms(number, body):
            guard MFMessageComposeViewController.canSendText() else { return unavailable(context) }
            let editor = MFMessageComposeViewController()
            editor.messageComposeDelegate = context.coordinator
            editor.recipients = [number]
            editor.body = body
            return editor
        case let .email(address, subject, body):
            guard MFMailComposeViewController.canSendMail() else { return unavailable(context) }
            let editor = MFMailComposeViewController()
            editor.mailComposeDelegate = context.coordinator
            editor.setToRecipients([address])
            if let subject { editor.setSubject(subject) }
            if let body { editor.setMessageBody(body, isHTML: false) }
            return editor
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}

    private func unavailable(_ context: Context) -> UIViewController {
        UIHostingController(rootView: VStack(spacing: 16) {
            Text("This device can’t open the composer.")
            Button("Done", action: context.coordinator.onFinish)
        }.padding())
    }

    final class Coordinator: NSObject, MFMessageComposeViewControllerDelegate, MFMailComposeViewControllerDelegate {
        let onFinish: () -> Void

        init(onFinish: @escaping () -> Void) { self.onFinish = onFinish }

        func messageComposeViewController(_ controller: MFMessageComposeViewController, didFinishWith result: MessageComposeResult) {
            onFinish()
        }

        func mailComposeController(_ controller: MFMailComposeViewController, didFinishWith result: MFMailComposeResult, error: Error?) {
            onFinish()
        }
    }
}
