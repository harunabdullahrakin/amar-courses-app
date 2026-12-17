import SwiftUI
import WebKit
import UIKit

struct OfficialYouTubeView: UIViewRepresentable {
    let url: URL
    let start: Int
    let onFailure: () -> Void
    let onPosition: (Double, Double, Bool, Bool) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onFailure: onFailure, onPosition: onPosition)
    }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.userContentController.add(context.coordinator, name: "lessonPlayer")
        let view = WKWebView(frame: .zero, configuration: config)
        view.navigationDelegate = context.coordinator
        view.isOpaque = false
        view.backgroundColor = .black
        view.scrollView.isScrollEnabled = false

        guard var embed = URLComponents(url: url, resolvingAgainstBaseURL: false),
              embed.scheme == "https", embed.host == "www.youtube-nocookie.com",
              embed.port == nil, embed.user == nil, embed.password == nil,
              embed.path.range(of: #"^/embed/[A-Za-z0-9_-]{11}$"#, options: .regularExpression) != nil else {
            DispatchQueue.main.async(execute: onFailure)
            return view
        }
        embed.queryItems = [
            URLQueryItem(name: "enablejsapi", value: "1"),
            URLQueryItem(name: "playsinline", value: "1"),
            URLQueryItem(name: "origin", value: "https://\(APIConfig.workerHost)"),
            URLQueryItem(name: "start", value: String(max(0, start)))
        ]
        let src = (embed.url?.absoluteString ?? "").replacingOccurrences(of: "&", with: "&amp;")
        view.loadHTMLString("""
        <!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body,iframe{width:100%;height:100%;margin:0;border:0;background:black;display:block}</style>
        <iframe id="video" src="\(src)" title="Official YouTube player"
          allow="autoplay; encrypted-media; fullscreen; picture-in-picture" allowfullscreen></iframe>
        <script>
          const emit = (type, payload={}) => window.webkit.messageHandlers.lessonPlayer.postMessage({type, ...payload});
          const position = (p, ended=false, paused=false) => emit('position', {
            seconds:p.getCurrentTime(), duration:p.getDuration(), ended, paused
          });
          window.onYouTubeIframeAPIReady = () => new YT.Player('video', {events:{
            onReady: ({target}) => {
              emit('ready');
              const observer = new IntersectionObserver(([entry]) => {
                if (entry.intersectionRatio <= .5) return;
                observer.disconnect();
                target.playVideo();
              }, {threshold:[.51]});
              observer.observe(document.getElementById('video'));
              setInterval(() => { if (target.getPlayerState() === 1) position(target); }, 1000);
            },
            onStateChange: ({target,data}) => {
              if (data === 0 || data === 2) position(target, data === 0, data === 2);
            },
            onError: () => emit('failed')
          }});
        </script>
        <script src="https://www.youtube.com/iframe_api"></script>
        """, baseURL: APIConfig.baseURL)
        context.coordinator.startTimeout()
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {}

    static func dismantleUIView(_ view: WKWebView, coordinator: Coordinator) {
        coordinator.timeout?.cancel()
        view.configuration.userContentController.removeScriptMessageHandler(forName: "lessonPlayer")
        view.stopLoading()
    }

    final class Coordinator: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
        let onFailure: () -> Void
        let onPosition: (Double, Double, Bool, Bool) -> Void
        var timeout: DispatchWorkItem?

        init(onFailure: @escaping () -> Void, onPosition: @escaping (Double, Double, Bool, Bool) -> Void) {
            self.onFailure = onFailure
            self.onPosition = onPosition
        }

        func startTimeout() {
            let task = DispatchWorkItem(block: onFailure)
            timeout = task
            DispatchQueue.main.asyncAfter(deadline: .now() + 15, execute: task)
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.frameInfo.isMainFrame, let body = message.body as? [String: Any] else { return }
            switch body["type"] as? String {
            case "ready":
                timeout?.cancel()
            case "failed":
                timeout?.cancel()
                onFailure()
            case "position":
                guard let seconds = body["seconds"] as? Double, let duration = body["duration"] as? Double else { return }
                onPosition(seconds, duration, body["ended"] as? Bool == true, body["paused"] as? Bool == true)
            default: break
            }
        }

        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if action.navigationType == .linkActivated || action.targetFrame == nil {
                if let target = action.request.url, target.scheme == "https",
                   ["www.youtube.com", "www.youtube-nocookie.com", "youtu.be"].contains(target.host ?? "") {
                    UIApplication.shared.open(target)
                }
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }
    }
}
