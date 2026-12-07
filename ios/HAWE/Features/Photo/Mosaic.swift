import Foundation

/// 얼굴 모자이크 (TODO_4/I3, Android `Mosaic.kt` 를 옮겼어요). 가우시안 블러는 약하면 되돌릴 여지가 있어서 **픽셀화(블록 평균)** 만 써요.
/// 핵심 계산은 `[UInt32]`(ARGB, 행 우선 · 맨 윗줄부터)로 해서 XCTest 로 확인하고, CGImage 는 `FaceMosaicImage` 에만 둬요.
/// 원본 픽셀은 메모리에서만 쓰고 파일·로그에 남기지 않아요.
enum FaceMosaic {
    /// 블록 한 변의 최소 크기(px). 사용자가 모자이크를 이보다 약하게 만들 수 없어요.
    static let minBlockSize = 8
    /// 얼굴 검출 상자는 얼굴에 딱 붙어서, 네 변을 상자 크기의 이 비율만큼 넓혀요(머리카락·귀까지).
    /// Android 와 반올림이 같도록 Float 로 계산해요.
    static let defaultPaddingRatio: Float = 0.15
}

/// 픽셀 좌표 사각형(왼쪽 위가 원점). `right`·`bottom` 은 포함하지 않아요(마지막 픽셀 + 1).
struct PixelRect: Hashable {
    let left: Int
    let top: Int
    let right: Int
    let bottom: Int

    var width: Int { right - left }
    var height: Int { bottom - top }
    var isEmpty: Bool { width <= 0 || height <= 0 }

    /// (0, 0)~(`imageWidth`, `imageHeight`) 안으로 자른 사각형. 완전히 밖이면 `isEmpty` 가 true 예요.
    func clamped(width imageWidth: Int, height imageHeight: Int) -> PixelRect {
        PixelRect(left: left.clamped(to: 0...imageWidth), top: top.clamped(to: 0...imageHeight),
                  right: right.clamped(to: 0...imageWidth), bottom: bottom.clamped(to: 0...imageHeight))
    }
}

extension Comparable {
    /// `range` 안으로 맞춘 값
    func clamped(to range: ClosedRange<Self>) -> Self {
        min(max(self, range.lowerBound), range.upperBound)
    }
}

/// 얼굴 폭의 약 1/8, 최소 `FaceMosaic.minBlockSize`. 폭이 좁으면 상자 전체가 한 블록이 될 수 있어요.
func blockSize(for rect: PixelRect) -> Int {
    max(FaceMosaic.minBlockSize, rect.width / 8)
}

/// 네 변을 각각 상자 폭·높이의 `ratio` 만큼 넓히고 이미지 안으로 잘라요.
func expand(_ rect: PixelRect, ratio: Float, imageWidth: Int, imageHeight: Int) -> PixelRect {
    precondition(ratio >= 0, "ratio 는 0 이상이어야 해요")
    let dx = Int((Float(max(rect.width, 0)) * ratio).rounded())
    let dy = Int((Float(max(rect.height, 0)) * ratio).rounded())
    return PixelRect(left: rect.left - dx, top: rect.top - dy, right: rect.right + dx, bottom: rect.bottom + dy)
        .clamped(width: imageWidth, height: imageHeight)
}

/// `rect` 안을 `blockSize` 칸 블록마다 평균색으로 채워요(제자리 변경). 상자 밖 픽셀은 건드리지 않아요.
/// - 블록은 상자 왼쪽 위부터 나누고, 끝에 남는 블록은 남은 크기만큼만 평균해요.
/// - 알파는 픽셀마다 그대로 두고 색만 평균해요(투명한 픽셀 색이 섞이지 않게 알파로 가중).
/// - `blockSize` 가 최소값보다 작으면 최소값으로 올려요. 상자가 이미지 밖이면 잘라서 처리하고, 남는 게 없으면 그대로 둬요.
func pixelate(_ pixels: inout [UInt32], width: Int, height: Int, rect: PixelRect, blockSize: Int) {
    precondition(width > 0 && height > 0 && pixels.count == width * height, "픽셀 수가 크기와 달라요")
    let area = rect.clamped(width: width, height: height)
    guard !area.isEmpty else { return }
    let block = max(blockSize, FaceMosaic.minBlockSize)
    pixels.withUnsafeMutableBufferPointer { buffer in
        var y0 = area.top
        while y0 < area.bottom {
            let y1 = min(y0 + block, area.bottom)
            var x0 = area.left
            while x0 < area.right {
                let x1 = min(x0 + block, area.right)
                fillAverage(buffer, width: width, x0: x0, y0: y0, x1: x1, y1: y1)
                x0 = x1
            }
            y0 = y1
        }
    }
}

private func fillAverage(_ pixels: UnsafeMutableBufferPointer<UInt32>, width: Int, x0: Int, y0: Int, x1: Int, y1: Int) {
    var weight: UInt64 = 0, r: UInt64 = 0, g: UInt64 = 0, b: UInt64 = 0
    var count: UInt64 = 0, plainR: UInt64 = 0, plainG: UInt64 = 0, plainB: UInt64 = 0
    for y in y0..<y1 {
        for x in x0..<x1 {
            let pixel = pixels[y * width + x]
            let alpha = UInt64(pixel >> 24)
            let red = UInt64(pixel >> 16 & 0xFF), green = UInt64(pixel >> 8 & 0xFF), blue = UInt64(pixel & 0xFF)
            weight += alpha; r += red * alpha; g += green * alpha; b += blue * alpha
            count += 1; plainR += red; plainG += green; plainB += blue
        }
    }
    // 전부 투명하면 알파 가중을 쓸 수 없어서 그냥 평균
    let color: UInt32 = weight > 0
        ? rounded(r, weight) << 16 | rounded(g, weight) << 8 | rounded(b, weight)
        : rounded(plainR, count) << 16 | rounded(plainG, count) << 8 | rounded(plainB, count)
    for y in y0..<y1 {
        for x in x0..<x1 {
            let index = y * width + x
            pixels[index] = pixels[index] & 0xFF00_0000 | color
        }
    }
}

private func rounded(_ sum: UInt64, _ count: UInt64) -> UInt32 {
    UInt32((sum + count / 2) / count)
}

/// 고른 영역마다 `blockSize(for:)` 크기로 모자이크해요(제자리 변경). 겹치는 영역은 두 번 처리돼도 괜찮아요.
func applyMosaic(_ pixels: inout [UInt32], width: Int, height: Int, regions: [FaceRegion]) {
    for region in regions {
        pixelate(&pixels, width: width, height: height, rect: region.rect, blockSize: blockSize(for: region.rect))
    }
}
