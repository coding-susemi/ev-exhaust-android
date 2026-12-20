# Cockpit API 35 — final capture after three remediation rounds

VERDICT: PASS

Status: independent dual-oracle Pass A and Pass B both returned PASS (0 blockers). Reports: C:/Users/USER/orca/projects/ev-exhaust-android/.omo/evidence/ev-exhaust-uxui-redesign/visual-qa-pass-a.md (sha256 863c2aab5fb6dd61668b87a9f30984427149ec6735dbf36df98501873705f9a7) and C:/Users/USER/orca/projects/ev-exhaust-android/.omo/evidence/ev-exhaust-uxui-redesign/visual-qa-pass-b.md (sha256 9eb3b0bba0a20fc89f2fb8d756f1d94ce4f9438674b84e9359099243c4c74288). Manifest verdict updated to PASS (manifest sha256 3342626bf3fa1751cdb587123184cc9442425a5929b50e9ea0afa30e79a3258b); remediation rounds reconciled (3 rounds, [1,2,3], capture round 4 final). Direct observation notes below are retained as executor context; the independent verdicts govern.

Build 7be9835b24f281339578e7774f8782361bf908a1 with seven fingerprinted worktree files; installed APK SHA-256 43d9eccb8eb9242b2134286e3b2ac4ff980ac68e4c3857acdc380dfec7af99fb. API 35 vlc_api35_x86_64, cold read-only boot, install -r without grants, real Compose controls, simulator phone preview. All 20 PNGs replaced and inspected. Layout: dashboard_scroll_container above pinned rider_action_dock. See manifest.json for settings, steps and SHA-256 per frame.

## Remediation and direct observations

1. C4/C5: 03/03b and 08c have stacked, single-line GPS and simulator actions at 130%. 07/07b keep 드라이브 and 글라이드 intact; the routing chip keeps 재생 권장) together. 07 and 07b cover all four rows at 1.3x (1472 px). 07c shows all seven names at 1.0x in one frame. Complete 1.0x grid is 986 px vs 892 px visible; seventh description is below the fold.
2. C5: 03b is the lower stacked-banner view. Its notification ends with 주행음을 멈출 수 있습니다. No isolated 다. or mid-word speaker split seen in 03/03b, 04, 08, 08b or 08c. The three guide steps are visible in 08; supplementary text continues below the scroll boundary.
3. C5/H11: 12, 13 and 13b now wrap the accent helper after 피크 and keep 표시의 색은 바뀌지 않습니다. together. The idle description keeps 공회전 엔진음을 유지합니다 together. The selected idle switch remains visible. 12b shows the orange gauge, not the helper. 13/13b demonstrate the green fallback for 8A36BD and purple for #8A36BD. The header mode badge is readable in 01/02/09.

A4/D1/E1/E3: opposite Day/Night bar polarity in 01/02, distinct teal Resume and red Stop in 04, 60.0/80.0 in 05/06, full large cockpit in 09, single-row 56 dp controls in 10. Blue and orange do not recolor Stop. The orange Day peak tick is similar in hue but remains distinguishable by its protruding mark and label. No remaining targeted wrapping issue observed.

AudioFlinger active track 57, PID 4303, session 97: 0 underruns at 5s and 60s, delta 0, no AudioTrack errors. No physical audio, full accessibility, keyboard, motion or interruption claim.


## Independent Dual-Oracle Attestation

- **Pass A (design / Korean typography / legibility)** — VERDICT: PASS, blockers: none. Reviewed all 20 PNGs directly with manifest, tokens, selection. Non-blocking warnings: invalid custom hex silently falls back to green (no format hint once typing replaces placeholder); screenshots do not show a custom-colored gauge, a selected red accent, 음소거 해제, speed above 80, or a fresh-install idle OFF frame.
- **Pass B (evidence / state / log audit)** — VERDICT: PASS, blockers: none. Recomputed 20/20 PNG magic/IHDR/bytes/SHA-256 vs manifest (exact match); APK 37,236,925 bytes SHA-256 43d9eccb8eb9242b2134286e3b2ac4ff980ac68e4c3857acdc380dfec7af99fb; baseline delta +763,542 bytes; 38 core + 85 app tests; audits PASS; 0→0 underruns; teardown verified. Warnings: 03/03b show Start after denied permission (04 proves unobstructed Stop), external-device chips and custom gauge not directly pictured; remediationRounds reconciliation applied in manifest (three rounds [1,2,3], capture round 4 final).
- Report paths: C:/Users/USER/orca/projects/ev-exhaust-android/.omo/evidence/ev-exhaust-uxui-redesign/visual-qa-pass-a.md ; C:/Users/USER/orca/projects/ev-exhaust-android/.omo/evidence/ev-exhaust-uxui-redesign/visual-qa-pass-b.md
- Synthesized manifest sha256: 3342626bf3fa1751cdb587123184cc9442425a5929b50e9ea0afa30e79a3258b

VERDICT: PASS
