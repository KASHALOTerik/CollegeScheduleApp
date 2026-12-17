import Foundation

/// Загрузка HTML-страницы расписания с сайта ishnk.ru.
enum ScheduleFetcher {
    static let userAgent = "IshnkSchedule/1.0 (iOS)"

    /// URL вида http://ishnk.ru/2025/site/schedule/group/550/2026-12-09
    static func buildUrl(groupSegment: String, dateIso: String) -> URL? {
        let seg = groupSegment.trimmingCharacters(in: .whitespacesAndNewlines)
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_")
        let encoded = seg.addingPercentEncoding(withAllowedCharacters: allowed) ?? seg
        return URL(string: "http://ishnk.ru/2025/site/schedule/group/\(encoded)/\(dateIso)")
    }

    static func fetchHtml(_ url: URL) async -> String? {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 40
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }

        var request = URLRequest(url: url)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.timeoutInterval = 30
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                return nil
            }
            if let utf8 = String(data: data, encoding: .utf8) { return utf8 }
            return String(data: data, encoding: .windowsCP1251)
        } catch {
            return nil
        }
    }
}

enum ScheduleApi {
    /// Скачать день с сайта, распарсить, проставить дату и сохранить в кэш.
    /// Если кэш свежий (моложе TTL) — сеть не трогаем, возвращаем кэш.
    static func fetchAndSave(cache: ScheduleCache, segment: String, dateIso: String) async -> [Lesson]? {
        if cache.isFresh(dateIso: dateIso), let cached = cache.load(dateIso: dateIso) {
            return cached
        }
        guard let url = ScheduleFetcher.buildUrl(groupSegment: segment, dateIso: dateIso) else { return nil }
        guard let html = await ScheduleFetcher.fetchHtml(url) else { return nil }
        let lessons = ScheduleParser.parse(html)
        let dayInt = DateUtil.dayInt(dateIso)
        let stamped = lessons.map { $0.withDate(dayInt) }
        cache.save(dateIso: dateIso, lessons: stamped)
        return stamped
    }
}
