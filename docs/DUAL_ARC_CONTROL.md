# FRMUSIC v4.8 — Dual Arc Control System (touch-reliability update)

The dedicated control panel is one premium circular console with **two independent, concentric, curved arcs**:

| Arc | Position | Controls | Gesture |
| --- | --- | --- | --- |
| **Volume** | Upper outer arc, champagne | System media volume | Relative drag, left → right increases, right → left decreases |
| **Colour** | Upper inner arc, full rainbow | Animated visualizer hue | Absolute position; drag or tap a hue anywhere on the arc |

Both arcs share one pointer handler on the dedicated activity. Every pointer-down is assigned to **exactly one** arc and then owned by that arc until release or cancellation. The lower colour arc can never change volume and the upper volume arc can never change colour.

![Dual arc panel after a deliberately wobbly colour drag: AZURE, 73% volume untouched](emulator-dual-arc-v48-wobbly-colour.png)

## v4.8 — why the v4.7 dials felt dead on a real phone

v4.7 passed its emulator tests because those tests moved along **perfect constant-radius arcs**. A real fingertip does not. v4.7 had four brittle assumptions:

1. **Volume cancelled after only 5% radial drift** from where the finger first landed. At ~190 dp radius that is roughly an 9 dp sideways wobble during a natural top arc — easy to exceed, at which point the gesture silently reverted.
2. **Colour required a separate start annulus (0.535–0.725 R) and tracking band (0.49–0.745 R) with 14% radial tolerance.** Drifting outward into the gap or toward the volume track cancelled and restored the previous colour, even while the finger was still tracing the rainbow.
3. **A dead strip between the arcs.** The painted gap between 0.745 R and 0.795 R belonged to neither control; real fingertips are much wider than this 10 dp band.
4. **Volume needed 45° of travel plus 12° curvature before changing anything**, and colour ignored all movement below Android's touch slop. Fine-shade selection and short volume arcs felt unresponsive.

v4.8 fixes all four:

- The whole upper touch area from **0.50 R to 0.995 R is one contiguous region**, split by an exclusive boundary at **0.764 R** (the midpoint between the two arc centrelines). Inside the boundary → colour; at/outside it → volume. There is **no dead strip**.
- **Once an arc claims a finger, radial wobble does not cancel it.** Ownership follows the pointer until release, unless it enters the lower half/readout, collapses into the centre (< 0.32 R), leaves the dial entirely (> 1.50 R) or a second finger appears.
- **Colour updates on every movement sample with no touch-slop delay.** The pointer-down already previews the hue, so taps still select a shade instantly.
- **Volume recognition starts after a 10° arc** (was 45°), with 60% direction consistency and 6° curvature. The curvature check still rejects straight horizontal chords, and the real system media volume is still baseline-relative with the existing sensitivity curves.
- **`DualArcInput` diagnostic logging** (Timber tag) records the down region, which arc claimed the finger, recognition angle/target, commit/cancel and final volume so a tester can send exact evidence if anything still misbehaves.

## User behaviour

### Upper arc — volume

- Trace the outer arc from left to right to increase media volume; trace right to left to decrease it.
- Volume responds progressively during the drag and is derived from the baseline captured at pointer-down, so reversing direction reverses the change without cumulative rounding drift.
- The filled arc and knob follow the real current system media-stream step; the readout shows the percentage.
- The existing **Gesture sensitivity** (Low/Medium/High), **Volume change per full arc** (10/20/30/40/50 points), haptics and indicator settings are unchanged and still persisted.
- The 48 dp **Decrease volume** and **Increase volume** buttons flank the readout and each move one real media-stream step. They are disabled when the gesture is switched off.
- The volume track is champagne with rounded caps and a subtle glow.
- **System-step note:** the arc sets Android's real media stream, which on the test emulator has 15 steps. At the default 20% per full 180° arc, a 180° sweep moves about 3 system steps — roughly one media step per 30° of arc. Shorter drags are now recognised much earlier, but a change still appears when the target crosses a real system step. Choose a larger per-full-arc percentage or High sensitivity for more angular response. The mapping itself is intentionally unchanged.

### Lower arc — full-spectrum colour

