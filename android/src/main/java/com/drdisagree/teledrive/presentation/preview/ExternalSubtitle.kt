package com.drdisagree.teledrive.presentation.preview

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

/** The file of an external subtitle, from the id of its track («1:file#delay»); null for one inside the film. */
internal fun externalSubtitleFile(trackId: String?): String? =
    trackId?.takeIf { '#' in it }?.substringBeforeLast('#')?.let { id ->
        // The player puts the number of the source before the id.
        if (id.substringBefore(':', "x").toIntOrNull() != null) id.substringAfter(':') else id
    }

/** The external subtitle the player was told to show. */
@OptIn(UnstableApi::class)
internal fun Player.externalSubtitle(): String? {
    val params = trackSelectionParameters
    if (C.TRACK_TYPE_TEXT in params.disabledTrackTypes) return null
    return params.overrides.keys.firstOrNull { it.type == C.TRACK_TYPE_TEXT }?.let { externalSubtitleFile(it.getFormat(0).id) }
}

/**
 * A subtitle in a file of its own comes before the ones inside the film. Left alone, the player
 * prefers an inside one in the user's language, or the one the film marks as its first choice.
 */
@OptIn(UnstableApi::class)
internal class ExternalSubtitle(private val player: Player) : Player.Listener {
    /** The file to show as soon as the player knows its track. */
    var wanted: String? = null

    override fun onTracksChanged(tracks: Tracks) {
        val file = wanted ?: return
        val group = tracks.groups.firstOrNull {
            it.type == C.TRACK_TYPE_TEXT && externalSubtitleFile(it.getTrackFormat(0).id) == file
        } ?: return
        wanted = null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    /** The film is about to be opened again, with a new subtitle ([added]) or another delay. */
    fun beforeReopening(added: String?) {
        // With one from inside the film, or none, another delay changes nothing.
        val file = added ?: wanted ?: player.externalSubtitle() ?: return
        wanted = file
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }
}
