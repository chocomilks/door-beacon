import SwiftUI

struct ContentView: View {
    @EnvironmentObject var beacon: Broadcaster

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            VStack(spacing: 20) {
                Spacer()

                Image(systemName: beacon.isOn ? "dot.radiowaves.left.and.right" : "antenna.radiowaves.left.and.right")
                    .font(.system(size: 64, weight: .semibold))
                    .foregroundColor(beacon.isOn ? .green : .gray)

                Text(beacon.isOn ? beacon.gate.label : "공동현관")
                    .font(.system(size: 34, weight: .bold))
                    .foregroundColor(.white)

                Text(beacon.isOn ? "\(beacon.remaining)초" : beacon.message)
                    .font(.system(size: beacon.isOn ? 56 : 20, weight: .bold, design: .rounded))
                    .foregroundColor(beacon.isOn ? .green : .orange)
                    .multilineTextAlignment(.center)

                if beacon.isOn {
                    Text("화면을 켠 채로 문 앞에 가져가세요")
                        .font(.footnote)
                        .foregroundColor(.gray)
                }

                Spacer()

                VStack(spacing: 12) {
                    ForEach(Gate.allCases) { g in
                        Button { beacon.start(g) } label: {
                            Text(g.label)
                                .font(.title3.bold())
                                .frame(maxWidth: .infinity, minHeight: 56)
                                .background(beacon.isOn && beacon.gate == g ? Color.green : Color(white: 0.18))
                                .foregroundColor(.white)
                                .cornerRadius(14)
                        }
                    }
                    if beacon.isOn {
                        Button { beacon.stop() } label: {
                            Text("끄기")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .foregroundColor(.red)
                        }
                    }
                }

                Stepper(value: $beacon.measuredPower, in: -100...20) {
                    Text("1m 기준 RSSI: \(beacon.measuredPower)")
                        .font(.footnote)
                        .foregroundColor(.gray)
                }
                .padding(.top, 8)
            }
            .padding(24)
        }
        .preferredColorScheme(.dark)
    }
}
