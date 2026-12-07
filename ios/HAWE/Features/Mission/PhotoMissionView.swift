import AVFoundation
import PhotosUI
import SwiftUI

/// 07 미션 수행 · 사진 (Figma 1:638)
/// 카메라(플래시, 전·후면 전환) + 앨범 선택. 3:4 로 잘라서 올려요.
/// 사진을 고르면 기기 안에서 얼굴을 찾아 가릴 곳을 고르고, 가린 곳이 있으면 모자이크를 픽셀에 넣은 그림을 올려요 (TODO_4/I3).
struct PhotoMissionView: View {
    let topic: String
    /// 얼굴 가리기 기본값을 정해요 (갤러리 발굴이면 "추천" 설정에서 모두 가린 채로 시작)
    var template = ""
    var onSubmit: (SubmissionContent) async -> Bool = { _ in true }

    @State private var camera = CameraModel()
    @State private var isSubmitting = false
    @State private var photo: UIImage?
    @State private var albumItem: PhotosPickerItem?
    @State private var faceBlur: FaceBlurEditor?

    var body: some View {
        VStack(spacing: 16) {
            MissionHeader(hasDraft: photo != nil) {
                if photo == nil && camera.isAvailable {
                    Button { camera.isFlashOn.toggle() } label: {
                        HIconView(icon: .flash, size: 22, color: camera.isFlashOn ? .ink : .textTertiary)
                            .contentShape(Rectangle().inset(by: -11))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(camera.isFlashOn ? "플래시 끄기" : "플래시 켜기")
                }
            }

            MissionTitle(type: .photo, topic: topic)

            preview

            if photo != nil, let faceBlur {
                FaceBlurControls(editor: faceBlur)
            }

            Spacer(minLength: 0)

            if photo == nil {
                captureControls
            } else {
                // Figma 에 찍은 뒤 화면이 없어서 '다시 찍기 / 올리기' 두 버튼으로 정했어요.
                // 얼굴을 찾는 동안은 못 올려요("모두 가리기"인데 찾기 전에 원본이 올라가지 않게)
                let detecting = faceBlur?.detecting == true
                HStack(spacing: 8) {
                    HButton("다시 찍기", kind: .secondary) { choose(nil) }
                        .disabled(isSubmitting)
                    HButton(isSubmitting ? "올리는 중..." : detecting ? "얼굴 찾는 중..." : "올리기", action: submit)
                        .disabled(isSubmitting || detecting)
                }
            }
        }
        .padding(.horizontal, HLayout.screenPaddingCompact)
        .padding(.bottom, 40)
        .ignoresSafeArea(.container, edges: .bottom)
        .background(.bg)
        .task { await camera.start() }
        .task(id: faceBlur.map { ObjectIdentifier($0) }) {
            guard let faceBlur, let photo else { return }
            await faceBlur.start(photo: photo, detector: VisionFaceDetector())
        }
        .onDisappear { camera.stop() }
        .onChange(of: albumItem) { _, item in
            Task { await loadAlbumPhoto(item) }
        }
    }

    /// surfaceStrong · 모서리 24 · 3:4
    private var preview: some View {
        let shape = RoundedRectangle(cornerRadius: HRadius.largeCard, style: .continuous)
        return ZStack {
            shape.fill(.surfaceStrong)
            if let photo {
                if let faceBlur, faceBlur.enabled {
                    FaceBlurPhoto(photo: photo, editor: faceBlur)
                } else {
                    Image(uiImage: photo)
                        .resizable()
                        .scaledToFill()
                }
            } else if camera.isAvailable {
                CameraPreview(session: camera.session)
                    // 두 손가락 핀치로 확대·축소
                    .gesture(
                        MagnifyGesture()
                            .onChanged { camera.pinch($0.magnification) }
                            .onEnded { _ in camera.endPinch() }
                    )
            } else {
                VStack(spacing: 10) {
                    HIconView(icon: .camera, size: 34, color: .textTertiary)
                    Text(camera.isDenied ? "설정에서 카메라 권한을 켜 주세요" : "앨범에서 사진을 골라 주세요")
                        .font(.plex(14))
                        .foregroundStyle(.textSecondary)
                }
            }
        }
        .overlay(alignment: .bottom) {
            // 확대 배율. 누르면 1배로 돌아가요.
            if photo == nil && camera.isAvailable && camera.maxZoom > 1 {
                let label = CameraZoom.label(camera.zoom)
                Button { camera.setZoom(1) } label: {
                    Text(label)
                        .font(.plex(13, .semibold))
                        .foregroundStyle(.onAccent)
                        .monospacedDigit()
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.ink.opacity(0.55), in: Capsule())
                        .frame(minWidth: HLayout.minTouch, minHeight: HLayout.minTouch)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.bottom, 12)
                .accessibilityLabel("확대 \(label.dropLast())배, 누르면 1배로")
            }
        }
        .aspectRatio(3 / 4, contentMode: .fit)
        .frame(maxWidth: .infinity)
        .clipShape(shape)
        .layoutPriority(-1)
    }

