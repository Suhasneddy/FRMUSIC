package com.unshoo.pixelmusic.data.model

import kotlinx.serialization.Serializable

@Serializable
data class QueueItem(
    val id: Long,
    val albumArtUri: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as QueueItem

        if (id != other.id) return false
        if (albumArtUri != other.albumArtUri) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + (albumArtUri?.hashCode() ?: 0)
        return result
    }
}

@Serializable
data class WidgetThemeColors(
    val lightSurfaceContainer: Int,
    val lightSurfaceContainerLowest: Int = 0,
    val lightSurfaceContainerLow: Int = 0,
    val lightSurfaceContainerHigh: Int = 0,
    val lightSurfaceContainerHighest: Int = 0,
    val lightTitle: Int,
    val lightArtist: Int,
    val lightPlayPauseBackground: Int,
    val lightPlayPauseIcon: Int,
    val lightPrevNextBackground: Int,
    val lightPrevNextIcon: Int,

    val darkSurfaceContainer: Int,
    val darkSurfaceContainerLowest: Int = 0,
    val darkSurfaceContainerLow: Int = 0,
    val darkSurfaceContainerHigh: Int = 0,
    val darkSurfaceContainerHighest: Int = 0,
    val darkTitle: Int,
    val darkArtist: Int,
    val darkPlayPauseBackground: Int,
    val darkPlayPauseIcon: Int,
    val darkPrevNextBackground: Int,
    val darkPrevNextIcon: Int
)

@Serializable
data class PlayerInfo(
    val songTitle: String = "",
    val artistName: String = "",
    val albumName: String = "",
    val trackIdentity: String? = null,
    val isPlaying: Boolean = false,
    val albumArtUri: String? = null,
    val albumArtBitmapData: ByteArray? = null,
    val currentPositionMs: Long = 0L,
    val animationElapsedMs: Long = 0L,
    val spectrumElapsedMs: Long = 0L,
    val artworkRotationDegrees: Float = 0f,
    val visualizerAudioBands: List<Float>? = null,
    val visualizerSongGenre: String? = null,
    val visualizerTransitionFromTrackIdentity: String? = null,
    val visualizerTransitionFromGenre: String? = null,
    val visualizerTransitionFromArtworkData: ByteArray? = null,
    val visualizerTransitionProgress: Float = 1f,
    val visualizerOptions: WidgetVisualizerOptions = WidgetVisualizerOptions(),
    val totalDurationMs: Long = 0L,
    val isFavorite: Boolean = false,
    val lyrics: Lyrics? = null,
    val isLoadingLyrics: Boolean = false,
    val queue: List<QueueItem> = emptyList(),
    val themeColors: WidgetThemeColors? = null,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: Int = 0,
    val isExpanded: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as PlayerInfo

        if (songTitle != other.songTitle) return false
        if (artistName != other.artistName) return false
        if (albumName != other.albumName) return false
        if (trackIdentity != other.trackIdentity) return false
        if (isPlaying != other.isPlaying) return false
        if (albumArtUri != other.albumArtUri) return false
        if (albumArtBitmapData != null) {
            if (other.albumArtBitmapData == null) return false
            if (!albumArtBitmapData.contentEquals(other.albumArtBitmapData)) return false
        } else if (other.albumArtBitmapData != null) return false
        if (currentPositionMs != other.currentPositionMs) return false
        if (animationElapsedMs != other.animationElapsedMs) return false
        if (spectrumElapsedMs != other.spectrumElapsedMs) return false
        if (artworkRotationDegrees != other.artworkRotationDegrees) return false
        if (visualizerAudioBands != other.visualizerAudioBands) return false
        if (visualizerSongGenre != other.visualizerSongGenre) return false
        if (visualizerTransitionFromTrackIdentity != other.visualizerTransitionFromTrackIdentity) return false
        if (visualizerTransitionFromGenre != other.visualizerTransitionFromGenre) return false
        if (visualizerTransitionFromArtworkData != null) {
            if (other.visualizerTransitionFromArtworkData == null) return false
            if (!visualizerTransitionFromArtworkData.contentEquals(other.visualizerTransitionFromArtworkData)) return false
        } else if (other.visualizerTransitionFromArtworkData != null) return false
        if (visualizerTransitionProgress != other.visualizerTransitionProgress) return false
        if (visualizerOptions != other.visualizerOptions) return false
        if (totalDurationMs != other.totalDurationMs) return false
        if (isFavorite != other.isFavorite) return false
        if (queue != other.queue) return false
        if (lyrics != other.lyrics) return false
        if (isLoadingLyrics != other.isLoadingLyrics) return false
        if (themeColors != other.themeColors) return false
        if (isShuffleEnabled != other.isShuffleEnabled) return false
        if (repeatMode != other.repeatMode) return false
        if (isExpanded != other.isExpanded) return false

        return true
    }

    override fun hashCode(): Int {
        var result = songTitle.hashCode()
        result = 31 * result + artistName.hashCode()
        result = 31 * result + albumName.hashCode()
        result = 31 * result + (trackIdentity?.hashCode() ?: 0)
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + (albumArtUri?.hashCode() ?: 0)
        result = 31 * result + (albumArtBitmapData?.contentHashCode() ?: 0)
        result = 31 * result + currentPositionMs.hashCode()
        result = 31 * result + animationElapsedMs.hashCode()
        result = 31 * result + spectrumElapsedMs.hashCode()
        result = 31 * result + artworkRotationDegrees.hashCode()
        result = 31 * result + (visualizerAudioBands?.hashCode() ?: 0)
        result = 31 * result + (visualizerSongGenre?.hashCode() ?: 0)
        result = 31 * result + (visualizerTransitionFromTrackIdentity?.hashCode() ?: 0)
        result = 31 * result + (visualizerTransitionFromGenre?.hashCode() ?: 0)
        result = 31 * result + (visualizerTransitionFromArtworkData?.contentHashCode() ?: 0)
        result = 31 * result + visualizerTransitionProgress.hashCode()
        result = 31 * result + visualizerOptions.hashCode()
        result = 31 * result + totalDurationMs.hashCode()
        result = 31 * result + isFavorite.hashCode()
        result = 31 * result + queue.hashCode()
        result = 31 * result + (lyrics?.hashCode() ?: 0)
        result = 31 * result + isLoadingLyrics.hashCode()
        result = 31 * result + (themeColors?.hashCode() ?: 0)
        result = 31 * result + isShuffleEnabled.hashCode()
        result = 31 * result + repeatMode
        result = 31 * result + isExpanded.hashCode()
        return result
    }
}
