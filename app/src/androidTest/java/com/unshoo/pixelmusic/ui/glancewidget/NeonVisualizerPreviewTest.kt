package com.unshoo.pixelmusic.ui.glancewidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.unshoo.pixelmusic.data.visualizer.ArtworkColors
import com.unshoo.pixelmusic.data.visualizer.MusicVisualizerEngine
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real Android Canvas output for each song type so visual changes can be reviewed
 * on-device. PNGs are written to the app's external files directory under visualizer-previews.
 */
@RunWith(AndroidJUnit4::class)
class NeonVisualizerPreviewTest {

    @Test
    fun renderEverySongTypeAndAnAnimationStrip() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val outputDirectory = requireNotNull(context.getExternalFilesDir("visualizer-previews")) {
            "External preview directory is unavailable"
        }.apply { mkdirs() }

        val artwork = createPreviewArtwork(640)
        val cases = listOf(
            PreviewCase("01-pulse-edm", "EDM", "Midnight Circuit"),
            PreviewCase("02-storm-metal", "Metal", "Ember Riot"),
            PreviewCase("03-bounce-hiphop", "Hip-Hop", "Low End Theory"),
            PreviewCase("04-groove-jazz", "Jazz", "Peach Swing"),
            PreviewCase("05-cinematic-classical", "Classical", "Moonlit Tide"),
            PreviewCase("06-serene-ambient", "Ambient", "Lagoon Hush"),
            PreviewCase("07-signature-untagged", null, "Golden Hour")
        )

