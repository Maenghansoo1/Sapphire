import SwiftUI

/// 사진 미션의 얼굴 가리기 기본값 (TODO_4/I3, Android `PhotoSettingsScreen`). 이 기기에만 저장해요. 임시 UI: Figma 확정 시 교체.
struct PhotoSettingsView: View {
    @Environment(\.dismiss) private var dismiss
    private var prefs: PhotoPrefs { PhotoPrefs.shared }

    var body: some View {
        VStack(spacing: 0) {
            HNavBar("사진 설정", leading: .back { dismiss() })

            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text("얼굴 가리기")
                        .font(.plex(13, .semibold))
                        .foregroundStyle(.textSecondary)
                        .padding(.top, 8)
                        .padding(.bottom, 4)

                    ForEach(BlurChoice.allCases) { choice in
                        row(choice)
                    }

                    Text("사진 미션에서 사진을 고르거나 찍으면 휴대폰 안에서 얼굴을 찾아 모자이크해요. 사진은 휴대폰 밖으로 나가지 않고, 가린 사진만 올라가요. 자동으로 못 찾는 얼굴이 있을 수 있으니 올리기 전에 꼭 확인해 주세요.")
                        .font(.caption12)
                        .foregroundStyle(.textSecondary)
                        .padding(.top, 16)
                }
                .padding(.bottom, 32)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .padding(.horizontal, HLayout.screenPaddingCompact)
        .background(.bg)
        .toolbar(.hidden, for: .navigationBar)
    }

    /// 위아래 12 · 제목 15(+ 설명 12) · 고른 줄은 체크 · 아래 구분선
    private func row(_ choice: BlurChoice) -> some View {
        let selected = prefs.blurChoice == choice
        return Button { prefs.changeBlurChoice(choice) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(choice.label)
                        .font(.plex(15, selected ? .semibold : .regular))
                        .foregroundStyle(.ink)
                    Text(choice.detail)
                        .font(.caption12)
                        .foregroundStyle(.textSecondary)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                HIconView(icon: .check, size: 20, color: .accentPressed)
                    .frame(width: 24, height: 24)
                    .opacity(selected ? 1 : 0)
            }
            .padding(.vertical, 12)
            .contentShape(Rectangle())
            .overlay(alignment: .bottom) {
                Rectangle().fill(.line).frame(height: 1)
            }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

#Preview {
    PhotoSettingsView()
}
