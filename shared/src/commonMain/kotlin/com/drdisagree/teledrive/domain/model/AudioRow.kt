package com.drdisagree.teledrive.domain.model

/** The few columns the music library needs: whole rows of a big drive do not fit in memory twice. */
data class AudioRow(
    val id: String,
    val name: String,
    val folderId: String?,
    val durationMs: Long?
)
