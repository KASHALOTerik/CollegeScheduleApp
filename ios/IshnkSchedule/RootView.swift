import SwiftUI
import WidgetKit

/// Главный экран: заголовок с датой, шестерёнка настроек, пейджер дней
/// (сегодня ±365) и нижние кнопки «Сегодня» / «Ближайшая пара».
struct RootView: View {
    @EnvironmentObject private var app: AppState
    @EnvironmentObject private var prefs: Prefs

    var body: some View {
        let theme = Theme.make(dark: prefs.darkTheme)
        ZStack {
            theme.bg.ignoresSafeArea()
            VStack(spacing: 0) {
                topBar(theme: theme)
                pager
                bottomBar(theme: theme)
            }
            if let toast = app.toast {
                VStack {
                    Spacer()
                    ToastBanner(text: toast.text, theme: theme)
                        .padding(.bottom, 66)
                }
                .padding(.horizontal, 16)
                .transition(.opacity)
            }
        }
        .preferredColorScheme(prefs.darkTheme ? .dark : .light)
        .sheet(isPresented: $app.showSettings, onDismiss: { app.settingsClosed() }) {
            SettingsView()
                .environmentObject(app)
                .environmentObject(prefs)
        }
        .sheet(isPresented: $app.showDatePicker) {
            DatePickerSheet()
                .environmentObject(app)
                .environmentObject(prefs)
        }
        .alert(app.updateDialogTitle, isPresented: $app.showUpdateDialog) {
            Button("Скачать") { app.downloadUpdate() }
            Button("Закрыть", role: .cancel) { }
        } message: {
            Text(app.updateDialogMessage)
        }
        .onAppear { onFirstAppear() }
        .onReceive(NotificationCenter.default.publisher(for: AppDelegate.openDayNotification)) { note in
            if let iso = note.userInfo?["date_iso"] as? String {
                app.openDay(iso)
            }
        }
    }

    // MARK: - Верхняя панель

    private func topBar(theme: Theme) -> some View {
        ZStack {
            Button {
                app.showDatePicker = true
            } label: {
                Text(app.headerLabel(for: app.selectedDate))
                    .font(.system(size: 16, weight: .medium))
                    .foregroundColor(theme.textPrimary)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .minimumScaleFactor(0.75)
                    .padding(.horizontal, 52)
            }
            .buttonStyle(.plain)

            HStack {
                Spacer()
                Button {
                    app.showSettings = true
                } label: {
                    Image(systemName: "gearshape")
                        .font(.system(size: 21, weight: .regular))
                        .foregroundColor(theme.textPrimary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, 4)
                .accessibilityLabel("Настройки")
            }
        }
        .frame(height: 54)
        .padding(.horizontal, 8)
    }

    // MARK: - Пейджер дней

    private var pager: some View {
        TabView(selection: $app.selectedIndex) {
            ForEach(0..<AppState.totalDays, id: \.self) { index in
                DayPageView(dateIso: app.date(at: index))
                    .tag(index)
            }
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
    }

    // MARK: - Нижние кнопки

    private func bottomBar(theme: Theme) -> some View {
        HStack(spacing: 10) {
            pillButton("Сегодня", theme: theme) { app.goToday() }
            pillButton("Ближайшая пара", theme: theme) { app.goNextPair() }
        }
        .padding(.horizontal, 14)
        .padding(.top, 6)
        .padding(.bottom, 8)
        .background(theme.bg)
    }

    private func pillButton(_ title: String, theme: Theme, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: .medium))
                .foregroundColor(theme.accent)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity)
                .frame(height: 36)
                .background(
                    Capsule().stroke(theme.accent, lineWidth: 1)
                )
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Первый запуск

    private func onFirstAppear() {
        app.startTicker()
        app.cache.pruneOld()
        if let iso = AppDelegate.pendingDateIso {
            AppDelegate.pendingDateIso = nil
            app.openDay(iso)
        }
        Task {
            await Reminders.shared.requestAuthorizationIfNeeded()
            await Reminders.shared.reschedule(cache: app.cache, prefs: app.prefs)
        }
        Task {
            await app.autoUpdateCheckIfNeeded()
        }
    }
}

/// Всплывающее сообщение (аналог Android Toast).
struct ToastBanner: View {
    let text: String
    let theme: Theme

    var body: some View {
        Text(text)
            .font(.system(size: 13))
            .foregroundColor(theme.textPrimary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(
                RoundedRectangle(cornerRadius: 10)
                    .fill(theme.isDark ? Color(hex: 0x2E3138) : Color(hex: 0xFFFFFF))
                    .shadow(color: Color.black.opacity(0.25), radius: 8, y: 2)
            )
    }
}

/// Выбор даты (аналог DatePickerDialog из MainActivity).
struct DatePickerSheet: View {
    @EnvironmentObject private var app: AppState
    @EnvironmentObject private var prefs: Prefs
    @Environment(\.dismiss) private var dismiss
    @State private var picked: Date = Date()

    var body: some View {
        let theme = Theme.make(dark: prefs.darkTheme)
        let minDate = DateUtil.parseIso(app.date(at: 0)) ?? Date()
        let maxDate = DateUtil.parseIso(app.date(at: AppState.totalDays - 1)) ?? Date()

        VStack(spacing: 0) {
            HStack {
                Button("Отмена") { dismiss() }
                    .foregroundColor(theme.accent)
                Spacer()
                Text("Выбор даты")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(theme.textPrimary)
                Spacer()
                Button("Выбрать") {
                    app.openDay(DateUtil.iso(from: picked))
                    dismiss()
                }
                .font(.system(size: 15, weight: .semibold))
                .foregroundColor(theme.accent)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)

            DatePicker(
                "",
                selection: $picked,
                in: minDate...maxDate,
                displayedComponents: [.date]
            )
            .datePickerStyle(.graphical)
            .labelsHidden()
            .tint(theme.accent)
            .environment(\.locale, Locale(identifier: "ru_RU"))
            .padding(.horizontal, 8)

            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(theme.bg.ignoresSafeArea())
        .preferredColorScheme(prefs.darkTheme ? .dark : .light)
        .onAppear {
            picked = DateUtil.parseIso(app.selectedDate) ?? Date()
        }
        .presentationDetents([.large])
    }
}
