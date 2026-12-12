import Charts
import PhotosUI
import SwiftUI
import UIKit

struct TutorChatMessage: Identifiable {
    let id = UUID()
    let isUser: Bool
    let text: String
    let imageData: Data?
    let structured: StructuredTutorAnswer?
}

@MainActor
final class AmarTutorViewModel: ObservableObject {
    @Published var messages: [TutorChatMessage] = []
    @Published var inputText = ""
    @Published var selectedMode: TutorPromptMode = .auto
    @Published var attachedImageData: Data?
    @Published var isGenerating = false
    @Published var statusStage = ""
    @Published var errorMessage: String?

    private var geminiApiKey: String {
        (Bundle.main.object(forInfoDictionaryKey: "AMAR_GEMINI_API_KEY") as? String ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var customEndpoint: String {
        (Bundle.main.object(forInfoDictionaryKey: "AMAR_AI_TUTOR_ENDPOINT") as? String ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var isConfigured: Bool {
        !geminiApiKey.isEmpty || !customEndpoint.isEmpty
    }

    func sendPrompt(courseContext: String?, overrideText: String? = nil) async {
        let rawPrompt = (overrideText ?? inputText).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !rawPrompt.isEmpty, !isGenerating else { return }

        let imagePayload = attachedImageData
        if overrideText == nil {
            inputText = ""
            attachedImageData = nil
        }

        messages.append(TutorChatMessage(isUser: true, text: rawPrompt, imageData: imagePayload, structured: nil))
        errorMessage = nil

        guard isConfigured else {
            errorMessage = "Amar Tutor AI key/endpoint is not configured in this iOS build. Configure AMAR_GEMINI_API_KEY or AMAR_AI_TUTOR_ENDPOINT in GitHub Actions secrets to enable live AI tutoring."
            return
        }

        isGenerating = true
        statusStage = "Analyzing your question..."

        do {
            let answer = try await requestStructuredAnswer(
                prompt: rawPrompt,
                mode: selectedMode,
                imageData: imagePayload,
                courseContext: courseContext
            )
            messages.append(TutorChatMessage(isUser: false, text: answer.summary, imageData: nil, structured: answer))
        } catch {
            errorMessage = error.localizedDescription
        }

        isGenerating = false
        statusStage = ""
    }

    private func requestStructuredAnswer(
        prompt: String,
        mode: TutorPromptMode,
        imageData: Data?,
        courseContext: String?
    ) async throws -> StructuredTutorAnswer {
        let modeDirective: String
        switch mode {
        case .auto: modeDirective = ""
        case .graph: modeDirective = "[Mode: Interactive Graph — include a mathematically accurate 'graph' with numeric points and concise steps.]\n"
        case .stepByStep: modeDirective = "[Mode: Step-by-Step — provide 4-5 clear expandable steps, key formulas, and a quick check.]\n"
        case .quizMe: modeDirective = "[Mode: Quiz Me — provide a brief recap and 2 interactive MCQ quiz items with explanations.]\n"
        }
        let contextPrefix = (courseContext?.nonEmpty).map { "[Course context: \($0)]\n" } ?? ""
        let fullPrompt = "\(contextPrefix)\(modeDirective)\(prompt)"

        let systemText = """
        You are the AmarStudy Interactive Study Tutor for Bangladeshi students (SSC, HSC, Engineering, Medical, Varsity).
        Respond strictly with valid JSON matching:
        {"summary":"string","formulas":["string"],"steps":[{"title":"string","detail":"string","takeaway":"string"}],"graph":{"title":"string","chartType":"LINE|BAR","xLabel":"string","yLabel":"string","caption":"string","points":[{"label":"string","x":0.0,"y":0.0}]},"quiz":[{"question":"string","options":["A","B","C","D"],"correctIndex":0,"explanation":"string"}],"followUps":["string"]}
        If the student writes in Bangla, write naturally in Bangla; otherwise write in English.
        """

        let endpointURL: URL
        if !customEndpoint.isEmpty, let url = URL(string: customEndpoint) {
            endpointURL = url
        } else {
            endpointURL = URL(string: "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=\(geminiApiKey)")!
        }

        var parts: [[String: Any]] = [["text": fullPrompt]]
        if let imageData {
            parts.insert([
                "inline_data": [
                    "mime_type": "image/jpeg",
                    "data": imageData.base64EncodedString()
                ]
            ], at: 0)
        }

        let payload: [String: Any] = [
            "system_instruction": ["parts": [["text": systemText]]],
            "contents": [["role": "user", "parts": parts]],
            "generationConfig": [
                "responseMimeType": "application/json",
                "maxOutputTokens": 4096
            ]
        ]

        var request = URLRequest(url: endpointURL)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        statusStage = "Generating interactive explanation..."
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            throw APIError.serverError(code, "Amar Tutor could not reach the AI service (HTTP \(code)).")
        }

        // Extract text from Gemini candidates JSON envelope or direct structured JSON
        if let direct = try? JSONDecoder().decode(StructuredTutorAnswer.self, from: data) {
            return direct
        }

        if let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let candidates = root["candidates"] as? [[String: Any]],
           let content = candidates.first?["content"] as? [String: Any],
           let respParts = content["parts"] as? [[String: Any]],
           let rawText = respParts.compactMap({ $0["text"] as? String }).joined().nonEmpty {
            let cleaned = rawText
                .replacingOccurrences(of: "```json", with: "")
                .replacingOccurrences(of: "```", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if let jsonData = cleaned.data(using: .utf8),
               let parsed = try? JSONDecoder().decode(StructuredTutorAnswer.self, from: jsonData) {
                return parsed
            }
            return StructuredTutorAnswer(summary: cleaned, formulas: nil, steps: nil, graph: nil, quiz: nil, followUps: nil)
        }

        throw APIError.invalidResponse("Amar Tutor returned an unreadable response.")
    }
}

struct AmarTutorView: View {
    var courseContext: String? = nil

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @StateObject private var viewModel = AmarTutorViewModel()
    @State private var selectedPhotoItem: PhotosPickerItem?

    private let starterPrompts = [
        "Explain projectile motion with a trajectory graph",
        "নিউটনের গতির সূত্রগুলো উদাহরণসহ ব্যাখ্যা করো",
        "Quiz me on HSC Organic Chemistry",
        "Plot y = x² - 4x + 3 step by step"
    ]

    var body: some View {
        VStack(spacing: 0) {
            // Mode selector bar
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(TutorPromptMode.allCases) { mode in
                        Button {
                            viewModel.selectedMode = mode
                        } label: {
                            Text(mode.rawValue)
                                .font(.caption.bold())
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .foregroundColor(viewModel.selectedMode == mode ? .white : .primary)
                                .background(viewModel.selectedMode == mode ? AmarTheme.primary(for: scheme) : AmarTheme.surfaceVariant(for: scheme))
                                .clipShape(Capsule())
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }

            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 14) {
                        if viewModel.messages.isEmpty {
                            welcomeCard
                        }

                        ForEach(viewModel.messages) { msg in
                            if msg.isUser {
                                userBubble(msg)
                            } else {
                                tutorReplyCard(msg)
                            }
                        }

                        if viewModel.isGenerating {
                            HStack(spacing: 10) {
                                ProgressView()
                                    .tint(AmarTheme.primary(for: scheme))
                                Text(viewModel.statusStage)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            .padding(14)
                            .background(AmarTheme.surface(for: scheme))
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }

                        if let err = viewModel.errorMessage {
                            Text(err)
                                .font(.caption)
                                .foregroundColor(AmarTheme.roseError)
                                .padding(12)
                                .background(AmarTheme.roseError.opacity(0.1))
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }

                        Color.clear.frame(height: 4).id("tutor_bottom")
                    }
                    .padding(16)
                    .frame(maxWidth: 820)
                    .frame(maxWidth: .infinity)
                }
                .onChange(of: viewModel.messages.count) { _ in
                    withAnimation { proxy.scrollTo("tutor_bottom", anchor: .bottom) }
                }
            }

            composerBar
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(courseContext.map { "Amar Tutor · \($0)" } ?? appState.strings.askTutorTitle)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: selectedPhotoItem) { newItem in
            Task {
                if let data = try? await newItem?.loadTransferable(type: Data.self) {
                    viewModel.attachedImageData = data
                }
            }
        }
    }

    private var welcomeCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                AmarStudyLogoBadge(size: 46, cornerRadius: 12, padding: 5)
                VStack(alignment: .leading, spacing: 2) {
                    Text(appState.strings.askTutorTitle)
                        .font(.headline.bold())
                    Text(appState.strings.askTutorSubtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            VStack(alignment: .leading, spacing: 8) {
                ForEach(starterPrompts, id: \.self) { prompt in
                    Button {
                        Task { await viewModel.sendPrompt(courseContext: courseContext, overrideText: prompt) }
                    } label: {
                        HStack {
                            Image(systemName: "sparkles")
                                .foregroundColor(AmarTheme.primary(for: scheme))
                            Text(prompt)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.primary)
                                .multilineTextAlignment(.leading)
                            Spacer()
                        }
                        .padding(11)
                        .background(AmarTheme.surfaceVariant(for: scheme))
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
            }
        }
        .padding(16)
        .background(AmarTheme.surface(for: scheme))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private func userBubble(_ msg: TutorChatMessage) -> some View {
        HStack {
            Spacer(minLength: 48)
            VStack(alignment: .trailing, spacing: 6) {
                if let data = msg.imageData, let uiImg = UIImage(data: data) {
                    Image(uiImage: uiImg)
                        .resizable()
                        .scaledToFill()
                        .frame(maxWidth: 180, maxHeight: 140)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                Text(msg.text)
                    .font(.subheadline)
                    .foregroundColor(.white)
                    .padding(12)
                    .background(AmarTheme.primary(for: scheme))
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
        }
    }

    private func tutorReplyCard(_ msg: TutorChatMessage) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(msg.structured?.summary ?? msg.text)
                .font(.subheadline)
                .foregroundStyle(.primary)

            if let formulas = msg.structured?.formulas, !formulas.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(formulas, id: \.self) { formula in
                            Text(formula)
                                .font(.caption.monospaced().bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(AmarTheme.primary(for: scheme).opacity(0.14))
                                .foregroundColor(AmarTheme.primary(for: scheme))
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }
                    }
                }
            }

            if let graph = msg.structured?.graph, !graph.points.isEmpty {
                TutorGraphCard(graph: graph)
            }

            if let steps = msg.structured?.steps, !steps.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(Array(steps.enumerated()), id: \.offset) { idx, step in
                        TutorStepRow(index: idx + 1, step: step)
                    }
                }
            }

            if let quizzes = msg.structured?.quiz, !quizzes.isEmpty {
                ForEach(quizzes) { item in
                    TutorQuizCard(item: item)
                }
            }

            if let followUps = msg.structured?.followUps, !followUps.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(followUps, id: \.self) { q in
                            Button {
                                Task { await viewModel.sendPrompt(courseContext: courseContext, overrideText: q) }
                            } label: {
                                Text(q)
                                    .font(.caption.weight(.medium))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 8)
                                    .background(AmarTheme.surfaceVariant(for: scheme))
                                    .foregroundStyle(.primary)
                                    .clipShape(Capsule())
                            }
                        }
                    }
                }
            }
        }
        .padding(14)
        .background(AmarTheme.surface(for: scheme))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var composerBar: some View {
        VStack(spacing: 6) {
            if let data = viewModel.attachedImageData, let img = UIImage(data: data) {
                HStack {
                    Image(uiImage: img)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 48, height: 48)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    Text("Photo attached")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer()
                    Button { viewModel.attachedImageData = nil } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
            }

            HStack(spacing: 8) {
                PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                    Image(systemName: "photo.badge.plus")
                        .font(.title3)
                        .foregroundColor(AmarTheme.primary(for: scheme))
                        .frame(width: 44, height: 44)
                }

                TextField(appState.strings.askTutorPlaceholder, text: $viewModel.inputText, axis: .vertical)
                    .lineLimit(1...4)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(AmarTheme.surfaceVariant(for: scheme))
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))

                Button {
                    Task { await viewModel.sendPrompt(courseContext: courseContext) }
                } label: {
                    Image(systemName: "arrow.up.circle.fill")
                        .font(.system(size: 34))
                        .foregroundColor(AmarTheme.primary(for: scheme))
                }
                .disabled(viewModel.inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || viewModel.isGenerating)
                .frame(width: 44, height: 44)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(AmarTheme.surface(for: scheme))
        }
    }
}

