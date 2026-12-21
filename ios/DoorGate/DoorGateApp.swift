import SwiftUI

@main
struct DoorGateApp: App {
    @StateObject private var beacon = Broadcaster()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(beacon)
                // doorbeacon://1f (1층만), doorbeacon://b1 (지하만), doorbeacon://both
                .onOpenURL { beacon.handle($0) }
        }
        .onChange(of: phase) { p in
            switch p {
            case .active: beacon.appBecameActive()   // 아이콘을 누르면 바로 송출
            case .background: beacon.stop()          // iOS는 백그라운드 송출 불가
            default: break
            }
        }
    }
}
