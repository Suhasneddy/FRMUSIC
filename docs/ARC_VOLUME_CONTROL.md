# FRMUSIC v4.6 — Arc Volume Control

> **v4.7/v4.8 update:** the dedicated volume-only panel has been replaced by the **Dual Arc Control System** documented in [DUAL_ARC_CONTROL.md](DUAL_ARC_CONTROL.md). The shared upper-arc gesture recognizer, baseline-relative volume mapping, sensitivity curves, haptics and Now Playing overlay described here are unchanged. On the dedicated panel the upper volume arc shares a single pointer handler with the lower colour arc and no longer auto-closes 1.15 s after a gesture. **v4.8 additionally replaces the narrow radial bands and dead gap with one contiguous exclusive touch area, ignores radial wobble once a finger is owned, removes the colour touch-slop delay and starts volume recognition after a 10° arc; see the v4.8 touch-reliability section in that document.** The colour arc stays usable when the volume gesture is disabled. The v4.6 evidence below remains valid for the in-player gesture that is still present.

The **Gesture Volume Control** adds an upper-semicircle volume dial to the existing vinyl turntable while preserving the v4.5 widget redesign. It lives on the real Compose Now Playing surface; the Glance home-screen widget opens the same dial through a lightweight, palette-matched activity because standard AppWidget hosts cannot receive a continuous curved drag path.

![Volume arc indicator during a real Now Playing gesture](emulator-now-playing-arc-volume.png)

## User behaviour

- **Increase:** start in the upper-left part of the outer arc and trace clockwise over the top toward the upper-right.
- **Decrease:** start in the upper-right and trace the same arc counter-clockwise toward the upper-left.
- The active upper arc fills according to the real current media volume, with an endpoint knob and a small **Volume NN%** pill.
- The indicator is separate from the radial spectrum. It is drawn over the stationary outer ring; vinyl/spectrum geometry is unchanged.
- On release, the last volume stays. The in-player highlight fades over 520 ms. On the v4.7 dual-arc panel, the panel stays open until an outside tap/Back (it is no longer auto-dismissed mid-session).
- A straight horizontal chord, vertical swipe through the middle, short movement, touch outside the upper annulus, multi-touch, radial drift or centre crossing never changes volume. If a recognised gesture later leaves the allowed band, the baseline volume is restored.

### Home-screen widget

**Tap the top of the widget's vinyl ring** (the hidden upper-arc touch target) to open the dual-arc activity. The activity carries the current widget palette from the widget state, so the dial has the same midnight disc, ring, highlight and warm text colours. The v4.7 panel provides:

- the same upper-arc volume gesture and live percentage on the outer band;
- an inner rainbow colour arc, Automatic reset pill and live hue/HEX readout ([DUAL_ARC_CONTROL.md](DUAL_ARC_CONTROL.md));
- accessible 48 dp **Decrease volume** / **Increase volume** buttons (one system media step each);
- a "Tap outside or press Back to close" hint.

The widget itself cannot run the curved recognition path in RemoteViews/Glance. This is a platform limit, not a delayed drag. No accessibility-service, overlay, root or special permission is requested. The upper-ring touch target is invisible so the existing circular composition is preserved.

## Gesture recognizer

Pure Kotlin: `data/volume/ArcVolumeGestureRecognizer.kt`.

All geometry is measured from the circular player centre `(Cx, Cy)`; the circle uses one radius. The recognizer never infers direction from horizontal distance. It converts each sample to an angular position using `atan2(y - Cy, x - Cx)` and accumulates the shortest signed angular increment. In Android screen coordinates the upper arc runs from `-180°` (left) through `-90°` (top) to `0°` (right); increasing angle is left→right and increases volume. Incremental shortest-arc deltas prevent a `±180°` branch crossing from being mistaken for a full revolution.

### Recognition rules

| Rule | Default |
| --- | --- |
| Pointer count | exactly one finger; second finger cancels |
| Start region | upper half (2% radius wobble tolerance), radius 0.64–0.99 × stage radius |
| Radial deviation after down | ≤ 17% of the radius latched at pointer-down |
| Minimum arc radius during motion | 0.50 × stage radius (crossing centre/controls rejected) |
| Minimum angular travel | 45° |
| Full gesture arc | 180° |
| Direction consistency before acceptance | ≥ 70% of accumulated travel agrees with the net direction |
| Minimum path curvature | 12° of accumulated tangent turn, matching the net direction |
| Touch slop | actual path length must exceed `ViewConfiguration.touchSlop` |
| Per-sample angle jump guard | 65° max, rejecting teleport-like discontinuities |

The tangent-turn requirement is the key anti-chord check. A straight left→right swipe across the top can change polar angle, but its direction of travel does not rotate like a real arc; it is rejected. Once a gesture is accepted, reversal immediately moves the signed displacement — and therefore volume — back the other way. It does not snap or require a new touch.

The upper arc is a dedicated touch region: when a pointer-down is accepted there, the recognizer consumes that gesture so the carousel/sheet does not steal it. Touches elsewhere in the Now Playing cover retain the existing carousel/sheet drag behaviour. Playback controls are below the visualizer stage and are never part of the overlay.

