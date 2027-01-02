# FRMUSIC Signature Vinyl 4.0 — audit, implementation and verification

_Last updated: 2026-01-02 (Asia/Calcutta). Scope: the circular home-screen widget, the shared visualizer engine, the Now Playing foreground visualizer, user color customization and the playback paths those features touch._

> v4.6 follow-up: the Arc Swipe Volume Control, its widget entry point, and the compact-widget Previous/Next fix are documented in [ARC_VOLUME_CONTROL.md](ARC_VOLUME_CONTROL.md). The physical Motorola test remains outstanding there as well.

> v4.7 follow-up: the dedicated volume dial is now the two-arc **Dual Arc Control System** (outer volume arc + inner continuous colour selector with Automatic/Manual mode) documented in [DUAL_ARC_CONTROL.md](DUAL_ARC_CONTROL.md). It has 656 passing JVM tests and 10 passing API 35 emulator Compose tests, including the real media stream and persisted manual palette. **The Motorola Edge 50 Fusion physical-device checks remain outstanding.**

> v4.8 follow-up: real-device reports that the v4.7 dials ignored finger arcs were traced to overly strict radial cancellation, a dead touch strip between the arcs, a colour touch-slop delay and a 45° volume activation threshold. v4.8 introduces a contiguous exclusive touch partition, forgiving radial tracking, immediate colour updates and faster volume recognition, with wobbly-gesture unit/on-device tests and `DualArcInput` diagnostics. See the v4.8 section of [DUAL_ARC_CONTROL.md](DUAL_ARC_CONTROL.md). The list/unit/instrumentation counts and evidence there are updated. **Motorola physical verification is still outstanding (no device connected).**

## Status at a glance

