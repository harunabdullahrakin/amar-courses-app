import SwiftUI
import WebKit

struct AmarTutorLiveSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var request: URLRequest?
    @State private var failed = false

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text("Amar Tutor Live").font(.headline)
                Spacer()
                Button("Close") { dismiss() }
            }
            .padding()
            if let request {
                TutorLiveBrowser(request: request)
            } else if failed {
                Text("Could not open Live. Close this window and try again.")
                    .padding()
            } else {
                ProgressView().padding()
            }
        }
        .task {
            do {
                let ticket = try await APIClient.shared.tutorAppTicket()
                guard ticket.range(of: #"^[a-f0-9]{64}$"#, options: .regularExpression) != nil else {
                    failed = true
                    return
                }
                var post = URLRequest(url: TutorLiveBrowser.url)
                post.httpMethod = "POST"
                post.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
                post.httpBody = Data("ticket=\(ticket)".utf8)
                request = post
            } catch is CancellationError {
                return
            } catch {
                failed = true
            }
        }
    }
}

private struct TutorLiveBrowser: UIViewRepresentable {
    static let url = URL(string: "https://app.scholar.zone.id/tutor/live")!
    let request: URLRequest

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true
        let view = WKWebView(frame: .zero, configuration: config)
        view.navigationDelegate = context.coordinator
        view.uiDelegate = context.coordinator
        view.load(request)
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {}

    static func dismantleUIView(_ view: WKWebView, coordinator: Coordinator) {
        view.stopLoading()
        view.loadHTMLString("", baseURL: nil)
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate {
        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            decisionHandler(navigationAction.targetFrame?.isMainFrame == true &&
                            navigationAction.request.url == TutorLiveBrowser.url ? .allow : .cancel)
        }

        func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin,
                     initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType,
                     decisionHandler: @escaping (WKPermissionDecision) -> Void) {
            decisionHandler(frame.isMainFrame && origin.protocol == "https" &&
                            origin.host == TutorLiveBrowser.url.host ? .prompt : .deny)
        }
    }
}
