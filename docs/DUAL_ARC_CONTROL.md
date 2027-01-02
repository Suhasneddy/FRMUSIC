# FRMUSIC v4.7 — Dual Arc Control System

The dedicated control panel is now one premium circular console with **two independent, concentric, curved arcs**:

| Arc | Position | Controls | Gesture |
| --- | --- | --- | --- |
| **Volume** | Upper outer arc, champagne | System media volume | Relative drag, left → right increases, right → left decreases |
| **Colour** | Upper inner arc, full rainbow | Animated visualizer hue | Absolute position; drag or tap a hue anywhere on the arc |

Both arcs share one pointer handler on the dedicated activity, but they have separate, non-overlapping radial bands and never hand a claimed gesture to each other. The lower colour arc can never change volume and the upper volume arc can never change colour.

![Dual arc panel with the manual cyan hue and 73% volume](emulator-dual-arc-manual-cyan.png)

## User behaviour

### Upper arc — volume

- Trace the outer arc from left to right to increase media volume; trace right to left to decrease it.
- Volume responds progressively during the drag and is derived from the baseline captured at pointer-down, so reversing direction reverses the change without cumulative rounding drift.
- The filled arc and knob follow the real current system media-stream step; the readout shows the percentage.
- The existing **Gesture sensitivity** (Low/Medium/High), **Volume change per full arc** (10/20/30/40/50 points), haptics and indicator settings are unchanged and still persisted.
- The 48 dp **Decrease volume** and **Increase volume** buttons flank the readout and each move one real media-stream step. They are disabled when the gesture is switched off.
- The volume-only rounded bar shape from v4.6 is retained for the upper track, rendered with rounded caps and a subtle glow.

### Lower arc — full-spectrum colour

- The inner arc is a continuous sweep from **red at the left endpoint** through orange, yellow, green, cyan, blue, indigo, violet and magenta at the right endpoint. It is a real HSV-derived sweep brush, not a row of colour buttons.
- **Tap anywhere on the arc** to select that hue immediately. **Drag along it** to refine the selection; the knob, hue name, HEX value and preview swatch update continuously with the finger.
- Position is absolute. The upper-semicircle angle \(a \in [-180°, 0°]\) is normalised with `progress = (a + 180) / 180` and the hue is `progress × 300°`. The visible arc therefore walks 0° → 300° exactly once. There is no wrap-back jump to red at the right end.
- The hue name maps to the nearest named anchor: Red, Orange, Yellow, Lime, Green, Teal, Cyan, Azure, Blue, Indigo, Violet, Magenta, Rose. HEX is `#RRGGBB` of the same HSV colour used for the preview. The preview swatch and gradient knob use the exact selected hue; the visualizer palette uses that hue as its primary.
- Touch slop protects a tap: tiny jitter below the platform slop keeps the tapped hue exact; once the finger moves past slop, each sample recomputes from its current angle without waiting for a gesture to be "recognised".
- Leaving the colour annulus, crossing below the horizontal diameter, drifting beyond the radial tolerance, adding a second finger or a pointer cancellation ends the gesture and restores the **exact** pre-gesture visualizer state (including Automatic mode if that was active). Once claimed, every event is consumed by this arc until release/cancel; it never leaks to the parent or to the volume gesture.

### Automatic and Manual

- **Automatic** shows `AUTOMATIC` and `Artwork colours`, dims the rainbow track slightly, hides the hue knob and highlights the **AUTO** pill. The visualizer follows the album-artwork palette and updates when the track changes.
- Touching the colour arc in Automatic mode switches to **Manual** immediately: the knob appears under the finger, the readout shows the hue name and HEX, and the real visualizer recolours.
- **AUTO** is an accessible pill (48 dp tall, role RadioButton, selected state, description "Automatic — use album artwork colours"). Tapping it resets to Automatic and also restores album-artwork influence (`artworkColorsEnabled = true`) so Automatic always means artwork colours, even if that switch had been turned off in the colour studio.
- Manual colour is stored as `preset = manual_hue` with `manualHueDegrees`. No song change, artwork extraction, palette cache refresh or service restart switches it back to Automatic.
- If the panel opens while a named/custom studio preset is active, the lower arc shows that palette's primary hue and is not marked Automatic; touching it enters manual hue mode. The preset chips in the existing colour studio remain the separate, secondary way to choose named palettes and never include a "manual hue" chip.

