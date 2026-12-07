import CoreGraphics
import Foundation
import ImageIO
import Vision

/// 사진 속 얼굴 상자를 찾아요 (TODO_4/I3, Android `FaceDetectorClient`). 화면 로직을 가짜 검출기로 테스트할 수 있게 프로토콜로 둬요.
protocol FaceDetecting: Sendable {
    /// `image` 를 `orientation` 대로 세운 그림의 픽셀 좌표(왼쪽 위 원점) 얼굴 상자들
    func detect(_ image: CGImage, orientation: CGImagePropertyOrientation) async throws -> [PixelRect]
}

/// Vision 얼굴 검출 — 기기 안에서만 돌고, 사진을 밖으로 보내지 않아요.
/// Android(ML Kit)와 검출 결과가 달라서 플랫폼별로 직접 확인해야 해요.
struct VisionFaceDetector: FaceDetecting {
    func detect(_ image: CGImage, orientation: CGImagePropertyOrientation) async throws -> [PixelRect] {
        try await Task.detached(priority: .userInitiated) {
            let request = VNDetectFaceRectanglesRequest()
            try VNImageRequestHandler(cgImage: image, orientation: orientation).perform([request])
            let size = FaceCoordinates.orientedSize(width: image.width, height: image.height, orientation: orientation)
            return (request.results ?? []).map {
                FaceCoordinates.pixelRect(normalized: $0.boundingBox, imageWidth: size.width, imageHeight: size.height)
            }
        }.value
    }
}

/// Vision 좌표 → 이미지 픽셀 좌표
enum FaceCoordinates {
    /// Vision 은 **0~1 정규화 + 왼쪽 아래 원점**이에요. 앱은 픽셀 + 왼쪽 위 원점이라 위아래를 뒤집어요.
    /// 바깥으로 반올림해서 얼굴 가장자리가 잘리지 않게 해요. 이미지 밖은 잘라요.
    static func pixelRect(normalized box: CGRect, imageWidth: Int, imageHeight: Int) -> PixelRect {
        let width = CGFloat(imageWidth), height = CGFloat(imageHeight)
        return PixelRect(
            left: Int((box.minX * width).rounded(.down)),
            top: Int(((1 - box.maxY) * height).rounded(.down)),
            right: Int((box.maxX * width).rounded(.up)),
            bottom: Int(((1 - box.minY) * height).rounded(.up))
        ).clamped(width: imageWidth, height: imageHeight)
    }

    /// `orientation` 대로 세운 그림의 크기. 90° 돌아간 방향(left·right 계열)이면 가로·세로가 바뀌어요.
    static func orientedSize(width: Int, height: Int, orientation: CGImagePropertyOrientation) -> (width: Int, height: Int) {
        switch orientation {
        case .left, .leftMirrored, .right, .rightMirrored: return (width: height, height: width)
        default: return (width: width, height: height)
        }
    }
}

/// 검출 결과. `failed` 면 모델을 못 쓰거나 너무 오래 걸린 것 — 직접 영역을 그려 가리도록 안내해요.
struct FaceDetectOutcome: Equatable {
    let state: FaceBlurState
    let failed: Bool
}

enum FaceDetect {
    /// 검출을 이만큼 넘게 기다리면 포기하고 직접 그리기로 넘어가요.
    static let timeoutMillis = 10_000
}

/// 사진 크기와 모드로 처음 상태를 만들어요. `off` 면 검출하지 않아요.
/// 검출이 실패하거나 시간을 넘기면 오류 대신 빈 상태 + `failed` 로 돌려줘서 기능 전체가 죽지 않아요.
/// (Vision 은 중간에 멈출 수 없어서, 시간을 넘기면 결과를 기다리지 않고 버려요.)
func detectFaceState(width: Int, height: Int, mode: BlurMode, timeoutMillis: Int = FaceDetect.timeoutMillis,
                     detect: @escaping @Sendable () async throws -> [PixelRect]) async -> FaceDetectOutcome {
    guard mode != .off else {
        return FaceDetectOutcome(state: FaceBlurState(imageWidth: width, imageHeight: height, mode: mode), failed: false)
    }
    let faces: [PixelRect]? = await withCheckedContinuation { continuation in
        let once = ResumeOnce()
        let timer = Task {
            do { try await Task.sleep(for: .milliseconds(timeoutMillis)) } catch { return }  // 검출이 먼저 끝났어요
            if once.claim() { continuation.resume(returning: nil) }
        }
        Task {
            let faces = try? await detect()
            timer.cancel()
            if once.claim() { continuation.resume(returning: faces) }
        }
    }
    guard let faces else {
        return FaceDetectOutcome(state: FaceBlurState(imageWidth: width, imageHeight: height, mode: mode), failed: true)
    }
    return FaceDetectOutcome(state: .detected(imageWidth: width, imageHeight: height, faces: faces, mode: mode), failed: false)
}

/// 먼저 끝난 쪽만 이어가게 — 여러 스레드에서 불러도 한 번만 true 예요.
private final class ResumeOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var done = false

    func claim() -> Bool {
        lock.withLock {
            if done { return false }
            done = true
            return true
        }
    }
}
