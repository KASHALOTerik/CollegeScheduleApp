import SwiftUI

@main
struct IshnkApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @StateObject private var app = AppState()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(app)
                .environmentObject(app.prefs)
                .onOpenURL { url in
                    app.handleURL(url)
                }
                .preferredColorScheme(app.prefs.darkTheme ? .dark : .light)
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                app.appBecameActive()
            }
        }
    }
}
