# EV Exhaust Cockpit Design Tokens

This document is the frozen design and token contract for the EV Exhaust Android cockpit redesign. Implementers in Wave 2 and beyond must pull color, typography, geometry, layout, and setting values directly from these tables instead of inventing ad-hoc constants.

## 1. Provenance and Owner Amendments

| Field | Value |
|---|---|
| Plan file | `.omo/plans/ev-exhaust-uxui-redesign.md` |
| Plan SHA-256 | `4b498fa521013ae76609a2bd78c65b523263ea5399cdfc0961e9ad96a5d51334` |
| Base commit | `3928d85` (branch `main`) |
| Selected variant | `r04_stitch` `B-green-gauge` (`SELECTED_VARIANT: B`) |
| Stitch projectId | `2307852561602345331` |
| Night reference PNG | `mockups/r04_stitch/B-green-gauge-night.png` (`screenId: 913c25a9cc55455cb20dffa9e27f8fc4`, SHA-256 `617541d58726d1710adacd0fdeb23c603dffb61d829015b810262633efe36f5d`) |
| Day reference PNG | `mockups/r04_stitch/B-green-gauge-day.png` (`screenId: b0fe179af759476583853877b12b8f03`, SHA-256 `b7b9bbe556903f3ee50de6706161caac3fc7890bac8c9f61e5546aa02559282b`) |
| Owner approval receipt | `voice (2026-12-20T22:05:01+09:00): "어 바로 그냥 시안 안 보고 고칠 수 있는 정도인 것 같으니까 수정해서 구현 시작하자"` |

### Owner-Confirmed Amendments (2026-12-20)

1. **Concentric Canvas gauge**: Replace the Stitch SVG `large-arc-flag=1` artifact with Compose `Canvas` (`drawArc` inside `drawWithCache`) so the track, active arc, 60 km/h peak marker, and 80 km/h cap share one `(center, radius)` with 0 px concentric error.
2. **Stronger cyberpunk cockpit mood**: Add 45-degree cut tactical frames, a subtle HUD grid and reticle overlay, dual turbine glow rings, and a cyber-yellow 60 km/h peak marker while keeping `DAY_HIGH_CONTRAST` body contrast at or above 4.5:1 and dock targets at or above 56 dp.
3. **Free accent color selection**: Let drivers choose and persist Neon Green (default), Cyber Blue, Amber Orange, Crimson Red, or a validated Custom hex color without altering the Stop fill or the 60 km/h cyber-yellow peak marker.
4. **0 km/h idle engine sound toggle**: Add `정차 아이들 엔진음` (`IDLE_ENGINE_SOUND_SWITCH`, default OFF) so stationary drivers can optionally keep a low idle rumble while keeping all safety mute guards absolute.

## 2. Color Palettes and WCAG 2.1 Contrast Verification

Both themes expose standard Material 3 `ColorScheme` roles plus `CockpitExtendedColors` provided via `LocalCockpitExtendedColors`.

### 2.1 NIGHT_OLED Palette

Anchored to `B-green-gauge-night.html` with true OLED `#000000` background, layered dark slate surfaces (`#0E141A`, `#161C24`, `#1C242C`), default electric green `#BAFF30`, cyber-yellow `#FEB300`, and non-red emerald Resume (`#00B884`).

#### Material 3 Roles (`CockpitNightOledColorScheme`)

| Role | Hex | Usage |
|---|---|---|
| `primary` | `#BAFF30` | Active accent default (resolved from selected `CockpitAccentPreset`) |
| `onPrimary` | `#0A1A00` | Text/icon on `primary` |
| `primaryContainer` | `#1A3800` | Tonal accent container |
| `onPrimaryContainer` | `#D6FF80` | Text/icon on `primaryContainer` |
| `secondary` | `#00F392` | Positive telemetry / throttle state |
| `onSecondary` | `#002112` | Text/icon on `secondary` |
| `secondaryContainer` | `#003B23` | Verified external route container |
| `onSecondaryContainer` | `#7BFFBE` | Text/icon on `secondaryContainer` |
| `tertiary` | `#FEB300` | Cyber-yellow peak / warning highlight |
| `onTertiary` | `#261800` | Text/icon on `tertiary` |
| `tertiaryContainer` | `#3D2900` | Probing / caution badge container |
| `onTertiaryContainer` | `#FFDE99` | Text/icon on `tertiaryContainer` |
| `background` | `#000000` | True OLED root canvas |
| `onBackground` | `#FFFFFF` | Primary text on `background` |
| `surface` | `#0E141A` | Pinned dock and base sheet surface |
| `onSurface` | `#FFFFFF` | Primary text on `surface` |
| `surfaceVariant` | `#161C24` | Secondary card surface |
| `onSurfaceVariant` | `#9BA8AB` | Secondary labels and telemetry units |
| `surfaceContainerHigh` | `#161C24` | Preset cards and hero telemetry panel |
| `surfaceContainerHighest` | `#1C242C` | Elevated interactive chips and sliders |
| `outline` | `#5C6C75` | Default tactical card border and dividers |
| `outlineVariant` | `#2A343E` | Subtle internal hairlines |
| `error` | `#FF6B6B` | Safety alert / blocked route text and icon |
| `onError` | `#2B0002` | Text/icon on `error` |
| `errorContainer` | `#5C0B10` | Safety muted banner container |
| `onErrorContainer` | `#FFDAD6` | Text/icon on `errorContainer` |