### Panel lifetime and entry points

- The panel stays open until an outside tap or Back. It no longer auto-closes 1.15 s after a gesture, so volume and hue can be adjusted in the same session. The scrim and dismiss hint say so.
- The home-screen widget opens this activity from the top of its vinyl ring. The same panel has an always-available **Open dual arc control panel** button in Settings → Gesture Volume Control, including while the volume gesture is disabled.
- Turning off the volume gesture does **not** close the activity or disable the colour arc; it only removes the upper band from gesture classification and dims/disables the volume controls.

## Geometry and touch bands

All fractions are of the dial view radius `R`. The arcs are true concentric upper semicircles at the same centre.

| Property | Volume arc | Colour arc |
| --- | --- | --- |
| Centreline radius | 0.878 R (the existing outer-ring radius) | 0.650 R |
| Drawn stroke width | 0.075 R, round caps | 0.075 R, round caps |
| Pointer-down start band | 0.795–0.985 R | 0.535–0.725 R |
| Tracking band | 0.780–0.992 R | 0.490–0.745 R |
| Radial tolerance after down | 5% of down radius | 14% of down radius |
| Upper-half tolerance | 2% R below the diameter | 2% R below the diameter |
| Direction | Signed angular accumulation | Absolute angle |
| Minimum angular travel | 45° (unless disabled) | None — a tap selects |

The tracking bands leave a **0.035 R gap** (0.780 R − 0.745 R); the start bands leave a **0.070 R gap**. 0.76 R is intentionally in neither band and changes nothing. The start zones are inside their own tracking zones, and the start bands do not touch. Tests assert these invariants and drive a real gap gesture on-device.

The volume recognizer still requires its existing real-arc criteria: path length over touch slop, 70% direction consistency, at least 12° of same-sense tangent turn (rejecting straight horizontal chords), no centre crossing, one finger, and no implausible per-sample angular teleport. The volume geometry in the dual panel is simply its default start/tracking bands narrowed to the outer annulus through `ArcVolumeGestureConfig`; the in-player recognizer's defaults are unchanged.

For the colour recognizer, a point just below the horizontal diameter snaps to the endpoint on its own side (left → red, right → magenta) instead of wrapping through ±180°, so endpoint caps remain selectable.

## Applying the selected colour to the actual visualizer

`VisualizerCustomization` in `data/model/VisualizerAppearance.kt` gains:

```kotlin
val preset: String = PRESET_AUTO   // may now also be "manual_hue"
val manualHueDegrees: Float = 0f   // wrapped into 0..360 by sanitized()
```

The stored JSON is backwards compatible: missing `manualHueDegrees` decodes as 0 and old Auto/Custom/named data is untouched. `STUDIO_PRESETS` keeps the studio chip row unchanged; `ALL_PRESETS` includes `manual_hue` for sanitisation.

`MusicVisualizerEngine.paletteFromArtwork()` and `previewPalette()` now branch to `manualHuePalette(manualHueDegrees)` **before** considering artwork swatches. The manual palette is derived only from the selected hue and the default dark stage, so it is identical across tracks and across artwork extraction results.

| Palette slot | Value for selected hue `h` |
| --- | --- |
| `primary` (spectrum start / main bars) | HSV(h, 0.82, 0.95) |
| `secondary` (spectrum mid) | HSV(h + 34°, 0.78, 0.90) |
| `highlight` (energy peak / spectrum highlight) | HSV(h − 18°, 0.40, 0.99) |
| `ring` (outer ring / glow) | HSV(h + 12°, 0.58, 0.92) |
| `control` (animated control accent) | HSV(h, 0.68, 0.98) |
| `background`, `backgroundDeep`, `text`, `ink`, `warmAngleDegrees` | Unchanged from the default palette |

