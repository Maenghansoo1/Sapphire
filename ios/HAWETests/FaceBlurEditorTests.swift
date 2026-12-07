import ImageIO
import XCTest
@testable import HAWE

/// Android `FaceBlurEditorTest` 를 옮겼어요 (TODO_4/I3). Vision 좌표 변환·설정 저장은 iOS 에서 더한 테스트예요.
/// Vision 검출 자체(얼굴 1/3/10명 등)는 실기기에서 확인해요.
@MainActor
final class FaceBlurEditorTests: XCTestCase {
    private struct ModelError: Error {}

    /// @Sendable 검출 클로저에서 불렸는지 표시해요.
    private final class Flag: @unchecked Sendable {
        var value = false
    }

    private func rect(_ left: Int, _ top: Int, _ right: Int, _ bottom: Int) -> PixelRect {
        PixelRect(left: left, top: top, right: right, bottom: bottom)
    }

    // MARK: - 좌표 변환

    func testFitViewportCentersAndScales() {
        // 이미지 1500×2000(3:4)을 화면 300×300 에 맞추면 높이 기준 0.15배, 좌우 여백 (300 - 225) / 2
        let viewport = FitViewport(imageWidth: 1500, imageHeight: 2000, viewWidth: 300, viewHeight: 300)
        XCTAssertEqual(viewport.scale, 0.15, accuracy: 1e-6)
        XCTAssertEqual(viewport.offsetX, 37.5, accuracy: 1e-4)
        XCTAssertEqual(viewport.offsetY, 0, accuracy: 1e-4)
        let view = viewport.toView(rect(100, 200, 300, 400))
        XCTAssertEqual(view.minX, 37.5 + 15, accuracy: 1e-3)
        XCTAssertEqual(view.minY, 30, accuracy: 1e-3)
        XCTAssertEqual(view.maxX, 37.5 + 45, accuracy: 1e-3)
        XCTAssertEqual(view.maxY, 60, accuracy: 1e-3)
        XCTAssertEqual(viewport.toImageX(37.5 + 15), 100)
        XCTAssertEqual(viewport.toImageY(60), 400)
        XCTAssertEqual(viewport.toImageX(0), 0, "여백을 눌러도 이미지 가장자리로")
        XCTAssertEqual(viewport.toImageX(299), 1500)
    }

    func testDragInAnyDirectionGivesSameRect() {
        let viewport = FitViewport(imageWidth: 1000, imageHeight: 1000, viewWidth: 500, viewHeight: 500)
        let forward = viewport.dragToImageRect(from: CGPoint(x: 50, y: 60), to: CGPoint(x: 150, y: 260))
        XCTAssertEqual(forward, rect(100, 120, 300, 520))
        XCTAssertEqual(viewport.dragToImageRect(from: CGPoint(x: 150, y: 260), to: CGPoint(x: 50, y: 60)), forward)
        XCTAssertEqual(viewport.dragToImageRect(from: CGPoint(x: -50, y: -50), to: CGPoint(x: 900, y: 900)), rect(0, 0, 1000, 1000),
                       "밖으로 끌어도 안으로")
    }

    func testZeroSizedViewDoesNotCrash() {
        let viewport = FitViewport(imageWidth: 100, imageHeight: 100, viewWidth: 0, viewHeight: 0)
        XCTAssertEqual(viewport.scale, 0)
        XCTAssertEqual(viewport.toImageX(10), 0)
    }