#### `CockpitExtendedColors` (`NIGHT_OLED`)

| Field | Hex | Usage |
|---|---|---|
| `gaugeTrack` | `#222C36` | Inactive gauge arc track |
| `gaugePeak60` | `#FEB300` | Immutable cyber-yellow 60 km/h peak marker |
| `gaugeThrottle` | `#00F392` | Positive acceleration / throttle indicator |
| `gaugeDecel` | `#38BDF8` | Overrun / deceleration indicator |
| `resumeContainer` | `#00B884` | Non-red emerald Resume button fill (`resumeContainer != error`) |
| `resumeContent` | `#001F16` | Label/icon on `resumeContainer` |
| `hudGrid` | `#1E2933` | Decorative micro HUD grid (rendered at 0.18 alpha) |
| `hudReticle` | `#485966` | Decorative corner reticle ticks (rendered at 0.45 alpha) |
| `cutCornerStroke` | `#5C6C75` | 45-degree chamfer frame border |
| `accent` | `#BAFF30` | Dynamic user accent (defaults to `NEON_GREEN`) |
| `onAccent` | `#0A1A00` | Foreground on dynamic `accent` |
| `accentContainer` | `#1A3800` | Tonal container for dynamic `accent` |
| `stopContainer` | `#D9262B` | Immutable safety red solid fill for `주행 정지` |
| `onStop` | `#FFFFFF` | Foreground on `stopContainer` |

### 2.2 DAY_HIGH_CONTRAST Palette

Anchored to `B-green-gauge-day.html` for direct sunlight readability: crisp white `#FFFFFF` canvas, cool slate `#EDF2F6` cards, `#101921` ink, deep emerald `#006239` default accent, `#995500` cyber-amber peak marker, and `#005C4B` deep teal Resume.

#### Material 3 Roles (`CockpitDayHighContrastColorScheme`)

| Role | Hex | Usage |
|---|---|---|
| `primary` | `#006239` | Active accent default (resolved from selected `CockpitAccentPreset`) |
| `onPrimary` | `#FFFFFF` | Text/icon on `primary` |
| `primaryContainer` | `#C8F2DC` | Tonal accent container |
| `onPrimaryContainer` | `#002111` | Text/icon on `primaryContainer` |
| `secondary` | `#006278` | Verified external route / secondary highlight |
| `onSecondary` | `#FFFFFF` | Text/icon on `secondary` |
| `secondaryContainer` | `#CBEBF5` | Verified route container |
| `onSecondaryContainer` | `#001F28` | Text/icon on `secondaryContainer` |
| `tertiary` | `#995500` | Cyber-amber peak / warning highlight |
| `onTertiary` | `#FFFFFF` | Text/icon on `tertiary` |
| `tertiaryContainer` | `#FFE0B8` | Probing / caution badge container |
| `onTertiaryContainer` | `#2E1700` | Text/icon on `tertiaryContainer` |
| `background` | `#FFFFFF` | High-contrast daylight root canvas |
| `onBackground` | `#101921` | Primary ink on `background` |
| `surface` | `#F6F9FC` | Pinned dock and base sheet surface |
| `onSurface` | `#101921` | Primary ink on `surface` |
| `surfaceVariant` | `#EDF2F6` | Secondary card surface |
| `onSurfaceVariant` | `#304254` | Secondary labels and telemetry units |
| `surfaceContainerHigh` | `#EDF2F6` | Preset cards and hero telemetry panel |
| `surfaceContainerHighest` | `#E1E9F0` | Elevated interactive chips and sliders |
| `outline` | `#56687A` | Default tactical card border and dividers |
| `outlineVariant` | `#97AABB` | Subtle internal hairlines |
| `error` | `#BA1A1A` | Safety alert / blocked route text and icon |
| `onError` | `#FFFFFF` | Text/icon on `error` |
| `errorContainer` | `#FFDAD6` | Safety muted banner container |
| `onErrorContainer` | `#410002` | Text/icon on `errorContainer` |

