# Buds Labs — Design System

Extends the existing Buds Design System (`BudsTheme.kt` and `BudsDesignSystem.xaml`) without creating a competing system.

## Themes
- **System** — follows OS light/dark setting
- **Dark** (default) — obsidian surfaces (`#0D1014` / `#15191F` / `#191E24`), lime accent (`#D0F967`)
- **True Black** — pure OLED `#000000` background with subtle `#1B2028` borders
- **Light** — high-contrast matte `#F4F5F2` background, deep olive accent (`#3F5E00`)
- Optional Material You dynamic colors on Android 12+

## Semantic Lab Tokens (`LocalBudsLabTokens`)
- `chartGrid`, `chartAxis`
- `seriesPrimary`, `seriesSecondary`, `seriesTertiary`, `seriesWarning`, `seriesError`
- `statusSuccess`, `statusWarning`, `statusError`
- `isDark`

No experiment screen hardcodes theme-specific backgrounds or text colors.

## Typography & Layout
- Tabular numerals (`fontFeatureSettings = "tnum"`) on live measurements and stats.
- Monospace (`FontFamily.Monospace`) for shader source, filter coefficients, hashes, and radio logs.
- Every numeric measurement renders its explicit unit (`dBFS`, `Hz`, `ms`, `m³`, `s`, `m`, `dBm`, `µT`, `m/s²`, `KB`).
- Restrained corner radii (`8–12dp` on Lab panels, `16–18dp` on top-level cards).
- Consistent Material vector icons — zero emojis in navigation.
- Non-color-only status indicators (`LIVE` / `REC` text pills, `STABLE` / `UNSTABLE`, `SHARP` / `BLURRY`).
- Adaptive bottom bar (compact) and navigation rail (medium/expanded) with 4 primary tabs: `Devices`, `Audio`, `Labs`, `Settings`.
- Full-screen visualization toggle on every `UniversalExperimentScaffold` experiment.
- Respects `LocalReducedMotion` and system `ANIMATOR_DURATION_SCALE`.
