import XCTest
@testable import HAWE

/// Android `FaceBlurStateTest` 를 옮겼어요 (TODO_4/I3). 빈 이미지 크기는 Android 는 예외, iOS 는 precondition 이라 테스트하지 않아요.
/// Android 의 `assertSame`(그대로 돌려줌)은 값 타입이라 `XCTAssertEqual` 로 확인해요.
final class FaceBlurStateTests: XCTestCase {
    private func rect(_ left: Int, _ top: Int, _ right: Int, _ bottom: Int) -> PixelRect {
        PixelRect(left: left, top: top, right: right, bottom: bottom)
    }

    private var faces: [PixelRect] { [rect(100, 100, 200, 200), rect(400, 100, 460, 160)] }

    func testDetectedFacesStartBlurredInAllMode() {
        let state = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .all)
        XCTAssertEqual(state.regions.map(\.id), [1, 2])
        XCTAssertTrue(state.regions.allSatisfy { $0.blurred && $0.source == .auto })
        XCTAssertEqual(state.regions[0].rect, rect(85, 85, 215, 215), "15% 넓힘")
        XCTAssertEqual(state.selected(), state.regions)
    }

    func testTapOnlyModeFindsButDoesNotBlur() {
        let state = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .tapOnly)
        XCTAssertEqual(state.regions.count, 2)
        XCTAssertTrue(state.selected().isEmpty)
        XCTAssertEqual(state.toggle(2).selected().map(\.id), [2])
    }

    func testOffModeSelectsNothingAndIgnoresEdits() {
        let state = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .off)
        XCTAssertTrue(state.selected().isEmpty)
        XCTAssertEqual(state.toggle(1), state)
        XCTAssertEqual(state.addManual(rect(0, 0, 50, 50)), state)
    }

    func testBoxesOutsideImageAreDropped() {
        let state = FaceBlurState.detected(imageWidth: 300, imageHeight: 300, faces: faces + [rect(900, 900, 950, 950)], mode: .all)
        XCTAssertEqual(state.regions.count, 1, "두 번째(400~)와 세 번째는 이미지 밖")
        XCTAssertEqual(state.addManual(rect(10, 10, 20, 20)).regions.last?.id, 2)
    }

    func testToggleFlipsOnlyThatFace() {
        let state = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .all).toggle(1)
        XCTAssertEqual(state.regions.map(\.blurred), [false, true])
        XCTAssertEqual(state.toggle(1).regions.map(\.blurred), [true, true])
        XCTAssertEqual(state.toggle(99), state)
    }

    func testManualRegionsCanBeAddedAndRemoved() throws {
        let start = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .tapOnly)
        let added = start.addManual(rect(900, 700, 1100, 900))
        let manual = try XCTUnwrap(added.regions.last)
        XCTAssertEqual(manual.id, 3)
        XCTAssertEqual(manual.source, .manual)
        XCTAssertTrue(manual.blurred, "직접 그린 건 가린 채로")
        XCTAssertEqual(manual.rect, rect(900, 700, 1000, 800), "이미지 밖은 잘라요")
        XCTAssertEqual(added.selected().map(\.id), [3])
        XCTAssertEqual(added.toggle(3).regions.filter { $0.id == 3 }.map(\.blurred), [false])

        XCTAssertEqual(added.addManual(rect(1200, 0, 1300, 50)), added, "완전히 밖")
        XCTAssertEqual(added.addManual(rect(10, 10, 10, 30)), added, "폭 0")
        XCTAssertEqual(added.removeManual(1), added, "자동 검출 영역은 지우지 않아요")
        let removed = added.removeManual(3)
        XCTAssertEqual(removed.regions.map(\.id), [1, 2])
        XCTAssertEqual(removed.addManual(rect(0, 0, 30, 30)).regions.last?.id, 4, "지운 번호는 다시 쓰지 않아요")
    }

    func testDefaultModeAppliesToEveryRegion() {
        let mixed = FaceBlurState.detected(imageWidth: 1000, imageHeight: 800, faces: faces, mode: .all)
            .toggle(1)
            .addManual(rect(0, 0, 40, 40))
        XCTAssertTrue(mixed.applyDefaultMode(.all).regions.allSatisfy(\.blurred))
        XCTAssertTrue(mixed.applyDefaultMode(.tapOnly).regions.allSatisfy { !$0.blurred })
        let off = mixed.applyDefaultMode(.off)
        XCTAssertTrue(off.selected().isEmpty)
        XCTAssertEqual(off.regions, mixed.regions, "영역은 남겨 둬서 다시 켜면 돌아와요")
        XCTAssertEqual(off.applyDefaultMode(.all).selected().count, 3)
    }

    func testSelectedFeedsMosaic() {
        let width = 64, height = 64
        var pixels = (0..<width * height).map { UInt32(0xFF) << 24 | UInt32($0 % 251) << 8 }
        let original = pixels
        let state = FaceBlurState.detected(imageWidth: width, imageHeight: height, faces: [rect(8, 8, 24, 24)], mode: .all)
            .addManual(rect(40, 40, 56, 56))
            .toggle(2)
        applyMosaic(&pixels, width: width, height: height, regions: state.selected())
        XCTAssertNotEqual(pixels[10 * width + 10], original[10 * width + 10], "자동 영역은 가려짐")
        for y in 40..<56 {
            for x in 40..<56 { XCTAssertEqual(pixels[y * width + x], original[y * width + x], "끈 영역은 그대로") }
        }
    }
}
