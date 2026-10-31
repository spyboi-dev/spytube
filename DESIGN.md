# SPYTube Design System — DESIGN.md (v1.6)

> **Purpose:** Single source of truth for every visual and motion decision in SPYTube Android.
> Before touching any UI file, read the relevant section. All values below are implemented in
> `app/src/main/java/com/spytube/app/ui/theme/Theme.kt` and `ui/components/`; do not re-declare
> colors, radii, or springs inside screens.
>
> Deterministic checks for this spec live in `app/src/test/java/com/spytube/app/UiDesignSystemV16Test.kt`.

---

## 1. Design Philosophy

SPYTube follows an **Apple TV + Netflix** hybrid aesthetic, benchmarked against YouTube, Netflix, Twitch and Apple TV+.

| Principle | Rule |
|-----------|------|
| **Dark-first** | Root `#050510`, elevated cards `#141414`, separated by a crisp `cardBorder` hairline — never grey mud |
| **Single brand accent** | `#E50914` is the only interactive accent. Green / amber / gold are *semantic status only* (live, paused, rating) |
| **Glass is chrome, not content** | `safeGlass` is for floating chrome (nav, search bar, player sheet) via `GlassMaterial` tiers |
| **Physical motion** | Springs for press / sheets, velocity-preserving and interruptible; Reduced Motion always honoured |
| **Honest affordances** | No dead buttons, no label that lies (`My List` toggles My List, `Play` plays) |
| **Ergonomics** | `>= 48dp` touch targets, Back pops tab → Home → exit, mini-player never blocks content |

---

## 2. Color Tokens (`SpyTubeExtendedColors` via `LocalSpyTubeColors`)

### 2.1 Surfaces

| Token | Hex | Usage |
|-------|-----|-------|
| `background` / `bgGradient` | `#050510 → #07070E → #050510` | Root screen background |
| `cardBg` | `#141414` | Elevated cards, panels, chips |
| `cardBgAlt` | `#1A1A1F` | Skeletons, thumbnails placeholder, badges |
| `cardBorder` | `#14FFFFFF` (8% α) | Hairline separating cards from root |
| `glassSurface` | `#B814141A` (72% α) | Compose glass tint |
| `glassBorder` | `#14FFFFFF` | Glass border |
| `heroBannerGradientEnd` | `#050510` | Must equal root background |

### 2.2 Accents

| Token | Hex | Usage |
|-------|-----|-------|
| `accentRed` (= `linkBlue` = `accentCyan` = `accentBlue`) | `#E50914` | Brand, selected state, CTA, progress |
| `accentGreen` | `#46D369` | **Semantic:** LIVE, completed |
| `accentAmber` | `#FFB74D` | **Semantic:** paused / warning |
| `accentGold` | `#FFD700` | **Semantic:** star rating |

### 2.3 Text & WCAG 2.1 contrast (verified by unit test)

| Token | Hex | On `#050510` | On `#141414` | Level |
|-------|-----|--------------|--------------|-------|
| `textPrimary` | `#F0F0FF` | ≥ 15:1 | ≥ 15:1 | AAA |
| `textSecondary` | `#D0D0E0` | ≥ 10:1 | ≥ 10:1 | AAA |
| `textMuted` | `#A8A8C0` | ≥ 7:1 | ≥ 7:1 | AAA |

> **Rule:** Never use `Color.White.copy(alpha = …)` or `0x66F0F0FF` for text. Use the three text tokens.

---

## 3. Typography (`SpyTubeTypography` → `MaterialTheme.typography`)

| Style | Size / Line | Weight | Usage |
|-------|-------------|--------|-------|
| `headlineLarge` | 28 / 32sp | Bold | Screen titles |
| `titleLarge` | 19 / 24sp | Bold | Section headers, dialog titles |
| `titleMedium` | 16 / 20sp | SemiBold | Card / row titles |
| `bodyLarge` | 15 / 22sp | Normal | Descriptions, inputs, tabs |
| `bodyMedium` | 13 / 18sp | Medium | Metadata |
| `labelMedium` | 12 / 16sp | SemiBold | Counts, chips |
| `labelSmall` | 11 / 14sp | SemiBold | Nav labels, badges |

- Numbers that change or align (ratings, years, counts, speeds, ETAs, ranks) use `.tabularNums()`.
- Every title has `maxLines` + `TextOverflow.Ellipsis`. **Never** `String.take(n)` (splits surrogate / ZWJ emoji).
- Missing data: `voteAverage <= 0` → `"New"`; unknown year is omitted (never `"N/A"`); blank title → `"Untitled"`.

---

## 4. Spacing, Radius & Layout

### 4.1 `SpyTubeSpacing` (4-pt grid)

`xxs 2` · `xs 4` · `sm 8` · `md 12` · `lg 16` · `xl 24` · `xxl 32` · `xxxl 48` · **`MinTouchTarget 48`**

### 4.2 `SpyTubeRadius` (single scale)