- The inner arc is a continuous sweep from **red at the left endpoint** through orange, yellow, green, cyan, blue, indigo, violet and magenta at the right endpoint. It is a real HSV-derived sweep brush, not a row of colour buttons.
- **Tap anywhere on the arc** to select that hue immediately. **Drag along it** to refine the selection; the knob, hue name, HEX value and preview swatch update on every pointer sample with no artificial wait.
- Position is absolute. The upper-semicircle angle `a ∈ [-180°, 0°]` is normalised with `progress = (a + 180) / 180` and the hue is `progress × 300°`. The visible arc walks 0° → 300° exactly once, ending at magenta without a wrap-back jump to red.
- Hue names map to the nearest named anchor: Red, Orange, Yellow, Lime, Green, Teal, Cyan, Azure, Blue, Indigo, Violet, Magenta, Rose. HEX is `#RRGGBB` of the same HSV colour used for the preview. The preview swatch and gradient knob use the exact selected hue; the visualizer palette uses that hue as its primary.
- Radial wobble **never changes ownership**. A drag that started on the colour arc keeps changing hue even if the fingertip crosses the old gap or travels over the volume track; the volume arc is never driven by that pointer. The same is true in reverse for a volume-owned pointer. This is deliberately more forgiving than v4.7's cancellation rule.
- Moving into the lower half beyond the 6% R tolerance, collapsing within 0.32 R, leaving the dial past 1.50 R, adding a second finger or a pointer cancellation ends the gesture and restores the **exact** pre-gesture visualizer state (including Automatic mode if that was active). Once claimed, every event is consumed by this arc until release/cancel; it never leaks to the parent or switches to the other arc.

### Automatic and Manual

- **Automatic** shows `AUTOMATIC` and `Artwork colours`, dims the rainbow track slightly, hides the hue knob and highlights the **AUTO** pill. The visualizer follows the album-artwork palette and updates when the track changes.
- Touching the colour arc in Automatic mode switches to **Manual** immediately: the knob appears under the finger, the readout shows the hue name and HEX, and the real visualizer recolours.
- **AUTO** is an accessible pill (48 dp tall, role RadioButton, selected state, description "Automatic — use album artwork colours"). Tapping it resets to Automatic and also restores album-artwork influence (`artworkColorsEnabled = true`) so Automatic always means artwork colours, even if that switch had been turned off in the colour studio.
- Manual colour is stored as `preset = manual_hue` with `manualHueDegrees`. No song change, artwork extraction, palette cache refresh or service restart switches it back to Automatic.
- If the panel opens while a named/custom studio preset is active, the lower arc shows that palette's primary hue and is not marked Automatic; touching it enters manual hue mode. The preset chips in the existing colour studio remain the separate, secondary way to choose named palettes and never include a "manual hue" chip.

### Panel lifetime and entry points

- The panel stays open until an outside tap or Back. It no longer auto-closes 1.15 s after a gesture, so volume and hue can be adjusted in the same session. The scrim and dismiss hint say so.
- The home-screen widget opens this activity from the top of its vinyl ring. The same panel has an always-available **Open dual arc control panel** button in Settings → Gesture Volume Control, including while the volume gesture is disabled.
- Turning off the volume gesture does **not** close the activity or disable the colour arc; touches in the volume-owned outer region are ignored while the colour region stays fully active, and the volume buttons are dimmed/disabled.

## Touch ownership and geometry (v4.8)

All fractions are of the dial view radius `R`. Both arcs are true concentric upper semicircles at the same centre.

| Property | Volume arc | Colour arc |
| --- | --- | --- |
| Centreline radius | 0.878 R (the existing outer-ring radius) | 0.650 R |
| Drawn stroke width | 0.075 R, round caps | 0.075 R, round caps |
| Pointer-down ownership region | **0.764 R ≤ r ≤ 0.995 R** | **0.50 R ≤ r < 0.764 R** |
| Ownership boundary | At/above 0.764 R → volume | Below 0.764 R → colour |
| Tracking guard after claim | 0.32 R < r < 1.50 R | 0.32 R < r < 1.50 R |
| Radial deviation cancels? | No | No |
| Upper-half tolerance (wobble below diameter) | 6% R | 6% R |
| Direction | Signed angular accumulation | Absolute angle |
| Activation | 10° travel, 60% consistency, 6° curvature, path > touch slop | None — pointer-down + every move |
| Max per-sample angular step | 90° | Not applicable (absolute position) |

Consequences:

