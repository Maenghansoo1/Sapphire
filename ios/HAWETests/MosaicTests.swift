import UIKit
import XCTest
@testable import HAWE

/// Android `MosaicTest` 를 옮겼어요 (TODO_4/I3). 크기가 맞지 않는 입력·음수 비율은 Android 는 예외, iOS 는 precondition 이라 테스트하지 않아요.
/// CGImage 와 오가는 부분(`FaceMosaicImage`)은 iOS 에서 더한 테스트예요.
final class MosaicTests: XCTestCase {
    private func argb(_ a: UInt32, _ r: UInt32, _ g: UInt32, _ b: UInt32) -> UInt32 { a << 24 | r << 16 | g << 8 | b }

    /// 칸마다 색이 다른 이미지(얼굴 대신)
    private func pattern(_ width: Int, _ height: Int) -> [UInt32] {
        (0..<width * height).map { i in
            let x = i % width, y = i / width
            return argb(255, UInt32(x * 7 % 256), UInt32(y * 5 % 256), UInt32(x * y % 256))
        }
    }

    private func at(_ pixels: [UInt32], _ width: Int, _ x: Int, _ y: Int) -> UInt32 { pixels[y * width + x] }

    private func blockColors(_ pixels: [UInt32], _ width: Int, _ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int) -> Set<UInt32> {
        Set((y0..<y1).flatMap { y in (x0..<x1).map { x in at(pixels, width, x, y) } })
    }

    private func average(_ pixels: [UInt32], _ width: Int, _ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int) -> UInt32 {
        let block = (y0..<y1).flatMap { y in (x0..<x1).map { x in at(pixels, width, x, y) } }
        func channel(_ shift: UInt32) -> UInt32 {
            UInt32((block.reduce(0) { $0 + UInt64($1 >> shift & 0xFF) } + UInt64(block.count / 2)) / UInt64(block.count))
        }
        return argb(255, channel(16), channel(8), channel(0))
    }

    private func rect(_ left: Int, _ top: Int, _ right: Int, _ bottom: Int) -> PixelRect {
        PixelRect(left: left, top: top, right: right, bottom: bottom)
    }

    func testPixelateChangesOnlyInsideBox() {
        let width = 32, height = 32
        let original = pattern(width, height)
        var pixels = original
        pixelate(&pixels, width: width, height: height, rect: rect(4, 4, 20, 20), blockSize: 8)
        for y in 0..<height {
            for x in 0..<width where !((4..<20).contains(x) && (4..<20).contains(y)) {
                XCTAssertEqual(at(pixels, width, x, y), at(original, width, x, y), "(\(x), \(y)) 은 상자 밖이라 그대로여야 해요")
            }
        }
        // 8×8 블록마다 한 색(평균), 원래는 64가지 색
        XCTAssertEqual(blockColors(original, width, 4, 4, 12, 12).count, 64)
        XCTAssertEqual(blockColors(pixels, width, 4, 4, 12, 12), [average(original, width, 4, 4, 12, 12)])
        XCTAssertEqual(blockColors(pixels, width, 12, 12, 20, 20), [average(original, width, 12, 12, 20, 20)])
    }

    func testRemainderBlocksAverageOnlyWhatIsLeft() {
        // 상자 폭 20, 블록 8 → 8 + 8 + 4
        let width = 24, height = 8
        let original = pattern(width, height)
        var pixels = original
        pixelate(&pixels, width: width, height: height, rect: rect(0, 0, 20, 8), blockSize: 8)
        XCTAssertEqual(blockColors(pixels, width, 16, 0, 20, 8), [average(original, width, 16, 0, 20, 8)])
        XCTAssertNotEqual(at(pixels, width, 15, 0), at(pixels, width, 16, 0))
        for y in 0..<height {
            for x in 20..<width { XCTAssertEqual(at(pixels, width, x, y), at(original, width, x, y)) }
        }
    }

    func testAlphaIsKeptAndTransparentColorDoesNotBleed() {
        var pixels = [argb(255, 255, 0, 0), argb(0, 0, 0, 255)]  // 빨강(불투명) + 파랑(투명)
        pixelate(&pixels, width: 2, height: 1, rect: rect(0, 0, 2, 1), blockSize: FaceMosaic.minBlockSize)
        XCTAssertEqual(pixels[0], argb(255, 255, 0, 0))
        XCTAssertEqual(pixels[1], argb(0, 255, 0, 0), "알파 0 은 그대로, 색만 평균(빨강)")

        var half = [argb(128, 200, 0, 0), argb(64, 0, 0, 200)]
        pixelate(&half, width: 2, height: 1, rect: rect(0, 0, 2, 1), blockSize: FaceMosaic.minBlockSize)
        XCTAssertEqual(half.map { $0 >> 24 }, [128, 64])
        XCTAssertEqual(Set(half.map { $0 & 0xFFFFFF }).count, 1)

        var clear = [argb(0, 100, 0, 0), argb(0, 0, 0, 100)]  // 전부 투명하면 그냥 평균
        pixelate(&clear, width: 2, height: 1, rect: rect(0, 0, 2, 1), blockSize: FaceMosaic.minBlockSize)
        XCTAssertEqual(clear, [argb(0, 50, 0, 50), argb(0, 50, 0, 50)])
    }

    func testBlockCannotBeSmallerThanMinimum() {
        let width = 16, height = 16
        let original = pattern(width, height)
        var pixels = original
        pixelate(&pixels, width: width, height: height, rect: rect(0, 0, 16, 16), blockSize: 2)  // 2px 로 약하게 하려 해도 8px
        XCTAssertEqual(blockColors(pixels, width, 0, 0, 8, 8), [average(original, width, 0, 0, 8, 8)])
        XCTAssertEqual(blockColors(pixels, width, 0, 0, 16, 16).count, 4)
    }

