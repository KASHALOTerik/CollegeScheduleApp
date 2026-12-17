import Foundation

/// Офлайн-кэш расписания: JSON на дату в UserDefaults.
/// Ключи «day_2026-12-09» (JSON) и «fetch_2026-12-09» (время последней
/// успешной загрузки, секунды Unix). Формат JSON совместим с Android-версией.
struct ScheduleCache {

    /// Насколько свежими считать данные, прежде чем снова идти в сеть (60 минут).
    static let ttlSeconds: TimeInterval = 60 * 60
    /// Сколько дней хранить в кэше.
    private static let keepDays = 60

    let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    private func dayKey(_ dateIso: String) -> String { "day_\(dateIso)" }
    private func fetchKey(_ dateIso: String) -> String { "fetch_\(dateIso)" }

    func save(dateIso: String, lessons: [Lesson], now: Date = Date()) {
        let dayInt = DateUtil.dayInt(dateIso)
        let stamped = lessons.map { $0.date > 0 ? $0 : $0.withDate(dayInt) }
        let encoder = JSONEncoder()
        guard let data = try? encoder.encode(stamped), let json = String(data: data, encoding: .utf8) else { return }
        defaults.set(json, forKey: dayKey(dateIso))
        defaults.set(now.timeIntervalSince1970, forKey: fetchKey(dateIso))
    }

    func has(dateIso: String) -> Bool {
        guard let raw = defaults.string(forKey: dayKey(dateIso)) else { return false }
        return !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// Время последней успешной загрузки дня (0 — неизвестно/старый кэш).
    func lastFetch(dateIso: String) -> TimeInterval {
        defaults.double(forKey: fetchKey(dateIso))
    }

    /// Данные моложе TTL — сеть не нужна.
    func isFresh(dateIso: String, now: Date = Date()) -> Bool {
        let saved = lastFetch(dateIso: dateIso)
        if saved <= 0 { return false }
        return now.timeIntervalSince1970 - saved < ScheduleCache.ttlSeconds
    }

    /// nil — если запись отсутствует или повреждена (повреждённая вычищается).
    func load(dateIso: String) -> [Lesson]? {
        guard let raw = defaults.string(forKey: dayKey(dateIso)), !raw.isEmpty,
              let data = raw.data(using: .utf8) else { return nil }
        let dayInt = DateUtil.dayInt(dateIso)
        do {
            let decoded = try JSONDecoder().decode([Lesson].self, from: data)
            let list = decoded.map { $0.date > 0 ? $0 : $0.withDate(dayInt) }
            return list.sorted { $0.pairNumber < $1.pairNumber }
        } catch {
            defaults.removeObject(forKey: dayKey(dateIso))
            defaults.removeObject(forKey: fetchKey(dateIso))
            return nil
        }
    }

    /// Удалить дни старше 60 суток.
    func pruneOld(now: Date = Date()) {
        guard let threshold = Calendar.current.date(byAdding: .day, value: -ScheduleCache.keepDays, to: Calendar.current.startOfDay(for: now)) else {
            return
        }
        for key in defaults.dictionaryRepresentation().keys {
            let isDay = key.hasPrefix("day_")
            let isFetch = key.hasPrefix("fetch_")
            guard isDay || isFetch else { continue }
            let iso = String(key.dropFirst(isDay ? 4 : 6))
            guard let day = DateUtil.parseIso(iso) else { continue }
            if day < threshold {
                defaults.removeObject(forKey: key)
            }
        }
    }

    /// Полная очистка кэша расписания (при смене группы-сегмента).
    func clearAll() {
        for key in defaults.dictionaryRepresentation().keys where key.hasPrefix("day_") || key.hasPrefix("fetch_") {
            defaults.removeObject(forKey: key)
        }
    }
}