#### `CockpitExtendedColors` (`DAY_HIGH_CONTRAST`)

| Field | Hex | Usage |
|---|---|---|
| `gaugeTrack` | `#CBD6E2` | Inactive gauge arc track |
| `gaugePeak60` | `#995500` | Immutable cyber-amber 60 km/h peak marker |
| `gaugeThrottle` | `#007343` | Positive acceleration / throttle indicator |
| `gaugeDecel` | `#005A8D` | Overrun / deceleration indicator |
| `resumeContainer` | `#005C4B` | Non-red deep teal Resume button fill (`resumeContainer != error`) |
| `resumeContent` | `#FFFFFF` | Label/icon on `resumeContainer` |
| `hudGrid` | `#DCE5EE` | Decorative micro HUD grid (rendered at 0.28 alpha) |
| `hudReticle` | `#6E8296` | Decorative corner reticle ticks (rendered at 0.40 alpha) |
| `cutCornerStroke` | `#56687A` | 45-degree chamfer frame border |
| `accent` | `#006239` | Dynamic user accent (defaults to `NEON_GREEN`) |
| `onAccent` | `#FFFFFF` | Foreground on dynamic `accent` |
| `accentContainer` | `#C8F2DC` | Tonal container for dynamic `accent` |
| `stopContainer` | `#C61A1F` | Immutable safety red solid fill for `주행 정지` |
| `onStop` | `#FFFFFF` | Foreground on `stopContainer` |

### 2.3 Computed WCAG 2.1 Contrast Ratios

All ratios below were computed with the W3C relative luminance formula via Node (`evidence/ev-exhaust-uxui-redesign/task-2.txt`). Body text pairs meet or exceed `4.5:1`; large text and non-text UI elements meet or exceed `3.0:1`.

| Pair | Threshold | NIGHT_OLED Ratio | DAY_HIGH_CONTRAST Ratio |
|---|---:|---:|---:|
| `onBackground` / `background` | >= 4.5:1 | 21.00:1 | 17.75:1 |
| `onSurface` / `surface` | >= 4.5:1 | 18.52:1 | 16.80:1 |
| `onSurface` / `surfaceContainerHigh` | >= 4.5:1 | 17.13:1 | 15.75:1 |
| `onSurface` / `surfaceContainerHighest` | >= 4.5:1 | 15.69:1 | 14.47:1 |
| `onSurfaceVariant` / `background` | >= 4.5:1 | 8.58:1 | 10.33:1 |
| `onSurfaceVariant` / `surface` | >= 4.5:1 | 7.57:1 | 9.78:1 |
| `onSurfaceVariant` / `surfaceContainerHigh` | >= 4.5:1 | 7.00:1 | 9.17:1 |
| `onPrimary` / `primary` | >= 4.5:1 | 15.02:1 | 7.48:1 |
| `onPrimaryContainer` / `primaryContainer` | >= 4.5:1 | 11.48:1 | 14.03:1 |
| `onSecondary` / `secondary` | >= 4.5:1 | 11.61:1 | 6.96:1 |
| `onSecondaryContainer` / `secondaryContainer` | >= 4.5:1 | 10.24:1 | 13.65:1 |
| `onTertiary` / `tertiary` | >= 4.5:1 | 9.61:1 | 5.75:1 |
| `onTertiaryContainer` / `tertiaryContainer` | >= 4.5:1 | 10.66:1 | 13.41:1 |
| `onError` / `error` | >= 4.5:1 | 6.86:1 | 6.46:1 |
| `onErrorContainer` / `errorContainer` | >= 4.5:1 | 10.76:1 | 13.26:1 |
| `resumeContent` / `resumeContainer` | >= 4.5:1 | 6.78:1 | 7.98:1 |
| `onStop` / `stopContainer` | >= 4.5:1 | 4.93:1 | 5.88:1 |
| `primary` / `background` (UI/large) | >= 3.0:1 | 17.43:1 | 7.48:1 |
| `primary` / `surfaceContainerHigh` (UI/large) | >= 3.0:1 | 14.22:1 | 6.64:1 |
| `gaugePeak60` / `background` (UI/large) | >= 3.0:1 | 11.66:1 | 5.75:1 |
| `gaugePeak60` / `surfaceContainerHigh` (UI/large) | >= 3.0:1 | 9.51:1 | 5.10:1 |
| `gaugeThrottle` / `background` (UI/large) | >= 3.0:1 | 14.24:1 | 5.94:1 |
| `gaugeDecel` / `background` (UI/large) | >= 3.0:1 | 9.80:1 | 7.38:1 |
| `outline` / `background` (UI) | >= 3.0:1 | 3.86:1 | 5.74:1 |
| `outline` / `surfaceContainerHigh` (UI) | >= 3.0:1 | 3.15:1 | 5.10:1 |
| `cutCornerStroke` / `surface` (UI) | >= 3.0:1 | 3.40:1 | 5.43:1 |
| `stopContainer` / `background` (UI) | >= 3.0:1 | 4.26:1 | 5.88:1 |
| `stopContainer` / `surface` (UI) | >= 3.0:1 | 3.76:1 | 5.56:1 |
| `resumeContainer` / `background` (UI) | >= 3.0:1 | 8.19:1 | 7.98:1 |
| `resumeContainer` / `surface` (UI) | >= 3.0:1 | 7.22:1 | 7.55:1 |