    /// 좌우 20 · 앨범 52(모서리 14) · 셔터 84 · 전환 52(원)
    private var captureControls: some View {
        HStack {
            PhotosPicker(selection: $albumItem, matching: .images) {
                HIconView(icon: .image, size: 22)
                    .frame(width: 52, height: 52)
                    .overlay(
                        RoundedRectangle(cornerRadius: HRadius.input, style: .continuous)
                            .strokeBorder(.border, lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
            .accessibilityLabel("앨범에서 고르기")

            Spacer()

            Button {
                Task {
                    if let image = await camera.capture() {
                        choose(image.croppedToThreeByFour())
                    }
                }
            } label: {
                ZStack {
                    Circle().strokeBorder(.accent, lineWidth: 4).padding(2)
                    Circle().fill(.accent).frame(width: 64, height: 64)
                }
                .frame(width: 84, height: 84)
            }
            .buttonStyle(.plain)
            .disabled(!camera.isAvailable)
            .opacity(camera.isAvailable ? 1 : 0.4)
            .accessibilityLabel("사진 찍기")

            Spacer()

            Button { camera.flip() } label: {
                HIconView(icon: .flip, size: 22)
                    .frame(width: 52, height: 52)
                    .overlay(Circle().strokeBorder(.border, lineWidth: 1))
            }
            .buttonStyle(.plain)
            .disabled(!camera.isAvailable)
            .opacity(camera.isAvailable ? 1 : 0.4)
            .accessibilityLabel("카메라 전환")
        }
        .padding(.horizontal, 20)
    }

    /// 사진이 정해지면 얼굴 가리기 편집을 새로 시작해요. 기본 모드는 지금 "사진 설정"과 틀로 정해요.
    private func choose(_ image: UIImage?) {
        photo = image
        faceBlur = image.map { _ in
            FaceBlurEditor(mode: blurModeFor(template: template, choice: PhotoPrefs.shared.blurChoice))
        }
    }

    private func submit() {
        guard !isSubmitting, let photo, faceBlur?.detecting != true else { return }
        isSubmitting = true
        let hidden = faceBlur?.selected ?? []
        let editor = faceBlur
        Task {
            let jpeg: Data?
            if let editor, !hidden.isEmpty {
                // 가린 곳이 있으면 모자이크를 픽셀에 넣은 그림만 올려요. 만들지 못하면 원본을 대신 올리지 않아요.
                jpeg = await editor.blurredJPEG(regions: hidden)
            } else {
                jpeg = await Task.detached { photo.jpegData(compressionQuality: 0.85) }.value
            }
            if let jpeg, await onSubmit(.image(jpeg, fileExtension: "jpg")) { return }
            isSubmitting = false
        }
    }

    private func loadAlbumPhoto(_ item: PhotosPickerItem?) async {
        guard let item,
              let data = try? await item.loadTransferable(type: Data.self),
              let image = UIImage(data: data) else { return }
        choose(image.croppedToThreeByFour())
        albumItem = nil
    }
}

// MARK: - Camera

/// 카메라 세션 — 권한, 전·후면 전환, 플래시, 확대, 촬영
@MainActor
@Observable
final class CameraModel: NSObject {
    let session = AVCaptureSession()
    private(set) var isAvailable = false
    private(set) var isDenied = false
    var isFlashOn = false
    /// 지금 확대 배율과 이 카메라의 최대 배율. 찍은 사진에도 같은 배율이 들어가요.
    private(set) var zoom: CGFloat = 1
    private(set) var maxZoom: CGFloat = 1

    private let output = AVCapturePhotoOutput()
    @ObservationIgnored private var position: AVCaptureDevice.Position = .back
    private let queue = DispatchQueue(label: "hawe.camera")
    @ObservationIgnored private var continuation: CheckedContinuation<UIImage?, Never>?
    @ObservationIgnored private var device: AVCaptureDevice?
    /// 핀치를 시작할 때의 배율
    @ObservationIgnored private var pinchStart: CGFloat?

    func start() async {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: break
        case .notDetermined:
            guard await AVCaptureDevice.requestAccess(for: .video) else { isDenied = true; return }
        default:
            isDenied = true
            return
        }
        // 시뮬레이터처럼 카메라가 없으면 앨범만 써요.
        guard configure(position: position) else { return }
        isAvailable = true
        queue.async { [session] in session.startRunning() }
    }

    func stop() {
        queue.async { [session] in session.stopRunning() }
    }

    func flip() {
        let next: AVCaptureDevice.Position = position == .back ? .front : .back
        if configure(position: next) { position = next }
    }

    func setZoom(_ value: CGFloat) {
        guard let device else { return }
        let next = CameraZoom.clamp(value, deviceMin: device.minAvailableVideoZoomFactor, deviceMax: device.maxAvailableVideoZoomFactor)
        guard (try? device.lockForConfiguration()) != nil else { return }
        device.videoZoomFactor = next
        device.unlockForConfiguration()
        zoom = next
    }

    /// 핀치 중: 시작 배율 × 벌린 비율
    func pinch(_ magnification: CGFloat) {
        let start = pinchStart ?? zoom
        pinchStart = start
        setZoom(start * magnification)
    }

    func endPinch() {
        pinchStart = nil
    }

    func capture() async -> UIImage? {
        guard isAvailable, continuation == nil else { return nil }
        let settings = AVCapturePhotoSettings()
        if output.supportedFlashModes.contains(.on) {
            settings.flashMode = isFlashOn ? .on : .off
        }
        return await withCheckedContinuation { continuation in
            self.continuation = continuation
            output.capturePhoto(with: settings, delegate: self)
        }
    }

    @discardableResult
    private func configure(position: AVCaptureDevice.Position) -> Bool {
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position),
              let input = try? AVCaptureDeviceInput(device: device) else { return false }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .photo
        session.inputs.forEach { session.removeInput($0) }
        guard session.canAddInput(input) else { return false }
        session.addInput(input)
        if !session.outputs.contains(output), session.canAddOutput(output) {
            session.addOutput(output)
        }
        // 카메라를 새로 열면(앞·뒤 전환 포함) 1배부터
        self.device = device
        maxZoom = CameraZoom.clamp(device.maxAvailableVideoZoomFactor, deviceMin: device.minAvailableVideoZoomFactor,
                                   deviceMax: device.maxAvailableVideoZoomFactor)
        pinchStart = nil
        setZoom(1)
        return true
    }
}

extension CameraModel: AVCapturePhotoCaptureDelegate {
    nonisolated func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let image = photo.fileDataRepresentation().flatMap(UIImage.init(data:))
        Task { @MainActor in
            self.continuation?.resume(returning: image)
            self.continuation = nil
        }
    }
}