    func testVisionBoxesFlipToTopLeftPixels() {
        // Vision 은 왼쪽 아래 원점 — 아래쪽 1/4 에 있는 상자는 픽셀로는 이미지 아래쪽이에요.
        XCTAssertEqual(FaceCoordinates.pixelRect(normalized: CGRect(x: 0.125, y: 0, width: 0.25, height: 0.25),
                                                 imageWidth: 1000, imageHeight: 800), rect(125, 600, 375, 800))
        XCTAssertEqual(FaceCoordinates.pixelRect(normalized: CGRect(x: 0.5, y: 0.75, width: 0.25, height: 0.25),
                                                 imageWidth: 1000, imageHeight: 800), rect(500, 0, 750, 200))
        // 바깥으로 반올림해서 얼굴 가장자리가 잘리지 않아요
        XCTAssertEqual(FaceCoordinates.pixelRect(normalized: CGRect(x: 0.5, y: 0.5, width: 0.25, height: 0.25),
                                                 imageWidth: 10, imageHeight: 10), rect(5, 2, 8, 5))
        // 이미지 밖은 잘라요
        XCTAssertEqual(FaceCoordinates.pixelRect(normalized: CGRect(x: -0.125, y: 0.875, width: 0.25, height: 0.25),
                                                 imageWidth: 1000, imageHeight: 800), rect(0, 0, 125, 100))
    }

    func testOrientedSizeSwapsForQuarterTurns() {
        for orientation: CGImagePropertyOrientation in [.left, .leftMirrored, .right, .rightMirrored] {
            let size = FaceCoordinates.orientedSize(width: 300, height: 400, orientation: orientation)
            XCTAssertEqual([size.width, size.height], [400, 300], "\(orientation.rawValue)")
        }
        for orientation: CGImagePropertyOrientation in [.up, .upMirrored, .down, .downMirrored] {
            let size = FaceCoordinates.orientedSize(width: 300, height: 400, orientation: orientation)
            XCTAssertEqual([size.width, size.height], [300, 400], "\(orientation.rawValue)")
        }
    }

    // MARK: - 누름 영역 · 겹침

    func testTinyBoxesGetMinimumTouchTarget() {
        let target = touchTarget(CGRect(x: 100, y: 100, width: 10, height: 20), minSize: 44)
        XCTAssertEqual(target.width, 44, accuracy: 1e-4)
        XCTAssertEqual(target.height, 44, accuracy: 1e-4)
        XCTAssertEqual(target.midX, 105, accuracy: 1e-4, "가운데는 그대로")
        let big = CGRect(x: 0, y: 0, width: 100, height: 80)
        XCTAssertEqual(touchTarget(big, minSize: 44), big)
    }

    func testSmallerOverlappingBoxIsOnTop() {
        let big = FaceRegion(id: 1, rect: rect(0, 0, 400, 400), source: .auto, blurred: true)
        let small = FaceRegion(id: 2, rect: rect(100, 100, 150, 150), source: .auto, blurred: true)
        let manual = FaceRegion(id: 3, rect: rect(0, 0, 200, 200), source: .manual, blurred: true)
        // 큰 것부터 그려서 마지막(맨 위, 먼저 눌림)이 가장 작은 상자
        XCTAssertEqual(drawOrder([small, big, manual]).map(\.id), [1, 3, 2])
        let twin = FaceRegion(id: 4, rect: rect(500, 500, 550, 550), source: .auto, blurred: false)
        XCTAssertEqual(drawOrder([twin, small]).map(\.id), [2, 4], "크기가 같으면 번호 순")
    }

    // MARK: - 틀별 기본값 · 설정