For cyan (180°), this gives a cyan primary, a cooler blue secondary (214°), a softer aqua highlight (162°), a cyan ring (192°) and cyan control accent — matching the requested example. Only the animated visualizer colour system changes.

Both renderers consume the same resolved palette:

- **Home-screen widget:** `CircularVisualizerWidget` → `SignatureVinylRenderer` receives the manual palette through `paletteFromArtwork` and `WidgetVisualizerOptions.customization` (in `PlayerInfo`).
- **Now Playing:** `VinylVisualizerArtwork` → `drawPalette` and the volume-arc overlay palette use the same function from the collected `VisualizerSettings`.

The following remain exactly as before: album artwork (embedded and rotated independently), black vinyl and platter, metallic tonearm and hardware, the cream song text, the dark background treatment, and the app's Material theme colours on playback controls outside the visualizer. Automatic mode still extracts/caches artwork palettes and follows the song; its code path is unchanged except for the new manual branch above it.

## Persistence and live updates

- Visualizer preferences remain in the DataStore JSON key `visualizer_customization_v1`: preset, manualHueDegrees, all seven legacy channel overrides and the artwork-colour switch. The existing gesture keys (`gesture_volume_enabled`, sensitivity, full-arc percentage, haptics, indicator) are untouched.
- On a colour gesture start, the screen captures the exact current customisation and artwork switch as a baseline. Live preview writes set `manual_hue` + hue; a cancelled gesture writes that baseline back. This is why a rejected drag in Automatic mode returns to Automatic, not to a dark manual state.
- Writes are coalesced by `DualArcPalettePersister`: a conflated channel wakes a loop that applies the *latest* target at most once per 110 ms, and a mutex-protected `commitLatest()` always reads the newest target. Commit, cancel and AUTO request an immediate flush. Consecutive identical targets are skipped.
- Only after a DataStore write succeeds does the activity send the existing `ACTION_VISUALIZER_SETTINGS_CHANGED` broadcast, so placed home-screen widgets refresh even when the playback service is not drawing frames. The widget's in-memory frame store is updated in place while a loop is running.
- The activity waits for the first persisted visualizer emission before showing the dual-arc layer, so a very fast first touch can never capture an in-memory default as its baseline. Reopening the panel restores the stored mode, hue, palette channels and volume sensitivity.

## Performance and gesture accuracy notes

- The dual-arc layer itself never reads the volume flow or live-hue state at its own composition scope. The Canvas subscribes inside its draw lambda; only the compact readout block reads live values. A pointer event therefore redraws the Canvas (and recomposes a small readout), not the whole panel or pointer handler.
- Pointer handling is one `pointerInput` node; it is keyed only on the controller. Settings/DataStore emissions during a live drag do not restart the handler.
- The rainbow sweep brush is cached by centre and alpha in `RainbowBrushCache`; it is rebuilt only when geometry or auto/manual dimming changes, not per sample. The drawing is one arc stroke + glow, not dozens of segments or composables.
- Colour preview state updates synchronously on each pointer sample; persistence is the only throttled operation. Contrast with v4.6, where each system volume step recomposed the whole volume-only screen. Volume updates still reflect the real discrete Android stream steps (the controller deduplicates identical rounded targets), so steps intentionally move one media unit at a time; this is the actual system stream, not gesture lag.
- Baseline-relative volume, angular classification and the curvature/slop guards from the shared recognizer are reused, so reversals, radial drift and straight chords cannot create sudden jumps.

## Verification

### Pure JVM tests

`ArcColorGestureRecognizerTest` (15 tests) covers endpoint/top mapping, left→right and right→left continuous hue travel, taps, touch-slop stability, outside/lower-half/centre/outer-band rejection, leaving into the volume band, radial drift and collapse, below-diameter rejection, multi-touch, angle wrap/endpoint wobble, disjoint band invariants, named hues, HEX/ARGB round trips and progress↔hue mapping.