### 2.4 Non-Red Resume Safety Rule

- `resumeContainer != error` and `resumeContainer != stopContainer` MUST hold on both themes.
- Resume is the non-red alert-banner `SAFETY_RESUME_BUTTON` (`다시 켜기(경로 재확인)`) using `resumeContainer`/`resumeContent`; it lives in the alert banners, never in the pinned dock (the dock holds only Stop/Start, Mute, and Chime). Resume uses the emerald/teal family (`#00B884` on `NIGHT_OLED`, `#005C4B` on `DAY_HIGH_CONTRAST`), never red or coral, so a driver can separate the emerald/teal alert-banner Resume action from the safety-red `주행 정지` dock control by both hue and position.

## 3. User-Selectable Accent Presets (`CockpitAccentPreset`)

Drivers select an accent color in Settings or the cockpit theme strip. Persistence uses DataStore keys `cockpit_accent_preset` (enum name, default `NEON_GREEN`) and `cockpit_accent_custom_hex` (nullable `#RRGGBB` string).

| Enum | Label (KO) | NIGHT_OLED (`accent` / `onAccent` / `accentContainer`) | NIGHT Ratios (bg / surfHigh / onAccent) | DAY_HIGH_CONTRAST (`accent` / `onAccent` / `accentContainer`) | DAY Ratios (bg / surfHigh / onAccent) |
|---|---|---|---|---|---|
| `NEON_GREEN` (default) | 일렉트릭 그린 | `#BAFF30` / `#0A1A00` / `#1A3800` | 17.43 / 14.22 / 15.02 | `#006239` / `#FFFFFF` / `#C8F2DC` | 7.48 / 6.64 / 7.48 |
| `CYBER_BLUE` | 사이버 블루 | `#00E5FF` / `#002026` / `#003640` | 13.65 / 11.14 / 11.06 | `#006278` / `#FFFFFF` / `#CBEBF5` | 6.96 / 6.17 / 6.96 |
| `AMBER_ORANGE` | 앰버 오렌지 | `#FF9222` / `#261200` / `#3E2000` | 9.39 / 7.66 / 8.03 | `#A65200` / `#FFFFFF` / `#FFE1C2` | 5.49 / 4.87 / 5.49 |
| `CRIMSON_RED` | 크림슨 레드 | `#FF4D6D` / `#290009` / `#470011` | 6.53 / 5.33 / 5.95 | `#B3002D` / `#FFFFFF` / `#FFD9DF` | 7.11 / 6.31 / 7.11 |
| `CUSTOM` | 커스텀 컬러 | User `#RRGGBB` after contrast guard | >= 3.0 / >= 3.0 / >= 4.5 | User `#RRGGBB` after contrast guard | >= 3.0 / >= 3.0 / >= 4.5 |

### 3.1 `CUSTOM` Hex Validation and Contrast Guard