        cases.forEachIndexed { index, case ->
            val profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "preview-${case.fileName}",
                artist = "Preview Artist",
                title = case.title,
                album = "Preview Album",
                genre = case.genre
            )
            val bitmap = SignatureVinylRenderer.render(
                profile = profile,
                isPlaying = true,
                hasTrack = true,
                elapsedSeconds = 1.6f + index * 0.37f,
                spectrumElapsedSeconds = 1.6f + index * 0.37f,
                artworkRotationDegrees = index * 27f,
                audioBands = floatArrayOf(0.24f, 0.17f, 0.11f),
                artworkColors = ArtworkColors(
                    primary = 0xFF8E78D8.toInt(),
                    secondary = 0xFF5BC0EB.toInt(),
                    accent = 0xFFFFC857.toInt(),
                    background = 0xFF0D1026.toInt()
                ),
                artworkOverride = artwork
            )
            save(bitmap, File(outputDirectory, "${case.fileName}.png"))
            assertThat(bitmap.width).isEqualTo(SignatureVinylRenderer.BITMAP_SIZE)
            assertThat(bitmap.height).isEqualTo(SignatureVinylRenderer.BITMAP_SIZE)
            assertThat(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)).isNotEqualTo(Color.TRANSPARENT)
        }

        val pulseProfile = MusicVisualizerEngine.createProfile(
            trackIdentifier = "preview-animation",
            artist = "Preview Artist",
            title = "Animation Strip",
            genre = "EDM"
        )
        val animationFrameCount = 24
        for (frame in 0 until animationFrameCount) {
            val bitmap = SignatureVinylRenderer.render(
                profile = pulseProfile,
                isPlaying = true,
                hasTrack = true,
                // The widget loop renders at 100 ms; capture at the same cadence.
                elapsedSeconds = frame * 0.10f,
                spectrumElapsedSeconds = frame * 0.10f,
                artworkRotationDegrees = frame * 1.8f,
                audioBands = floatArrayOf(0.18f, 0.12f, 0.09f),
                artworkColors = ArtworkColors(
                    primary = 0xFF8E78D8.toInt(),
                    secondary = 0xFF5BC0EB.toInt(),
                    accent = 0xFFFFC857.toInt(),
                    background = 0xFF0D1026.toInt()
                ),
                artworkOverride = artwork
            )
            save(bitmap, File(outputDirectory, "frame-${frame.toString().padStart(2, '0')}.png"))
        }

        val transitions = SignatureVinylRenderer.render(
            profile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "preview-next",
                artist = "Preview Artist",
                title = "Next Song",
                genre = "Metal"
            ),
            isPlaying = true,
            hasTrack = true,
            elapsedSeconds = 1.6f,
            spectrumElapsedSeconds = 1.6f,
            artworkRotationDegrees = 160f,
            audioBands = floatArrayOf(0.2f, 0.14f, 0.09f),
            artworkColors = ArtworkColors(
                primary = 0xFF8E78D8.toInt(),
                secondary = 0xFF5BC0EB.toInt(),
                accent = 0xFFFFC857.toInt(),
                background = 0xFF0D1026.toInt()
            ),
            previousProfile = MusicVisualizerEngine.createProfile(
                trackIdentifier = "preview-ambient-source",
                artist = "Preview Artist",
                title = "Previous Song",
                genre = "Ambient"
            ),
            transitionProgress = 0.5f,
            artworkOverride = artwork
        )
        save(transitions, File(outputDirectory, "transition-ambient-to-metal.png"))
        assertThat(outputDirectory.listFiles()?.size).isAtLeast(cases.size + animationFrameCount + 1)
    }

    private data class PreviewCase(val fileName: String, val genre: String?, val title: String)

    private fun save(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
    }

    /** A synthetic sunset-silhouette sleeve used only by the preview test. */
    private fun createPreviewArtwork(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val width = size.toFloat()
        val height = size.toFloat()

        val sky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                height,
                intArrayOf(
                    0xFF152B5A.toInt(),
                    0xFF41468A.toInt(),
                    0xFF956EB0.toInt(),
                    0xFFF0A49A.toInt(),
                    0xFFFFD2A0.toInt()
                ),
                floatArrayOf(0f, 0.28f, 0.55f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width, height, sky)

        val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width * 0.68f,
                height * 0.57f,
                width * 0.22f,
                intArrayOf(0xFFFFF2CF.toInt(), 0xFFFFD09D.toInt(), 0x00FFD09D),
                floatArrayOf(0f, 0.44f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(width * 0.68f, height * 0.57f, width * 0.22f, sun)

        val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66231D4C
            style = Paint.Style.FILL
        }
        listOf(
            Triple(0.12f, 0.27f, 0.42f),
            Triple(0.36f, 0.38f, 0.34f),
            Triple(0.58f, 0.30f, 0.46f),
            Triple(0.02f, 0.49f, 0.30f),
            Triple(0.52f, 0.50f, 0.28f)
        ).forEach { (cx, cy, span) ->
            val path = Path().apply {
                moveTo(width * cx, height * cy)
                cubicTo(
                    width * (cx + span * 0.20f), height * (cy - 0.032f),
                    width * (cx + span * 0.42f), height * (cy + 0.020f),
                    width * (cx + span * 0.58f), height * (cy - 0.006f)
                )
                cubicTo(
                    width * (cx + span * 0.78f), height * (cy - 0.022f),
                    width * (cx + span * 0.90f), height * (cy + 0.008f),
                    width * (cx + span), height * (cy + 0.012f)
                )
                lineTo(width * (cx + span), height * (cy + 0.064f))
                lineTo(width * cx, height * (cy + 0.062f))
                close()
            }
            canvas.drawPath(path, cloud)
        }

        val horizon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                height * 0.66f,
                0f,
                height,
                intArrayOf(0xFF2A234D.toInt(), 0xFF0A1027.toInt(), 0xFF040815.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
            style = Paint.Style.FILL
        }
        val ridge = Path().apply {
            moveTo(0f, height * 0.76f)
            cubicTo(
                width * 0.22f, height * 0.68f,
                width * 0.38f, height * 0.79f,
                width * 0.58f, height * 0.74f
            )
            cubicTo(
                width * 0.76f, height * 0.69f,
                width * 0.88f, height * 0.80f,
                width, height * 0.74f
            )
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }
        canvas.drawPath(ridge, horizon)

        // A simple lone listener silhouette looking toward the sky, echoing album-art drama.
        val figure = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF050A18.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawOval(
            width * 0.335f,
            height * 0.555f,
            width * 0.445f,
            height * 0.695f,
            figure
        )
        val shoulders = Path().apply {
            moveTo(width * 0.25f, height)
            cubicTo(
                width * 0.26f, height * 0.83f,
                width * 0.30f, height * 0.69f,
                width * 0.385f, height * 0.69f
            )
            cubicTo(
                width * 0.49f, height * 0.69f,
                width * 0.55f, height * 0.83f,
                width * 0.59f, height
            )
            close()
        }
        canvas.drawPath(shoulders, figure)

        return bitmap
    }
}
