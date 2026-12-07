import SwiftUI

/// 사진 한 장의 얼굴 가리기 편집 상태 (TODO_4/I3, Android `FaceBlurEditorState`). 사진이 바뀌면 새로 만들어요.
/// 사진·검출 결과는 메모리에만 있고 파일·로그·서버에 남기지 않아요. 서버는 가렸는지 모르고, 가린 사진만 받아요.
@MainActor
@Observable
final class FaceBlurEditor {
    let mode: BlurMode
    private(set) var state: FaceBlurState?
    private(set) var detecting: Bool
    private(set) var failed = false
    /// 사진을 작업 이미지로 만들지 못했어요 — 이때는 기능을 끈 것처럼(`off`) 원본 화면·경로를 써요.
    private(set) var unavailable = false
    /// 켜면 사진 위를 끌어서 가릴 곳을 직접 그려요. 한 곳을 그리면 꺼져요.
    var addMode = false
    /// 화면에 보여 줄 사진 — 고른 곳이 실제로 모자이크된(올라갈) 그림이에요.
    private(set) var preview: UIImage?

    /// 바로 세우고 긴 변 2048 이하로 줄인 작업 이미지. 검출·모자이크·업로드 모두 이 그림 기준이에요.
    @ObservationIgnored private var working: CGImage?
    @ObservationIgnored private var previewTask: Task<Void, Never>?

    init(mode: BlurMode) {
        self.mode = mode
        detecting = mode != .off
    }

    var enabled: Bool { mode != .off && !unavailable }
    /// 실제로 모자이크할 영역
    var selected: [FaceRegion] { state?.selected() ?? [] }

    /// 사진이 정해지면 기기 안에서 얼굴을 찾아요. `off` 면 찾지 않아요.
    /// 중간에 취소됐다가 다시 불려도 이어서 찾아요(끝난 뒤에는 다시 찾지 않아요).
    func start(photo: UIImage, detector: FaceDetecting) async {
        guard enabled, state == nil else { return }
        if working == nil {
            let made = await Task.detached(priority: .userInitiated) { FaceMosaicImage.workingImage(from: photo) }.value
            guard !Task.isCancelled else { return }
            guard let made else {
                unavailable = true
                detecting = false
                return
            }
            working = made
            preview = UIImage(cgImage: made)
        }
        guard let image = working else { return }
        let outcome = await detectFaceState(width: image.width, height: image.height, mode: mode) {
            try await detector.detect(image, orientation: .up)
        }
        guard !Task.isCancelled else { return }
        state = outcome.state
        failed = outcome.failed
        detecting = false
        refreshPreview()
    }

    func update(_ change: (FaceBlurState) -> FaceBlurState) {
        guard let state else { return }
        let next = change(state)
        guard next != state else { return }
        self.state = next
        refreshPreview()
    }

    /// 올릴 JPEG — `regions` 를 픽셀에 모자이크한 그림. 만들지 못하면 nil 이고, 이때 원본을 대신 올리면 안 돼요.
    func blurredJPEG(regions: [FaceRegion]) async -> Data? {
        guard let working else { return nil }
        return await Task.detached(priority: .userInitiated) { FaceMosaicImage.uploadJPEG(working, regions: regions) }.value
    }

    /// 고른 곳이 바뀌면 미리보기를 다시 만들어요. 늦게 끝난 옛 결과는 버려요.
    private func refreshPreview() {
        guard let working else { return }
        let regions = selected
        previewTask?.cancel()
        previewTask = Task {
            let image = await Task.detached(priority: .userInitiated) { FaceMosaicImage.applyBlur(working, regions: regions) }.value
            guard !Task.isCancelled, let image else { return }
            preview = UIImage(cgImage: image)
        }
    }
}

/// 사진 + 얼굴 상자(누르면 켜고 끄기) + 직접 그리기 층. 미리보기는 실제로 올라갈 모자이크 결과예요. 임시 UI: Figma 확정 시 교체.
struct FaceBlurPhoto: View {
    let photo: UIImage
    let editor: FaceBlurEditor

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .topLeading) {
                Image(uiImage: editor.preview ?? photo)
                    .resizable()
                    .scaledToFit()
                    .frame(width: proxy.size.width, height: proxy.size.height)
                    .accessibilityLabel("올릴 사진 미리보기")
                if let state = editor.state, editor.enabled {
                    let viewport = FitViewport(imageWidth: state.imageWidth, imageHeight: state.imageHeight,
                                               viewWidth: proxy.size.width, viewHeight: proxy.size.height)
                    let numbers = Dictionary(uniqueKeysWithValues: state.regions.enumerated().map { ($1.id, $0 + 1) })
                    ForEach(drawOrder(state.regions)) { region in
                        RegionBox(region: region, number: numbers[region.id] ?? 0, viewport: viewport, enabled: !editor.addMode,
                                  onToggle: { editor.update { $0.toggle(region.id) } },
                                  onRemove: { editor.update { $0.removeManual(region.id) } })
                    }
                    if editor.addMode {
                        DrawRegionLayer(viewport: viewport) { rect in
                            if rect.width >= FaceBlurText.minManualRegion && rect.height >= FaceBlurText.minManualRegion {
                                editor.update { $0.addManual(rect) }
                            }
                            editor.addMode = false
                        }
                    }
                }
                if editor.detecting {
                    Color.ink.opacity(0.15)
                    ProgressView()
                        .tint(.onAccent)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
        }
    }
}