1. **Syntax check**: Trim whitespace and validate against `^#[0-9A-Fa-f]{6}$`. If invalid or blank, fall back immediately to `NEON_GREEN` for the active theme.
2. **Contrast check**: Compute WCAG 2.1 contrast of the candidate color against BOTH `background` and `surfaceContainerHigh` of the active theme.
3. **Deterministic normalization**: If either ratio is below `3.0:1`, convert the candidate RGB to HSL and step lightness `L` by `+0.02` on `NIGHT_OLED` (or `-0.02` on `DAY_HIGH_CONTRAST`), clamped to `[0.05, 0.95]`, for up to 30 iterations until both ratios reach `>= 3.0:1`. If the color still fails after 30 iterations, fall back to `NEON_GREEN`.
4. **Derived tokens**:
   - `onAccent`: Pick `#000000` or `#FFFFFF`, whichever gives the higher contrast ratio against the resolved `accent` (guaranteed `>= 4.5:1`).
   - `accentContainer`: Mix resolved `accent` at 18% alpha over `surfaceContainerHigh` on `NIGHT_OLED`, or 16% alpha over `background` on `DAY_HIGH_CONTRAST`.

### 3.2 Accent Scope and Immutability Rules

- **Where accent applies**: Gauge active fill arc, dual turbine glow halos, active/focused control highlights, selected preset card border (`2.dp`), and active slider thumb/track.
- **Where accent NEVER applies**:
  - `stopContainer` (`주행 정지`): Always solid safety red (`#D9262B` night / `#C61A1F` day) with `#FFFFFF` label and stop glyph, pinned at the bottom dock. Even when `CRIMSON_RED` is selected, Stop stays distinct through its solid full-width dock fill, stop icon, and `주행 정지` text, whereas `CRIMSON_RED` only strokes the gauge arc and thin 2 dp selection borders.
  - `gaugePeak60` (`60 km/h 피크` marker): Always cyber-yellow (`#FEB300` night / `#995500` day). Even when `AMBER_ORANGE` is selected, the 60 km/h peak marker stays distinct through its protruding radial tick (`+6.dp` outer / `-4.dp` inner), dedicated `3.dp` tick width, and `60 피크` badge.
  - `resumeContainer` (`SAFETY_RESUME_BUTTON`, labeled `다시 켜기(경로 재확인)` in alert banners): Always non-red emerald/teal (`#00B884` night / `#005C4B` day) with `resumeContent` foreground.

## 4. Cyberpunk Cockpit Tokens

These tokens deliver the owner-requested cyberpunk upgrade without breaking daylight legibility or inflating layout density.

### 4.1 45-Degree Cut Tactical Frame

- **Hero telemetry and preset cards**: `CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp, topStart = 2.dp, bottomEnd = 2.dp)`.
- **Secondary controls and chips**: `CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp, topStart = 2.dp, bottomEnd = 2.dp)`.
- **Stroke widths**: `1.dp` (`cutCornerStroke`) in idle state; `2.dp` (`accent`) when selected or focused.
- **No colored side stripes**: Never add a 4 dp left/right colored accent bar on any card; use the 2 dp full-perimeter cut border plus subtle tonal fill (`accentContainer` at 14% alpha) to mark selection.

### 4.2 Micro HUD Grid and Reticle Overlay

- **Grid**: `16.dp` cell pitch, `1.dp` hairline grid or `1.5.dp` dot intersections drawn inside the hero gauge background layer (`Modifier.drawBehind`).
  - `NIGHT_OLED`: `hudGrid` (`#1E2933`) at `0.18f` alpha.
  - `DAY_HIGH_CONTRAST`: `hudGrid` (`#DCE5EE`) at `0.28f` alpha.
- **Corner reticles**: Four `8.dp` L-shaped corner brackets inset `8.dp` from the hero card edges, `1.dp` stroke.
  - `NIGHT_OLED`: `hudReticle` (`#485966`) at `0.45f` alpha.
  - `DAY_HIGH_CONTRAST`: `hudReticle` (`#6E8296`) at `0.40f` alpha.
- **Legibility rule**: Grid and reticle layers are strictly decorative behind telemetry content. They must never cover text glyphs or reduce text contrast below 4.5:1.

### 4.3 Dual Turbine Glow

- Rendered around the active gauge arc using the resolved `accent` color:
  - **Outer halo**: stroke width `gaugeStrokeWidth + 10.dp` (`24.dp`), alpha `0.16f` (`NIGHT_OLED`) / `0.08f` (`DAY_HIGH_CONTRAST`).
  - **Inner halo**: stroke width `gaugeStrokeWidth + 4.dp` (`18.dp`), alpha `0.32f` (`NIGHT_OLED`) / `0.16f` (`DAY_HIGH_CONTRAST`).
