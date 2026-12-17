import Foundation
import SwiftUI
import UIKit
import WidgetKit

struct ToastMessage: Identifiable, Equatable {
    let id = UUID()
    let text: String
}

/// Общее состояние приложения: выбранный день, «сегодня», минутный тикер,
/// тосты, диалог обновления, переходы по ссылкам.
@MainActor
final class AppState: ObservableObject {
    static let todayIndexBase = 365
    static let totalDays = 731

    let prefs: Prefs
    let cache: ScheduleCache

    /// Сегодня по календарю устройства (обновляется на минутном тике).
    @Published var todayIso: String
    /// Опорная дата для пейджера ±365 дней (обычно совпадает с todayIso).
    @Published var baseTodayIso: String
    /// Текущая страница пейджера (0...730).
    @Published var selectedIndex: Int
    /// Текущее время (обновляется раз в минуту для статусов пар).
    @Published var now: Date = Date()
    /// Счётчик, инкремент которого заставляет страницы перечитать кэш/сеть.
    @Published var revision: Int = 0

    @Published var showSettings = false
    @Published var showDatePicker = false

    @Published var remoteUpdate: RemoteUpdate?
    @Published var showUpdateDialog = false

    @Published var toast: ToastMessage?

    private var minuteTimer: Timer?

    init(prefs: Prefs = .shared) {
        self.prefs = prefs
        self.cache = ScheduleCache()
        let today = DateUtil.todayIso()
        self.todayIso = today
        self.baseTodayIso = today
        self.selectedIndex = AppState.todayIndexBase
    }

    // MARK: - Даты пейджера

    var selectedDate: String {
        date(at: selectedIndex)
    }

    func date(at index: Int) -> String {
        DateUtil.plusDays(baseTodayIso, index - AppState.todayIndexBase)
    }

    func index(for dateIso: String) -> Int {
        AppState.todayIndexBase + DateUtil.daysBetween(baseTodayIso, dateIso)
    }

    /// Пересоздать сетку дат вокруг новой опорной даты, оставаясь на targetIso.
    func rebase(base: String, keeping targetIso: String) {
        baseTodayIso = base
        let idx = AppState.todayIndexBase + DateUtil.daysBetween(base, targetIso)
        selectedIndex = min(max(idx, 0), AppState.totalDays - 1)
    }

    // MARK: - Таймер и смена суток

    func startTicker() {
        scheduleNextTick()
    }

    private func scheduleNextTick() {
        minuteTimer?.invalidate()
        let nowDate = Date()
        let second = Calendar.current.component(.second, from: nowDate)
        let delay = max(1.0, Double(60 - second) + 0.05)
        minuteTimer = Timer.scheduledTimer(withTimeInterval: delay, repeats: false) { [weak self] _ in
            Task { @MainActor in
                self?.tick()
                self?.scheduleNextTick()
            }
        }
    }

    func tick() {
        let newNow = Date()
        now = newNow
        checkDayChange(now: newNow)
    }

    /// Если наступил новый день:
    /// - открыт сегодняшний день → переходим на новый сегодняшний;
    /// - открыт любой другой день → остаёмся на нём.
    func checkDayChange(now: Date = Date()) {
        let newToday = DateUtil.todayIso(now: now)
        guard newToday != todayIso else { return }
        let viewed = selectedDate
        let wasToday = viewed == todayIso
        todayIso = newToday
        let target = wasToday ? newToday : viewed
        rebase(base: newToday, keeping: target)
        Task { await Reminders.shared.reschedule(cache: cache, prefs: prefs) }
        WidgetCenter.shared.reloadAllTimelines()
    }

    /// Возврат приложения на передний план: обновить время/сутки и перечитать кэш.
    func appBecameActive() {
        now = Date()
        checkDayChange(now: now)
        revision += 1
    }

    /// Закрытие настроек: пересоздать страницы (кэш/настройки), виджет, напоминания.
    func settingsClosed() {
        revision += 1
        WidgetCenter.shared.reloadAllTimelines()
        Task { await Reminders.shared.reschedule(cache: cache, prefs: prefs) }
    }

    // MARK: - Навигация

    func openDay(_ dateIso: String, smooth: Bool = false) {
        let idx = index(for: dateIso)
        if idx < 0 || idx > AppState.totalDays - 1 {
            rebase(base: DateUtil.plusDays(dateIso, -AppState.todayIndexBase), keeping: dateIso)
        } else if smooth {
            withAnimation(.easeInOut(duration: 0.25)) {
                selectedIndex = idx
            }
        } else {
            selectedIndex = idx
        }
    }

    func goToday() {
        checkDayChange()
        openDay(todayIso, smooth: true)
    }

    /// «Ближайшая пара»: сегодняшняя ближайшая не начавшаяся пара; если их нет — завтра.
    func goNextPair() {
        let today = todayIso
        let nowMin = DateUtil.minuteOfDay(now)
        let lessons = cache.load(dateIso: today)?.sorted { $0.pairNumber < $1.pairNumber } ?? []
        let hasFutureToday = lessons.contains { $0.status(nowMin: nowMin) == .future }
        openDay(hasFutureToday ? today : DateUtil.plusOneDay(today), smooth: true)
    }