`xs 6` · `sm 8` · `md 12` · `lg 16` · `xl 24` · `pill` (CircleShape)

### 4.3 Aspect ratios

| Surface | Ratio |
|---------|-------|
| Poster cards, My List grid, Top 10 | **2:3** |
| Continue Watching, search / download / See-All thumbnails, player stage | **16:9** |

Aspect ratios use `Modifier.aspectRatio()`; never fixed height that drifts when inner padding changes.

### 4.4 Touch targets

Every interactive element has an outer hit box `>= 48dp` (`SpyTubeSpacing.MinTouchTarget`). A smaller visual (e.g. a 32dp glass pill, 20dp icon) sits inside a 48dp box. Hero Play / My List / Info, "See All", Clear, My List remove, download actions, live-TV chips, tabs and player server pills all comply.

---

## 5. Motion (`SpyTubeMotion`)

| Token | Spec | Usage |
|-------|------|-------|
| `CardPressSpring` | `spring(damping 0.75, stiffness 520)` | `pressableScale(0.96f)` on cards / pills |
| `CriticallyDampedSpring` | `spring(NoBouncy, 380)` | Default UI settle |
| `SheetMomentumSpring` | `spring(damping 0.82, stiffness 340)` | Player sheet, swipe-to-delete |
| `EaseOutStrong` | `cubic-bezier(0.23, 1, 0.32, 1)` | Entrances (< 300ms) |
| `DurationFast / Base / Sheet` | 150 / 240 / 320 ms | Fades, crossfades |

Rules:

- **Press:** `Modifier.pressableScale(interactionSource, 0.96f)` — GPU-only `graphicsLayer`, haptic on press-in. Nav items use `0.95f`. Full-width list rows use ripple instead of scale.
- **Gestures are velocity-preserving & interruptible:** `Animatable` + `VelocityTracker`, `initialVelocity` handoff, `stop()` on new touch.
- **`projectMomentum(v)`** projects a flick before choosing a detent; **`rubberBand(overshoot, dimension)`** gives bounded sub-linear resistance past edges.
- **Reduced Motion:** `rememberReducedMotion()` (animator scale == 0) disables press scale, infinite pulses, hero auto-scroll, gyro shimmer, and replaces glass refraction with a solid surface.
- Never animate `Modifier.width` / shadow `Dp` per frame; animate `graphicsLayer` properties.

---

## 6. Glass (`safeGlass` + `GlassMaterial`)

Full Apple iOS Liquid Glass optical suite powered by AGSL runtime shaders (`Kyant0/AndroidLiquidGlass`):

| Tier | Surface | Blur | Lens (H/A) | Dispersion | Spherical | Highlight | InnerShadow | Use |
|------|---------|------|------------|:----------:|:---------:|:---------:|:-----------:|-----|
| `Thin` | `#14141A` @ 56% | 14dp | 8dp / 8dp | yes | yes | `Default` | none | Light overlays, hero actions |
| `Chrome` (default) | `#101016` @ 74% | 20dp | 10dp / 10dp | yes | yes | `Default` | `Default` | Bottom nav, search bar |
| `Sheet` | `#0E0E14` @ 86% | 28dp | 12dp / 12dp | yes | yes | `Default` | `Default` | Player sheet, dialogs |

- **Chromatic Dispersion (`chromaticAberration = true`)**: Prism rainbow dispersion refracting background light across curved boundaries.
- **Spherical Lens Curvature (`spherical = true`)**: 3D optical depth distortion.
- **Specular Rim Lighting (`Highlight.Default`)**: Hardware-accelerated SDF specular edge reflections.
- **Physical Glass Thickness (`InnerShadow.Default`)**: Realistic internal refraction shadow.
- **Color Vibrancy (`vibrancy()`)**: Color saturation boost for underlying media artwork.
- All tiers include a `0.5dp` top catchlight border. Under Reduced Motion (`rememberReducedMotion()`), it falls back to a solid `#141418` @ 92% surface with the catchlight border. `frostedGlass()` is the cheap non-shader fallback for segmented controls.

---

## 7. Components

### 7.1 Media cards (`GlassCard.kt`)

- `GlassMediaCard` 130dp wide, **2:3**; `Top10NumberedCard` 140dp, **2:3**; `ContinueWatchingCard` 200dp, **16:9** with a 48dp resume target and a real progress bar from `CinefyCache.getPosition`.
- 404 / null poster → `cardBg` surface + `Icons.Rounded.Movie` fallback (cards are never invisible).
- Meta row: `Icons.Rounded.Star` + tabular rating, or `New`; year omitted when unknown.

### 7.2 Hero banner (`HeroBanner.kt`)

- Height clamped `380..620dp` (split-screen / foldable safe).
- 48dp **Play**, 48dp **My List** (toggles `FavoritesManager`), 48dp **Info**.
- Auto-advance (5s) pauses during touch/drag and under Reduced Motion.

### 7.3 Expandable player sheet (`PlayerSheet.kt`)

