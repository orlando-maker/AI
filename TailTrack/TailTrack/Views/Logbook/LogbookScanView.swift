import SwiftUI
import PhotosUI
import UniformTypeIdentifiers

/// Pro feature: photograph a paper logbook page, let on-device text
/// recognition pull out candidate entries, review, and import.
struct LogbookScanView: View {
    @Environment(LogbookStore.self) private var logbook
    @Environment(AirportStore.self) private var airports
    @Environment(FleetStore.self) private var fleet
    @Environment(\.dismiss) private var dismiss

    @State private var photoSelection: PhotosPickerItem?
    @State private var importingFile = false
    @State private var pageImage: UIImage?
    @State private var isScanning = false
    @State private var entries: [ScannedEntry] = []
    @State private var scanned = false
    @State private var errorMessage: String?

    private var includedCount: Int { entries.filter(\.include).count }

    var body: some View {
        Form {
            photoSection
            if isScanning {
                Section {
                    HStack {
                        ProgressView()
                        Text("Reading the page…")
                            .foregroundStyle(.secondary)
                    }
                }
            }
            if let errorMessage {
                Section { Text(errorMessage).foregroundStyle(.red).font(.callout) }
            }
            if scanned && !isScanning {
                resultsSection
            }
        }
        .navigationTitle("Scan Logbook Page")
        .scrollContentBackground(.hidden)
        .background(Theme.paper)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("Cancel") { dismiss() }
            }
            ToolbarItem(placement: .confirmationAction) {
                Button("Import \(includedCount)") {
                    importEntries()
                    dismiss()
                }
                .disabled(includedCount == 0)
            }
        }
        .onChange(of: photoSelection) { _, newValue in
            guard let newValue else { return }
            Task { await loadAndScan(newValue) }
        }
    }

    private var photoSection: some View {
        Section {
            if let pageImage {
                Image(uiImage: pageImage)
                    .resizable()
                    .scaledToFit()
                    .frame(maxHeight: 180)
                    .frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                    .listRowBackground(Color.clear)
            }
            PhotosPicker(selection: $photoSelection, matching: .images) {
                Label(pageImage == nil ? "Choose a photo of a logbook page" : "Choose a different page",
                      systemImage: "doc.viewfinder")
            }
            Button {
                importingFile = true
            } label: {
                Label("Choose from Files or Google Drive", systemImage: "folder")
            }
            .fileImporter(isPresented: $importingFile, allowedContentTypes: [.image]) { result in
                guard case .success(let url) = result else { return }
                Task { await loadAndScan(fileURL: url) }
            }
        } footer: {
            Text("Photo in Google Photos? Open it there, tap Share → Save to Files (or save it to your iPhone), then choose it here. Take a straight-on, well-lit photo of the page first. Recognition runs entirely on your iPhone. Review every entry before importing — OCR on handwriting is helpful, not perfect. After importing, TailTrack looks up each flight's real ADS-B track by itself.")
        }
    }

    private var resultsSection: some View {
        Section(entries.isEmpty ? "No entries recognized" : "Recognized entries — check and fix") {
            if entries.isEmpty {
                Text("Couldn't find rows that look like logbook entries. Try a clearer photo, or add flights manually with Add Past Flight.")
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }
            ForEach($entries) { $entry in
                VStack(alignment: .leading, spacing: 8) {
                    Toggle(isOn: $entry.include) {
                        DatePicker("", selection: $entry.date, displayedComponents: .date)
                            .labelsHidden()
                    }
                    HStack(spacing: 8) {
                        TextField("Tail", text: $entry.tailNumber)
                            .textInputAutocapitalization(.characters)
                        TextField("From", text: $entry.fromIdent)
                            .textInputAutocapitalization(.characters)
                        TextField("To", text: $entry.toIdent)
                            .textInputAutocapitalization(.characters)
                        TextField("Hrs", value: $entry.hours, format: .number)
                            .keyboardType(.decimalPad)
                            .frame(width: 48)
                    }
                    .font(.callout)
                    .autocorrectionDisabled()
                }
                .padding(.vertical, 2)
            }
        }
    }

    // MARK: - Scan pipeline

    private func loadAndScan(_ item: PhotosPickerItem) async {
        errorMessage = nil
        isScanning = true
        defer { isScanning = false }
        guard let data = try? await item.loadTransferable(type: Data.self) else {
            errorMessage = "Couldn't load that photo."
            return
        }
        await scan(data)
    }

    private func loadAndScan(fileURL url: URL) async {
        errorMessage = nil
        isScanning = true
        defer { isScanning = false }
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url) else {
            errorMessage = "Couldn't open that file."
            return
        }
        await scan(data)
    }

    private func scan(_ data: Data) async {
        guard let image = UIImage(data: data) else {
            errorMessage = "That file isn't a photo TailTrack can read."
            return
        }
        pageImage = image
        do {
            let rows = try await LogbookScanner.recognizeRows(in: image)
            entries = LogbookScanParser.parse(rows: rows, lookup: { airports.lookup($0) })
            scanned = true
        } catch {
            errorMessage = "Text recognition failed: \(error.localizedDescription)"
        }
    }

    private func importEntries() {
        var imported: [UUID] = []
        for entry in entries where entry.include {
            let flight = Flight(
                tailNumber: NNumber.normalize(entry.tailNumber),
                typeCode: "",
                departure: airports.lookup(entry.fromIdent),
                destination: airports.lookup(entry.toIdent),
                startedTracking: entry.date,
                takeoffTime: entry.hours > 0 ? entry.date : nil,
                landingTime: entry.hours > 0 ? entry.date.addingTimeInterval(entry.hours * 3600) : nil,
                notes: "Imported from logbook scan."
            )
            logbook.add(flight)
            imported.append(flight.id)
        }
        PastFlightPathFinder.shared.findPaths(for: imported, logbook: logbook,
                                              fleet: fleet, airports: airports)
    }
}