    func testRecommendedModeBlursGalleryPhotosOnly() {
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoGallery, choice: .recommended), BlurMode.all)
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoNow, choice: .recommended), BlurMode.tapOnly)
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoColor, choice: .recommended), BlurMode.tapOnly)
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoNow, choice: .all), BlurMode.all)
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoGallery, choice: .tapOnly), BlurMode.tapOnly)
        XCTAssertEqual(blurModeFor(template: MissionTemplates.photoGallery, choice: .off), BlurMode.off)
    }

    func testStoredChoiceFallsBackToRecommended() {
        XCTAssertEqual(parseBlurChoice("OFF"), .off)
        XCTAssertEqual(parseBlurChoice(nil), .recommended)
        XCTAssertEqual(parseBlurChoice("SOMETHING_OLD"), .recommended)
    }

    func testBlurChoiceIsSavedOnThisDevice() throws {
        let suite = "hawe.tests.photoPrefs"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        defer { defaults.removePersistentDomain(forName: suite) }
        XCTAssertEqual(PhotoPrefs(defaults: defaults).blurChoice, .recommended)
        PhotoPrefs(defaults: defaults).changeBlurChoice(.off)
        XCTAssertEqual(PhotoPrefs(defaults: defaults).blurChoice, .off)
    }

    // MARK: - 검출 (가짜 검출기)

    func testDetectedFacesFollowMode() async {
        let faces = [rect(100, 100, 200, 200)]
        let all = await detectFaceState(width: 1000, height: 1000, mode: .all) { faces }
        XCTAssertFalse(all.failed)
        XCTAssertEqual(all.state.selected().count, 1)
        let tapOnly = await detectFaceState(width: 1000, height: 1000, mode: .tapOnly) { faces }
        XCTAssertEqual(tapOnly.state.regions.count, 1)
        XCTAssertTrue(tapOnly.state.selected().isEmpty)
    }

    func testOffModeSkipsDetection() async {
        let called = Flag()
        let off = await detectFaceState(width: 1000, height: 1000, mode: .off) {
            called.value = true
            return []
        }
        XCTAssertFalse(called.value)
        XCTAssertFalse(off.failed)
        XCTAssertTrue(off.state.selected().isEmpty)
    }

    func testFailureOrTimeoutFallsBackToManual() async {
        let crashed = await detectFaceState(width: 1000, height: 1000, mode: .all) { throw ModelError() }
        XCTAssertTrue(crashed.failed)
        XCTAssertTrue(crashed.state.regions.isEmpty)
        // 빈 상태에서도 직접 그려서 가릴 수 있어요
        XCTAssertEqual(crashed.state.addManual(rect(10, 10, 200, 200)).selected().count, 1)

        let slow = await detectFaceState(width: 1000, height: 1000, mode: .all, timeoutMillis: 100) {
            try await Task.sleep(for: .seconds(1))
            return [PixelRect(left: 0, top: 0, right: 10, bottom: 10)]
        }
        XCTAssertTrue(slow.failed)
    }

    // MARK: - 안내 문구

    func testGuideNeverPromisesPerfectDetection() {
        XCTAssertEqual(faceBlurGuide(nil, detecting: true, failed: false), "얼굴을 찾고 있어요…")
        let empty = FaceBlurState(imageWidth: 100, imageHeight: 100)
        XCTAssertEqual(faceBlurGuide(empty, detecting: false, failed: true), "얼굴을 자동으로 찾지 못했어요. 가릴 곳을 직접 그려 주세요")
        XCTAssertEqual(faceBlurGuide(empty, detecting: false, failed: false), "찾은 얼굴이 없어요. 필요하면 가릴 곳을 직접 그려 주세요")
        let found = FaceBlurState.detected(imageWidth: 1000, imageHeight: 1000,
                                           faces: [rect(0, 0, 100, 100), rect(300, 300, 400, 400)], mode: .all)
        XCTAssertEqual(faceBlurGuide(found, detecting: false, failed: false), "얼굴 2개를 찾았어요 · 2곳 가림")
        XCTAssertEqual(faceBlurGuide(found.toggle(1), detecting: false, failed: false), "얼굴 2개를 찾았어요 · 1곳 가림")
        XCTAssertEqual(faceBlurGuide(empty.addManual(rect(0, 0, 50, 50)), detecting: false, failed: true), "직접 그린 1곳을 가렸어요")
        XCTAssertEqual(FaceBlurText.checkHint, "놓친 얼굴이 없는지 확인해 주세요")
    }

    func testRegionDescriptionsSayStateAndAction() {
        XCTAssertEqual(faceRegionDescription(FaceRegion(id: 1, rect: rect(0, 0, 1, 1), source: .auto, blurred: true), number: 1),
                       "얼굴 1, 가림, 누르면 풀어요")
        XCTAssertEqual(faceRegionDescription(FaceRegion(id: 7, rect: rect(0, 0, 1, 1), source: .manual, blurred: false), number: 3),
                       "직접 그린 영역 3, 안 가림, 누르면 가려요")
    }
}
