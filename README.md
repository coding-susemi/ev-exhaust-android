# EV Exhaust Android (AVAS Virtual Exhaust MVP)

전기 자전거·전동 스쿠터·소형 EV 라이더를 위한 오프라인 실시간 가상 배기음(AVAS) Android 앱입니다.  
GPS+IMU 속도 추정과 순수 Kotlin DSP 합성 엔진(`:core`)을 결합해 7종 SF/EV 프리셋 배기음을 외부 블루투스/유선 스피커로 출력합니다.

## 빌드 상태 분류: 설치 가능한 시험판 (Installable Test Build)

현재 빌드되는 디버그 APK(`app/build/outputs/apk/debug/app-debug.apk`)는 **설치 가능한 시험판**이며, **정차 상태 실기기(스마트폰 + 휴대용 외부 스피커) 검증 전 단계**입니다.

- **자동화 검증이 증명하는 범위**
  - `:core` 순수 JVM 단위 테스트(텔레메트리 계약, GPS+IMU 속도 융합/모션 상태 머신, BLE CSC 디코더, 35초 합성 WAV 스펙트럼 및 안전 게이트)
  - `:app` Robolectric 단위 테스트(저지연 `AudioTrack` 출력, 외부 오디오 라우팅, 통화/BT 끊김 안전 음소거, Android 14/15 동적 ForegroundService, DataStore 영속화, Compose UI 계약)
  - 디버그 APK 빌드 성공 및 `aapt2` 기반 권한/매니페스트 정책 감사(`0` 위반)
- **자동화 검증이 증명하지 않는 범위**
  - 실제 도로 환경에서의 다중 앱 오디오 공존(삼성 앱 소리 분리 재생 + 내비게이션/통화/미디어 스트림)
  - 휴대용 방수 BT 스피커의 실제 음향 대역폭·체감 음량·지연 시간 및 GPS/IMU 현장 주행 감도

실도로 주행 전 반드시 아래 **정차 상태 실기기 점검 체크리스트**를 통과해야 합니다.

## 빌드 및 검증 명령 (Windows PowerShell)

레포지토리 루트에서 순서대로 실행합니다. (`gradle.properties`에 `org.gradle.workers.max=2`가 고정되어 있으며, 모든 Gradle 실행은 `--no-daemon`을 사용합니다.)

```powershell
# 1. JDK 21 / Android SDK / adb / aapt2 환경 확인
. .\scripts\env.ps1 -CheckOnly

# 2. 순수 Kotlin DSP·속도 융합 코어 테스트
.\gradlew.bat --no-daemon -PcoreOnly=true :core:test --rerun-tasks

# 3. 35초 샘플 WAV 7종 렌더링 + 크기(3,360,044B)/RIFF 헤더 검증
.\scripts\export-sample-wavs.ps1

# 4. Android 앱 단위 테스트(Robolectric) 및 디버그 APK 빌드
.\gradlew.bat --no-daemon :app:testDebugUnitTest :app:assembleDebug --rerun-tasks

# 5. APK 감사 스크립트 자체 테스트 (주입된 금지 권한/매니페스트 위반 탐지 확인)
.\scripts\audit-apk.ps1 -SelfTest

# 6. 실제 디버그 APK 권한·매니페스트 감사
.\scripts\audit-apk.ps1
```

## 산출물 경로

| 구분 | 경로 | 비고 |
|---|---|---|
| 디버그 APK | `app/build/outputs/apk/debug/app-debug.apk` | 설치 가능한 시험판 (`minSdk 29`, `targetSdk 35`) |
| SF EV 터빈 WAV | `dist/sample-wavs/sf_ev_turbine.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 하이퍼 이온 드라이브 WAV | `dist/sample-wavs/sf_hyper_ion.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 사이버 펄스 WAV | `dist/sample-wavs/sf_cyber_pulse.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 오비탈 워프 WAV | `dist/sample-wavs/sf_orbital_warp.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 메카 서보 드라이브 WAV | `dist/sample-wavs/sf_mecha_servo.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 스텔스 글라이드 WAV | `dist/sample-wavs/sf_stealth_glide.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |
| 헤비 글라이더 WAV | `dist/sample-wavs/sf_heavy_glider.wav` | 35초, 48kHz, Mono, 16-bit PCM, `3,360,044` bytes |