`ManualHuePaletteTest` (4 tests) covers manual palettes ignoring artwork/song, Automatic still following artwork and ignoring stored hue, the cyan/blue/aqua/ring family, unchanged background/text treatment, deterministic hue wrapping and preview equality.

`VisualizerAppearanceTest` adds three cases for manual preset acceptance, hue sanitising/wrapping, the studio list separation, legacy JSON defaults and widget serialization of manual mode.

`ArcVolumeGestureRecognizerTest` (existing 14 tests) and the rest of the suite continue to run; `maxArcRadiusFraction` is a backwards-compatible field with a permissive default so the in-player gesture is unaffected.

**Full suite: 656 tests across 120 suites — 0 failures, 0 errors, 0 skipped** (634 existing tests plus 22 new colour-arc and manual-palette tests).

### On-device Compose tests

`ArcVolumeGestureInstrumentedTest` now runs **10 tests** on the API 35 `frm_vinyl_test` emulator through the real Compose pointer path and the real `MediaVolumeController`/DataStore:

1. Left→right upper arc raises media volume and leaves colour mode Automatic.
2. Right→left upper arc lowers media volume.
3. A straight horizontal chord changes neither volume nor colour.
4. Lower arc left→right selects cyan (≈180°) without changing volume.
5. Lower arc right→left walks the hue backwards (to ≈100°) without changing volume.
6. A tap on the lower arc selects its hue.
7. A gesture in the 0.76 R gap changes neither control.
8. The accessible Automatic pill returns to artwork mode, re-enables artwork influence and keeps volume untouched.
9. Recreating the activity restores the persisted manual hue/readout.
10. With the volume gesture disabled, the upper band is inert but the lower arc still selects and persists a hue.

All 10 passed on the API 35 x86_64 emulator.

## Emulator evidence

| What | Evidence |
| --- | --- |
| Manual cyan panel | [emulator-dual-arc-manual-cyan.png](emulator-dual-arc-manual-cyan.png) — outer arc at 73%, inner knob at cyan, `CYAN` and `#2CF2E2`, AUTO unselected |
| Automatic panel | [emulator-dual-arc-auto.png](emulator-dual-arc-auto.png) — `AUTOMATIC`, `Artwork colours`, AUTO selected, no hue knob |
| Now Playing recoloured | [emulator-dual-arc-now-playing-cyan.png](emulator-dual-arc-now-playing-cyan.png) — manual cyan bars/ring/glow while artwork, vinyl, tonearm, text and Material playback controls are intact |
| Actual widget in Manual | [emulator-dual-arc-widget-manual-cyan.png](emulator-dual-arc-widget-manual-cyan.png) — teal/cyan ring and bars on the home-screen widget while playing `frmusic_vinyl_test` |
| Actual widget in Automatic | [emulator-dual-arc-widget-auto-artwork.png](emulator-dual-arc-widget-auto-artwork.png) — after an AUTO reset and playing `Midnight Drive`, the real widget changes to its artwork-derived coral/indigo palette |

Additional runtime observations on the emulator:

- A real upper-arc adb drag on the dual panel moved AudioService `STREAM_MUSIC` **9 → 10 → 11**; the readout changed **60% → 73%**, the knob advanced, and the colour readout stayed `CYAN` with AUTO still unselected.
- A real lower-arc adb drag from progress 0.167 to 0.583 (+5° steps ending at −75°) switched the panel to `CYAN` / `#2CF2E2` without changing the 60% volume.
- Reopening the panel from the widget's upper ring restored `CYAN` and the manual palette from DataStore.
- With manual cyan active, pressing Next on the widget moved playback from `frmusic_long_animation` to `frmusic_vinyl_test`; both rendered with the manual teal palette. Tapping AUTO in the panel, closing it, then playing `Midnight Drive` produced the gold then coral/indigo artwork-derived palettes above, confirming Automatic follows the track again.
- In Now Playing, the manual cyan visualizer was shown for `Midnight Drive` while the artwork-derived app theme (purple background, pink play button) stayed unchanged below it.

