import SwiftUI
import UIKit
import UserNotifications
import WidgetKit

/// Экран настроек (порт SettingsActivity.kt + activity_settings.xml).
/// Все параметры сохраняются сразу; смена сегмента применяется при выходе
/// из поля и при закрытии экрана (пустое поле игнорируется).
struct SettingsView: View {
    @EnvironmentObject private var app: AppState
    @EnvironmentObject private var prefs: Prefs
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    @State private var segmentDraft: String = ""
    @FocusState private var segmentFocused: Bool

    @State private var showFeedback = false
    @State private var checkingUpdates = false
    @State private var pendingUpdate: RemoteUpdate?
    @State private var showUpdateAlert = false

    @State private var notificationStatus: UNAuthorizationStatus = .notDetermined

    private var theme: Theme { Theme.make(dark: prefs.darkTheme) }

    var body: some View {
        let theme = Theme.make(dark: prefs.darkTheme)
        NavigationStack {
            ZStack {
                theme.bg.ignoresSafeArea()
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        themeSection
                        groupSection
                        subgroupSection
                        cardsSection
                        formatsSection
                        dateHeaderSection
                        widgetSection
                        remindersSection
                        feedbackSection
                        updatesSection
                        footerSection
                    }
                    .padding(.horizontal, 14)
                }

                if let toast = app.toast {
                    VStack {
                        Spacer()
                        ToastBanner(text: toast.text, theme: theme)
                            .padding(.bottom, 24)
                    }
                    .padding(.horizontal, 16)
                }
            }
            .navigationTitle("Настройки")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Готово") {
                        commitSegment()
                        dismiss()
                    }
                    .font(.system(size: 15, weight: .semibold))
                }
            }
            .toolbarBackground(theme.bg, for: .navigationBar)
            .toolbarBackground(.visible, for: .navigationBar)
            .tint(theme.accent)
        }
        .preferredColorScheme(prefs.darkTheme ? .dark : .light)
        .sheet(isPresented: $showFeedback) {
            FeedbackDialogView()
                .environmentObject(app)
                .environmentObject(prefs)
        }
        .alert(updateAlertTitle, isPresented: $showUpdateAlert) {
            Button("Скачать") {
                if let remote = pendingUpdate {
                    app.handleUpdateDownload(remote)
                }
            }
            Button("Закрыть", role: .cancel) { }
        } message: {
            Text(updateAlertMessage)
        }
        .onAppear {
            segmentDraft = prefs.groupSegment
            Task { await refreshNotificationStatus() }
        }
        .onDisappear {
            commitSegment()
        }
        .onChange(of: segmentFocused) { _, focused in
            if !focused {
                commitSegment()
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                Task { await refreshNotificationStatus() }
            }
        }
    }

    // MARK: - Секции

    private var themeSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Тема оформления")
            card {
                radioRow("Тёмная", selected: prefs.darkTheme) { setTheme(true) }
                radioRow("Светлая", selected: !prefs.darkTheme) { setTheme(false) }
            }
        }
    }

    private var groupSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Сегмент группы (часть адреса сайта)")
            card {
                TextField("550", text: $segmentDraft)
                    .font(.system(size: 15))
                    .foregroundColor(theme.textPrimary)
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled(true)
                    .keyboardType(.asciiCapable)
                    .submitLabel(.done)
                    .focused($segmentFocused)
                    .onSubmit { commitSegment() }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(
                        RoundedRectangle(cornerRadius: 10).fill(theme.bg)
                    )
            }
        }
    }

    private var subgroupSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Своя подгруппа")
            card {
                radioRow("Подгруппа 1", selected: prefs.ownSubgroup == 1) { setSubgroup(1) }
                radioRow("Подгруппа 2", selected: prefs.ownSubgroup == 2) { setSubgroup(2) }
            }
        }
    }

    private var cardsSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Карточки пар")
            card {
                toggleRow("Время начала и конца", \.cardTime)
                toggleRow("Номер пары", \.cardPairNo)
                toggleRow("Аудитория", \.cardRoom)
                toggleRow("Преподаватель", \.cardTeacher)
                toggleRow("Перемены", \.cardBreaks)
            }
        }
    }

    private var formatsSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Форматы")
            card {
                Text("Имя преподавателя")
                    .font(.system(size: 13))
                    .foregroundColor(theme.textDim)
                radioRow("Иванов И.И.", selected: prefs.nameFormat == 0) { setNameFormat(0) }
                radioRow("Иванов Иван Иванович", selected: prefs.nameFormat == 1) { setNameFormat(1) }
                radioRow("И. Иван Иванович", selected: prefs.nameFormat == 2) { setNameFormat(2) }

                Divider().background(theme.textDim.opacity(0.25)).padding(.vertical, 2)

                Text("Номер пары")
                    .font(.system(size: 13))
                    .foregroundColor(theme.textDim)
                radioRow("Римская (II)", selected: prefs.pairNumberFormat == 0) { setPairFormat(0) }
                radioRow("Арабская (2)", selected: prefs.pairNumberFormat == 1) { setPairFormat(1) }
                radioRow("Оба вида (1/II)", selected: prefs.pairNumberFormat == 2) { setPairFormat(2) }
            }
        }
    }

    private var dateHeaderSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Заголовок даты")
            card {
                toggleRow("Год", \.dhYear)
                toggleRow("День недели", \.dhWeekday)
                toggleRow("Дата", \.dhDate)
                toggleRow("Месяц", \.dhMonth)
                toggleRow("«Сегодня» / «Завтра»", \.dhToday)
            }
        }
    }

    private var widgetSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Виджет")
            card {
                toggleRow("Следующая пара: подгруппа и аудитория", \.wNextInfo)
                toggleRow("Следующая пара: преподаватель", \.wNextTeacher)
                toggleRow("Текущая пара: предмет и номер", \.wCurrentSubject)
            }
        }
    }

    private var remindersSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Напоминания")
            card {
                Text(reminderStatusText)
                    .font(.system(size: 14))
                    .foregroundColor(remindersAuthorized ? theme.accent : theme.textDim)
                    .fixedSize(horizontal: false, vertical: true)

                Stepper(
                    value: Binding(
                        get: { prefs.reminderLeadMin },
                        set: { newValue in
                            prefs.reminderLeadMin = newValue
                            refreshReminders()
                        }
                    ),
                    in: 1...120
                ) {
                    Text("За сколько минут до пары: \(prefs.reminderLeadMin) мин")
                        .font(.system(size: 15))
                        .foregroundColor(theme.textPrimary)
                }
                .tint(theme.accent)

                Button(reminderButtonTitle) {
                    openReminderAction()
                }
                .font(.system(size: 14, weight: .medium))
                .foregroundColor(theme.accent)
            }
        }
    }

    private var feedbackSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Обратная связь")
            card {
                Button("Сообщить о баге или предложении") {
                    showFeedback = true
                }
                .font(.system(size: 14, weight: .medium))
                .foregroundColor(theme.accent)
            }
        }
    }

    private var updatesSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("Обновления")
            card {
                Button("Проверить обновления") {
                    checkUpdates()
                }
                .font(.system(size: 14, weight: .medium))
                .foregroundColor(checkingUpdates ? theme.textDim : theme.accent)
                .disabled(checkingUpdates)
            }
        }
    }

    private var footerSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Расписание обновляется с сайта не чаще раза в час — чтобы не создавать лишнюю нагрузку на сайт колледжа. Уже загруженные дни открываются мгновенно из памяти телефона.")
                .font(.system(size: 13))
                .foregroundColor(theme.textDim)
                .fixedSize(horizontal: false, vertical: true)
            Text("Версия \(UpdateChecker.installedVersionName)")
                .font(.system(size: 13))
                .foregroundColor(theme.textDim)
                .frame(maxWidth: .infinity, alignment: .center)
        }
        .padding(.horizontal, 4)
        .padding(.top, 18)
        .padding(.bottom, 28)
    }

    // MARK: - Элементы

    private func sectionTitle(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 13, weight: .semibold))
            .foregroundColor(theme.accent)
            .padding(.horizontal, 4)
            .padding(.top, 18)
            .padding(.bottom, 6)
    }

    private func card<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            content()
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14).fill(theme.card))
    }

    private func radioRow(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 10) {
                Image(systemName: selected ? "largecircle.fill.circle" : "circle")
                    .font(.system(size: 18))
                    .foregroundColor(selected ? theme.accent : theme.textDim)
                Text(title)
                    .font(.system(size: 15))
                    .foregroundColor(theme.textPrimary)
                    .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func toggleRow(_ title: String, _ keyPath: ReferenceWritableKeyPath<Prefs, Bool>) -> some View {
        Toggle(isOn: Binding(
            get: { prefs[keyPath: keyPath] },
            set: { newValue in
                prefs[keyPath: keyPath] = newValue
                refreshWidget()
            }
        )) {
            Text(title)
                .font(.system(size: 15))
                .foregroundColor(theme.textPrimary)
                .multilineTextAlignment(.leading)
        }
        .tint(theme.accent)
    }

    // MARK: - Действия

    private func refreshWidget() {
        WidgetCenter.shared.reloadAllTimelines()
    }

    private func refreshReminders() {
        Task { await Reminders.shared.reschedule(cache: app.cache, prefs: prefs) }
    }

    private func setTheme(_ dark: Bool) {
        if prefs.darkTheme != dark {
            prefs.darkTheme = dark
        }
        refreshWidget()
    }

    private func setSubgroup(_ value: Int) {
        guard prefs.ownSubgroup != value else { return }
        prefs.ownSubgroup = value
        app.revision += 1
        refreshWidget()
        refreshReminders()
    }

    private func setNameFormat(_ value: Int) {
        guard prefs.nameFormat != value else { return }
        prefs.nameFormat = value
        app.revision += 1
        refreshWidget()
    }

    private func setPairFormat(_ value: Int) {
        guard prefs.pairNumberFormat != value else { return }
        prefs.pairNumberFormat = value
        app.revision += 1
        refreshWidget()
    }

    /// Применить сегмент группы: пустое поле игнорируется, при смене сегмента
    /// кэш очищается (он принадлежит группе), виджет и напоминания обновляются.
    private func commitSegment() {
        let value = segmentDraft.trimmingCharacters(in: .whitespacesAndNewlines)
        if value.isEmpty {
            segmentDraft = prefs.groupSegment
            return
        }
        guard value != prefs.groupSegment else {
            segmentDraft = value
            return
        }
        prefs.groupSegment = value
        segmentDraft = value
        app.cache.clearAll()
        app.revision += 1
        refreshWidget()
        refreshReminders()
    }

    // MARK: - Напоминания

    private var remindersAuthorized: Bool {
        notificationStatus == .authorized || notificationStatus == .provisional || notificationStatus == .ephemeral
    }

    private var reminderStatusText: String {
        switch notificationStatus {
        case .authorized, .provisional, .ephemeral:
            return "Уведомления разрешены."
        case .denied:
            return "Уведомления не разрешены. Напоминания не будут приходить."
        case .notDetermined:
            return "Разрешение на уведомления ещё не запрошено."
        @unknown default:
            return "Статус уведомлений неизвестен."
        }
    }

    private var reminderButtonTitle: String {
        switch notificationStatus {
        case .notDetermined:
            return "Разрешить уведомления"
        case .denied:
            return "Открыть разрешение"
        default:
            return "Открыть настройки уведомлений"
        }
    }

    @MainActor
    private func refreshNotificationStatus() async {
        notificationStatus = await Reminders.shared.authorizationStatus()
    }

    private func openReminderAction() {
        if notificationStatus == .notDetermined {
            Task {
                await Reminders.shared.requestAuthorizationIfNeeded()
                await Reminders.shared.reschedule(cache: app.cache, prefs: prefs)
                await refreshNotificationStatus()
            }
        } else if let url = URL(string: UIApplication.openSettingsURLString) {
            UIApplication.shared.open(url, options: [:], completionHandler: nil)
        }
    }

    // MARK: - Обновления

    private var updateAlertTitle: String {
        guard let remote = pendingUpdate else { return "" }
        let name = remote.versionName.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = name.isEmpty ? String(remote.versionCode) : name
        return "Новая версия \(title)"
    }

    private var updateAlertMessage: String {
        let changelog = (pendingUpdate?.changelog ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return changelog.isEmpty ? "Описание релиза не указано." : changelog
    }

    private func checkUpdates() {
        guard !checkingUpdates else { return }
        checkingUpdates = true
        Task { @MainActor in
            // Метка ставится ДО запроса: при сбое не долбим GitHub чаще раза в 24 ч.
            prefs.stampAutoUpdateCheck()
            let remote = await UpdateChecker.fetchLatest()
            checkingUpdates = false
            guard let remote = remote else {
                app.showToast("Не удалось проверить обновления. Проверьте подключение к интернету.")
                return
            }
            if UpdateChecker.isUpToDate(remote, installedVersionCode: UpdateChecker.installedVersionCode) {
                app.showToast("Вы используете последнюю версию.")
            } else {
                pendingUpdate = remote
                showUpdateAlert = true
            }
        }
    }
}