`헤비 글라이더`는 `스텔스 글라이드`의 차분한 활공감에 29.5 Hz 기반의 세 겹 저음과 중저역 공진을 더합니다. 두 WAV의 7~10초 가속 구간과 17.5~20.5초 감속 구간에서 저음과 기류가 부풀어 오르는 차이를 비교할 수 있습니다.

## 주행음 피크 속도

설정 → **주행음 피크 속도**에 20~75 km/h 사이의 정수를 입력하고 **적용**을 누릅니다. 다시 실행해도 유지되며 **초기화**를 누르면 60 km/h로 돌아갑니다.

같은 속도에서 더 높은 소리를 원하면 피크 속도를 낮추세요. 이 지점에서 7개 프리셋의 음높이·음색을 조절하는 속도 곡선과 계기판 호가 95%에 도달합니다. 남은 5%는 80 km/h까지 완만하게 올라갑니다. 실제 GPS 속도, 차량 토크, 고속 음량 감쇠나 차량 자체의 경고음은 바뀌지 않습니다.

## 오프라인·권한 및 안전 계약 요약

- **완전 오프라인**: `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`, `ACCESS_BACKGROUND_LOCATION`, `READ_PHONE_STATE`, `SYSTEM_ALERT_WINDOW`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `CAMERA` 권한과 `AccessibilityService`를 일절 포함하지 않습니다.
- **허용 권한(12개)**: 필수 11개(`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, 선택형 온디바이스 BLE CSC 휠 스피드 센서용 `BLUETOOTH_SCAN`[`usesPermissionFlags="neverForLocation"`], `BLUETOOTH_CONNECT`, Android 10–11 레거시 `BLUETOOTH`/`BLUETOOTH_ADMIN`[`maxSdkVersion="30"`]) + AndroidX `com.evexhaust.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.
- **선택형 온디바이스 BLE CSC 센서 고지**: `android.hardware.bluetooth_le`는 `required="false"`로 선언되며, BLE 스캔은 포그라운드 12초 제한 + `neverForLocation`으로만 수행해 BLE에서 위치를 추출하지 않습니다. 사용자가 페어링한 센서 MAC 주소·표시 이름은 기기 내부 Android DataStore에만 로컬 저장되며 외부 서버로 일절 전송되지 않습니다.
- **매니페스트 잠금**: `android:allowBackup="false"`, `EvExhaustForegroundService`는 `android:exported="false"` 및 `android:foregroundServiceType="location|mediaPlayback"`(`0x0a`).
- **외부 스피커 안전 게이트**: `GPS 실주행` 모드에서는 실제 출력 경로가 외부 스피커로 확인되기 전까지 PCM 무음을 유지하며, 통화/BT 끊김/경로 불일치 이후에는 자동 재개되지 않고 **다시 켜기(경로 재확인)**로만 복구됩니다.

## 오디오 라우팅 및 정차 상태 실기기 점검

- **삼성 갤럭시 설정 가이드**: [`docs/samsung-separate-app-sound.md`](docs/samsung-separate-app-sound.md)
- **비갤럭시 Android 주의사항**: 삼성 One UI의 **앱 소리 분리 재생**이 없는 기기에서는 단일 기본 외부 출력(휴대용 BT 스피커 또는 USB-C/AUX 유선 스피커)으로만 동작합니다. OEM 지원 없이 이어폰(내비/통화)과 외부 BT 스피커(EV Exhaust)의 동시 분리를 기대하지 말고 정차 상태에서 실제 출력 장치를 확인하세요.

### 정차 상태 실기기 공존 점검 체크리스트 (폰 + 휴대용 BT 스피커 + 통화/내비/미디어)

1. **실내 시뮬레이터 7종 SF 프리셋 점검**: `실내 시뮬레이터` 모드에서 7개 SF/EV 프리셋(기본 `SF EV 터빈`), 속도 슬라이더(최대 80 km/h), 설정한 피크 속도 바로가기와 주간/야간(-5dB) 출력 확인.
2. **GPS 실주행 정차 무음 및 출발 반응 점검**: 외부 스피커 연결 전 무음 차단 확인, 연결 후 정차 무음 유지 및 저속 이동 출발 반응 확인.
3. **BT 스피커 전원 차단 안전 음소거 & 수동 재개 점검**: BT 스피커 전원을 껐을 때 폰 내장 스피커로 음이 새지 않고 즉시 음소거되며, 재연결 후 **다시 켜기(경로 재확인)** 버튼을 누르기 전까지 무음이 유지되는지 확인.
4. **전화 / VoIP 통화 음소거 & 통화 종료 후 무음 유지 점검**: 통화 착·발신 시 즉시 음소거되고, 통화 종료 후 일반 모드 복귀 시 자동 재개되지 않는지 확인.
5. **내비게이션 / 미디어 스트림 공존 점검**: 내비 음성 안내 및 미디어 재생과 함께 동작할 때 오디오 끊김·라우팅 빼앗김·잘못된 장치 출력이 없는지 정차 상태에서 확인.

상세 절차는 [`docs/samsung-separate-app-sound.md`](docs/samsung-separate-app-sound.md)를 참고하세요.

## Stage 2 확장 가이드: BLE CSC (`0x1816` / `0x2A5B`) `SpeedSource` 연동

`:core` 모듈에는 이미 Stage 2 휠 스피드 센서 연동을 위한 계약과 디코더가 구현되어 있어, **DSP(`ExhaustSynthEngine`)와 Compose UI를 수정하지 않고** 속도 소스만 교체할 수 있습니다.

- **이미 준비된 `:core` 구성 요소**
  - `com.avas.core.telemetry.SpeedSource` / `SpeedSourceKind.BLE_CSC`
  - `com.avas.core.telemetry.RawBleCscMeasurement` (`timestampNanos`, `cumulativeWheelRevolutions`, `lastWheelEventTime1024`)
  - `com.avas.core.fusion.BleCscDecoder`: `UINT32` 회전수 및 `UINT16` 1/1024초 타임스탬프 랩어라운드, 무회전 감쇠(`2.0s`), 연결 끊김 stale 감쇠(`2.5s`)를 처리하고 `SpeedSample`을 방출합니다.
- **`:app` Android BLE CSC 어댑터 및 매니페스트 정책**
  1. `AndroidBleCscAdapter`는 Cycling Speed and Cadence 서비스(`0x1816`)의 CSC Measurement 특성(`0x2A5B`)과 CCCD(`0x2902`)를 `BluetoothDevice.TRANSPORT_LE`로 구독하며, API 33+ 및 API 29–32 콜백과 12초 포그라운드 제한 스캔, 세대(`AtomicLong`) 기반 구세대 콜백 폐기를 지원합니다.
  2. 수신 바이트는 `BleCscDecoder.parseCscMeasurementPayload(bytes, clock.nowNanos())`로 파싱되어 `RawBleCscMeasurement`로 전달되며, `BleCscDecoder`가 `SpeedSample`을 방출합니다.
  3. `AndroidManifest.xml`에는 `BLUETOOTH_SCAN`(`usesPermissionFlags="neverForLocation"`), `BLUETOOTH_CONNECT`, `BLUETOOTH`/`BLUETOOTH_ADMIN`(`maxSdkVersion="30"`), `android.hardware.bluetooth_le`(`required="false"`)가 선언되어 있으며, `scripts/audit-apk.ps1`이 허용 목록(11/12)과 `neverForLocation`(`0x10000`)·금지 권한(`FOREGROUND_SERVICE_CONNECTED_DEVICE` 등)을 자동 감사합니다.
  4. 저장된 센서 MAC/이름은 로컬 Android DataStore에만 유지되며 네트워크 통신이나 BLE 기반 위치 추정은 수행하지 않습니다.
