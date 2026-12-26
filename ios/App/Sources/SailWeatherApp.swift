import BackgroundTasks
import SailCore
import SwiftUI

@main
struct SailWeatherApp: App {
    static let refreshTask = "io.simplestcode.sailweather.refresh"

    @State private var model = AppModel(options: LaunchOptions())
    @AppStorage(Appearance.key) private var appearance = Appearance.automatic
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .preferredColorScheme(appearance.colorScheme)
                .environment(\.locale, Language.shared.locale)
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            switch phase {
            case .active: model.becomeActive()
            case .background:
                model.enterBackground()
                Self.scheduleRefresh(after: model.syncInterval)
            default: break
            }
        }
        .backgroundTask(.appRefresh(Self.refreshTask)) {
            await Self.scheduleRefresh(after: model.syncInterval)
            await model.syncInBackground()
        }
    }

    /// iPadOS and iOS decide when this really runs.
    static func scheduleRefresh(after interval: TimeInterval) {
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: interval)
        try? BGTaskScheduler.shared.submit(request)
    }
}