- Single persistent `WebView` morphs between full sheet (16:9) and a 64dp docked mini-player — **no reload** on minimize / expand; clean `about:blank` + `destroy()` on dismiss.
- Drag with `VelocityTracker`; detents: expanded `1f`, docked `0f`, dismiss `< -0.28f`.
- System Back minimizes before exiting. Scrim is non-blocking and fades with expansion.
- 48dp server pills (Cinefy / Videasy / VidLink), My List toggle, fullscreen hand-off.
- `FLAG_KEEP_SCREEN_ON` only while a session is active.

### 7.4 Bottom navigation (`GlassNavigation.kt`)

`GlassMaterial.Chrome`, 58dp pill, `labelSmall` (11sp), `textSecondary` inactive, `Role.Tab`, `0.95f` press. Re-tapping Home scrolls the feed to top (`GlobalNavState.homeRetapTrigger`). Back on a non-Home tab returns to Home.

### 7.5 Lists & screens

| Screen | Notes |
|--------|-------|
| Main feed | `FeedSectionHeader` with 48dp "See All"; rows `spacedBy(12.dp)`; de-duplicated items |
| Movies / Series / Anime | Segmented tabs ≥ 48dp, `textSecondary` inactive (AAA) |
| Live TV | Single accent; `Icons.Rounded.Tv` fallback (no emoji chrome); long names / categories single-line ellipsis; 48dp search, retry, chips |
| Downloads | `accentRed` active, `accentGreen` done, `accentAmber` paused; 48dp actions; swipe-to-delete with velocity (`< -900px/s`) + rubber band |
| My List | 2:3 grid, 48dp remove hit box around 32dp pill |
| Search | `GlassMaterial.Chrome` bar; 48dp Clear; "New" for unrated; 16:9 thumbnails |
| See All | Wrapped in `SpyTubeTheme`; RTL-safe `AutoMirrored` back arrow; Continue Watching row has a working remove action |

---

## 8. Navigation & Ergonomics

1. Back: expanded player → mini-player → non-Home tab → Home → exit.
2. Dialogs consume Back and scrim taps (`WelcomeDialog`, `UpdateDialog` unless forced).
3. Overlays never block the feed when docked.
4. Primary actions are discoverable: one red CTA per surface.

---

## 9. break-ui Worst-Case Checklist (must hold for every new component)

- 3-line titles / 1.3× font scale → ellipsis, no clipping.
- Long channel names + categories → single-line badges, row stays top-aligned.
- Missing / 404 poster or logo → surface + vector fallback.
- `0.0` vs `10.0` rating, missing date → `New` / omitted.
- Emoji (ZWJ) and RTL (Arabic) titles → never sliced; use `AutoMirrored` icons.
- Short screens (380dp), split-screen, foldables → clamped heights.

---

## 10. Do's and Don'ts

### ✅ Do
- Read colors from `LocalSpyTubeColors`, radii from `SpyTubeRadius`, spacing from `SpyTubeSpacing`, text from `MaterialTheme.typography`.
- Use `pressableScale` for tappable cards and pills; ripple for full-width rows.
- Use Material Rounded vector icons for all UI chrome.
- Respect `rememberReducedMotion()` for every infinite or decorative animation.

### ❌ Don't
- Declare `private val AccentCyan = Color(...)` in a screen.
- Introduce a second accent hue (purple, cyan, blue).
- Use emoji or Unicode glyphs (`★ ▶ 📺`) as UI icons.
- Ship an interactive element smaller than 48dp.
- Truncate with `take(n)`; use `maxLines` + `TextOverflow.Ellipsis`.
- Use plain `Color.White` for text.

---

## 11. XML Surfaces (legacy detail / player screens)

XML layouts keep the same palette (`#050510` / `#141414` / `#E50914`). Interactive XML controls are `>= 48dp` (`activity_live_player.xml` Back / Resize upgraded in v1.6). Glass fallbacks: `glass_panel.xml`, `glass_panel_elevated.xml`; capsule Play `btn_play_premium.xml`.

---

## 12. File Reference

| File | Purpose |
|------|---------|
| `ui/theme/Theme.kt` | Tokens: spacing, radius, motion, colors, typography, `pressableScale`, `rememberReducedMotion`, `tabularNums` |
| `ui/components/SafeGlass.kt` | `GlassMaterial` tiers + `safeGlass` |
| `ui/components/GyroGlassBorder.kt` | `refractiveEdge`, `unwrapShortestAngleDelta` |
| `ui/components/GlassCard.kt` | Media cards |
| `ui/components/HeroBanner.kt` | Hero pager |
| `ui/components/PlayerSheet.kt` | `ExpandablePlayerSheet`, `projectMomentum`, `rubberBand` |
| `ui/components/GlassNavigation.kt` | Bottom nav |
| `ui/screens/*` | Feed, Movies/Series/Anime, Live TV, Downloads, My List, Search |
| `SeeAllActivity.kt` | Full-list view |
| `app/src/test/.../UiDesignSystemV16Test.kt` | Contrast, physics and data-fallback validators |