/// 얼굴 상자 하나. 작은 얼굴은 누름 영역을 44pt 까지 넓혀요. 직접 그린 영역은 오른쪽 위에 지우기 버튼이 있어요.
private struct RegionBox: View {
    let region: FaceRegion
    let number: Int
    let viewport: FitViewport
    let enabled: Bool
    let onToggle: () -> Void
    let onRemove: () -> Void

    var body: some View {
        let rect = viewport.toView(region.rect)
        let target = touchTarget(rect, minSize: HLayout.minTouch)
        ZStack(alignment: .topTrailing) {
            Button(action: onToggle) {
                outline
                    .frame(width: rect.width, height: rect.height)
                    .offset(x: rect.minX - target.minX, y: rect.minY - target.minY)
                    .frame(width: target.width, height: target.height, alignment: .topLeading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(faceRegionDescription(region, number: number))
            if region.source == .manual {
                Button(action: onRemove) {
                    HIconView(icon: .close, size: 14, color: .onAccent)
                        .frame(width: 22, height: 22)
                        .background(Color.ink.opacity(0.7), in: Circle())
                        .frame(width: HLayout.minTouch, height: HLayout.minTouch)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("직접 그린 영역 \(number) 지우기")
            }
        }
        .frame(width: target.width, height: target.height)
        .position(x: target.midX, y: target.midY)
        .disabled(!enabled)
    }

    /// 가린 상자는 accent 테두리. 안 가린 상자는 흰 테두리 + 어두운 바깥선으로 밝은 사진에서도 보이게
    @ViewBuilder
    private var outline: some View {
        let shape = RoundedRectangle(cornerRadius: 4, style: .continuous)
        if region.blurred {
            shape.strokeBorder(Color.accent, lineWidth: 2.5)
        } else {
            shape.strokeBorder(Color.ink.opacity(0.35), lineWidth: 3)
                .overlay(shape.inset(by: 1).strokeBorder(Color.white, lineWidth: 2))
        }
    }
}

/// 끌어서 사각형을 그리는 층. 그리는 동안 테두리를 보여 주고, 손을 떼면 이미지 좌표로 넘겨요.
private struct DrawRegionLayer: View {
    let viewport: FitViewport
    let onRect: (PixelRect) -> Void

    @State private var start: CGPoint?
    @State private var current: CGPoint?

    var body: some View {
        Color.clear
            .contentShape(Rectangle())
            .overlay(alignment: .topLeading) {
                if let start, let current {
                    Rectangle()
                        .stroke(Color.accent, lineWidth: 2)
                        .frame(width: abs(current.x - start.x), height: abs(current.y - start.y))
                        .offset(x: min(start.x, current.x), y: min(start.y, current.y))
                        .allowsHitTesting(false)
                }
            }
            .gesture(
                DragGesture(minimumDistance: 4)
                    .onChanged { value in
                        start = value.startLocation
                        current = value.location
                    }
                    .onEnded { value in
                        start = nil
                        current = nil
                        onRect(viewport.dragToImageRect(from: value.startLocation, to: value.location))
                    }
            )
            .accessibilityElement()
            .accessibilityLabel("가릴 곳을 손가락으로 끌어서 그려 주세요")
    }
}

/// 사진 아래 안내와 버튼(영역 추가, 모두 가리기/풀기). 임시 UI.
struct FaceBlurControls: View {
    let editor: FaceBlurEditor

    var body: some View {
        if editor.enabled {
            VStack(alignment: .leading, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(faceBlurGuide(editor.state, detecting: editor.detecting, failed: editor.failed))
                        .font(.plex(14, .semibold))
                        .foregroundStyle(.ink)
                    Text(FaceBlurText.checkHint)
                        .font(.caption12)
                        .foregroundStyle(.textSecondary)
                }
                if let state = editor.state {
                    HStack(spacing: 6) {
                        HChip(editor.addMode ? "사진 위를 끌어 주세요" : "영역 추가", isSelected: editor.addMode) {
                            editor.addMode.toggle()
                        }
                        if !state.regions.isEmpty {
                            let allHidden = state.regions.allSatisfy(\.blurred)
                            HChip(allHidden ? "모두 풀기" : "모두 가리기", isSelected: false) {
                                editor.update { $0.applyDefaultMode(allHidden ? .tapOnly : .all) }
                            }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
