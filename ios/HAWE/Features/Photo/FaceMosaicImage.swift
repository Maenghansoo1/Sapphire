import CoreGraphics
import UIKit

/// 모자이크 엔진과 CGImage 사이 (Android `applyBlur`·`faceBlurUploadBytes`).
/// 원본 이미지는 메모리에서만 쓰고 파일·로그에 남기지 않아요.
enum FaceMosaicImage {
    /// 작업 이미지 긴 변 상한. 픽셀 배열이 가로×세로×4바이트라 2048 이면 약 16MB (Android 와 같아요).
    static let workingMaxSide = 2048

    /// 고른 사진을 바로 세우고(방향 반영) 긴 변 `maxSide` 이하로 줄인 sRGB 작업 이미지. 검출·모자이크·업로드 모두 이 그림 기준이에요.
    static func workingImage(from photo: UIImage, maxSide: Int = FaceMosaicImage.workingMaxSide) -> CGImage? {
        let pixelWidth = photo.size.width * photo.scale
        let pixelHeight = photo.size.height * photo.scale
        guard pixelWidth >= 1, pixelHeight >= 1 else { return nil }
        let ratio = min(1, CGFloat(maxSide) / max(pixelWidth, pixelHeight))
        let size = CGSize(width: max(1, (pixelWidth * ratio).rounded()), height: max(1, (pixelHeight * ratio).rounded()))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.preferredRange = .standard
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            photo.draw(in: CGRect(origin: .zero, size: size))
        }.cgImage
    }

    /// 고른 영역을 모자이크한 **새** 이미지. 입력은 바꾸지 않아서 취소하면 원본으로 돌아갈 수 있어요.
    /// 고른 영역이 없으면 입력을 그대로 돌려줘요. 만들지 못하면 nil — 이때 원본을 대신 올리면 안 돼요.
    static func applyBlur(_ image: CGImage, regions: [FaceRegion]) -> CGImage? {
        guard !regions.isEmpty else { return image }
        guard var argb = pixels(of: image) else { return nil }
        applyMosaic(&argb, width: image.width, height: image.height, regions: regions)
        return self.image(from: argb, width: image.width, height: image.height)
    }

    /// 올릴 JPEG — 모자이크가 **픽셀에 들어간** 그림이에요(위에 덮개만 그린 그림이 아님). 화질은 기존 사진 제출과 같아요(0.85).
    static func uploadJPEG(_ image: CGImage, regions: [FaceRegion]) -> Data? {
        applyBlur(image, regions: regions).flatMap { UIImage(cgImage: $0).jpegData(compressionQuality: 0.85) }
    }

    // MARK: - 픽셀 배열

    /// 메모리는 B·G·R·A 순서라 리틀 엔디언 UInt32 로 읽으면 0xAARRGGBB(엔진과 같은 ARGB)예요.
    /// 알파는 미리 곱한 값이라 반투명 픽셀은 평균이 살짝 어두워질 수 있지만, 사진(불투명)에는 영향이 없어요.
    private static let bitmapInfo = CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue

    private static func bitmapContext(_ data: UnsafeMutableRawPointer?, width: Int, height: Int) -> CGContext? {
        CGContext(data: data, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                  space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(), bitmapInfo: bitmapInfo)
    }

    /// 맨 윗줄부터 행 우선 ARGB
    static func pixels(of image: CGImage) -> [UInt32]? {
        let width = image.width, height = image.height
        guard width > 0, height > 0 else { return nil }
        var pixels = [UInt32](repeating: 0, count: width * height)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = bitmapContext(buffer.baseAddress, width: width, height: height) else { return false }
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? pixels : nil
    }

    static func image(from pixels: [UInt32], width: Int, height: Int) -> CGImage? {
        guard width > 0, height > 0, pixels.count == width * height else { return nil }
        var copy = pixels
        return copy.withUnsafeMutableBytes { buffer in
            bitmapContext(buffer.baseAddress, width: width, height: height)?.makeImage()
        }
    }
}