- Drawn on the exact same `(center, radius)` and `sweepAngle` as the primary active arc. No blur shader that stalls 50 Hz draws; use layered translucent `drawArc` strokes.

### 4.4 Cyber-Yellow 60 km/h Peak Marker

- Color: `gaugePeak60` (`#FEB300` night / `#995500` day), immutable across accent presets.
- Geometry: Radial line at angle `145f + 250f * 0.95f = 382.5f` degrees (equivalently `22.5f` degrees), extending from `radius - 11.dp` to `radius + 13.dp` (`4.dp` inside and `6.dp` outside the `14.dp` track), stroke width `3.dp`.
- Label: `60 피크` placed beside the outer tick in `gaugePeak60` using cockpit micro-label typography.

### 4.5 Cockpit Status Micro-Labels

- Typography: `11.sp`, `FontWeight.SemiBold`, `lineHeight = 14.sp`, `letterSpacing = 0.08.em`, uppercase for ASCII tokens, `fontFeatureSettings = "tnum"` whenever digits appear.
- Approved micro-labels: `LIVE SYNTH`, `MOTOR`, `GEAR`, `60 피크`, `80 상한`.

## 5. Concentric Gauge Geometry and 60 km/h Feel Curve

### 5.1 Concentricity Contract (0 px Error)

- Inside `Modifier.drawWithCache`, compute `diameter = min(size.width, size.height) - outerPaddingPx`, `radius = diameter / 2f`, `center = Offset(size.width / 2f, size.height * 0.56f)`, and `arcTopLeft = Offset(center.x - radius, center.y - radius)`, `arcSize = Size(diameter, diameter)`.
- Pass the exact same `topLeft = arcTopLeft` and `size = arcSize` to:
  1. `gaugeTrack` background arc (`startAngle = 145f`, `sweepAngle = 250f`, stroke `14.dp`)
  2. Dual turbine glow arcs (`startAngle = 145f`, `sweepAngle = 250f * progress`)
  3. Primary `accent` active fill arc (`startAngle = 145f`, `sweepAngle = 250f * progress`, stroke `14.dp`)
  4. `60 km/h` cyber-yellow peak tick (`angle = 145f + 250f * 0.95f`) and `80 km/h` cap tick (`angle = 145f + 250f = 395f`)
- Because every element derives from one `(center, radius)` pair, concentric error is strictly `0 px`.

### 5.2 Speed-to-Progress Feel Curve (`CockpitGaugeMath`)

For input `speedKmh: Float` on a `0..80 km/h` display scale:

```kotlin
fun speedToProgress(speedKmh: Float): Float {
    if (!speedKmh.isFinite() || speedKmh <= 0f) return 0f
    if (speedKmh >= 80f) return 1f
    return if (speedKmh <= 60f) {
        val u = speedKmh / 60f
        0.95f * (1f - (1f - u).pow(1.45f))
    } else {
        val u = (speedKmh - 60f) / 20f
        0.95f + 0.05f * (1f - (1f - u).pow(1.5f))
    }
}
```

Key checkpoints:
- `speedKmh <= 0f` or `NaN` / `-Infinity`: `0.0f`
- `speedKmh = 30f`: `0.95f * (1f - 0.5f^1.45f) = 0.6023f` (strong visual sweep in urban speeds)
- `speedKmh = 60f`: `0.95f` exact (aligns with `gaugePeak60` marker)
- `speedKmh >= 80f`: `1.0f` exact (clamped at `80 상한` cap tick)

### 5.3 Height and 50 Hz Draw-Phase Contract

- Gauge height: `140.dp` minimum (compact landscape) to `210.dp` maximum (portrait hero).
- 50 Hz telemetry updates (`speedKmh`, `rpm`, `gear`, `throttle`) MUST be read inside `onDrawBehind` (or the `Canvas` draw lambda) via a state lambda `() -> CockpitTelemetryState`. Never hoist 50 Hz telemetry fields into the outer screen composable body where they would trigger 50 Hz recomposition of the preset grid or dock.

## 6. Typography, Spacing, Strokes, Touch Targets, and Shapes

### 6.1 Typography (`withTabularNumerals()`)

All numeric telemetry styles apply `fontFeatureSettings = "tnum"` so speed, RPM, and gear digits never jitter horizontally at 50 Hz.

