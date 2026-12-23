import PicfortKit
import SwiftUI

/// Only the window: the app itself is Kotlin, in `src/iosMain` (ADR 0028).
@main
struct PicfortApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

private struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        PicfortAppKt.picfortViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
