import SwiftUI
import UIKit
import PhotosUI

/// "Report a Problem": explains what will be sent, lets the user attach a
/// screenshot, then opens a prefilled email to support. If Mail isn't set
/// up, the same information goes to the share sheet or the clipboard. There
/// is deliberately no shake gesture: the user always chooses to open this.
struct ReportProblemView: View {
    @Environment(ProStore.self) private var pro
    @Environment(FlightTracker.self) private var tracker
    @Environment(\.dismiss) private var dismiss

    @State private var screenshotItem: PhotosPickerItem?
    @State private var screenshotData: Data?
    @State private var includeLog = true
    @State private var composing = false
    @State private var sharing = false
    @State private var copied = false
    @State private var shareItems: [Any] = []

    private var report: ProblemReport {
        let flight = tracker.flight.map { f in
            "\(f.tailNumber) · \(f.routeTitle) (\(tracker.phase.label))"
        }
        return ProblemReport(context: .init(isPro: pro.isPro, trackedFlight: flight))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("This opens an email to \(ProblemReport.recipient) with the details below filled in. You'll see everything and tap Send yourself.")
                        .font(.callout)
                }

                Section("Included automatically") {
                    Text(report.details)
                        .font(.system(.footnote, design: .monospaced))
                        .foregroundStyle(.secondary)
                }

                Section {
                    Toggle("Attach recent app log", isOn: $includeLog)
                } footer: {
                    Text("The last 200 lines of TailTrack's activity log: times and short events only. No names, locations, photos or logbook entries.")
                }

                Section {
                    if let screenshotData, let image = UIImage(data: screenshotData) {
                        Image(uiImage: image)
                            .resizable().scaledToFit()
                            .frame(maxHeight: 160)
                            .frame(maxWidth: .infinity)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                        Button("Remove screenshot", role: .destructive) {
                            self.screenshotData = nil
                            screenshotItem = nil
                        }
                    }
                    PhotosPicker(selection: $screenshotItem, matching: .images) {
                        Label(screenshotData == nil ? "Attach a screenshot (optional)" : "Choose a different screenshot",
                              systemImage: "photo")
                    }
                } footer: {
                    Text("Only the screenshot you pick is attached; TailTrack never looks at your photos otherwise.")
                }

                Section {
                    Button {
                        start()
                    } label: {
                        Label(MailComposeView.canSendMail ? "Write the Email" : "Send Another Way",
                              systemImage: "envelope")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .listRowInsets(EdgeInsets())

                    if !MailComposeView.canSendMail {
                        Button {
                            UIPasteboard.general.string = fullText()
                            copied = true
                        } label: {
                            Label(copied ? "Copied to the clipboard" : "Copy the report", systemImage: "doc.on.doc")
                        }
                    }
                } footer: {
                    if !MailComposeView.canSendMail {
                        Text("Mail isn't set up on this iPhone. Share or copy the report and send it to \(ProblemReport.recipient) from any email app.")
                    }
                }
            }
            .navigationTitle("Report a Problem")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
            }
            .onChange(of: screenshotItem) { _, item in
                guard let item else { return }
                Task { screenshotData = await Self.compressed(item) }
            }
            .sheet(isPresented: $composing) {
                MailComposeView(recipients: [ProblemReport.recipient],
                                subject: report.subject,
                                body: report.body,
                                attachments: attachments())
            }
            .sheet(isPresented: $sharing) {
                ActivityShareView(items: shareItems)
            }
        }
    }

    // MARK: - Actions

    private func start() {
        AppLog.shared.flush()
        if MailComposeView.canSendMail {
            composing = true
        } else {
            var items: [Any] = [fullText(includeLogInline: false)]
            if includeLog, let url = report.writeLogFile() { items.append(url) }
            shareItems = items
            sharing = true
        }
    }

    private func attachments() -> [MailComposeView.Attachment] {
        var list: [MailComposeView.Attachment] = []
        if includeLog {
            list.append(.init(data: report.logData, mimeType: "text/plain", fileName: ProblemReport.logFileName))
        }
        if let screenshotData {
            list.append(.init(data: screenshotData, mimeType: "image/jpeg", fileName: "screenshot.jpg"))
        }
        return list
    }

    /// The report as plain text for the clipboard and share sheet.
    private func fullText(includeLogInline: Bool = true) -> String {
        guard includeLog, includeLogInline else {
            return """
            To: \(ProblemReport.recipient)
            Subject: \(report.subject)

            What went wrong?



            \(report.details)
            """
        }
        return report.plainText
    }

    /// Screenshots can be large; a JPEG at moderate quality keeps the email small.
    private static func compressed(_ item: PhotosPickerItem) async -> Data? {
        guard let data = try? await item.loadTransferable(type: Data.self),
              let image = UIImage(data: data) else { return nil }
        let longest = max(image.size.width, image.size.height)
        let scale = min(1, 1600 / longest)
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let resized = UIGraphicsImageRenderer(size: size).image { _ in image.draw(in: CGRect(origin: .zero, size: size)) }
        return resized.jpegData(compressionQuality: 0.7)
    }
}
