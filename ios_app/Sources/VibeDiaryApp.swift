import SwiftUI

@main
struct VibeDiaryApp: App {
    @StateObject private var store = MeshStore()

    var body: some Scene {
        WindowGroup {
            RootTabView()
                .environmentObject(store)
                .preferredColorScheme(store.amoledDark ? .dark : nil)
        }
    }
}

struct RootTabView: View {
    @EnvironmentObject private var store: MeshStore

    var body: some View {
        if !store.isAuthorized {
            AuthView()
        } else {
            TabView {
                MarksView()
                    .tabItem { Label("Оценки", systemImage: "star.fill") }
                ChartsAnalyticsView()
                    .tabItem { Label("Диаграммы", systemImage: "chart.pie.fill") }
                ScheduleView()
                    .tabItem { Label("Расписание", systemImage: "calendar") }
                HomeworkView()
                    .tabItem { Label("ДЗ", systemImage: "checklist") }
                RatingView()
                    .tabItem { Label("Рейтинг", systemImage: "trophy.fill") }
                InAppBrowserView()
                    .tabItem { Label("Браузер", systemImage: "globe") }
                SettingsView()
                    .tabItem { Label("Дизайн", systemImage: "sparkles") }
            }
            .tint(store.accentColor)
            .task {
                await store.refreshAll()
            }
        }
    }
}
