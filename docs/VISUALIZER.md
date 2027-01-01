# Song-aware neon visualizer

The circular home-screen widget and the Now Playing artwork share one visualizer engine and one visual language.

![Six song-type renders beside the GIF reference, plus the seeded fallback](images/neon-visualizer-preview.png)

![Pulse choreography rendered at the widget's 100 ms frame cadence](images/neon-visualizer-motion.gif)

## Visual design

- A deep-navy disc keeps the ring readable on any wallpaper.
- A warm cream/gold glow on the upper-left sweeps through pale shell into mint and teal on the opposite side.
- The artwork fills about 56% of the visual radius, with a thin gradient ring just outside it.
- The ring contains chunky round capsules with soft bloom, subtle tilts, and sparse detached echo dots.
- Artwork colors add a small, bright tint to the accents and disc, so covers remain recognizable without breaking the neon identity.

Geometry constants are exposed by `MusicVisualizerEngine` (`ART_RADIUS_FRACTION`, `RING_RADIUS_FRACTION`, `BAR_START_FRACTION`, `BAR_WIDTH_FRACTION`, and the end limits). The widget bitmap renderer and the Compose player both use these constants.

## How the song changes the animation

The song's **type** sets the choreography and the base colour family. The **track identity** seeds the bar count, phase, spacing jitter, capsule widths, accent placement, and warm-axis rotation. Two rock songs therefore share a stormy character but never have the same arrangement.

| Type | Typical tags | Motion character |
| --- | --- | --- |
| Serene | ambient, chillout, lo-fi, acoustic, quiet jazz | Slow, wide breathing tide with fewer, chunkier capsules |
| Pulse | electronic, EDM, house, techno, synthwave, drum & bass | Fast staggered beats with alternating bar emphasis |
| Storm | rock, metal, punk, hardcore, grunge | Driving multi-lobe surge with sharp counter-spikes |
| Bounce | hip-hop, rap, trap, phonk, Latin, reggaeton, reggae, afrobeat | Syncopated low-end bounce with a call-and-response pulse |
| Groove | pop, R&B, soul, funk, jazz, indie, disco, bossa nova | Loose liquid sway with lifted alternate bars |
| Cinematic | classical, orchestral, soundtrack, opera, piano-led scores | Slow travelling bloom with two broad focal arcs |
| Signature | missing or unrecognised metadata | Balanced organic wave, still individually seeded per track |

Genre tags are resolved through the same `GenreTaxonomy` used by smart playlists, so alternate spellings and subgenres stay consistent. If the tag is absent, unambiguous title/album cues (for example "Lo-Fi", "Phonk", or "Symphony") are used before falling back to Signature.

When playback is live, bass, midrange, and treble levels from `AudioSpectrumAnalyzer` add extra length, width, and glow to their assigned capsule groups. Pausing stops the animation clock and removes the live boost without collapsing the ring. Track changes morph the capsule geometry and palette over 1.2 seconds; the widget carries both the previous track identity and previous genre in its Glance state so the outgoing song keeps its own design during the morph.

## Where it lives

- `app/src/main/java/com/unshoo/pixelmusic/data/visualizer/MusicVisualizerEngine.kt` — pure-Kotlin classification, choreography, palette math, and geometry.
- `app/src/main/java/com/unshoo/pixelmusic/ui/glancewidget/NeonRadialRenderer.kt` — Android bitmap renderer used by the circular widget.
- `app/src/main/java/com/unshoo/pixelmusic/ui/glancewidget/CircularVisualizerWidget.kt` — Glance layout and playback-state integration.
- `app/src/main/java/com/unshoo/pixelmusic/data/service/MusicService.kt` — genre transport, cached lookup, widget animation loop, and track-change morph timing.
- `app/src/main/java/com/unshoo/pixelmusic/presentation/components/VinylVisualizerArtwork.kt` — Compose renderer for Now Playing.

## Preview and verification

- JVM unit tests: `.\gradlew.bat :app:testDebugUnitTest --tests "com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngineTest"`.
- On-device frames: `NeonVisualizerPreviewTest` renders all seven styles, a 24-frame animation strip sampled at the widget's 100 ms cadence, and a mid-morph frame through the real Android bitmap renderer. PNGs land in the app's external files directory under `visualizer-previews`; pull them with `adb pull /sdcard/Android/data/com.unshoo.pixelmusic.debug/files/visualizer-previews`.
