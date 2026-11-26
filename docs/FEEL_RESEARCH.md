# Astral Tactile & Lightweight Feel Research (M5)

**Repositories inspected (read-only shallow clones, deleted after analysis):**
- `kushagrasinghx/BitChord` (Kotlin / Jetpack Compose + Material 3)
- `namidaco/namida` (Flutter / Custom RenderBox motion & baked proxies)
- `OxygenCobalt/Auxio` (Kotlin / Views + Material 3 Expressive springs & tonal elevation)
- `AkaneTan/Gramophone` (Kotlin / Views + Material palette elevation & Choreographer pacing)

**Scope:** Extract high-level motion physics, low-cost depth rendering, typographic hierarchy, and Now Playing spatial anatomy suitable for **4 GB RAM Android hardware** (no full-screen live `RenderEffect` loops, zero GPL/EULA source code copying).

---

## 1. Motion & Transitions

### 1.1 Player Expand/Collapse Architecture
- **Why `ModalBottomSheet` feels rigid:** Opening `ModalBottomSheet` spawns a separate Android `Dialog` window with an opaque scrim fade, breaking continuous gesture handoff from the docked `MiniPlayerBar` and swallowing underlying list input until the closing animation completes.
- **BitChord (`PlayerSheetMotion`, `PlayerDock`):** Runs the player in an overlay sheet whose vertical translation is driven directly by a **critically damped spring** (`dampingRatio = 1.0f`, `stiffness = 195f`), settling in ~450ms. Closing immediately enables underlying list interaction instead of blocking touches during animation decay. Pulling up from the mini-player uses directional touch-slop bias (`1.5f` vertical dominance) and rubber-band overscroll.
- **Auxio & Gramophone (`PlaybackBottomSheetBehavior`, `MainFragment`):** Drive transitions from a single scalar ratio (`0f..1f`), crossfading mini-player out over `[0f..0.5f]` and full-player chrome in over `[0.5f..1.0f]`, morphing top corner radii only near top dock (`0.9f..1.0f`).
- **Namida (`MiniPlayerController`):** Drives mini-player -> Now Playing -> Queue with one scalar controller (`-0.2..2.03`), animating scale/offset in paint/layer passes rather than triggering widget tree relayouts each frame.

### 1.2 Micro-Interactions & Transport Tactility
- **Paused vs Playing Artwork Pose:**
  - BitChord shrinks artwork slightly (`0.86f`) when paused using a gentle underdamped spring (`dampingRatio = 0.75f`, `stiffness = 200f`) and subtle corner shift so play/pause feels physical even before audio starts.
  - Namida pairs scale changes with ambient glow attenuation (`1.0f -> 0.35f` over 500-800ms) rather than heavy animated particles.
- **Press & State Feedback:**
  - Press down on primary controls scales briefly (`0.90f..0.94f`, `80-100ms` out-cubic) and releases with a mild bouncy spring (`dampingRatio = 0.72f`, `stiffness = 380f`), avoiding robotic Linear click ripples.
  - BitChord and Gramophone apply smooth velocity-preserving transitions on Play/Pause glyph changes and directional `AnimatedContent` slides (`~240-280ms`, `LinearOutSlowInEasing`) on track changes, while locking scrub drag state per `track.id`.
- **Gesture Physics & Haptics:**
  - Mini-player horizontal track swipe: damped drag feedback with `~72.dp` commit threshold + snapback spring (`dampingRatio = 0.72f`, `stiffness = 320f`) when canceled.
  - Hairline scrubber: `HapticFeedbackType.TextHandleMove` only when crossing discrete quantized buckets (preventing vibration buzzing) and strict separation between `horizontalDrag` completion and cancellation.
  - Queue reorder: synchronous local working copy during finger drag to eliminate async `StateFlow` index snap-back jitter, locking handle down-events before parent sheets can intercept.

---

## 2. Depth & Material Without Heavy Blur

- **Precomputed 4 KB Low-Res Color Mesh (`BitChord/ArtworkMeshBackdrop` strategy):**
  - Instead of running 60Hz `RenderEffect` shaders over full-bleed high-res album art (which stresses 4 GB RAM GPUs and thermal throttles), BitChord decodes covers at `~96-120px` off the main thread, averages pixels into a compact `6x6` grid, ensures minimum dark luminance/saturation headroom, smoothstep-upsamples to `32x32` with lightweight CPU box passes, and blits that tiny `4 KB` bitmap bilinearly behind a subtle dark vertical scrim (`900ms` `FastOutSlowInEasing` crossfade on track change).
  - GPU cost is effectively constant (~2 bilinear draws per frame, zero runtime `RenderEffect` blur).