/// 카메라 미리보기 (화면을 꽉 채우게)
struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    final class PreviewView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }
}

extension UIImage {
    /// 가운데를 기준으로 3:4(세로) 로 잘라요.
    func croppedToThreeByFour() -> UIImage {
        let normalized = normalizedOrientation()
        guard let cg = normalized.cgImage else { return self }
        let width = CGFloat(cg.width), height = CGFloat(cg.height)
        let target: CGFloat = 3 / 4
        var rect = CGRect(x: 0, y: 0, width: width, height: height)
        if width / height > target {
            rect.size.width = height * target
            rect.origin.x = (width - rect.width) / 2
        } else {
            rect.size.height = width / target
            rect.origin.y = (height - rect.height) / 2
        }
        guard let cropped = cg.cropping(to: rect.integral) else { return self }
        return UIImage(cgImage: cropped, scale: normalized.scale, orientation: .up)
    }

    private func normalizedOrientation() -> UIImage {
        guard imageOrientation != .up else { return self }
        return UIGraphicsImageRenderer(size: size, format: {
            let format = UIGraphicsImageRendererFormat()
            format.scale = scale
            return format
        }()).image { _ in draw(in: CGRect(origin: .zero, size: size)) }
    }
}

#Preview {
    PhotoMissionView(topic: "지금 창밖으로 보이는 풍경")
}