- The boundary `0.764 R` is exactly the midpoint of `0.650 R` and `0.878 R`; the hit regions are contiguous and exclusive. The old gap (0.745–0.795 R) is gone; a touch at 0.760 R belongs to colour and 0.770 R belongs to volume.
- The upper area inside 0.50 R (where the inner decorative groove and the top of the centre readout are) and the entire lower half are not claimed by either arc; the lower-half buttons/AUTO pill behave normally and the dial's tap-catcher prevents accidental dismissal.
- Pointer-down assignment is final. Moving the finger across the boundary mid-gesture never switches arcs. A second finger cancels and restores, never hands off.
- The volume recognizer still requires an actual curved path: a straight horizontal chord across the upper area has ~zero tangent turn and is rejected even though radial freedom is now unlimited. Its existing 65° per-sample angular guard is relaxed to 90° on the dedicated dial to allow faster finger sweeps.
- The `DualArcGeometry` classifier is pure and unit-tested at every radius from 0.50 R to 0.995 R, at the exact boundary, outside both ends and below the diameter. The default in-player Now Playing recognition rules from v4.6 are **not** changed; only the dedicated dial uses the new geometry/volume config.

## Applying the selected colour to the actual visualizer

`VisualizerCustomization` in `data/model/VisualizerAppearance.kt`:

```kotlin
val preset: String = PRESET_AUTO   // may now also be "manual_hue"
val manualHueDegrees: Float = 0f   // wrapped into 0..360 by sanitized()
```

The stored JSON is backwards compatible: missing `manualHueDegrees` decodes as 0 and old Auto/Custom/named data is untouched. `STUDIO_PRESETS` keeps the studio chip row unchanged; `ALL_PRESETS` includes `manual_hue` for sanitisation.

`MusicVisualizerEngine.paletteFromArtwork()` and `previewPalette()` branch to `manualHuePalette(manualHueDegrees)` **before** considering artwork swatches. The manual palette is derived only from the selected hue and the default dark stage, so it is identical across tracks and across artwork extraction results.

| Palette slot | Value for selected hue `h` |
| --- | --- |
| `primary` (spectrum start / main bars) | HSV(h, 0.82, 0.95) |
| `secondary` (spectrum mid) | HSV(h + 34°, 0.78, 0.90) |
| `highlight` (energy peak / spectrum highlight) | HSV(h − 18°, 0.40, 0.99) |
| `ring` (outer ring / glow) | HSV(h + 12°, 0.58, 0.92) |
| `control` (animated control accent) | HSV(h, 0.68, 0.98) |
| `background`, `backgroundDeep`, `text`, `ink`, `warmAngleDegrees` | Unchanged from the default palette |

For cyan (180°), this gives a cyan primary, a cooler blue secondary (214°), a softer aqua highlight (162°), a cyan ring (192°) and cyan control accent. Only the animated visualizer colour system changes.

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

## Performance and diagnostics

- The dual-arc layer never reads the volume flow or live-hue state at its own composition scope. The Canvas subscribes inside its draw lambda; only the compact readout block reads live values. A pointer event therefore redraws the Canvas (and recomposes a small readout), not the whole panel or pointer handler.
- Pointer handling is one `pointerInput` node keyed only on the controller. Settings/DataStore emissions during a live drag do not restart the handler.
- The rainbow sweep brush is cached by centre and alpha in `RainbowBrushCache`; it is rebuilt only when geometry or auto/manual dimming changes, not per sample. The drawing is one arc stroke + glow, not dozens of segments or composables.
- Colour preview state updates synchronously on every pointer sample. Persistence is the only throttled operation and is filtered to identical-target skips.
- Volume updates still reflect the real discrete Android stream steps; the controller deduplicates identical rounded targets. `DualArcInput` logs are low-frequency (claim/recognition/commit/cancel/up), never per pointer move.

To collect diagnostics from a phone: `adb logcat -d -s DualArcInput MediaVolumeController`.

## Verification

### Pure JVM tests

- `ArcColorGestureRecognizerTest` — 16 tests: endpoints/top mapping, continuous left→right and right→left hue, taps, **immediate sub-touch-slop hue update**, outside/lower-half/centre rejection, inner-edge acceptance, **radial wobble across the old gap and over the volume track while retaining colour ownership**, collapse/leave cancellation, below-diameter wobble tolerance and rejection, second-finger cancel, endpoint wrap, names, HEX/ARGB round trips and progress↔hue mapping.
- `DualArcGeometryTest` — 6 tests: contiguous exclusive ownership across the whole usable radius range, exact midpoint boundary, no dead strip, rejection of centre/outside/lower half, short sloppy volume arcs crossing the old gap, recognition after a 25° arc, straight-chord rejection with radial tolerance disabled, and volume rejecting the colour side of the boundary.
- `ArcVolumeGestureRecognizerTest` (existing 15 tests) and `ManualHuePaletteTest` (4), `VisualizerAppearanceTest`, etc. continue to run unchanged/updated as needed.

