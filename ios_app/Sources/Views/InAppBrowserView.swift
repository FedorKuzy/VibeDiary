import SwiftUI
import WebKit

struct InAppBrowserView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var urlText: String = UserDefaults.standard.string(forKey: "vibe_ios_last_url") ?? "https://gemini.google.com"
    @State private var currentURL: URL = URL(string: UserDefaults.standard.string(forKey: "vibe_ios_last_url") ?? "https://gemini.google.com") ?? URL(string: "https://gemini.google.com")!
    @State private var showDnsSheet = false
    @State private var dohHost: String = UserDefaults.standard.string(forKey: "vibe_ios_doh_host") ?? "dns.comss.one"
    @State private var dohEnabled: Bool = UserDefaults.standard.bool(forKey: "vibe_ios_doh_enabled")
    @State private var reloadToken = UUID()

    private let bookmarks: [(String, String)] = [
        ("Gemini", "https://gemini.google.com"),
        ("ChatGPT", "https://chatgpt.com"),
        ("Perplexity", "https://www.perplexity.ai"),
        ("МЭШ", "https://school.mos.ru")
    ]

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    TextField("Ссылка или поиск...", text: $urlText)
                        .textFieldStyle(.roundedBorder)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled(true)
                        .keyboardType(.URL)
                        .onSubmit { navigate(urlText) }

                    Button {
                        showDnsSheet.toggle()
                    } label: {
                        Label("DNS", systemImage: "network")
                            .font(.caption.bold())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 7)
                            .background((dohEnabled ? Color.green : store.accentColor).opacity(0.2), in: Capsule())
                            .foregroundStyle(dohEnabled ? .green : store.accentColor)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(bookmarks, id: \.0) { title, link in
                            Button(title) { navigate(link) }
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(Color.secondary.opacity(0.16), in: Capsule())
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 6)
                }

                if showDnsSheet {
                    VStack(alignment: .leading, spacing: 8) {
                        Toggle("Свой DNS (DoH)", isOn: $dohEnabled)
                            .font(.subheadline.bold())
                        TextField("Например: dns.comss.one", text: $dohHost)
                            .textFieldStyle(.roundedBorder)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)
                        Button("Сохранить DNS и обновить") {
                            UserDefaults.standard.set(dohEnabled, forKey: "vibe_ios_doh_enabled")
                            UserDefaults.standard.set(dohHost.trimmingCharacters(in: .whitespacesAndNewlines), forKey: "vibe_ios_doh_host")
                            showDnsSheet = false
                            reloadToken = UUID()
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding(12)
                    .background(Color(.secondarySystemBackground))
                }

                PersistentWebView(url: currentURL, reloadToken: reloadToken) { loaded in
                    urlText = loaded.absoluteString
                    UserDefaults.standard.set(loaded.absoluteString, forKey: "vibe_ios_last_url")
                }
            }
            .navigationTitle("Браузер")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func navigate(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let finalStr: String
        if trimmed.lowercased().hasPrefix("http://") || trimmed.lowercased().hasPrefix("https://") {
            finalStr = trimmed
        } else if !trimmed.contains(" ") && trimmed.contains(".") {
            finalStr = "https://\(trimmed)"
        } else {
            let encoded = trimmed.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? trimmed
            finalStr = "https://www.google.com/search?q=\(encoded)"
        }
        if let u = URL(string: finalStr) {
            currentURL = u
            urlText = finalStr
            UserDefaults.standard.set(finalStr, forKey: "vibe_ios_last_url")
        }
    }
}

private struct PersistentWebView: UIViewRepresentable {
    let url: URL
    let reloadToken: UUID
    let onNavigate: (URL) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onNavigate: onNavigate) }

    func makeUIView(context: Context) -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.websiteDataStore = .default() // Постоянное хранилище cookies и сессий (Gemini / Google)
        cfg.allowsInlineMediaPlayback = true
        let wv = WKWebView(frame: .zero, configuration: cfg)
        wv.navigationDelegate = context.coordinator
        wv.allowsBackForwardNavigationGestures = true
        wv.load(URLRequest(url: url))
        return wv
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        if context.coordinator.lastReloadToken != reloadToken {
            context.coordinator.lastReloadToken = reloadToken
            uiView.reload()
            return
        }
        if uiView.url?.absoluteString != url.absoluteString {
            uiView.load(URLRequest(url: url))
        }
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        let onNavigate: (URL) -> Void
        var lastReloadToken: UUID = UUID()
        init(onNavigate: @escaping (URL) -> Void) { self.onNavigate = onNavigate }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            if let u = webView.url { onNavigate(u) }
        }
    }
}