| Role | Size | Line Height | Weight | Tracking | `tnum` | Usage |
|---|---:|---:|---|---|---|
| Speed readout (`displayLarge`) | `56.sp` (compact) / `64.sp` (portrait) | `60.sp` / `68.sp` | Bold (700) | `-0.02.em` | Yes | Primary km/h value inside gauge |
| RPM readout (`headlineMedium`) | `22.sp` | `28.sp` | SemiBold (600) | `0.em` | Yes | Virtual RPM numeric readout |
| Gear indicator (`titleLarge`) | `20.sp` | `26.sp` | Bold (700) | `0.02.em` | Yes | Gear badge (`N`, `1`..`6`, `R`) |
| Section header (`titleMedium`) | `16.sp` | `22.sp` | SemiBold (600) | `0.em` | No | Preset grid, Simulator, Guide headers |
| Control label (`labelLarge`) | `15.sp` | `20.sp` | SemiBold (600) | `0.01.em` | No | Dock buttons, preset titles |
| Body copy (`bodyMedium`) | `14.sp` | `20.sp` | Normal (400) | `0.em` | No | Status copy, Samsung guide steps |
| Secondary copy (`bodySmall`) | `13.sp` | `18.sp` | Normal (400) | `0.em` | Yes | Preset subtitles, route details |
| Cockpit micro-label (`labelSmall`) | `11.sp` | `14.sp` | SemiBold (600) | `0.08.em` | Yes | `LIVE SYNTH`, `MOTOR`, `GEAR`, `60 피크`, `80 상한` |

### 6.2 Spacing, Strokes, Touch Targets, and Shapes

| Category | Token | Value |
|---|---|---|
| Spacing | `CockpitSpacing.xs` | `4.dp` |
| Spacing | `CockpitSpacing.sm` | `8.dp` |
| Spacing | `CockpitSpacing.md` | `12.dp` |
| Spacing | `CockpitSpacing.lg` | `16.dp` |
| Spacing | `CockpitSpacing.xl` | `24.dp` |
| Stroke | Hairline / card outline | `1.dp` |
| Stroke | Selected card / focus border | `2.dp` |
| Stroke | 60 km/h peak tick | `3.dp` |
| Stroke | Gauge track and active arc | `14.dp` |
| Touch target | Primary thumb targets (Stop/Start, Mute, Chime, preset cards) | `>= 56.dp` |
| Touch target | Secondary controls (theme toggle, simulator header, switches) | `>= 48.dp` |
| Touch target | Minimum gap between adjacent interactive controls | `>= 8.dp` |
| Shape | Tactical cut card (`CockpitShapes.cutCard`) | `CutCornerShape(topEnd = 10.dp, bottomStart = 10.dp, topStart = 2.dp, bottomEnd = 2.dp)` |
| Shape | Control (`CockpitShapes.control`) | `CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp, topStart = 2.dp, bottomEnd = 2.dp)` |
| Shape | Pill (`CockpitShapes.pill`) | `RoundedCornerShape(999.dp)` |

## 7. Layout Contracts

### 7.1 Stable 2-Column 7-Preset Grid

- Render the 7 `ExhaustPreset` items in fixed enum order using `presets.chunked(2)`:
  1. `SF_EV_TURBINE` ("SF EV Turbine") + `SF_HYPER_ION` ("Hyper Ion Drive")
  2. `SF_CYBER_PULSE` ("Cyber Pulse") + `SF_ORBITAL_WARP` ("Orbital Warp")
  3. `SF_MECHA_SERVO` ("Mecha Servo Drive") + `SF_STEALTH_GLIDE` ("Stealth Glide")
  4. `SF_HEAVY_GLIDER` ("Heavy Glider", spans full width alone in row 4)
- Each row uses `Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp))` and cards use `Modifier.weight(1f).fillMaxHeight().defaultMinSize(minHeight = 56.dp)` so paired cards stay equal height.
- Vertical row spacing is `8.dp`.
- Never reorder presets dynamically on selection and never replace the grid with a horizontal carousel.

### 7.2 Pinned Bottom Action Dock

- Lives in `Scaffold.bottomBar` (or pinned bottom `Surface`) with `Modifier.navigationBarsPadding()`, strictly outside any vertical scroll container.
- **Portrait (and `screenHeightDp >= 480`)**:
  - Row 1: Full-width `START_STOP_BUTTON`, single-tap, `>= 56.dp` height; label `주행 정지` when running (solid `stopContainer` fill) and `주행 시작` when idle (`primary`).
  - Row 2: `MUTE_BUTTON` (`weight(1f)`, `>= 56.dp`, label `음소거` / `음소거 해제`) and `CHIME_BUTTON` (`weight(1.25f)`, `>= 56.dp`, label `양해 알림("띠-링")`, enabled = `isChimeEnabled`).
  - Gaps: `>= 8.dp` between Row 1 and Row 2, and `>= 8.dp` between Mute and Chime.
