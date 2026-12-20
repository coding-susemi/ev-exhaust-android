# EV Exhaust Cockpit Visual Concept Selection

STATUS: APPROVED
SELECTED_VARIANT: B
BASE_COMMIT: 3928d85
OWNER_REPLY_REF: voice (2026-12-20T22:05:01+09:00): "어 바로 그냥 시안 안 보고 고칠 수 있는 정도인 것 같으니까 수정해서 구현 시작하자"
OWNER_APPROVAL_RECEIPT: voice (2026-12-20T22:05:01+09:00): "어 바로 그냥 시안 안 보고 고칠 수 있는 정도인 것 같으니까 수정해서 구현 시작하자"
PLAN_SHA256: 4b498fa521013ae76609a2bd78c65b523263ea5399cdfc0961e9ad96a5d51334
REVISION_ROUND: r04_stitch_with_owner_amendments
PROVIDER: stitch-mcp
projectId: 2307852561602345331
CANDIDATE: B-green-gauge (B 풀블리드 터빈 + A 일렉트릭 그린 + 사이버펑크 업그레이드)
APPROVED_BASE_PNGS:
- C:/Users/USER/orca/projects/ev-exhaust-android/mockups/r04_stitch/B-green-gauge-night.png (screenId 913c25a9cc55455cb20dffa9e27f8fc4)
- C:/Users/USER/orca/projects/ev-exhaust-android/mockups/r04_stitch/B-green-gauge-day.png (screenId b0fe179af759476583853877b12b8f03)
- C:/Users/USER/orca/projects/ev-exhaust-android/mockups/r04_stitch/comparison-r04-green-gauge.png

## 소유자 최종 확정 수정·기능 추가 사항 (구현 시 반드시 반영)
1. **게이지 원형 트랙·채움 동심원 100% 정렬 + 사이버펑크 무드 강화**:
   - r04 Stitch HTML의 `large-arc-flag=1` 중심 이탈/잔존 시안 눈금 결함 제거 — 실제 Compose `Canvas`(`drawArc`)에서 트랙과 채움 호를 동일 `(center, radius)`로 0px 오차 정렬.
   - 45도 컷 전술 프레임, 미세 HUD 그리드/레티클, 이중 터빈 발광, 사이버 옐로우 60 km/h 피크 마커 등 사이버펑크 콕핏 분위기 강화(주간 고대비 유지).
2. **사용자 선택형 계기판 강조 컬러 자유 선택 기능**:
   - 초록(기본 `#BAFF30` 야간 / `#006239` 주간), 파랑(`#00E5FF` / `#006278`), 주황(`#FF9222` / `#A65200`), 빨강(`#FF4D6D` / `#B3002D`), 사용자 커스텀 컬러까지 선택·영속화.
   - `주행 정지` 버튼 및 `60 km/h 피크` 마커는 강조 컬러 선택과 시각적으로 구분 유지.
3. **정차 중(0 km/h) 적정 아이들 엔진음 유지 옵션 추가**:
   - 2026-12-20T21:33:14+09:00 소유자 음성 지시: "속도 아예 안 낼 때도, 멈춰 있을 때도 적당하게 그 엔진음이 나는 쪽으로 기능 추가해달라고 하자".
   - 기존 `AvasControlCurves.computeSpeedGain(<=2f -> 0)`에 대해 설정 토글(`정차 아이들 엔진음`, ON 시 적당한 공회전 하한 게인·부드러운 아이들 RPM/배기음 유지, OFF 시 기존 무음) 추가. 안전 음소거(통화/BT 끊김/폰 스피커 차단) 가드는 기존대로 최우선 유지.
