import CoreGraphics
import Foundation

/// 비율을 지켜 화면 가운데에 맞춘(scaledToFit) 이미지와 화면 사이 좌표 변환 (Android `FitViewport`).
/// 얼굴 검출은 바로 세운 작업 이미지 기준이라 여기서는 회전을 따로 다루지 않아요(`FaceMosaicImage.workingImage`).
struct FitViewport: Equatable {
    let imageWidth: Int
    let imageHeight: Int
    let scale: CGFloat
    let offsetX: CGFloat
    let offsetY: CGFloat

    init(imageWidth: Int, imageHeight: Int, viewWidth: CGFloat, viewHeight: CGFloat) {
        precondition(imageWidth > 0 && imageHeight > 0, "이미지 크기는 1 이상이어야 해요")
        self.imageWidth = imageWidth
        self.imageHeight = imageHeight
        scale = viewWidth <= 0 || viewHeight <= 0 ? 0
            : min(viewWidth / CGFloat(imageWidth), viewHeight / CGFloat(imageHeight))
        offsetX = (viewWidth - CGFloat(imageWidth) * scale) / 2
        offsetY = (viewHeight - CGFloat(imageHeight) * scale) / 2
    }

    func toView(_ rect: PixelRect) -> CGRect {
        CGRect(x: offsetX + CGFloat(rect.left) * scale, y: offsetY + CGFloat(rect.top) * scale,
               width: CGFloat(rect.width) * scale, height: CGFloat(rect.height) * scale)
    }

    /// 화면 점 → 이미지 픽셀(이미지 밖이면 가장자리로)
    func toImageX(_ x: CGFloat) -> Int {
        scale == 0 ? 0 : Int(((x - offsetX) / scale).rounded()).clamped(to: 0...imageWidth)
    }

    func toImageY(_ y: CGFloat) -> Int {
        scale == 0 ? 0 : Int(((y - offsetY) / scale).rounded()).clamped(to: 0...imageHeight)
    }

    /// 드래그 시작·끝(어느 방향이든) → 이미지 사각형. 이미지 밖으로 끌어도 안으로 잘려요.
    func dragToImageRect(from start: CGPoint, to end: CGPoint) -> PixelRect {
        let x0 = toImageX(start.x), x1 = toImageX(end.x)
        let y0 = toImageY(start.y), y1 = toImageY(end.y)
        return PixelRect(left: min(x0, x1), top: min(y0, y1), right: max(x0, x1), bottom: max(y0, y1))
    }
}

enum FaceBlurText {
    /// 사진 아래에 늘 보이는 확인 문구. 자동 검출이 완벽하다고 하지 않아요.
    static let checkHint = "놓친 얼굴이 없는지 확인해 주세요"
    /// 직접 그린 영역이 이보다 작으면(이미지 px) 실수로 스친 걸로 보고 버려요.
    static let minManualRegion = 16
}

/// 작은 얼굴도 누르기 쉽게, 화면 상자를 가운데 기준으로 가로·세로 최소 `minSize` 까지 넓힌 누름 영역
func touchTarget(_ rect: CGRect, minSize: CGFloat) -> CGRect {
    let padX = max(0, minSize - rect.width) / 2
    let padY = max(0, minSize - rect.height) / 2
    return rect.insetBy(dx: -padX, dy: -padY)
}

/// 영역을 그릴 순서. 큰 것부터 그려서 작은 상자가 위에 와요. 위에 있는 게 먼저 눌리므로
/// 겹친 곳을 누르면 **가장 작은 상자**가 눌려요(큰 상자 안의 작은 얼굴을 따로 켜고 끌 수 있게).
func drawOrder(_ regions: [FaceRegion]) -> [FaceRegion] {
    regions.sorted { a, b in
        let areaA = a.rect.width * a.rect.height, areaB = b.rect.width * b.rect.height
        return areaA != areaB ? areaA > areaB : a.id < b.id
    }
}

/// 편집 단계 안내 한 줄
func faceBlurGuide(_ state: FaceBlurState?, detecting: Bool, failed: Bool) -> String {
    guard !detecting, let state else { return "얼굴을 찾고 있어요…" }
    if failed && state.regions.isEmpty { return "얼굴을 자동으로 찾지 못했어요. 가릴 곳을 직접 그려 주세요" }
    let found = state.regions.filter { $0.source == .auto }.count
    let hidden = state.selected().count
    if found == 0 && hidden == 0 { return "찾은 얼굴이 없어요. 필요하면 가릴 곳을 직접 그려 주세요" }
    if found == 0 { return "직접 그린 \(hidden)곳을 가렸어요" }
    return "얼굴 \(found)개를 찾았어요 · \(hidden)곳 가림"
}

/// 화면 낭독용. 몇 번째 영역인지, 지금 가렸는지, 누르면 어떻게 되는지
func faceRegionDescription(_ region: FaceRegion, number: Int) -> String {
    let kind = region.source == .auto ? "얼굴" : "직접 그린 영역"
    return region.blurred ? "\(kind) \(number), 가림, 누르면 풀어요" : "\(kind) \(number), 안 가림, 누르면 가려요"
}
