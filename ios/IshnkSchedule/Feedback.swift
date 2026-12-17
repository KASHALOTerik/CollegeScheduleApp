import Foundation
import UIKit

struct FeedbackItem: Codable {
    let t: Double
    let m: String
}

/// Обратная связь: Telegram-бот + очередь + локальный журнал + mailto-фолбэк.
/// Логика повторяет Android-версию (FeedbackSender / FeedbackQueue / FeedbackLog).
final class FeedbackService {
    static let shared = FeedbackService()

    // Данные бота @BotFather и чат для отзывов. Токен зашит в публичном коде — риск принят.
    private let token = "9245265837:AAEypAJ_wjM5X3gkqHNbh54SgSVO6znuRWs"
    private let chatId = "8605248832"
    private let email = "valeeverikink@mail.ru"

    private let queueKey = "feedback_queue"
    private let maxQueueItems = 50
    private let defaults = UserDefaults.standard

    private init() {}

    // MARK: - Контекст устройства

    static var versionName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    /// Идентификатор модели устройства (например, iPhone15,2).
    static var deviceModel: String {
        var systemInfo = utsname()
        uname(&systemInfo)
        let mirror = Mirror(reflecting: systemInfo.machine)
        let identifier = mirror.children.reduce(into: "") { partial, element in
            guard let value = element.value as? Int8, value != 0 else { return }
            partial.append(Character(UnicodeScalar(UInt8(value))))
        }
        return identifier.isEmpty ? UIDevice.current.model : identifier
    }

    static var systemVersion: String { UIDevice.current.systemVersion }

    static var contextInfo: String {
        "ИНК \(versionName) · iOS \(systemVersion) · \(deviceModel)"
    }

    // MARK: - Telegram

    /// Отправляет текст в Telegram. true — при HTTP 2xx, false — при любой ошибке.
    func send(text: String) async -> Bool {
        guard !token.isEmpty, !chatId.isEmpty,
              let url = URL(string: "https://api.telegram.org/bot\(token)/sendMessage") else {
            return false
        }
        let message = "\(text)\n\n[\(FeedbackService.contextInfo)]"
        let payload: [String: Any] = ["chat_id": chatId, "text": message]
        guard let body = try? JSONSerialization.data(withJSONObject: payload) else { return false }

        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 20
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = body
        request.timeoutInterval = 15
        do {
            let (_, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { return false }
            return (200...299).contains(http.statusCode)
        } catch {
            return false
        }
    }

    // MARK: - Очередь недоставленных сообщений

    private func readQueue() -> [FeedbackItem] {
        guard let raw = defaults.string(forKey: queueKey), let data = raw.data(using: .utf8),
              let items = try? JSONDecoder().decode([FeedbackItem].self, from: data) else {
            return []
        }
        return items
    }

    private func writeQueue(_ items: [FeedbackItem]) {
        if items.isEmpty {
            defaults.removeObject(forKey: queueKey)
            return
        }
        if let data = try? JSONEncoder().encode(items), let raw = String(data: data, encoding: .utf8) {
            defaults.set(raw, forKey: queueKey)
        }
    }

    /// Положить сообщение в очередь (не больше 50; старые вытесняются).
    func enqueue(_ text: String) {
        var items = readQueue()
        items.append(FeedbackItem(t: Date().timeIntervalSince1970 * 1000, m: text))
        while items.count > maxQueueItems {
            items.removeFirst()
        }
        writeQueue(items)
    }

    func pendingCount() -> Int {
        readQueue().count
    }

    /// Дослать очередь. Отправляем подряд, пока Telegram отвечает успехом;
    /// на первой же ошибке останавливаемся и сохраняем остаток.
    func flushQueue() async -> Int {
        let items = readQueue()
        if items.isEmpty { return 0 }
        var sent = 0
        var index = 0
        while index < items.count {
            let text = items[index].m
            if text.isEmpty { break }
            let delivered = await send(text: text)
            if !delivered { break }
            sent += 1
            index += 1
        }
        let remaining = Array(items.dropFirst(index))
        writeQueue(remaining)
        return sent
    }

    // MARK: - Локальный журнал

    private var logFileURL: URL? {
        guard let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return nil
        }
        return docs.appendingPathComponent("feedback_outbox.txt")
    }

    /// Дописать сообщение в feedback_outbox.txt (Documents приложения).
    func appendLog(_ text: String) -> Bool {
        guard let url = logFileURL else { return false }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        let header = "\(formatter.string(from: Date())) · iOS \(FeedbackService.systemVersion) · \(FeedbackService.deviceModel)"
        let entry = "\(header)\n\(text)\n----------------------------------------\n"
        do {
            if !FileManager.default.fileExists(atPath: url.path) {
                try entry.write(to: url, atomically: true, encoding: .utf8)
            } else {
                let handle = try FileHandle(forWritingTo: url)
                defer { try? handle.close() }
                _ = try handle.seekToEnd()
                if let data = entry.data(using: .utf8) {
                    try handle.write(contentsOf: data)
                }
            }
            return true
        } catch {
            return false
        }
    }

    // MARK: - mailto-фолбэк

    func mailURL(text: String) -> URL? {
        guard !email.isEmpty else { return nil }
        var comps = URLComponents()
        comps.scheme = "mailto"
        comps.path = email
        comps.queryItems = [
            URLQueryItem(name: "subject", value: "[ИНК \(FeedbackService.versionName)] Обратная связь"),
            URLQueryItem(name: "body", value: "\(text)\n\n\(FeedbackService.contextInfo)")
        ]
        return comps.url
    }
}