**Full suite: 663 tests across 121 suites — 0 failures, 0 errors, 0 skipped** (656 from v4.7 plus 7 net new touch-reliability tests).

### On-device Compose tests

`ArcVolumeGestureInstrumentedTest` now runs **12 tests** on the API 35 `frm_vinyl_test` emulator through the real Compose pointer path and the real `MediaVolumeController`/DataStore:

1. Left→right upper arc raises media volume and leaves colour Automatic.
2. Right→left upper arc lowers media volume.
3. A straight horizontal chord changes neither volume nor colour.
4. Lower arc left→right selects cyan (≈180°) without changing volume.
5. Lower arc right→left walks the hue backwards (to ≈100°) without changing volume.
6. A tap on the lower arc selects its hue.
7. **A deliberately wobbly upper drag (0.70–0.94 R, crossing the old gap) still raises volume and leaves colour Automatic.**
8. **A deliberately wobbly lower drag (0.60–0.94 R, crossing over the volume track) still commits hue 200° and leaves volume unchanged.**
9. **Touches in the old gap now follow the nearest arc:** a tap at 0.760 R selects colour Cyan; after AUTO, a drag at 0.770 R changes volume only.
10. The accessible Automatic pill returns to artwork mode, re-enables artwork influence and keeps volume untouched.
11. Recreating the activity restores the persisted manual hue/readout.
12. With the volume gesture disabled, the upper region is inert but the lower arc still selects and persists a hue.

All 12 passed on the API 35 x86_64 emulator in the final run.

### Manual emulator runs with finger-like wobble (v4.8 debug build)

- **Sloppy volume:** down at 0.878 R, then moved from −160° to −20° while the radius wandered between **0.755 R and 0.935 R** (crossing the .764 R boundary and the old gap). `DualArcInput` logged `volume claimed r=0.878` and `volume recognised angle=10.0`; AudioService `STREAM_MUSIC` moved **9 → 10 → 11**, the final readout was **73%**, and the colour state stayed `AUTOMATIC / Artwork colours`.
- **Short volume arc:** a 40° top arc at 0.878 R moved `STREAM_MUSIC` **11 → 12** and the final volume **0.733 → 0.800** (recognition logged at 10°).
- **Sloppy colour:** down at 0.650 R, then moved from −150° to −60° while the radius wandered between **0.58 R and 0.92 R** (repeatedly over the volume track and the old gap). `DualArcInput` logged `colour claimed r=0.649 hue=49.9` and `colour committed hue=199.9`. The panel showed **AZURE / #2CB0F2**, volume stayed **73%**, and the AudioService `setStreamVolume` log count was **20 before and 20 after** the gesture.
- The earlier v4.7 runs still evidence the palette plumbing: manual cyan recoloured the real home-screen widget for `frmusic_long_animation`, stayed cyan on the next track, and AUTO produced different artwork-derived palettes (gold for `frmusic_vinyl_test`, coral/indigo for `Midnight Drive`). Those screenshots remain in docs and the code path is unchanged.

| What | Evidence |
| --- | --- |
| Panel after a sloppy volume drag | [emulator-dual-arc-v48-wobbly-volume.png](emulator-dual-arc-v48-wobbly-volume.png) — 73%, AUTO untouched |
| Panel after a sloppy colour drag | [emulator-dual-arc-v48-wobbly-colour.png](emulator-dual-arc-v48-wobbly-colour.png) — AZURE / #2CB0F2, 73% unchanged |
| Manual cyan panel (appearance) | [emulator-dual-arc-manual-cyan.png](emulator-dual-arc-manual-cyan.png) |
| Automatic panel | [emulator-dual-arc-auto.png](emulator-dual-arc-auto.png) |
| Now Playing recoloured | [emulator-dual-arc-now-playing-cyan.png](emulator-dual-arc-now-playing-cyan.png) |
| Actual widget in Manual | [emulator-dual-arc-widget-manual-cyan.png](emulator-dual-arc-widget-manual-cyan.png) |
| Actual widget in Automatic | [emulator-dual-arc-widget-auto-artwork.png](emulator-dual-arc-widget-auto-artwork.png) |