- **Baked Artwork Luminance & Rim Borders:**
  - Namida (`BakedBlurArtwork`) and BitChord (`artworkPalette`, `glassRim`) avoid multi-pass live glass by stacking three cheap tricks:
    1. **Darkened background stepping:** Surface hierarchy steps cleanly (`#070709` Void -> `#111216` Panel -> `#191B22` Elevated) or borrows muted `L=0.14..0.22` artwork wash.
    2. **Top-weighted specular hairline rim:** `1.dp` vertical alpha gradient (`40% -> 14% -> 4%` white) gives cards, capsules, and square album covers crisp machined separation against OLED black.
    3. **Artwork border framing:** Subtle `1.dp` white edge ring prevents dark/noir album covers from disappearing into obsidian canvases.

---

## 3. Typography & Density

- **Hierarchy Comparison:**
  - BitChord uses **weight + opacity contrast** at matched/close size (`20.sp` SemiBold white title vs `20.sp` Regular `0.55..0.68` white artist) rather than oversized giant titles that crowd compact screens.
  - Auxio keeps tight display tracking (`-0.02em` on Display/Large Title) while keeping caption metadata legible (`13.sp` Regular) and list padding asymmetric/airy (`16.dp` horizontal, `64.dp` min list height).
  - Gramophone pairs centered `quality/codec` details directly in the scrub row between elapsed and remaining timestamps when appropriate, freeing vertical height around credits.
  - Namida keeps `tabular-nums` (`tnum`) strict on all clocks/badges and avoids jittery always-on marquee crawls unless overflow truly occurs with a rest pause (`>= 3s`).

---

## 4. Now Playing Structural Anatomy (vs Astral Current Baseline)

1. **In-Activity Sheet Overlay instead of `ModalBottomSheet` Dialog:**
   - Current Astral uses `ModalBottomSheet`, creating a hard modal cut between `MiniPlayerBar` and Now Playing and breaking drag continuity.
   - Moving `NowPlayingOverlay` into an **in-Activity vertical draggable sheet** (`Animatable` vertical offset `0f` = expanded .. `screenHeight` = closed, critically damped spring `stiffness = 195f, dampingRatio = 1.0f`, predictive `BackHandler`) makes opening/closing seamless with instant background responsiveness and smooth fade/scale handoff.
2. **Slack-Distributed Vertical Breathing Room (`controlSpread` concept):**
   - Instead of fixed top/bottom `Spacer` stacks that push controls high on tall phones or clip them on short phones, wrapping the artwork slot in flexible weighted headroom with bounded vertical slack distributes breathing space around transport controls proportionally.
3. **Art Size & Tactile Motion:**
   - Square framed artwork (`12..16.dp` corner) scales gently (`1.0f` playing <-> `0.90f` paused, spring `dampingRatio = 0.78f, stiffness = 240f`) with subtle `1.dp` specular frame + precomputed tiny `32x32` CPU ambient mesh wash on dark canvas (`alpha <= 0.22f`, guarded behind Obsidian scrim so text contrast exceeds WCAG AA >= 7:1).
4. **Integrated Header & Utility Dock:**
   - Top drag handle (`36x4dp`) + compact glass header capsule (`PLAYING FROM ...` + Queue action + Down collapse); interactive `basicMarquee(initialDelayMillis = 3_000)` only for track titles, tactile press scale (`0.92f`) on Play/Skip/Utility buttons.

---

## 5. Patterns Adopted vs Rejected

| Category | Adopted Conceptually for Astral | Rejected (Reason) |
| :--- | :--- | :--- |
| **Sheet Transition** | In-Activity `Animatable` overlay sheet with critically damped spring (`damping = 1.0f`, `stiffness = 195f`), swipe-down resistance & flick velocity threshold, fade/slide handoff + `BackHandler`. | M3 `ModalBottomSheet` dialog overhead; dual nested `CoordinatorLayout` sheets (140ms relayout stalls). |
| **Artwork Ambient Backdrop** | CPU-precomputed `32x32` smooth `6x6` dark mesh bitmap (`~4 KB` per cover, LRU cached, `<= 22%` opacity under Obsidian gradient scrim) replacing `Modifier.blur(28.dp)` shader cost. | 60Hz full-screen `RenderEffect` blurs; animated multi-layer `meshGradient`/`bokeh` 30fps shaders; rotating geometric cover masks. |
| **Tactile Transport** | Artwork pause shrink (`0.90f`, gentle spring), spring button press scale (`0.92f`), `AnimatedContent` track-change transition without text relayout, `basicMarquee` delayed pause. | 1024-pt contour-split morphing `Path` caches; GPU icon blur during Play/Pause swaps; `SquigglyProgress` sinusoidal wave animators. |
| **Controls & Chrome** | 1dp multi-stop specular rim catchlights, artwork rim ring on dark covers, `tnum` timestamps, tight Now Playing title/artist weight+alpha contrast (`20.sp` W600 vs `15.sp` `0.70` alpha). | Blending via `BlendMode.ColorDodge` grey ink over bright covers (risks inconsistent contrast across OEM Skia/Impeller builds). |
| **Gestures & Lists** | Quantized scrubber haptics + drag-cancel guard, synchronous local list state during queue reorder drag, bucket hysteresis on swipe. | Global APK DPI auto-rescaling breaking standard Android system font scaling (`accessibility` non-compliant). |
