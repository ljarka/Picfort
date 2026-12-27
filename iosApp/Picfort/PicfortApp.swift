import PicfortKit
import SwiftUI

/// Only the window: the app itself is Kotlin, in `src/iosMain` (ADR 0028).
@main
struct PicfortApp: App {
    init() {
        NotificationsKt.listenToNotifications()
        BackgroundRefreshKt.registerBackgroundRefresh()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea()
                .onOpenURL { PicfortAppKt.openLink(url: $0.absoluteString) }
        }
    }
}

private struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        PicfortAppKt.picfortViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
