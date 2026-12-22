import SwiftUI

/// 송출 중에는 길게 눌러야(기본 0.8초) 동작하는 버튼 — 주머니 속 오작동 방지.
/// 꺼져 있을 때는 한 번 탭으로 동작.
struct HoldButton: View {
    let title: String
    let selected: Bool
    let needsHold: Bool
    var hold: Double = 0.8
    var height: CGFloat = 40
    var tint: Color = .green
    let action: () -> Void

    @State private var pressing = false

    var body: some View {
        Text(title)
            .font(.subheadline.bold())
            .frame(maxWidth: .infinity, minHeight: height)
            .background(selected ? tint : Color(white: pressing ? 0.32 : 0.18))
            .foregroundColor(.white)
            .cornerRadius(10)
            .scaleEffect(pressing ? 0.95 : 1)
            .animation(.easeOut(duration: 0.15), value: pressing)
            .contentShape(Rectangle())
            .onTapGesture { if !needsHold { action() } }
            .onLongPressGesture(minimumDuration: hold, pressing: { p in
                if needsHold { pressing = p }
            }, perform: {
                if needsHold {
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                    action()
                }
            })
    }
}

struct ContentView: View {
    @EnvironmentObject var beacon: Broadcaster

    private var timeText: String {
        String(format: "%d:%02d", beacon.remaining / 60, beacon.remaining % 60)
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            VStack(spacing: 16) {
                Spacer()

                Image(systemName: beacon.isOn ? "dot.radiowaves.left.and.right" : "antenna.radiowaves.left.and.right")
                    .font(.system(size: 64, weight: .semibold))
                    .foregroundColor(beacon.isOn ? .green : .gray)

                Text(beacon.isOn ? beacon.gate.label : "공동현관")
                    .font(.system(size: 32, weight: .bold))
                    .foregroundColor(.white)

                Text(beacon.isOn ? timeText : beacon.message)
                    .font(.system(size: beacon.isOn ? 56 : 20, weight: .bold, design: .rounded))
                    .foregroundColor(beacon.isOn ? .green : .orange)
                    .multilineTextAlignment(.center)

                if beacon.isOn {
                    Text("주머니에 넣으면 화면만 꺼지고 신호는 계속 나가요\n버튼은 길게 눌러야 동작해요")
                        .font(.footnote)
                        .foregroundColor(.gray)
                        .multilineTextAlignment(.center)
                }

                Spacer()

                // 송출 시간 (작은 버튼)
                HStack(spacing: 8) {
                    ForEach(Broadcaster.minuteChoices, id: \.self) { m in
                        HoldButton(title: "\(m)분", selected: beacon.isOn && beacon.minutes == m,
                                   needsHold: beacon.isOn, height: 36, tint: .blue) {
                            beacon.setMinutes(m)
                        }
                    }
                }

                // 문 선택 (작은 버튼)
                HStack(spacing: 8) {
                    ForEach(Gate.allCases) { g in
                        HoldButton(title: g.label, selected: beacon.isOn && beacon.gate == g,
                                   needsHold: beacon.isOn, height: 40) {
                            beacon.start(g)
                        }
                    }
                }

                if beacon.isOn {
                    HoldButton(title: "끄기 (1.5초 길게)", selected: false, needsHold: true,
                               hold: 1.5, height: 36) {
                        beacon.stop()
                    }
                    .frame(maxWidth: 180)
                }

                Stepper(value: $beacon.measuredPower, in: -100...20) {
                    Text("1m 기준 RSSI: \(beacon.measuredPower)")
                        .font(.footnote)
                        .foregroundColor(.gray)
                }
                .disabled(beacon.isOn)
                .padding(.top, 4)
            }
            .padding(24)
        }
        .preferredColorScheme(.dark)
    }
}
