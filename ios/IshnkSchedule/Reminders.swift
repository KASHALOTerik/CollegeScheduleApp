import Foundation
import UserNotifications

/// Напоминания о парах через UNUserNotificationCenter.
/// Аналог AlarmScheduler + NotificationReceiver: за N минут до начала пары
/// (по умолчанию 5), текст по реальной паре из кэша.
final class Reminders {
    static let shared = Reminders()

    private let center = UNUserNotificationCenter.current()
    private let idPrefix = "ishnk-reminder-"
    /// Системный лимит — 64 ожидающих локальных уведомления; держим запас.
    private let maxScheduled = 60

    private init() {}

    func authorizationStatus() async -> UNAuthorizationStatus {
        let settings = await center.notificationSettings()
        return settings.authorizationStatus
    }

    func isAuthorized(_ status: UNAuthorizationStatus) -> Bool {
        status == .authorized || status == .provisional || status == .ephemeral
    }

    /// Запросить разрешение при первом запуске (система покажет диалог один раз).
    @discardableResult
    func requestAuthorizationIfNeeded() async -> Bool {
        let status = await authorizationStatus()
        if status == .notDetermined {
            let granted = (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
            return granted
        }
        return isAuthorized(status)
    }

    /// Пересобрать все напоминания для кэшированных сегодня и завтра.
    func reschedule(cache: ScheduleCache = ScheduleCache(), prefs: Prefs = .shared) async {
        let pending = await center.pendingNotificationRequests()
        let oldIds = pending.map { $0.identifier }.filter { $0.hasPrefix(idPrefix) }
        if !oldIds.isEmpty {
            center.removePendingNotificationRequests(withIdentifiers: oldIds)
        }

        let status = await authorizationStatus()
        guard isAuthorized(status) else { return }

        let lead = prefs.reminderLeadMin
        let now = Date()
        let nowTs = now.timeIntervalSince1970
        let cal = Calendar.current
        let today = DateUtil.todayIso(now: now)
        var scheduled = 0

        for offset in 0..<2 {
            if scheduled >= maxScheduled { break }
            let iso = DateUtil.plusDays(today, offset)
            guard let lessons = cache.load(dateIso: iso), let day = DateUtil.parseIso(iso) else { continue }
            for lesson in lessons.sorted(by: { $0.pairNumber < $1.pairNumber }) {
                if scheduled >= maxScheduled { break }
                let subject = lesson.subject.trimmingCharacters(in: .whitespacesAndNewlines)
                if subject.isEmpty || lesson.subgroups.isEmpty { continue }
                let alarmMinute = lesson.startTimeMin - lead
                if alarmMinute < 0 { continue }
                var comps = cal.dateComponents([.year, .month, .day], from: day)
                comps.hour = alarmMinute / 60
                comps.minute = alarmMinute % 60
                comps.second = 0
                guard let fireDate = cal.date(from: comps), fireDate.timeIntervalSince1970 > nowTs else { continue }

                let content = UNMutableNotificationContent()
                content.title = Reminders.notificationTitle(lesson: lesson, pairNumber: lesson.pairNumber, lead: lead)
                content.body = Reminders.notificationBody(lesson: lesson, pairNumber: lesson.pairNumber, lead: lead)
                content.sound = .default
                content.userInfo = ["date_iso": iso, "pair_number": lesson.pairNumber]

                let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
                let request = UNNotificationRequest(
                    identifier: "\(idPrefix)\(iso)-\(lesson.pairNumber)",
                    content: content,
                    trigger: trigger
                )
                do {
                    try await center.add(request)
                    scheduled += 1
                } catch {
                    // не удалось добавить — пропускаем пару
                }
            }
        }
    }

    /// Заголовок: «II пара скоро начнётся (10:00)»; если пары нет в кэше — «II пара скоро начнётся».
    static func notificationTitle(lesson: Lesson?, pairNumber: Int, lead: Int) -> String {
        let roman = romanPairNumber(pairNumber)
        if let lesson = lesson, !lesson.subject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "\(roman) пара скоро начнётся (\(minutesToHHmm(lesson.startTimeMin)))"
        }
        return "\(roman) пара скоро начнётся"
    }

    /// Текст: «Биология, ауд. УК312»; если пары нет в кэше — «Занятие начнётся через N мин.».
    static func notificationBody(lesson: Lesson?, pairNumber: Int, lead: Int) -> String {
        if let lesson = lesson, !lesson.subject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if let room = lesson.subgroups.first(where: { !$0.room.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })?.room {
                return "\(lesson.subject), ауд. \(room)"
            }
            return lesson.subject
        }
        return "Занятие начнётся через \(lead) мин."
    }
}