    // MARK: - Заголовок даты

    func headerLabel(for dateIso: String) -> String {
        let pretty = DateDisplay.prettyDate(dateIso, prefs: prefs)
        if !prefs.dhToday { return pretty }
        if dateIso == todayIso { return "Сегодня, \(pretty)" }
        if dateIso == DateUtil.plusOneDay(todayIso) { return "Завтра, \(pretty)" }
        return pretty
    }

    // MARK: - Ссылки

    func handleURL(_ url: URL) {
        guard url.scheme?.lowercased() == "ishnk", url.host?.lowercased() == "day" else { return }
        let iso = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }.joined(separator: "-")
        guard DateUtil.parseIso(iso) != nil else { return }
        openDay(iso, smooth: false)
    }

    // MARK: - Тосты

    func showToast(_ text: String) {
        let message = ToastMessage(text: text)
        toast = message
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 4_200_000_000)
            if self?.toast?.id == message.id {
                self?.toast = nil
            }
        }
    }

    // MARK: - Обновления

    /// Автопроверка при запуске: окно 17:00–07:30 и не чаще раза в 24 часа.
    func autoUpdateCheckIfNeeded() async {
        guard DateUtil.isWithinUpdatePromptWindow(), prefs.shouldAutoUpdateCheck() else { return }
        prefs.stampAutoUpdateCheck()
        guard let remote = await UpdateChecker.fetchLatest() else { return }
        if !UpdateChecker.isUpToDate(remote, installedVersionCode: UpdateChecker.installedVersionCode) {
            remoteUpdate = remote
            showUpdateDialog = true
        }
    }

    var updateDialogTitle: String {
        guard let remote = remoteUpdate else { return "" }
        let name = remote.versionName.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = name.isEmpty ? String(remote.versionCode) : name
        return "Новая версия \(title)"
    }

    var updateDialogMessage: String {
        let changelog = (remoteUpdate?.changelog ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return changelog.isEmpty ? "Описание релиза не указано." : changelog
    }

    // MARK: - Обратная связь

    /// Отправка одного сообщения: Telegram → (при ошибке) очередь + журнал + mailto-фолбэк.
    func submitFeedback(_ text: String) async {
        let service = FeedbackService.shared
        if await service.send(text: text) {
            showToast("Отправлено через Telegram, спасибо!")
            return
        }

        service.enqueue(text)
        let savedFile = service.appendLog(text)

        if let mail = service.mailURL(text: text) {
            let opened = await AppState.openExternalURL(mail)
            if opened {
                showToast("Открыт черновик письма; сообщение также сохранено в очереди и локальный журнал.")
                return
            }
        }

        if savedFile {
            showToast("Telegram недоступен. Сообщение сохранено в очереди и в файл feedback_outbox.txt (папка данных приложения).")
        } else {
            showToast("Telegram недоступен (возможно, выключен VPN). Сообщение сохранено и уйдёт автоматически, когда Telegram снова заработает.")
        }
    }

    static func openExternalURL(_ url: URL) async -> Bool {
        await withCheckedContinuation { continuation in
            DispatchQueue.main.async {
                UIApplication.shared.open(url, options: [:]) { ok in
                    continuation.resume(returning: ok)
                }
            }
        }
    }

    /// «Скачать» в диалоге новой версии: открыть ссылку на IPA в браузере.
    func downloadUpdate() {
        guard let remote = remoteUpdate else { return }
        handleUpdateDownload(remote)
    }

    func handleUpdateDownload(_ remote: RemoteUpdate) {
        let raw = remote.downloadUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty, let url = URL(string: raw) else {
            showToast("Ссылка на IPA не указана в списке обновлений.")
            return
        }
        showToast("Открыта страница загрузки. Установите IPA через AltStore или Sideloadly.")
        UIApplication.shared.open(url, options: [:], completionHandler: nil)
    }
}

/// Формирование человекочитаемой даты: «9 декабря 2026, среда».
enum DateDisplay {
    private static func formatter(_ format: String) -> DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ru_RU")
        f.dateFormat = format
        return f
    }

    static func prettyDate(_ dateIso: String, prefs: Prefs) -> String {
        guard let date = DateUtil.parseIso(dateIso) else { return dateIso }
        let day = formatter("d").string(from: date)
        let month = formatter("MMMM").string(from: date)
        let year = String(Calendar.current.component(.year, from: date))
        var rawWeekday = formatter("EEEE").string(from: date)
        if let first = rawWeekday.first {
            rawWeekday = first.lowercased() + String(rawWeekday.dropFirst())
        }

        var parts: [String] = []
        if prefs.dhDate { parts.append(day) }
        if prefs.dhMonth { parts.append(month) }
        if prefs.dhYear { parts.append(year) }
        let datePart = parts.joined(separator: " ")
        let weekdayPart = prefs.dhWeekday ? rawWeekday : ""
        let joined = [datePart, weekdayPart].filter { !$0.isEmpty }.joined(separator: ", ")
        if joined.isEmpty {
            return formatter("d MMMM yyyy, EEEE").string(from: date)
        }
        return joined
    }
}
