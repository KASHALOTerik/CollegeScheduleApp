import Foundation

/// Сериализует сетевые загрузки одного дня: если страница и предзагрузка
/// одновременно просят один и тот же «сегмент|дата», запрос выполняется один раз.
actor ScheduleLoader {
    static let shared = ScheduleLoader()

    private var inFlight: [String: Task<[Lesson]?, Never>] = [:]

    func fetch(dateIso: String, segment: String, cache: ScheduleCache) async -> [Lesson]? {
        if let cached = cache.load(dateIso: dateIso), cache.isFresh(dateIso: dateIso) {
            return cached
        }
        let key = "\(segment)|\(dateIso)"
        if let existing = inFlight[key] {
            return await existing.value
        }
        let task = Task {
            await ScheduleApi.fetchAndSave(cache: cache, segment: segment, dateIso: dateIso)
        }
        inFlight[key] = task
        let result = await task.value
        inFlight[key] = nil
        return result
    }
}