- **Compact landscape (`screenHeightDp < 480`)**:
  - Single-row 3-button dock with weights `1.4f` (Start/Stop), `0.9f` (Mute), and `1.1f` (Chime), each `>= 56.dp` height, `>= 8.dp` horizontal gaps.
- The dock contains only Stop/Start, Mute, and Chime; it never hosts the Resume action (`SAFETY_RESUME_BUTTON` belongs to the alert banners).

### 7.3 Collapsible Simulator Panel and Samsung Guide

- **Simulator panel**: Collapsible tactical card with a `>= 48.dp` `SIMULATOR_PANEL_TOGGLE` header (`시뮬레이터`, `stateDescription` `펼쳐짐`/`접힘`), default expanded in `RideMode.SIMULATOR` (collapsed in `GPS_RIDE`). Body contains quick chips (`0/25/60/80 km/h`) with a `60 PEAK` mark, a Material3 `Slider` (`SIMULATOR_SPEED_SLIDER`, `0f..80f`), `SIMULATOR_TAKEOFF_BUTTON` (`출발`), `SIMULATOR_TUNNEL_BUTTON` (`터널`/`터널 끊김 해제`), and `PHONE_SPEAKER_PREVIEW_SWITCH` (default OFF, present only in `SIMULATOR`, strictly absent in `GPS_RIDE`).
- **Samsung Dual Audio / Output Guide**: Collapsible concise card below presets (never above the hero gauge). Explains external speaker / Bluetooth routing steps without repeating the top route status banner.

## 8. Idle Engine Sound Setting Tokens and Copy

| Property | Contract Value |
|---|---|
| Korean label | `정차 아이들 엔진음` |
| Supporting subtitle (KO) | `0 km/h 정차 중에도 낮은 공회전 엔진음을 유지합니다` |
| Compose `testTag` | `IDLE_ENGINE_SOUND_SWITCH` |
| DataStore preference key | `booleanPreferencesKey("idle_engine_sound_enabled")` |
| Default value | `false` (OFF) |
| Idle gain floor constant | `IDLE_SPEED_GAIN_FLOOR = 0.22f` (within `0.18f..0.25f` target band) |

### Behavior Contract

- **When OFF (default)**: Preserves the existing 0 km/h silence exactly. That silence comes from the motion/exhaust gate (`isExhaustMotionAudible = false` when stopped or stale) and from `masterOutputEnabled = false` when not running or safety-muted, not from the speed-gain curve.
- **When ON**: Opens the stationary idle path at `IDLE_SPEED_GAIN_FLOOR = 0.22f` (audible, clearly below the `60 km/h` peak) only while running and route/master output is allowed, keeping a smooth idle RPM texture at 0 km/h.
- **Absolute safety precedence**: Phone-call mute, Bluetooth disconnect mute, unverified phone-speaker block, and `GPS_RIDE` phone-preview absence ALWAYS override idle engine sound. Stationary idle audio must never leak through the phone speaker in `GPS_RIDE` mode or bypass any safety mute reason.

## 9. Verification Hooks

| Verification Target | Automated / Visual Check |
|---|---|
| Theme persistence, accent preset/custom hex fallback, idle toggle default OFF | `ExhaustPreferencesRepositoryTest` (`:app:testDebugUnitTest`) |
| WCAG 2.1 contrast (`>= 4.5:1` body, `>= 3.0:1` UI/large), `resumeContainer != error`, custom hex guard | `EvExhaustThemeContrastTest` (`:app:testDebugUnitTest`) |
| `speedToProgress` curve (`0 -> 0`, `60 -> 0.95`, `80 -> 1.0`, non-finite/negative guard) and arc angles | `CockpitGaugeMathTest` (`:app:testDebugUnitTest`) |
| 0 km/h idle gain floor ON vs OFF silence and safety mute precedence | `:core:test` (`AvasControlCurvesTest` / `ExhaustSynthEngineTest`) |
| Visual fidelity, dock >= 56 dp, 2-column 7-preset layout, night/day legibility, concentric gauge | AVD PNG captures (portrait + landscape, night + day) + dual-oracle `visual-qa` |
