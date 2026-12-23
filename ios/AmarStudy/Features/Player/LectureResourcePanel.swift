import PDFKit
import SwiftUI
import WebKit

struct LectureResources: Decodable {
    struct Document: Decodable, Identifiable {
        let id: String
        let title: String
        let mime_type: String
    }
    let documents: [Document]?
    let drive_previews: [URL]?
    let youtube_available: Bool?
}

struct LectureResourcePanel: View {
    let api: APIClient
    let lessonId: Int64
    var linkedVideo = false
    @State private var resources: LectureResources?
    @State private var showReader = false
    @State private var pdf: Data?
    @State private var drive: URL?
    @State private var youtube: URL?
    @State private var message: String?
    @State private var request: Task<Void, Never>?

    var body: some View {
        VStack { resourcesContent }.task(id: lessonId) { await load() }
            .onDisappear { request?.cancel() }
    }

    @ViewBuilder
    private var resourcesContent: some View {
        if let resources {
            let pdfs = (resources.documents ?? []).filter { $0.mime_type == "application/pdf" }
            let links = (resources.drive_previews ?? []).filter(DrivePreviewView.isApproved)
            let showVideo = linkedVideo && resources.youtube_available == true
            if !pdfs.isEmpty || !links.isEmpty || showVideo {
                DisclosureGroup("Lecture sheets and resources") {
                    ForEach(pdfs) { document in
                        Button {
                            request?.cancel()
                            pdf = nil; drive = nil; youtube = nil; message = nil; showReader = true
                            request = Task {
                                do {
                                    let data = try await api.readLecturePDF(lessonId: lessonId, documentId: document.id)
                                    if !Task.isCancelled { pdf = data }
                                } catch {
                                    if !Task.isCancelled { message = "Could not open the lecture sheet." }
                                }
                            }
                        } label: {
                            Label(document.title, systemImage: "doc.text")
                        }
                    }
                    ForEach(Array(links.enumerated()), id: \.offset) { item in
                        Button {
                            request?.cancel()
                            pdf = nil; youtube = nil; message = nil; drive = item.element; showReader = true
                        } label: {
                            Label(links.count == 1 ? "Read Drive resource" : "Read Drive resource \(item.offset + 1)",
                                  systemImage: "book")
                        }
                    }
                    if showVideo {
                        Button {
                            request?.cancel()
                            pdf = nil; drive = nil; youtube = nil; message = nil; showReader = true
                            request = Task {
                                let url = try? await api.fetchYouTubeEmbed(lessonId: lessonId)
                                if !Task.isCancelled {
                                    youtube = url
                                    if url == nil { message = "Could not open the linked video." }
                                }
                            }
                        } label: { Label("Play linked video", systemImage: "play.rectangle") }
                    }
                }
                .padding(10)
                .sheet(isPresented: $showReader, onDismiss: { request?.cancel() }) {
                    NavigationStack {
                        Group {
                            if let drive { DrivePreviewView(url: drive) }
                            else if let youtube {
                                OfficialYouTubeView(url: youtube, start: 0, onFailure: {
                                    self.youtube = nil
                                    message = "Could not play the linked video."
                                }, onPosition: { _, _, _, _ in })
                            }
                            else if let pdf { LecturePDFView(data: pdf) }
                            else if let message { Text(message).padding() }
                            else { ProgressView() }
                        }
                        .navigationTitle("Resource preview")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar { ToolbarItem(placement: .confirmationAction) {
                            Button("Done") { showReader = false }
                        } }
                    }
                }
            }
        }
    }

    private func reset() {
        request?.cancel()
        showReader = false
        pdf = nil
        drive = nil
        youtube = nil
        resources = nil
    }

    private func load() async {
        reset()
        let result = try? await api.fetchLectureResources(lessonId: lessonId)
        if !Task.isCancelled { resources = result }
    }
}

private struct LecturePDFView: UIViewRepresentable {
    let data: Data
    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.document = PDFDocument(data: data)
        return view
    }
    func updateUIView(_ view: PDFView, context: Context) {}
}

private struct DrivePreviewView: UIViewRepresentable {
    let url: URL

    static func isApproved(_ url: URL) -> Bool {
        guard url.scheme == "https", url.user == nil, url.password == nil, url.port == nil || url.port == 443,
              ["drive.google.com", "docs.google.com"].contains(url.host ?? "") else { return false }
        let path = url.path
        return path.hasSuffix("/preview") || (url.host == "drive.google.com" && path == "/embeddedfolderview")
    }

    func makeCoordinator() -> Coordinator { Coordinator() }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        let view = WKWebView(frame: .zero, configuration: config)
        view.navigationDelegate = context.coordinator
        view.load(URLRequest(url: url))
        return view
    }
    func updateUIView(_ view: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKNavigationDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if action.targetFrame?.isMainFrame == false {
                decisionHandler(.allow)
                return
            }
            decisionHandler(action.request.url.map(DrivePreviewView.isApproved) == true ? .allow : .cancel)
        }
    }
}
