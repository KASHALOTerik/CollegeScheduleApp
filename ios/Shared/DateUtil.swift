import Foundation

/// Дата/время в локальном календаре устройства (аналог ScheduleCache/AppPrefs на Android).
enum DateUtil {

    static func iso(from date: Date) -> String {
        let c = Calendar.current.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 1970, c.month ?? 1, c.day ?? 1)
    }

    /// «2026-12-09» → Date (ноль часов дня, локальный календарь).
    static func parseIso(_ iso: String) -> Date? {
        let parts = iso.split(separator: "-")
        guard parts.count == 3,
              let y = Int(parts[0]), let m = Int(parts[1]), let d = Int(parts[2]) else { return nil }
        var comps = DateComponents()
        comps.year = y
        comps.month = m
        comps.day = d
        comps.hour = 0
        comps.minute = 0
        comps.second = 0
        return Calendar.current.date(from: comps)
    }

    static func todayIso(now: Date = Date()) -> String {
        iso(from: now)
    }

    /// Сдвиг ISO-даты на N календарных дней.
    static func plusDays(_ iso: String, _ days: Int) -> String {
        guard let d = parseIso(iso), let shifted = Calendar.current.date(byAdding: .day, value: days, to: d) else {
            return iso
        }
        return DateUtil.iso(from: shifted)
    }

    static func plusOneDay(_ iso: String) -> String {
        plusDays(iso, 1)
    }

    /// «2026-12-09» → Int YYYYMMDD (20261209); не распознано → 0.
    static func dayInt(_ iso: String) -> Int {
        Int(iso.replacingOccurrences(of: "-", with: "")) ?? 0
    }

    static func minuteOfDay(_ date: Date = Date()) -> Int {
        let c = Calendar.current.dateComponents([.hour, .minute], from: date)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    static func secondOfDay(_ date: Date = Date()) -> Int {
        let c = Calendar.current.dateComponents([.hour, .minute, .second], from: date)
        return (c.hour ?? 0) * 3600 + (c.minute ?? 0) * 60 + (c.second ?? 0)
    }

    /// Окно автоматической загрузки расписания: 10:00–20:00.
    static func isWithinFetchWindow(_ date: Date = Date()) -> Bool {
        let hour = Calendar.current.component(.hour, from: date)
        return hour >= 10 && hour < 20
    }

    /// Окно автопроверки обновлений: после 17:00 и до 07:30.
    static func isWithinUpdatePromptWindow(_ date: Date = Date()) -> Bool {
        let m = minuteOfDay(date)
        return m >= 17 * 60 || m < 7 * 60 + 30
    }

    /// Количество дней между двумя ISO-датами (to - from).
    static func daysBetween(_ fromIso: String, _ toIso: String) -> Int {
        guard let a = parseIso(fromIso), let b = parseIso(toIso) else { return 0 }
        let cal = Calendar.current
        let a0 = cal.startOfDay(for: a)
        let b0 = cal.startOfDay(for: b)
        return cal.dateComponents([.day], from: a0, to: b0).day ?? 0
    }
}