### Tuning

Thresholds are public fields on `ArcVolumeGestureConfig`; the defaults above are the starting point and can be tuned on a physical device without touching integration code.

## Volume ownership and mapping

The app already exposes the system media-stream volume in Equalizer (`AudioManager.STREAM_MUSIC`). That path is now centralized in `@Singleton MediaVolumeController` and shared by:

- EqualizerViewModel (`systemVolume` and its `setSystemVolume`),
- the Now Playing upper-arc overlay,
- the widget-launched Arc Volume activity (arc + step buttons).

It uses `getStreamMinVolume`/`getStreamMaxVolume` and `setStreamVolume(..., 0)`; FRMUSIC's own gesture feedback is the visual UI. The controller de-duplicates repeated rounded targets and returns the actual fraction after the system step. This is reusing the existing FRMUSIC volume control without creating a second persistent volume state. It does not touch ExoPlayer's `volume` property, which is owned by ReplayGain and crossfade ramps, so normalization is unaffected. The controller exposes a single `StateFlow<Float>`, refreshed when a surface opens and updated synchronously by both Equalizer and gesture surfaces.

### Delta calculation

`data/model/GestureVolumeSettings.kt` contains the pure mapping:

- Baseline = system media volume when the pointer goes down.
- Signed displacement = accumulated angle / 180°, clamped to −1..+1.
- Default sensitivity is linear and the default full-arc amount is 20 percentage points. Quarter/half/three-quarter/full arcs therefore add 5/10/15/20 points at the default.
- Sensitivity Low/Medium/High uses a `p^1.35` / linear / `p^0.72` curve for partial arcs; every curve maps 0→0 and a complete arc→100% of the configured amount.
- Full-arc options: 10, 20, 30, 40, 50 percentage points.
- Target = `(baseline + delta).coerceIn(0, 1)`. Mixing never accumulates rounding error, a 90% start plus an increasing arc clamps at 100%, and a reversal recalculates from the same baseline.
- Disabled gestures return the baseline unchanged. Invalid/non-finite values are handled without crashing.

The system's discrete stream steps are reflected in the readout/arc; deduplication ensures no redundant stream changes. Haptic ticks occur on recognition, on each 5-point target band change, and when reaching 0%/100%; not on every pointer event.

## Visual feedback

`presentation/components/ArcVolumeGestureOverlay.kt` drives the shared layer.

- Draws a dim upper track at the existing outer-ring radius (`0.878R`) and a brighter rounded progress arc from the left seam clockwise for the current volume fraction; colour blends the song palette's highlight and ring. A small knob marks the current endpoint. The track is alpha 0 when idle and fades in over 150 ms.
- The pill shows the palette icon, cream text and `Volume NN%` over a translucent background-deep capsule. It is positioned inside the upper vinyl area in Now Playing (`-0.36R` from centre), clear of the album label, title, artist, tonearm and controls, and does not modify bar positions. In the dedicated widget dial it sits at the centre with a larger type size.
- The arc and pill fade to zero over 520 ms after release.
- Settings can disable the indicator entirely; the gesture still changes volume. The widget dial then shows just its base dial, static "Volume control" label, hint and step buttons.
- Haptic feedback uses Compose's `TextHandleMove` and respects the enable switch.

## Settings

Settings → **Gesture Volume Control** (added as a compact section beside Vinyl visualizer):

1. **Arc volume gesture** — enable/disable (default on).
2. **Gesture sensitivity** — Low / Medium / High (default Medium).
3. **Volume change per full arc** — 10 / 20 / 30 / 40 / 50 points (default 20).
4. **Haptic feedback** (default on).
5. **Volume progress indicator** (default on).

These persist in the existing settings DataStore under `gesture_volume_*` keys, independent of visualizer colour settings. Settings changes are picked up by both Now Playing and the widget dial; no database write happens during pointer movement.

## Fix included from the supplied Motorola recording

The supplied WhatsApp recording showed the circular widget at a compact size with only the centred Play/Pause button. The v4.5 responsive rule hid Previous/Next on smaller allocations because song text was present. This version:

- always shows **Previous / Play-Pause / Next** whenever a track exists and the circular allocation is at least 150 dp (the reported placement is about 175 dp);
- hides the in-widget song text in that compact range so the three controls fit inside the platter and stay below the spectrum start radius; the expanded layout (≥260 dp) still shows title + artist;
- keeps the single play/open-app control for allocations below 150 dp, where three usable controls cannot fit;
- uses `widgetShowsThreeControls()` / `widgetShowsSongText()` pure helpers with regression tests at 149/150/175/259/260 dp.

No controls were removed from the playback service; widget actions still route through the existing MediaSession/MusicService.

## Files

