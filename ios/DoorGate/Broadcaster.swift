import CoreBluetooth
import CoreLocation
import Foundation
import UIKit

enum Gate: String, CaseIterable, Identifiable {
    case both, ground, basement
    var id: String { rawValue }

    var label: String {
        switch self {
        case .both: return "1층 + 지하"
        case .ground: return "1층만"
        case .basement: return "지하만"
        }
    }

    var uuids: [UUID] {
        switch self {
        case .both: return [Broadcaster.groundUUID, Broadcaster.basementUUID]
        case .ground: return [Broadcaster.groundUUID]
        case .basement: return [Broadcaster.basementUUID]
        }
    }
}

/// 공동현관 iBeacon 송출. 앱이 화면에 떠 있는 동안에만 동작합니다(iOS 제약).
/// 1층+지하는 한 번에 하나만 광고할 수 있어서 짧은 간격으로 번갈아 보냅니다.
final class Broadcaster: NSObject, ObservableObject, CBPeripheralManagerDelegate {
    static let groundUUID = UUID(uuidString: "4FF5A457-A884-0000-0000-A01001090150")!   // 1층
    static let basementUUID = UUID(uuidString: "4FF5A457-A884-0000-0000-A01001090151")! // 지하
    static let major: CLBeaconMajorValue = 13
    static let minor: CLBeaconMinorValue = 21
    static let duration: TimeInterval = 60
    static let rotateInterval: TimeInterval = 0.3

    @Published private(set) var gate: Gate = .both
    @Published private(set) var isOn = false
    @Published private(set) var remaining = 0
    @Published private(set) var message = "준비 중"

    /// 1m 기준 RSSI. 리더기가 이 값으로 거리를 판단하는 듯해서 0이 기본(-57이면 안 열림).
    @Published var measuredPower: Int {
        didSet {
            UserDefaults.standard.set(measuredPower, forKey: "measuredPower")
            if wantOn { restartAdvert() }
        }
    }

    private var pm: CBPeripheralManager!
    private var wantOn = false
    private var endAt = Date()
    private var tick: Timer?
    private var rotateTimer: Timer?
    private var idx = 0

    override init() {
        measuredPower = UserDefaults.standard.object(forKey: "measuredPower") as? Int ?? 0
        super.init()
        pm = CBPeripheralManager(delegate: self, queue: nil)
    }

    // MARK: - 외부 호출

    func handle(_ url: URL) {
        switch (url.host ?? "").lowercased() {
        case "1f": start(.ground)
        case "b1": start(.basement)
        default: start(.both)
        }
    }

    func appBecameActive() {
        if !wantOn { start(.both) }
    }

    func start(_ g: Gate) {
        gate = g
        wantOn = true
        endAt = Date().addingTimeInterval(Self.duration)
        UIApplication.shared.isIdleTimerDisabled = true   // 송출 중 화면 꺼짐 방지
        startTick()
        restartAdvert()
    }

    func stop() {
        wantOn = false
        tick?.invalidate(); tick = nil
        rotateTimer?.invalidate(); rotateTimer = nil
        pm.stopAdvertising()
        isOn = false
        remaining = 0
        UIApplication.shared.isIdleTimerDisabled = false
        message = "꺼짐"
    }

    // MARK: - 내부

    private func startTick() {
        tick?.invalidate()
        updateRemaining()
        tick = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            self?.updateRemaining()
        }
    }

    private func updateRemaining() {
        let r = Int(ceil(endAt.timeIntervalSinceNow))
        if r <= 0 { stop(); return }
        remaining = r
    }

    private func restartAdvert() {
        rotateTimer?.invalidate(); rotateTimer = nil
        pm.stopAdvertising()
        guard wantOn else { return }
        guard pm.state == .poweredOn else {
            isOn = false
            message = Self.stateMessage(pm.state)
            return
        }
        let list = gate.uuids
        idx = 0
        advertise(list[0])
        if list.count > 1 {
            rotateTimer = Timer.scheduledTimer(withTimeInterval: Self.rotateInterval, repeats: true) { [weak self] _ in
                guard let self = self else { return }
                self.idx = (self.idx + 1) % list.count
                self.pm.stopAdvertising()
                self.advertise(list[self.idx])
            }
        }
        isOn = true
        message = "신호 보내는 중"
    }

    private func advertise(_ uuid: UUID) {
        let region = CLBeaconRegion(uuid: uuid, major: Self.major, minor: Self.minor, identifier: uuid.uuidString)
        let raw = region.peripheralData(withMeasuredPower: NSNumber(value: measuredPower)) as NSDictionary
        pm.startAdvertising(raw as? [String: Any])
    }

    private static func stateMessage(_ s: CBManagerState) -> String {
        switch s {
        case .poweredOff: return "블루투스를 켜 주세요"
        case .unauthorized: return "설정 → 공동현관에서 블루투스를 허용해 주세요"
        case .unsupported: return "이 기기는 비콘 송출을 지원하지 않아요"
        default: return "블루투스 준비 중"
        }
    }

    // MARK: - CBPeripheralManagerDelegate

    func peripheralManagerDidUpdateState(_ p: CBPeripheralManager) {
        if wantOn {
            restartAdvert()
        } else {
            message = p.state == .poweredOn ? "꺼짐" : Self.stateMessage(p.state)
        }
    }

    func peripheralManagerDidStartAdvertising(_ p: CBPeripheralManager, error: Error?) {
        if let e = error { message = "송출 오류: \(e.localizedDescription)" }
    }
}