    func testTinyFaceBecomesOneBlock() {
        let width = 20, height = 20
        let original = pattern(width, height)
        var pixels = original
        pixelate(&pixels, width: width, height: height, rect: rect(3, 3, 8, 8), blockSize: blockSize(for: rect(3, 3, 8, 8)))
        XCTAssertEqual(blockColors(pixels, width, 3, 3, 8, 8), [average(original, width, 3, 3, 8, 8)])
    }

    func testBoxesOutsideImageAreClampedOrIgnored() {
        let width = 16, height = 16
        let original = pattern(width, height)
        var pixels = original
        pixelate(&pixels, width: width, height: height, rect: rect(20, 20, 40, 40), blockSize: 8)  // 완전히 밖
        pixelate(&pixels, width: width, height: height, rect: rect(10, 10, 5, 5), blockSize: 8)  // 크기가 음수
        XCTAssertEqual(pixels, original)
        pixelate(&pixels, width: width, height: height, rect: rect(-4, -4, 4, 4), blockSize: 8)  // 일부만 안 → (0,0)~(4,4)
        XCTAssertEqual(blockColors(pixels, width, 0, 0, 4, 4), [average(original, width, 0, 0, 4, 4)])
        XCTAssertEqual(at(pixels, width, 4, 4), at(original, width, 4, 4))
    }

    func testOverlappingRegionsDoNotCrash() {
        let width = 40, height = 40
        var pixels = pattern(width, height)
        let regions = [FaceRegion(id: 1, rect: rect(0, 0, 30, 30), source: .auto, blurred: true),
                       FaceRegion(id: 2, rect: rect(10, 10, 40, 40), source: .manual, blurred: true)]
        applyMosaic(&pixels, width: width, height: height, regions: regions)
        XCTAssertEqual(at(pixels, width, 39, 39), at(pixels, width, 36, 36), "두 번째 영역의 마지막 블록")
    }

    func testBlockSizeIsAboutAnEighthOfFaceWidth() {
        XCTAssertEqual(blockSize(for: rect(0, 0, 5, 5)), FaceMosaic.minBlockSize)
        XCTAssertEqual(blockSize(for: rect(0, 0, 40, 40)), FaceMosaic.minBlockSize)
        XCTAssertEqual(blockSize(for: rect(0, 0, 80, 80)), 10)
        XCTAssertEqual(blockSize(for: rect(100, 100, 300, 300)), 25)
    }

    func testExpandAddsPaddingAndClamps() {
        XCTAssertEqual(expand(rect(100, 100, 200, 160), ratio: 0.15, imageWidth: 1000, imageHeight: 1000), rect(85, 91, 215, 169))
        XCTAssertEqual(expand(rect(0, 0, 50, 50), ratio: 0.15, imageWidth: 60, imageHeight: 60), rect(0, 0, 58, 58))
        XCTAssertTrue(expand(rect(100, 100, 120, 120), ratio: 0.15, imageWidth: 60, imageHeight: 60).isEmpty)
        XCTAssertEqual(expand(rect(1, 2, 3, 4), ratio: 0, imageWidth: 10, imageHeight: 10), rect(1, 2, 3, 4))
    }

    // MARK: - CGImage (iOS)

    func testImageAdapterBlursOnlySelectedPixels() throws {
        let width = 32, height = 24
        let original = pattern(width, height)
        let image = try XCTUnwrap(FaceMosaicImage.image(from: original, width: width, height: height))
        XCTAssertEqual(FaceMosaicImage.pixels(of: image), original, "불투명 sRGB 는 맨 윗줄부터 그대로 오가요")

        let region = FaceRegion(id: 1, rect: rect(8, 4, 24, 20), source: .auto, blurred: true)
        let blurred = try XCTUnwrap(FaceMosaicImage.applyBlur(image, regions: [region]))
        var expected = original
        applyMosaic(&expected, width: width, height: height, regions: [region])
        XCTAssertEqual(FaceMosaicImage.pixels(of: blurred), expected)
        XCTAssertTrue(FaceMosaicImage.applyBlur(image, regions: []) === image, "고른 곳이 없으면 그대로")
        XCTAssertEqual(FaceMosaicImage.pixels(of: image), original, "입력은 바뀌지 않아요")

        let jpeg = try XCTUnwrap(FaceMosaicImage.uploadJPEG(image, regions: [region]))
        XCTAssertEqual(UIImage(data: jpeg)?.cgImage?.width, width)
    }

    func testWorkingImageIsUprightAndAtMostMaxSide() throws {
        let landscape = try XCTUnwrap(FaceMosaicImage.image(from: pattern(400, 300), width: 400, height: 300))
        let small = try XCTUnwrap(FaceMosaicImage.workingImage(from: UIImage(cgImage: landscape), maxSide: 200))
        XCTAssertEqual([small.width, small.height], [200, 150])
        let same = try XCTUnwrap(FaceMosaicImage.workingImage(from: UIImage(cgImage: landscape), maxSide: 2048))
        XCTAssertEqual([same.width, same.height], [400, 300], "작은 사진은 키우지 않아요")
        // 90° 돌려 찍은 사진은 바로 세운 크기로
        let rotated = UIImage(cgImage: landscape, scale: 1, orientation: .right)
        let upright = try XCTUnwrap(FaceMosaicImage.workingImage(from: rotated, maxSide: 2048))
        XCTAssertEqual([upright.width, upright.height], [300, 400])
    }
}
