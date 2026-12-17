import Charts
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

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
    @Published var attachedVideo: (Data,String)?
    @Published var isGenerating = false
    @Published var statusStage = ""
    @Published var errorMessage: String?

    func sendPrompt(courseContext: String?, overrideText: String? = nil) async {
        let typed = (overrideText ?? inputText).trimmingCharacters(in: .whitespacesAndNewlines)
        let rawPrompt = typed.isEmpty && (attachedImageData != nil || attachedVideo != nil) ? "Explain the attached study material." : typed
        guard !rawPrompt.isEmpty, !isGenerating else { return }

        let imagePayload = attachedImageData
        let videoPayload = attachedVideo
        if overrideText == nil {
            inputText = ""
            attachedImageData = nil
            attachedVideo = nil
        }

        messages.append(TutorChatMessage(isUser: true, text: rawPrompt, imageData: imagePayload, structured: nil))
        errorMessage = nil

        isGenerating = true
        statusStage = "Analyzing your question..."

        do {
            let answer = try await requestStructuredAnswer(
                prompt: rawPrompt,
                mode: selectedMode,
                imageData: imagePayload,
                videoData: videoPayload,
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
        videoData: (Data,String)?,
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

        let history = messages.dropLast().suffix(12).map { ["role": $0.isUser ? "user" : "model", "text": $0.text] }
        var attachment: [String:String]?
        if let (data, type) = videoData {
            attachment = ["mime_type": type, "data": data.base64EncodedString()]
        } else if let imageData {
            guard let image = UIImage(data: imageData), image.size.width > 0, image.size.height > 0 else {
                throw TutorImageError.unreadable
            }
            let scale = min(1, 2560 / max(image.size.width, image.size.height))
            let size = CGSize(width: max(1, (image.size.width * scale).rounded()),
                              height: max(1, (image.size.height * scale).rounded()))
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            format.opaque = true
            let jpeg = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.9) { context in
                UIColor.white.setFill()
                context.fill(CGRect(origin: .zero, size: size))
                image.draw(in: CGRect(origin: .zero, size: size))
            }
            guard jpeg.count <= 8 * 1024 * 1024 else { throw TutorImageError.tooLarge }
            attachment = ["mime_type": "image/jpeg", "data": jpeg.base64EncodedString()]
        }
        statusStage = "Waiting for Amar Tutor"
        return try await APIClient.shared.askTutor(prompt: fullPrompt, history: Array(history), attachment: attachment)
    }
}

private enum TutorImageError: LocalizedError {
    case unreadable, tooLarge

    var errorDescription: String? {
        switch self {
        case .unreadable: return "This image could not be opened. Try a different image."
        case .tooLarge: return "Choose a smaller image."
        }
    }
}

struct AmarTutorView: View {
    var courseContext: String? = nil

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @StateObject private var viewModel = AmarTutorViewModel()
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var pickingVideo = false
    @State private var showingLive = false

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
        .sheet(isPresented: $showingLive) { AmarTutorLiveSheet() }
        .fileImporter(isPresented: $pickingVideo, allowedContentTypes: [.mpeg4Movie, .quickTimeMovie], onCompletion: attachVideo)
        .onChange(of: selectedPhotoItem) { newItem in
            Task {
                if let data = try? await newItem?.loadTransferable(type: Data.self) {
                    viewModel.attachedImageData = data
                    viewModel.attachedVideo = nil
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

    private func attachVideo(_ result: Result<URL, Error>) {
        do {
            let url = try result.get()
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let reader = try FileHandle(forReadingFrom: url)
            defer { try? reader.close() }
            let limit = 8 * 1024 * 1024
            guard let data = try reader.read(upToCount: limit + 1), data.count <= limit else {
                viewModel.errorMessage = "Choose a video up to 8 MB."
                return
            }
            viewModel.attachedImageData = nil
            viewModel.attachedVideo = (data,url.pathExtension.lowercased() == "mov" ? "video/quicktime" : "video/mp4")
        } catch {
            viewModel.errorMessage = "The video could not be attached."
        }
    }

    private var composerBar: some View {
        VStack(spacing: 6) {
            Button("Open live conversation") { showingLive = true }.font(.footnote)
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

            if viewModel.attachedVideo != nil {
                Button("Remove attached video") { viewModel.attachedVideo = nil }.font(.caption)
            }
            HStack(spacing: 8) {
                Button { pickingVideo = true } label: {
                    Image(systemName: "video.badge.plus").frame(width: 44, height: 44)
                }.accessibilityLabel("Attach short video")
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
                .disabled(viewModel.inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && viewModel.attachedImageData == nil && viewModel.attachedVideo == nil || viewModel.isGenerating)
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
