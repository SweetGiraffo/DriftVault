# Drift Vault — One UI 8.5 / One UI 9 AMOLED Design System

Inspired by Samsung **One UI 8.5 / One UI 9** structured frosted-glass AMOLED design language, tailored for phones and large tablets.

## 1. Color Hierarchy (True AMOLED + Accent-Harmonized Frosted Glass)
In One UI 8.5 / 9 dark mode, depth combines **tonal luminance shifts** with **accent-tinted frosted glass capsules**:

| Layer | Token | Value | Usage |
|---|---|---|---|
| Level 0 — Canvas | `background` | `#000000` | True AMOLED black (pixels off) |
| Level 1 — Focus Block | `surface` | `#15151A` | Grouped cards, settings sections, keypad buttons |
| Level 2 — Elevated Pill | `surfaceElevated` | `#212128` | Inputs, chips, secondary buttons, nested items |
| Level 3 — High | `surfaceHigh` | `#2C2C35` | Active states, progress tracks |
| Frosted Glass Bar | `GlassBar` | `lerp(#D618181F, accentContainer@84%, 0.28)` | Floating pill bars, viewer controls, grouped header pill |
| Specular Glass Rim | `SubtleRim` | `lerp(#28FFFFFF, accent@30%, 0.35)` | Subtle `0.8.dp` rim on frosted floating capsules |
| Divider | `divider` | `#2A2A32` | Indented hairline separators inside Focus Blocks |
| Primary Ink | `ink` | `#F0F2F7` | Headings, labels, primary text |
| Muted Ink | `muted` | `#9A9FAA` | Subtitles, metadata, inactive icons |

## 2. Selectable Accent Theme Palettes
Users can switch accents live from **Settings → Appearance → Theme Color** (persisted locally):

| Theme | Accent | Container | Secondary |
|---|---|---|---|
| **Galaxy Blue** *(default)* | `#3E8BFF` | `#132645` | `#7AB3FF` |
| **Electric Cyan** | `#2CE5F5` | `#0E2F36` | `#8FF5FF` |
| **Violet Aura** | `#A682FF` | `#261B44` | `#CFB8FF` |
| **Emerald Leaf** | `#3CE38E` | `#0F2E1E` | `#92F4C1` |
| **Amber Sunset** | `#FFAD33` | `#382408` | `#FFD285` |
| **Coral Rose** | `#FF6B8A` | `#38141E` | `#FFB0C1` |

## 3. Continuous Pill & Squircle Geometry
- **Focus Block Cards**: `26.dp` corner radius (borderless tonal surface)
- **Bottom Sheets & Dialogs**: `28.dp` top/all corner radius
- **Gallery Media Tiles**: `16.dp` rounded squircle
- **Buttons, Chips, Search Bars, Floating Nav Bar, Switches**: Full capsule (`CircleShape` / `50%`)

## 4. Ergonomic Layout
- **Viewing Area (top)**: Large bold title, status subtitles, storage overview card.
- **Interaction Area (bottom)**: Floating pill navigation bar in Browser (auto-hides on scroll down), bottom-sheet context menus & extensions panel, reachable keypad on Lock Screen.
- **No permanent clunky bottom bar**: Vault & Settings use 100% full screen with compact pill header controls; Browser uses one slim floating capsule toolbar (`48.dp` high, max `680.dp` wide on tablets).

## 5. Nothing OS Design Mode (Live Toggle in Settings)
All One UI 8.5 / 9 themes remain intact. Switching **Settings → Design style → Nothing OS** transforms the entire app:
- **Bundled open-source fonts (SIL OFL):** `Doto` (`doto.ttf`, rounded 6×10 dot-matrix display font inspired by Nothing's Ndot) + `Space Mono` (`space_mono_regular.ttf` / `space_mono_bold.ttf`, industrial mono matching NType 82 Mono).
- **Palette:** Pure `#000000` canvas with subtle geometric dot-matrix background grid, flat matte `#0E0E10` cards, crisp `1.dp` `#2E2E33` structural borders, `#FFFFFF` high-contrast primary, `#8E8E93` muted, and **Nothing Red `#D71921`** reserved sparingly for active states and status dots.
- **Details:** Dotted dividers, ALL-CAPS mono labels, `6.dp` crisp industrial gallery tiles, and dot-matrix Lock Screen keypad digits.
