# 현관 비콘 (door-beacon)

갤럭시 폰이 고정된 iBeacon 신호만 약 1초 간격으로 내보내는 초간단 앱입니다. ESPresense로 세대현관 자동화를 할 때 씁니다.
스캔·위치·네트워크를 쓰지 않아서 배터리 소모가 아주 적습니다.

## 설치

폰 브라우저에서 아래 주소를 열어 APK를 받습니다.
`https://github.com/chocomilks/door-beacon/releases/latest/download/door-beacon.apk`

1. "출처를 알 수 없는 앱" 설치를 허용하고 설치합니다.
2. 앱을 열고 **비콘 켜기**를 누른 뒤 '근처 기기'와 알림 권한을 허용합니다.
3. **절전 예외로 설정하기**를 누릅니다. 갤럭시는 추가로 설정 → 애플리케이션 → 현관 비콘 → 배터리 → **제한 없음**으로 바꿉니다.

## 공동현관 (안드로이드 별도 앱, `gate/`)

ESPresense용 '현관 비콘'과 따로 설치하는 앱입니다: https://github.com/chocomilks/door-beacon/releases/latest/download/door-gate.apk

- 홈 화면 **공동현관** 아이콘을 누르면 화면 없이 1층·지하 비콘을 동시에 정한 시간(기본 1분, 3·5분 선택) 동안 보내고 스스로 꺼집니다. 처음 한 번만 '근처 기기' 권한을 허용하면 됩니다.
- 아이콘을 **길게 눌러 '설정'** 으로 들어가면: 항상 보내기(약 0.25초 간격, 재부팅 후에도 이어짐) / 아이콘 송출 시간 / 1m 기준 RSSI / 절전 예외.
- 1층 `4ff5a457-a884-0000-0000-a01001090150`, 지하 `…090151`, Major 13, Minor 21
- 1m 기준 RSSI 기본 **7**. 리더기가 이 값으로 거리를 판단하는 듯해서 -57이면 안 열리고, 7 근처에서 가장 빨리 열립니다.

## 공동현관 (아이폰, `ios/`)

아이콘을 누르면 앱이 열리면서 1층·지하 신호를 0.3초 간격으로 번갈아 1분 동안 보냅니다(화면에서 3분·5분으로 변경). iOS는 앱이 화면에 떠 있을 때만 비콘을 보낼 수 있어서, 송출 중에는 화면 자동 꺼짐을 막고 근접 센서를 켜 둡니다 — 주머니에 넣으면 화면만 꺼지고 앱은 앞에 남습니다. 송출 중 버튼은 길게 눌러야 동작하고(끄기는 1.5초), 꺼져 있을 때는 한 번 탭으로 동작합니다.

- 화면 버튼으로 1층만·지하만도 고를 수 있습니다. 1m 기준 RSSI 값도 화면 아래에서 바꿀 수 있습니다(기본 7).
- 단축어·동작 버튼용 주소: `doorbeacon://both`, `doorbeacon://1f`, `doorbeacon://b1`
- iOS 15 이상(아이폰7 포함)

설치: `ios/`가 바뀌어 `main`에 올라가면 GitHub Actions가 서명 없는 `DoorGate.ipa`를 만들어 Releases(`ios-v1.0.N`)에 올립니다. 아이폰 Safari로 받아 파일 앱에서 SideStore로 열어 설치하면 SideStore가 서명하고 자동 갱신합니다.

## ESPresense / Home Assistant

- 앱 화면의 ID(`iBeacon:<uuid>-100-1`)를 복사합니다.
- ESPresense 노드 설정의 **Known BLE identifiers**에 넣거나, ESPresense-companion에서 기기로 등록합니다.
- 현관 근처 노드에서 폰을 1m 거리에 두고 RSSI를 보정합니다(Ref RSSI).
- MQTT room 센서(`sensor.<이름>`)의 방/거리를 조건으로 자동화를 만듭니다.

송신 세기는 앱에서 약/보통/강 중 고를 수 있습니다. 바꾸면 ESPresense의 보정값도 다시 맞춰 주세요.

## 보안

iBeacon 신호는 누구나 똑같이 흉내 낼 수 있습니다. 문 잠금 해제에 쓴다면 집 와이파이 연결, 직전 외출 상태 같은 조건을 하나 더 거세요.

## 빌드

`main`에 푸시하면 GitHub Actions가 APK를 빌드해 Releases에 올립니다. 서명키는 저장소 Secrets(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`)에서 읽습니다. 키 파일은 저장소에 절대 올리지 마세요. 키가 같아야 업데이트할 때 지우고 다시 깔지 않아도 됩니다.