| Area | Status |
| --- | --- |
| Turntable widget + shared engine implementation | **Implemented** |
| Per-song palette and deterministic animation profile | **Implemented** |
| User palette presets + seven custom color channels | **Implemented** |
| In-app Now Playing foreground visualizer | **Implemented** |
| Full JVM unit suite | **Passed** — 619 tests / 117 suites, 0 failures, 0 errors |
| Android instrumentation renderer test | **Passed** on API 35 emulator — 1 test |
| Debug APK | **Built** — arm64-v8a, armeabi-v7a and universal; published as a [GitHub pre-release](https://github.com/Suhasneddy/FRMUSIC/releases/tag/signature-vinyl-4.5) |
| Emulator runtime (Pixel 6 AVD, Android 15 / API 35) | **Verified** — in-app visualizer, launcher widget placement, playback, pause settle, cold-start Play |
| Motorola Edge 50 Fusion physical verification | **Not verified** — no physical device was connected (`adb devices` returned no devices) |

The build and emulator evidence does **not** satisfy the physical-device acceptance items on its own. The Motorola run remains an explicit open item; see the checklist below.

## 1. Original implementation audit

The existing circular widget was a Glance `Image` backed by `NeonRadialRenderer`. The legacy engine produced 26–35 thick capsule rays around an artwork disc that occupied 56.5% of the radius; the palette was a gold/mint “neon” scheme with only an artwork tint. There were no vinyl grooves, no turntable platter, no tonearm, no fixed-dimension label area, and no per-channel color editor.

`MusicService` already supplied true audio bands and a 10 Hz widget update loop. Two important problems were found in that loop:

1. Each frame wrote the complete `PlayerInfo` (including artwork bytes) into the Glance DataStore before calling `update()`. That meant ten JSON serializations plus artwork writes per second while playing.
2. The legacy in-app `VinylVisualizerArtwork` read elapsed time/rotation in composition, so the Compose player could recompose every frame in addition to drawing.

The preserved regression area was also checked: `cleanWidgetTitle()` uses the existing compiled regex list and an empty-string fallback; `PlayerInfoStateDefinition` still recovers corrupt state with an empty `PlayerInfo`. Those behaviors were carried into the new layout rather than reimplemented ad hoc.

## 2. Implementation summary

### 2.1 Geometry and circular scaling

- `MusicVisualizerEngine` owns one radial coordinate system (fractions of the half-size). Key constants: safe radius 0.955, glass boundary 0.946, stationary ring 0.878, spectrum clip 0.862, spectrum start 0.610, bar end limit 0.824, platter 0.535, vinyl 0.455, label artwork 0.185. The complete table is in [VISUALIZER.md](VISUALIZER.md).
- The widget computes `D = min(availableWidth, availableHeight)` and draws a square `D × D` bitmap centred in the allocation. Canvas circles use a single radius; there is no independent H/V scale.
- The Now Playing Compose wrapper uses `BoxWithConstraints`, takes `min(maxWidth, maxHeight)`, and hosts a square `size(side)` composition. The artwork circle is therefore not stretched in a rectangular parent.
- The global safe clip is applied to the entire renderer. The spectrum has an additional `.862R` circular clip; caps and blur are bounded analytically before drawing, and the clip is the hard guarantee. Tests verify the glow envelope against the clip and the ring’s inner edge.
- Animated frame analysis on the emulator found zero changed pixels outside the safe circle and zero changes on the stationary outer ring while the label, vinyl and spectrum were moving.

### 2.2 Vinyl rotation and playback states

- Rotation is a separate state (`angleDegrees`, `angularVelocityDegreesPerSecond`) shared by the widget and the in-app player. Target velocity is `360° / rotationPeriodSeconds` in the clockwise direction; default is 20 s. Acceleration and deceleration use first-order easing.
- Only the groove/glint layer and the circular label artwork rotate. The background, platter base, spectrum, tonearm, outer rings, outer hardware, text and controls are drawn independently or as native non-rotating elements.
- The service integrates rotation from real elapsed monotonic time. `spectrumElapsedMs` is a separate clock that advances only while playing. Pausing therefore freezes bars while the record can still ease to rest; resuming continues both clocks without a reset jump.
- Angle is kept modulo 360° and is not reset on a track change. A track change starts a 1.2 s morph for geometry/palette/artwork while the vinyl keeps its current angle. No playing track leaves the disc still.
- The canvas is square and centred; the in-app outer compsable pins the visualizer to a square `min(width,height)` stage.

### 2.3 Radial spectrum and travelling wave

- Every song gets 56–64 bars, uniformly spaced, drawn as rounded radial strokes. Bar start jitter is small and deterministic.
- Length is a bounded blend of the type-specific waveform, a coherent multi-frequency trait, per-bar DNA, audio-band boost and a Gaussian travelling lobe. The lobe rotates clockwise and wraps continuously, with a secondary weaker lobe. Bar color shifts toward the song highlight under the lobe.
- The song types remain Serene, Pulse, Storm, Bounce, Groove, Cinematic and Signature, but the old tilt/spark capsule behaviour was removed. Bars never tilt outside the radial system and never spawn detached sparks.
- 48–72 bar regression requirement is covered by tests; actual counts are 56–64.

### 2.4 Real audio-analysis vs deterministic animation

Real analysis is the existing `AudioSpectrumAnalyzerProcessor` pass-through Media3 `AudioProcessor`; it derives smoothed bass/midrange/treble levels from PCM16/PCM-float playback and publishes them at roughly 24 Hz. It does not request microphone input, create another player, or alter the audio source architecture.

- Bass is mapped near the right seam of the circle, midrange to the top/bottom shoulders and treble toward the left seam via a symmetric frequency-position mapping.
- Each bar receives a bounded boost from its band only while `isPlaying` is true and the app is not in battery-saving mode. The bands are not persisted per frame.
- When no fresh analysis is available the deterministic track-seeded choreography still moves; the UI note and docs call this out. The emulator test used generated WAV/MP3 content through the real player, so the normal playback path and snapshot behaviour were exercised.

### 2.5 Per-song colours and identity

- `VisualizerProfile` remains deterministic from the supplied stable identifier or the `artist|title|album|artworkUri` fallback. It seeds bar count, waveform phase, accent placement, amplitude, speed and a base palette family.
- Eight curated families exist: Violet Nebula, Magenta Pulse, Golden Hour, Teal Glass, Amber Ember, Rose Quartz, Emerald Mist and Ice Cyan. Genre type limits the family choice; the track seed selects within it.
- When artwork colors are enabled, `WidgetArtworkPalette` decodes a 96 px sample, runs AndroidX Palette, selects up to four swatches and caches the result per byte-array instance with an identity check. Swatches are lifted/harmonised into readable spectrum/ring/control values; dark, grey or transparent swatches fall back to the song palette.
- A track change carries the previous profile and, in the widget, previous artwork bytes. Palette/artwork crossfade and bar geometry interpolate over 1.2 s. The previous artwork field is transient and cleared when the morph finishes.
- The Now Playing screen passes ColorSchemeProcessor’s primary/secondary/tertiary swatches into the Compose renderer and relies on Coil’s existing 350 ms artwork crossfade.

### 2.6 User customization — “Vinyl color studio”

Settings → Vinyl visualizer → **Widget colors & style** opens a dialog shared by the widget and Now Playing palette pipeline.

- **Song artwork** (Auto): the default per-song palette.
- **Eight named presets**: Violet Nebula, Magenta Pulse, Golden Hour, Teal Glass, Amber Ember, Rose Quartz, Emerald Mist and Ice Cyan.
- **Custom**: entering Custom seeds all channels from what the studio currently shows. The seven independently editable channels are Background, Spectrum start, Spectrum mid, Spectrum highlight, Outer ring, Play button and Title/artist text.
- Channel editing opens an RGB slider picker with a live swatch, hex readout and quick colors. A light custom background automatically switches default text to dark ink for contrast.
- **Reset to song colors** restores Auto. Preset switches clear stale custom channels; switching from Auto to Custom retains song-aware fallbacks if a user edits only one channel.
- Preferences persist as `visualizer_customization_v1` JSON in the existing settings DataStore and are mirrored on `PlayerInfo.visualizerOptions` for Glance. A local `ACTION_VISUALIZER_SETTINGS_CHANGED` broadcast refreshes a placed widget even when the service is not running.
- The studio includes a live mini turntable preview rendered with the chosen palette.

### 2.7 Widget host implementation and honest limits

The circular widget remains a **Glance** app widget, because the existing app already integrates state/actions that way. Android launchers do not guarantee 60 FPS custom canvas drawing inside an AppWidget. The implementation is therefore a bounded **10 Hz frame loop** while motion is active, driven by the existing foreground playback service. No WorkManager one-second loop, AlarmManager polling or new animation-only service was added.

The initial attempt to keep per-frame frames only in a map exposed a Glance 1.3 session detail: `.update()` alone did not re-run `provideGlance` once a session existed, so the rendered widget froze after its first frame. The final implementation stores each live frame in a snapshot-observable `MutableState` slot (`CircularWidgetFrameStore.frameState(id)`), read by the Glance composition alongside `currentState<PlayerInfo>()`. Frame writes invalidate the existing composition without DataStore I/O. Durable state is written when a track/preference changes or when motion settles, after which the transient slot is cleared.

Performance and reliability measures in the final path:

- Glance DataStore no longer receives artwork-sized JSON at 10 Hz.
- Adaptive bitmap side 320–576 px (512 default); the old fixed 512 px path was replaced with size-aware sampling.
- Decoded artwork uses the existing 4 MB LRU (`AlbumArtBitmapCache`); palette extraction is cached separately.
- Groove paints are reused; dynamic paints are shared per pass.
- The in-app visualizer now reads elapsed time, bands, transition progress, palette evolution and rotation state only in draw/graphics-layer phases; `canAnimate` no longer reads rotation velocity during composition.
- Animation starts only for enabled motion layers and stops when playback pauses and rotation settles, when battery saving is on, when both motion layers are off, or when a transition finishes. With no circular widget placed while playing, the loop idles at 1 Hz and stops as soon as motion is no longer requested.
- `AudioSpectrumSnapshot` and the existing audio pipeline are untouched.

**Limits that remain:** update cadence and frame coalescing are launcher-controlled; a launcher may freeze/throttle background widgets; AppWidget frames are bitmaps rather than a guaranteed 60 FPS surface; animated frames require the playback service to be alive for active playback. When the service is not running the widget shows the last durable state. These are documented rather than hidden behind a 60 FPS claim.

### 2.8 Playback reliability fixes from emulator validation

The cold-start validation uncovered a real existing race when a widget transport action starts a destroyed service:

- `onStartCommand` ran before `restorePlaybackQueueSnapshotIfNeeded()` completed. The restore then overwrote the widget’s `playWhenReady` toggle. The temporary foreground cleanup could also stop the service before restore finished.
- Fix: transport actions arriving before snapshot restore completes (`PLAY_PAUSE`, `NEXT`, `PREVIOUS`) are queued and applied after restore; the temporary foreground is held during that handoff. If the action was Play at a saved end-of-track, the player seeks to 0 and starts from the top.
- A short post-Play guard restarts once if a restored track that was still buffering lands immediately on `STATE_ENDED` because its duration was unknown when Play was applied.
- On the emulator, cold-start widget Play went from “state STOPPED at 00:18, nothing plays” to `PLAYING position=0` after the fix.

No new ExoPlayer, MediaSession, provider, migration or equalizer path was introduced. `AudioSpectrumAnalyzer`, background playback and provider code are otherwise untouched.

### 2.9 Regression safety and edge cases

- `cleanWidgetTitle()` retained; titles containing bracketed metadata or source labels are cleaned and empty titles are safe.
- New `fitWidgetTitle()` performs controlled ellipsis only when the character budget for the actual widget width, font scale and font size is exceeded. `Text` remains single-line with no uncontrolled wrapping. The long-title budget is tested.
- Missing artist, missing artwork, invalid artwork bytes and missing title are guarded. Album decode and palette extraction catch failures, log a warning and fall back to the placeholder label and song palette.
- State additions (`spectrumElapsedMs`, `albumName`, transition artwork bytes, `WidgetVisualizerOptions`) have JSON defaults; unit tests decode a legacy-shaped JSON object and verify safe defaults.
- A corrupt Glance state file is replaced with empty `PlayerInfo` by the existing `PlayerInfoStateDefinition`.
- API 30+ compatibility is preserved: no new dependency or API above the existing code base; Compose/Glance/media3 versions were not changed.

## 3. Files and modules changed

New:

- `app/src/main/java/com/unshoo/pixelmusic/data/model/VisualizerAppearance.kt`
- `app/src/main/java/com/unshoo/pixelmusic/ui/glancewidget/SignatureVinylRenderer.kt`
- `app/src/main/java/com/unshoo/pixelmusic/ui/glancewidget/WidgetArtworkPalette.kt`
- `app/src/main/java/com/unshoo/pixelmusic/ui/glancewidget/CircularWidgetFrameStore.kt`
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/VisualizerColorSettings.kt`
- `app/src/androidTest/java/com/unshoo/pixelmusic/ui/glancewidget/NeonVisualizerPreviewTest.kt` (updated to the new renderer)
- `app/src/test/java/com/unshoo/pixelmusic/data/model/VisualizerAppearanceTest.kt`
- `app/src/main/res/drawable-nodpi/widget_preview_signature_vinyl.png`
- `docs/widget-preview-signature-vinyl.png`
- `tools/render_signature_vinyl_preview.py`

Modified:

- `data/visualizer/MusicVisualizerEngine.kt` — full replacement of the neon-ray engine with the circular vinyl/spectrum model.
- `data/model/PlayerInfo.kt` — widget transport fields and options.
- `data/preferences/VisualizerSettings.kt`, `UserPreferencesRepository.kt` — customization persistence.
- `data/service/MusicService.kt` — separate clocks, frame hand-off, settle persistence, settings broadcast integration, playback action deferral/guard.
- `ui/glancewidget/CircularVisualizerWidget.kt` — Glance layout, responsive controls/text, diagnostics/fallback.
- `ui/glancewidget/WidgetUpdateReceiver.kt` — settings-changed update path.
- Deleted `ui/glancewidget/NeonRadialRenderer.kt` (replaced by `SignatureVinylRenderer.kt`).
- `presentation/components/VinylVisualizerArtwork.kt` — Compose foreground renderer for Now Playing.
- `presentation/components/player/FullPlayerContent.kt` — passes primary/secondary/tertiary artwork colors.
- `presentation/screens/ExperimentalSettingsScreen.kt`, `presentation/viewmodel/SettingsViewModel.kt` — studio entry point, preset/custom/reset methods.
- `presentation/screens/LibraryScreen.kt` — platform-independent folder navigation path normalization (fixes the existing Windows-host test failure; harmless on Android).
- `app/src/test/java/com/unshoo/pixelmusic/presentation/screens/LibraryScreenFolderNavigationAnimationTest.kt` — mixed-separator regression case.
- `res/layout/widget_preview_circular_visualizer.xml`, `res/xml/circular_visualizer_widget_info.xml` — new preview asset; 4×4 target cell and resizable provider; `updatePeriodMillis=0`.
- `res/values/strings.xml`, `res/values/strings_presentation_batch_f.xml` — widget naming/description, visualizer copy, studio strings.
- `docs/VISUALIZER.md` — rewritten for Signature Vinyl 4.0.
- Deleted unused `res/drawable/widget_preview_circular_visualizer.xml`.

## 4. Tests and verification results

### 4.1 Unit suite

Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Result: **BUILD SUCCESSFUL** — 117 suites, **619 tests**, 0 failures, 0 errors, 0 skipped (XML test-result aggregate).

Focus additions include:

- 56–64 bar count, distinct angles, no tilt/sparks, deterministic track arrangement and unchanged arrangement on screen rotation irrelevant.
- Type mapping, same-type track differentiation, movement over time for all seven types.
- Audio bands boost assigned bars only while playing; paused bars ignore live bands.
- Every bar stays within start/end limits with caps and glow accounted for; spectrum clip < ring inner edge < boundary < safe radius.
- Artwork palette changes, contrast bounds, grey/transparent fallbacks, pinned named presets, custom-channel layering, light-background dark-text fallback.
- Travelling wave moves clockwise without a reset jump; 20-second rotation reaches 18°/s, eases on pause and preserves angle.
- Preset/channel sanitization, legacy JSON defaults, round-trip serialization, settings-to-widget option projection, frame-store isolation.
- Title cleanup and fitted ellipsis; empty and long titles.
- Existing `LibraryScreenFolderNavigationAnimationTest` now includes a Windows-separator case.

### 4.2 Instrumented renderer test

Run on the booted `frm_vinyl_test` API 35 emulator (Pixel 6 AVD, x86_64, 1080×2400, no physical device):

```powershell
.\gradlew.bat ':app:connectedDebugAndroidTest' `
  '-Ppixelplayer.enableAbiSplits=false' `
  '-Pandroid.testInstrumentationRunnerArguments.class=com.unshoo.pixelmusic.ui.glancewidget.NeonVisualizerPreviewTest'
```

Result: **BUILD SUCCESSFUL**, “Starting 1 tests … Finished 1 tests”. The test drew seven song-type frames, a 24-frame 100 ms animation strip and a mid-transition frame using the real Android bitmap renderer.

### 4.3 Runtime evidence on the API 35 emulator

Artifacts:

- [Actual Home-screen widget playing](emulator-widget-playing.png)
- [Actual widget paused](emulator-widget-paused.png)
- [Actual widget with embedded artwork and song metadata](emulator-widget-midnight-drive.png)
- [Actual Now Playing foreground visualizer](emulator-now-playing.png)
- [Actual widget screen recording (6 s requested; encoder produced 3.36 s, 32 frames)](vinyl-widget-emulator.mp4)

Observed:

- A 4×4 placement received **699×699 px = 266 dp** on this Pixel launcher at 420 dpi. The expanded layout appeared: title, artist, previous/play/next, full platter and tonearm. A compact single-play layout had previously been observed at the same launcher size under the old 280 dp threshold; the threshold was tuned to 260 dp so a normal 4×4 placement shows the complete player.
- Two frames 2 s apart during active playback changed **15,573 pixels** inside the widget bounds; after pausing and five seconds of settle, two frames 2 s apart changed **0 pixels**. In an earlier playing run, resume produced another frame difference before the short synthetic track ended.
- Region analysis of moving frames from a synthetic-test-track playback run:
  - label artwork: **2,050** changed pixels;
  - groove/vinyl annulus: **2,466**;
  - spectrum annulus: **10,578**;
  - stationary outer ring: **0**;
  - outside the safe circle: **0**.
- MP4 decode of the recording: H.264, 1080×2400, 32 frames over 3.36 s; sampled adjacent intervals changed between 528 and 6,397 pixels in the widget region. This is motion evidence, not only a static screenshot.
- In-app Now Playing (screenshot above) rendered the actual Compose version with circular spectrum, platter, label artwork/placeholder, tonearm, theme-aware controls and the existing metadata/controls layout.
- Cold-start sequence: after install, widget Play started the service with empty queue support; the restore race was found, fixed, rebuilt and re-tested. Final log sequence: restore snapshot `playWhenReady=false`, pending Play applied, end-of-track guard restarted at 0, media session reached `PLAYING position=0`.
- The original 10 Hz DataStore churn is gone: during the fixed animation run, only the Glance session worker start and state-boundary updates appeared; no per-frame DataStore update was issued by the service.

### 4.4 What was **not** verified

- **No Motorola Edge 50 Fusion was connected.** No physical installation, launcher size sweep, Motorola-specific throttling check, battery measurement, or physical screen recording was possible. The target-device acceptance items are therefore **not completed**.
- Only three synthetic audio files (WAVs and an MP3 with embedded artwork) were used; **five real songs across providers were not played** on the widget.
- Offline/online provider playbacks, YouTube Music, Spotify migration, queue/shuffle/repeat UX, equalizer/lyrics/notification controls, widget recreation after APK update and battery/CPU profiling were not all exercised on device. The JVM suite passed existing tests for those subsystems; that is not equivalent to device verification.
- Widget resizing was not swept through every cell configuration. Expanded (266 dp) and compact (same launcher size under the previous threshold) were observed; resize-mode is declared `horizontal|vertical` and the layout has a single compact breakpoint.
- The recording is 3.36 s rather than the 6 s requested; its frame content and timing were verified by MP4 decode. It shows emulator launcher behaviour, not Motorola launcher behaviour.

## 5. Wider application audit

A read-only source review across the non-visualizer screens found the app already has substantial healthy patterns: 288 lifecycle-aware `collectAsStateWithLifecycle` usages, Lazy/Paging lists with stable keys and skeletons, Coil/Painter fallbacks in `OptimizedAlbumArt` and `SmartImage`, a debounced request-ID-guarded search state holder, mutex/unique-work download management with retry bounds, and foreground playback owned by the existing Media3 service.

The visualizer work deliberately touched only shared paths that affect these screens (Now Playing renderer, playback service, settings). Two cross-cutting fixes came out of the audit/testing: the Now Playing recomposition cleanup and the folders-on-Windows separator fix. No large screen redesign was attempted.

High-confidence follow-ups found during the read-only audit (not changed in this pass):

1. **Daily-mix removal is session-only.** `DailyMixStateHolder.kt` removes a song only from the in-memory `StateFlow`; persisted IDs are rewritten only on regeneration and restored later, so removed tracks can return after restart. Persist removals atomically.
2. **Daily mix empty/error states.** `DailyMixScreen.kt` shows a spinner whenever songs are empty; when the whole library is empty, `_dailyMixSongs` can remain stale. Add loading/empty/error state and clear both mixes when needed.
3. **Error-as-empty in search/playlist/favorites.** `SearchStateHolder.kt` maps every exception to an empty result and has no loading state, so debounce/failed searches can show “No results”. `PlaylistViewModel.kt` maps exceptions to “not found”; favorites paging has no append-error/retry like songs/picker. Add explicit loading/error+retry and align paging behavior.
4. **Home eagerly creates streaming dashboard view models** just to read login state (`HomeScreen.kt`), and their init paths perform provider folder/sync work (`JellyfinDashboardViewModel`, `NavidromeDashboardViewModel`). Create them lazily when the sheet opens or gate init work.
5. **Eager non-UI collectors.** Review full-list collectors in `LibraryStateHolder.kt` alongside paginated data and stop collecting full playlist state in `DailyMixSection`/`DailyMixScreen` until the add-to-playlist sheet needs it.

These are useful next tasks, but they are separate from the Signature Vinyl acceptance scope and should get their own behavioral tests.

## 6. Motorola Edge 50 Fusion device acceptance checklist

Use the versioned arm64 APK from the [GitHub pre-release](https://github.com/Suhasneddy/FRMUSIC/releases/tag/signature-vinyl-4.5):

[FRMUSIC-v4.5-signature-vinyl-arm64-v8a-debug.apk](https://github.com/Suhasneddy/FRMUSIC/releases/download/signature-vinyl-4.5/FRMUSIC-v4.5-signature-vinyl-arm64-v8a-debug.apk)

```powershell
adb devices
adb install -r FRMUSIC-v4.5-signature-vinyl-arm64-v8a-debug.apk
adb logcat -c
# From the launcher: add FRMUSIC Signature Vinyl, enlarge to 4x4 (or the largest cell size).
# Play local and one streaming track; keep the home screen in front for the recording.
adb shell screenrecord --time-limit 20 --bit-rate 8000000 /sdcard/frmusic-signature-vinyl.mp4
adb pull /sdcard/frmusic-signature-vinyl.mp4
adb logcat -d -s FRMUSICWidgetError
```

Check and record:

- [ ] widget is circular at 4×4, 3×3/compact and one rectangular resize; no bars/glow outside the ring.
- [ ] title/artist upright and readable; no collision with controls; long title uses ellipsis.
- [ ] playing: label art and groove glints turn clockwise, spectrum animates independently, outer ring/tonearm stay still.
- [ ] pause: vinyl eases to rest, spectrum settles; resume: smooth continuation; no angle reset.
- [ ] five tracks: distinct palettes/profiles; return to a track restores identity; transitions do not flash.
- [ ] Song artwork / eight presets / Custom seven-channel editor changes a placed widget while paused and while playing; Reset restores Auto.
- [ ] cold widget Play after the app process is gone; next/previous; notification and media-button controls.
- [ ] offline local playback, online provider playback, YouTube Music and Spotify entry points still work.
- [ ] APK update then widget recreation; invalid/missing artwork and missing title do not crash; `FRMUSICWidgetError` log is empty of composition failures.
- [ ] capture a physical screen recording and log `adb shell dumpsys meminfo com.unshoo.pixelmusic.debug`/battery observations.

## 7. Known software limits

- The home widget is a Glance/RemoteViews bitmap at a service-driven 10 Hz cadence; launcher throttling/coalescing can reduce effective FPS, and no 60 FPS guarantee is made.
- Animation requires the playback service while playing; paused/idle widgets show their final durable frame. No standalone animation service or aggressive polling was added.
- AppWidget bitmap frames and accessibility constraints mean controls are native Glance elements, not canvas-painted buttons; very small allocations use a single play control and omit the artist.
- On Android 15 Pixel Launcher, a 4×4 target produced a 266 dp circle; other launchers may supply different dimensions. The composition uses the largest centered square and does not stretch.
- Image/palette work is cached; launch/transition smoothness on the Motorola device still needs the physical test above.
