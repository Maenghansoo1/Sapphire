import Foundation

/// 영역을 어떻게 얻었는지. 자동 검출 영역은 켜고 끄기만, 직접 그린 영역은 지울 수도 있어요.
enum RegionSource {
    case auto
    case manual
}

/// 모자이크할 수 있는 영역 하나. `rect` 는 작업 이미지 픽셀 기준이고 이미지 안으로 잘려 있어요.
struct FaceRegion: Identifiable, Hashable {
    let id: Int
    let rect: PixelRect
    let source: RegionSource
    var blurred: Bool
}

/// 블러 기본 모드 (AI_FEATURES.md §6 결정 3). Android `BlurMode` 의 ALL · NONE · OFF 예요.
/// - `all`: 찾은 얼굴을 모두 가린 채로 시작
/// - `tapOnly`: 찾기만 하고 사용자가 누른 얼굴만 가림 (Android `NONE` — Swift 에서 `.none` 은 nil 과 헷갈려서 이름을 바꿨어요)
/// - `off`: 기능을 끔 — 아무것도 가리지 않고 고를 수도 없어요
enum BlurMode {
    case all
    case tapOnly
    case off
}

/// 사용자가 얼굴마다 모자이크를 켜고 끄는 상태 (TODO_4/I3, Android `FaceBlurState`).
/// 바뀔 때마다 새 값을 돌려주는 값 타입이에요. `selected()` 가 실제로 모자이크할 영역이에요.
struct FaceBlurState: Equatable {
    let imageWidth: Int
    let imageHeight: Int
    private(set) var regions: [FaceRegion]
    private(set) var mode: BlurMode
    private var nextID: Int

    init(imageWidth: Int, imageHeight: Int, regions: [FaceRegion] = [], mode: BlurMode = .all, nextID: Int = 1) {
        precondition(imageWidth > 0 && imageHeight > 0, "이미지 크기는 1 이상이어야 해요")
        self.imageWidth = imageWidth
        self.imageHeight = imageHeight
        self.regions = regions
        self.mode = mode
        self.nextID = nextID
    }

    /// 실제로 모자이크할 영역. `off` 면 비어 있어요.
    func selected() -> [FaceRegion] {
        mode == .off ? [] : regions.filter(\.blurred)
    }

    /// 얼굴 하나를 켜거나 꺼요. 없는 번호거나 `off` 면 그대로예요.
    func toggle(_ id: Int) -> FaceBlurState {
        guard mode != .off, let index = regions.firstIndex(where: { $0.id == id }) else { return self }
        var next = self
        next.regions[index].blurred.toggle()
        return next
    }

    /// 사용자가 직접 그린 영역을 가린 채로 추가해요. 이미지 밖으로 나간 부분은 잘라 내고, 남는 게 없거나 `off` 면 그대로예요.
    func addManual(_ rect: PixelRect) -> FaceBlurState {
        let area = rect.clamped(width: imageWidth, height: imageHeight)
        guard mode != .off, !area.isEmpty else { return self }
        var next = self
        next.regions.append(FaceRegion(id: nextID, rect: area, source: .manual, blurred: true))
        next.nextID += 1
        return next
    }

    /// 직접 그린 영역을 지워요. 자동 검출 영역은 지우지 않고(끄기만 가능) 그대로 둬요.
    func removeManual(_ id: Int) -> FaceBlurState {
        guard regions.contains(where: { $0.id == id && $0.source == .manual }) else { return self }
        var next = self
        next.regions.removeAll { $0.id == id }
        return next
    }

    /// 모드를 바꾸고 모든 영역에 그 기본값을 적용해요. `off` 는 영역을 지우지 않고 고른 목록만 비워서, 다시 켜면 돌아와요.
    func applyDefaultMode(_ mode: BlurMode) -> FaceBlurState {
        var next = self
        next.mode = mode
        switch mode {
        case .all: next.regions = regions.map { var region = $0; region.blurred = true; return region }
        case .tapOnly: next.regions = regions.map { var region = $0; region.blurred = false; return region }
        case .off: break
        }
        return next
    }

    /// 얼굴 검출 결과로 시작해요. 상자는 `FaceMosaic.defaultPaddingRatio` 만큼 넓히고 이미지 안으로 잘라요(남는 게 없으면 버려요).
    /// `mode` 가 `all` 이면 모두 가린 채로, 아니면 모두 연 채로 시작해요.
    static func detected(imageWidth: Int, imageHeight: Int, faces: [PixelRect], mode: BlurMode) -> FaceBlurState {
        let areas = faces
            .map { expand($0, ratio: FaceMosaic.defaultPaddingRatio, imageWidth: imageWidth, imageHeight: imageHeight) }
            .filter { !$0.isEmpty }
        let regions = areas.enumerated().map { index, area in
            FaceRegion(id: index + 1, rect: area, source: .auto, blurred: mode == .all)
        }
        return FaceBlurState(imageWidth: imageWidth, imageHeight: imageHeight, regions: regions, mode: mode,
                             nextID: regions.count + 1)
    }
}