## Not verified / remaining limitations

- **No physical Motorola Edge 50 Fusion was connected for this work.** All runtime checks above are on the Android 15 / API 35 `frm_vinyl_test` x86_64 emulator. Real-finger feel, Motorola volume-step granularity, haptics, OEM launcher widget refresh timing and curved-edge touch behaviour still need the physical phone.
- AppWidget hosts (including Motorola's launcher) cannot deliver arbitrary continuous curved drags to RemoteViews/Glance. The widget only **opens** the dual-arc activity from its upper ring; neither arc runs directly inside the widget. This is unchanged and intentionally not claimed otherwise.
- The dedicated panel intentionally always shows its volume and colour readouts; the `Volume progress indicator` setting now only governs the Now Playing overlay. The panel remains open until outside tap/Back.
- Large system font scales, split-screen/multi-window, foldable/wear form factors, TalkBack traversal beyond the added semantics, and third-party launchers were not exercised.
- Automatic mode still depends on the existing artwork extraction and cache; this work did not replace that pipeline. Automatic resets artwork influence to on by design.

## Files

- `app/src/main/java/com/unshoo/pixelmusic/data/volume/ArcColorGestureRecognizer.kt` — dual geometry, pure absolute colour recognizer, hue names/HEX.
- `app/src/main/java/com/unshoo/pixelmusic/data/volume/ArcVolumeGestureRecognizer.kt` — optional max tracking radius for the dual band.
- `app/src/main/java/com/unshoo/pixelmusic/data/model/VisualizerAppearance.kt` — manual preset, hue field, sanitising, studio preset list.
- `app/src/main/java/com/unshoo/pixelmusic/data/visualizer/MusicVisualizerEngine.kt` — manual-hue palette branch.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/volume/DualArcControlLayer.kt` — single pointer classifier, Canvas, readouts, AUTO pill, volume buttons.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/volume/ArcVolumeActivity.kt` — entry activity, baseline capture, coalesced persistence, widget refresh broadcast.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/GestureVolumeControlSection.kt` — settings entry button and updated guidance.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/VisualizerColorSettings.kt` — studio keeps its own preset list; manual label.
- `app/src/main/res/values/strings_presentation_batch_f.xml` — dual-arc strings.
- Tests: `ArcColorGestureRecognizerTest.kt`, `ManualHuePaletteTest.kt`, `VisualizerAppearanceTest.kt`, `ArcVolumeGestureInstrumentedTest.kt`; `MusicVisualizerEngineTest` and `ArcVolumeGestureRecognizerTest` remain green.

## Physical-device checklist (Motorola Edge 50 Fusion)

1. Upper arc left→right increases volume; right→left decreases it, without jumps.
2. Lower arc left→right walks smoothly from red through to magenta; right→left reverses.
3. Lower arc drag and tap never change volume.
4. Upper arc drag never changes colour mode, hue or the AUTO pill.
5. The radial spectrum, highlights, ring and glow update while the hue name/HEX changes.
6. With Manual active, switch to the next/previous song and wait for two track changes: the chosen colour stays.
7. Tap AUTO: the readout says AUTOMATIC / Artwork colours and the next track uses its artwork palette.
8. Put a finger in the gap between the arcs and drag: nothing changes; try a two-finger gesture across both arcs: neither control should fight the other.
9. With the volume gesture disabled in Settings, reopen the panel: the colour arc still works and the volume buttons look disabled.
10. Close/reopen the panel and restart the app: mode and hue are restored, volume sensitivity choices are still what you set, and the widget matches the selected palette.
11. While music plays in the background, confirm both arcs remain responsive and the widget updates after closing the panel.
12. Capture a screen recording and `adb logcat -d -s FRMUSICWidgetError MediaVolumeController`.