private struct TutorGraphCard: View {
    let graph: TutorGraph
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(graph.title)
                .font(.caption.bold())
            Chart(graph.points) { pt in
                if graph.chartType.uppercased() == "BAR" {
                    BarMark(
                        x: .value(graph.xLabel, pt.label),
                        y: .value(graph.yLabel, pt.y)
                    )
                    .foregroundStyle(AmarTheme.primary(for: scheme))
                } else {
                    LineMark(
                        x: .value(graph.xLabel, pt.x),
                        y: .value(graph.yLabel, pt.y)
                    )
                    .foregroundStyle(AmarTheme.primary(for: scheme))
                    PointMark(
                        x: .value(graph.xLabel, pt.x),
                        y: .value(graph.yLabel, pt.y)
                    )
                    .foregroundStyle(AmarTheme.secondary(for: scheme))
                }
            }
            .frame(height: 180)
            if let caption = graph.caption, !caption.isEmpty {
                Text(caption)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(12)
        .background(AmarTheme.surfaceVariant(for: scheme))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

private struct TutorStepRow: View {
    let index: Int
    let step: TutorStep
    @State private var expanded = true
    @State private var completed = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Button { completed.toggle() } label: {
                    Image(systemName: completed ? "checkmark.circle.fill" : "circle")
                        .foregroundColor(completed ? AmarTheme.secondary(for: scheme) : .secondary)
                }
                Text("\(index). \(step.title)")
                    .font(.caption.bold())
                Spacer()
                Button { expanded.toggle() } label: {
                    Image(systemName: expanded ? "chevron.up" : "chevron.down")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            if expanded {
                Text(step.detail)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                if let takeaway = step.takeaway, !takeaway.isEmpty {
                    Text("Tip: \(takeaway)")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(AmarTheme.primary(for: scheme))
                }
            }
        }
        .padding(10)
        .background(AmarTheme.surfaceVariant(for: scheme))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

private struct TutorQuizCard: View {
    let item: TutorQuizItem
    @State private var selectedIndex: Int?
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(item.question)
                .font(.caption.bold())

            ForEach(Array(item.options.enumerated()), id: \.offset) { idx, option in
                let isSelected = selectedIndex == idx
                let isCorrect = idx == item.correctIndex
                let bg: Color = {
                    guard selectedIndex != nil else { return AmarTheme.surface(for: scheme) }
                    if isCorrect { return AmarTheme.secondary(for: scheme).opacity(0.2) }
                    if isSelected { return AmarTheme.roseError.opacity(0.2) }
                    return AmarTheme.surface(for: scheme)
                }()

                Button {
                    selectedIndex = idx
                } label: {
                    HStack {
                        Text(option)
                            .font(.caption)
                            .foregroundStyle(.primary)
                            .multilineTextAlignment(.leading)
                        Spacer()
                        if selectedIndex != nil && isCorrect {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundColor(AmarTheme.secondary(for: scheme))
                        }
                    }
                    .padding(10)
                    .background(bg)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
            }

            if selectedIndex != nil {
                Text(item.explanation)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .padding(.top, 2)
            }
        }
        .padding(12)
        .background(AmarTheme.surfaceVariant(for: scheme))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}
