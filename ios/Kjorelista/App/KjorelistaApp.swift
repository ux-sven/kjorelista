import SwiftUI

@main
struct KjorelistaApp: App {
    @State private var settings = AppSettings()
    @State private var session = SessionStore()
    @State private var pluss = PlussStore()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(settings)
                .environment(session)
                .environment(pluss)
                .environment(\.locale, settings.locale)
                .preferredColorScheme(settings.theme.colorScheme)
                .tint(AppColor.primary)
        }
    }
}

struct RootView: View {
    @Environment(SessionStore.self) private var session
    @Environment(PlussStore.self) private var pluss

    var body: some View {
        Group {
            switch session.auth {
            case .initializing:
                AppColor.background.ignoresSafeArea()
            case .signedOut:
                LoginView()
                    .transition(.opacity)
            case .signedIn:
                HomeView()
                    .transition(.opacity)
            }
        }
        .animation(.default, value: session.auth)
        // Pluss følger Supabase-kontoen: RevenueCat logIn/logOut når brukeren endres
        .task(id: session.user?.id) {
            await pluss.setUser(session.user?.id)
        }
    }
}
