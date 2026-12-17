import UIKit
import UserNotifications

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    static let openDayNotification = Notification.Name("ishnk.openDay")
    /// Дата из уведомления, если приложение ещё не успело подписаться на событие.
    static var pendingDateIso: String?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    /// Показывать баннер и звук, даже когда приложение открыто.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .list])
    }

    /// Тап по напоминанию открывает приложение на нужную дату.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        if let iso = response.notification.request.content.userInfo["date_iso"] as? String, !iso.isEmpty {
            AppDelegate.pendingDateIso = iso
            DispatchQueue.main.async {
                NotificationCenter.default.post(
                    name: AppDelegate.openDayNotification,
                    object: nil,
                    userInfo: ["date_iso": iso]
                )
            }
        }
        completionHandler()
    }
}