## Not verified / remaining limitations

- **No physical Motorola Edge 50 Fusion was connected for this work.** All runtime checks above are on the Android 15 / API 35 `frm_vinyl_test` x86_64 emulator. Real-finger feel, Motorola touch-slop/density behaviour, haptics, OEM launcher widget refresh timing and curved-edge touches still need the physical phone. The v4.8 changes specifically address real-finger radial wobble and short-arc responsiveness but cannot be physically proven here.
- AppWidget hosts (including Motorola's launcher) cannot deliver arbitrary continuous curved drags to RemoteViews/Glance. The widget only **opens** the dual-arc activity from its upper ring; neither arc runs directly inside the widget. This is unchanged and intentionally not claimed otherwise.
- The dedicated panel intentionally always shows its volume and colour readouts; the `Volume progress indicator` setting now only governs the Now Playing overlay. The panel remains open until outside tap/Back.
- The real media stream is quantised by Android; the readout reflects the actual stream value, not a free-floating digital slider. Default 20% per 180° gives coarse steps on a 15-step stream (see note above).
- Large system font scales, split-screen/multi-window, foldable/wear form factors, TalkBack traversal beyond the added semantics, and third-party launchers were not exercised.
- Automatic mode still depends on the existing artwork extraction and cache; this work did not replace that pipeline.
- **This release does not add any feature that downloads copyrighted songs from unlicensed sites.** The requested Spotify bulk-download capability was not implemented. A compliant playlist-import feature would need an authorized metadata source and downloads only from user-owned or licensed sources.

## Files

- `app/src/main/java/com/unshoo/pixelmusic/data/volume/ArcColorGestureRecognizer.kt` — dual geometry/ownership classifier, dual volume config, pure absolute colour recognizer, hue names/HEX.
- `app/src/main/java/com/unshoo/pixelmusic/data/volume/ArcVolumeGestureRecognizer.kt` — optional max tracking radius; default in-player behaviour unchanged.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/volume/DualArcControlLayer.kt` — exclusive target classifier pointer handler, Canvas, readouts, AUTO pill, volume buttons, `DualArcInput` logs.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/volume/ArcVolumeActivity.kt` — entry activity, baseline capture, coalesced persistence, widget refresh broadcast.
- `app/src/main/java/com/unshoo/pixelmusic/data/model/VisualizerAppearance.kt` — manual preset, hue field, sanitising, studio preset list.
- `app/src/main/java/com/unshoo/pixelmusic/data/visualizer/MusicVisualizerEngine.kt` — manual-hue palette branch.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/GestureVolumeControlSection.kt` — settings entry button and guidance.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/VisualizerColorSettings.kt` — studio keeps its own preset list; manual label.
- `app/src/main/res/values/strings_presentation_batch_f.xml` — dual-arc strings.
- Tests: `ArcColorGestureRecognizerTest.kt`, `DualArcGeometryTest.kt`, `ManualHuePaletteTest.kt`, `VisualizerAppearanceTest.kt`, `ArcVolumeGestureInstrumentedTest.kt`; `MusicVisualizerEngineTest` and `ArcVolumeGestureRecognizerTest` remain green.

## Physical-device checklist (Motorola Edge 50 Fusion)

1. Open the panel from the widget's upper ring (or Settings → Gesture Volume Control → Open dual arc control panel).
2. Trace the upper arc left→right and right→left **naturally, without trying to keep your fingertip on the paint**: volume should change reliably in short arcs and not revert mid-drag when your finger drifts.
3. Trace the lower rainbow arc both directions and tap a shade: hue/HEX/knob must change immediately, including tiny adjustments.
4. Confirm a sloppy lower drag that wanders over the outer track does not change volume; a sloppy upper drag that wanders inward does not change colour.
5. Touch near the midpoint between the arcs (the old gap): it should choose the nearer control — below it colour, above it volume — never both.
6. Use two fingers: the first claimed gesture cancels and the prior mode/hue returns; neither arc should fight the other.
7. Select Manual, switch songs and restart the app: colour persists and the widget/Now Playing stay on it. Tap AUTO and play another song: artwork colours return and update per song.
8. Disable the volume gesture in Settings: colour still works, outer volume region is inert, volume buttons look disabled.
9. Try it during background playback.
10. If any gesture still fails, collect `adb logcat -d -s DualArcInput MediaVolumeController` and a screen recording. The log shows which region the down touch hit, which arc claimed it, and why/when it committed or cancelled.