- `data/model/GestureVolumeSettings.kt` — settings model, sensitivity curves and pure volume mapping.
- `data/volume/ArcVolumeGestureRecognizer.kt` — pure angular/path recognizer.
- `data/service/MediaVolumeController.kt` — shared system media-stream controller.
- `presentation/components/ArcVolumeGestureOverlay.kt` — gesture layer, feedback drawing, Hilt dependency lookup, Now Playing overlay wrapper.
- `presentation/volume/ArcVolumeActivity.kt` — lightweight widget-launched arc dial + palette extras.
- `presentation/components/GestureVolumeControlSection.kt` — settings UI.
- `presentation/components/VinylVisualizerArtwork.kt` — attaches the overlay to the foreground turntable.
- `presentation/viewmodel/EqualizerViewModel.kt` — reuses `MediaVolumeController`.
- `presentation/viewmodel/SettingsViewModel.kt`, `data/preferences/UserPreferencesRepository.kt` — persist gesture settings.
- `ui/glancewidget/CircularVisualizerWidget.kt` — compact Previous/Next fix and invisible upper-ring entry target.
- `AndroidManifest.xml` — translucent, non-exported `ArcVolumeActivity`.
- `res/drawable/widget_volume_touch_target.xml` — transparent touch-target drawable.
- Tests: `data/volume/ArcVolumeGestureRecognizerTest.kt`, `presentation/volume/ArcVolumeGestureInstrumentedTest.kt`, and added widget threshold tests.

## Verification on Android 15 emulator

Device: Pixel 6 AVD `frm_vinyl_test`, Android 15 / API 35, x86_64, 1080×2400 @420 dpi, host GPU.

- **Pure JVM tests:** full suite **634 tests across 118 suites, 0 failures, 0 errors, 0 skipped.** The 14 new arc tests cover left→right increase, right→left decrease, below-threshold cancellation, start region, radial-band cancel, tangent-curvature chord rejection, vertical swipe rejection, reversal sign change, multi-touch rejection, touch slop, baseline/limit clamping and sensitivity curves; one further widget test covers the compact three-control threshold.
- **Instrumentation tests:** 3 tests passed on the emulator, driving the real Compose pointer path on `ArcVolumeActivity`:
  - left→right arc changed real `STREAM_MUSIC` volume upward;
  - right→left arc changed it downward;
  - straight horizontal swipe across the top left volume unchanged.
- **Now Playing real gesture check:** during active playback, a finger-down arc on the full player produced the fill arc, cursor knob and `Volume 60%` pill above the artwork ([emulator-now-playing-arc-volume.png](emulator-now-playing-arc-volume.png)). `adb shell dumpsys audio` logs the same gesture moving `STREAM_MUSIC` index 7→8→9→10 while the finger was down; the final value persisted after release.
- **Widget volume entry-check:** after installing the debug APK and placing **FRMUSIC Signature Vinyl** on the Pixel launcher, tapping the top of the widget opened `presentation.volume.ArcVolumeActivity` (focus dump confirmed it), showing the palette-matched dial at [emulator-arc-volume-dial.png](emulator-arc-volume-dial.png). The transparent touch target was verified not to add any visible glyph after replacing an initial vector that rendered visibly.
- **Step-button check:** the dial's accessible **Increase volume** button changed the AudioService `STREAM_MUSIC` index 11→12, confirming that the shared `MediaVolumeController` path also works outside pointer gestures.
- **Compact widget fix:** unit tests cover the 149/150/175/260 dp decisions; the actual emulator placement is the larger Pixel launch size, so a 175 dp resize was not reproduced on this emulator.

### Not physically verified

No Motorola Edge 50 Fusion was connected during this work (`adb devices` shows no physical device). Therefore the following still require the Motorola run:

- real-finger feel and threshold tuning at 175 dp,
- system stream step behavior on that OEM ROM,
- haptic strength,
- five-song/provider regression playback,
- frame rate/battery use while the widget stays on the home screen,
- Arc action from the widget upper ring on that launcher.

Use the attached arm64 debug APK and the checklist below.

## Motorola test checklist

1. Install `FRMUSIC-v4.6-signature-vinyl-arm64-v8a-debug.apk` (pre-release, installs beside stable FRMUSIC as **PixelMusic [D]**).
2. Confirm a compact widget (about 2×2/175 dp) now shows **Previous**, **Play/Pause**, **Next** with no title collision.
3. Tap the top of the widget ring → arc dial opens over the home screen; slide left→right and right→left; observe volume and percentage; tap outside/Back to close.
4. Play a track and open the full player; trace the upper-left→upper-right and reverse arcs; verify highlight, knob, percentage, haptic ticks and fade-out.
5. Test 25%, 50%, 75%, 100% arcs and start-near-zero/near-max clamping.
6. Negative tests: tap, straight horizontal swipe, vertical swipe, start below the centre, start too close to centre, leave the radial band, use two fingers.
7. Regression: vinyl rotation, spectrum, previous/play/next, tonearm, queue, background playback, Equalizer volume slider after gesture.
8. Settings → Gesture Volume Control: disable gesture (no volume change), sensitivity Low/High, full-arc 10–50, disable haptics/indicator; confirm persistence after process restart.
9. Capture an actual screen recording while playing and send the logs: `adb logcat -d -s FRMUSICWidgetError MediaVolumeController`.
