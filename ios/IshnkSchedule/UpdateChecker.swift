import Foundation

struct RemoteUpdate: Identifiable, Equatable {
    let id = UUID()
    let versionCode: Int
    let versionName: String
    let changelog: String
    let downloadUrl: String
}

/// Проверка обновлений: отдельный манифест ios-update.json в репозитории GitHub.
/// version_code сравнивается с CFBundleVersion установленного приложения.
enum UpdateChecker {
    static let updateJsonUrl = URL(string: "https://raw.githubusercontent.com/KASHALOTerik/CollegeScheduleApp/main/ios-update.json")!

    static var installedVersionCode: Int {
        if let s = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String {
            return Int(s) ?? 0
        }
        if let n = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? NSNumber {
            return n.intValue
        }
        return 0
    }

    static var installedVersionName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    /// Скачать и разобрать ios-update.json; nil — при любой сетевой ошибке.
    static func fetchLatest() async -> RemoteUpdate? {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 40
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }

        var request = URLRequest(url: updateJsonUrl)
        request.setValue("IshnkSchedule/1.0 (iOS)", forHTTPHeaderField: "User-Agent")
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.timeoutInterval = 30
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                return nil
            }
            guard let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return nil
            }
            let code = (obj["version_code"] as? NSNumber)?.intValue ?? 0
            let name = obj["version_name"] as? String ?? ""
            let changelog = obj["changelog"] as? String ?? ""
            let url = (obj["download_url"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return RemoteUpdate(versionCode: code, versionName: name, changelog: changelog, downloadUrl: url)
        } catch {
            return nil
        }
    }

    /// true, если установленная версия не старше удалённой.
    static func isUpToDate(_ remote: RemoteUpdate?, installedVersionCode: Int) -> Bool {
        guard let remote = remote else { return false }
        return remote.versionCode <= installedVersionCode
    }
}
