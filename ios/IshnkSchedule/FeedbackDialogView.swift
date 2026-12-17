import SwiftUI

/// Диалог обратной связи (порт диалога из SettingsActivity.kt).
struct FeedbackDialogView: View {
    @EnvironmentObject private var app: AppState
    @EnvironmentObject private var prefs: Prefs
    @Environment(\.dismiss) private var dismiss

    @State private var text = ""
    @FocusState private var editorFocused: Bool

    var body: some View {
        let theme = Theme.make(dark: prefs.darkTheme)
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)

        VStack(alignment: .leading, spacing: 12) {
            Text("Обратная связь")
                .font(.system(size: 17, weight: .semibold))
                .foregroundColor(theme.textPrimary)

            ZStack(alignment: .topLeading) {
                if text.isEmpty {
                    Text("Опишите проблему или предложение…")
                        .font(.system(size: 15))
                        .foregroundColor(theme.textDim)
                        .padding(.horizontal, 5)
                        .padding(.vertical, 8)
                        .allowsHitTesting(false)
                }
                TextEditor(text: $text)
                    .font(.system(size: 15))
                    .foregroundColor(theme.textPrimary)
                    .scrollContentBackground(.hidden)
                    .background(Color.clear)
                    .frame(minHeight: 120, maxHeight: 170)
                    .focused($editorFocused)
            }
            .padding(6)
            .background(RoundedRectangle(cornerRadius: 10).fill(theme.bg))
            .overlay(RoundedRectangle(cornerRadius: 10).stroke(theme.accentBorder, lineWidth: 1))

            Text("Обратная связь работает через Telegram, который доступен при включённом VPN. Если VPN выключен или связи нет, сообщение сохранится и уйдёт автоматически, как только Telegram снова заработает.")
                .font(.system(size: 12))
                .foregroundColor(theme.textDim)
                .fixedSize(horizontal: false, vertical: true)

            HStack(spacing: 14) {
                Spacer()
                Button("Отмена") {
                    dismiss()
                }
                .font(.system(size: 15))
                .foregroundColor(theme.textDim)

                Button("Отправить") {
                    let content = text.trimmingCharacters(in: .whitespacesAndNewlines)
                    if content.isEmpty { return }
                    dismiss()
                    Task { await app.submitFeedback(content) }
                }
                .font(.system(size: 15, weight: .semibold))
                .foregroundColor(trimmed.isEmpty ? theme.textDim : theme.accent)
                .disabled(trimmed.isEmpty)
            }
            .padding(.top, 2)
        }
        .padding(18)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(theme.card.ignoresSafeArea())
        .preferredColorScheme(prefs.darkTheme ? .dark : .light)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onAppear {
            editorFocused = true
        }
    }
}
