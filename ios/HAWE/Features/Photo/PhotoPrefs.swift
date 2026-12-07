import Foundation
import Observation

/// 마이페이지 "사진 설정"의 얼굴 가리기 선택 (Android `BlurChoice`). 이 기기에만 저장하고 서버로 보내지 않아요.
/// rawValue 는 저장값이에요(Android 와 같은 이름).
enum BlurChoice: String, CaseIterable, Identifiable {
    case recommended = "AUTO"
    case all = "ALL"
    case tapOnly = "NONE"
    case off = "OFF"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .recommended: "추천"
        case .all: "항상 모두 가리기"
        case .tapOnly: "눌러서 가리기"
        case .off: "사용 안 함"
        }
    }

    var detail: String {
        switch self {
        case .recommended: "갤러리에서 고른 사진은 얼굴을 모두 가리고, 찍은 사진은 누른 얼굴만 가려요"
        case .all: "찾은 얼굴을 모두 가린 채로 시작해요"
        case .tapOnly: "얼굴을 찾기만 하고, 누른 얼굴만 가려요"
        case .off: "얼굴을 찾지 않고 사진을 그대로 올려요"
        }
    }
}

/// 사진 틀과 설정으로 기본 모드를 정해요 (AI_FEATURES.md §6 결정 3 기본값).
/// 갤러리 발굴 사진에는 남의 얼굴이 섞이기 쉬워서 "추천"이면 모두 가린 채로 시작해요.
func blurModeFor(template: String, choice: BlurChoice) -> BlurMode {
    switch choice {
    case .recommended: return template == MissionTemplates.photoGallery ? .all : .tapOnly
    case .all: return .all
    case .tapOnly: return .tapOnly
    case .off: return .off
    }
}

/// 저장값이 없거나 옛 이름이면 "추천"
func parseBlurChoice(_ value: String?) -> BlurChoice {
    value.flatMap(BlurChoice.init(rawValue:)) ?? .recommended
}

/// 사진 설정 — 이 기기(UserDefaults)에만 저장해요.
@MainActor
@Observable
final class PhotoPrefs {
    static let shared = PhotoPrefs()

    private(set) var blurChoice: BlurChoice

    @ObservationIgnored private let defaults: UserDefaults
    private static let blurChoiceKey = "hawe.photo.blurChoice"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        blurChoice = parseBlurChoice(defaults.string(forKey: Self.blurChoiceKey))
    }

    func changeBlurChoice(_ value: BlurChoice) {
        blurChoice = value
        defaults.set(value.rawValue, forKey: Self.blurChoiceKey)
    }
}
