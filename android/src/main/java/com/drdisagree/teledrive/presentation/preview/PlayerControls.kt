package com.drdisagree.teledrive.presentation.preview

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.drdisagree.teledrive.core.video.SidecarSubtitle
import com.drdisagree.teledrive.core.video.SidecarSubtitles
import com.drdisagree.teledrive.core.video.VideoSubtitleChoices
import org.koin.compose.koinInject
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.presentation.music.TeldraButton
import com.drdisagree.teledrive.presentation.music.rememberHoldRepeat
import com.drdisagree.teledrive.presentation.music.HOLD_SEEK_MS
import com.drdisagree.teledrive.presentation.music.TeldraButtonKind
import com.drdisagree.teledrive.presentation.music.TeldraButtonText
import com.drdisagree.teledrive.presentation.music.TeldraColors
import com.drdisagree.teledrive.presentation.music.musicString
import com.drdisagree.teledrive.presentation.music.wideLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import com.drdisagree.teledrive.presentation.components.FocusRingHost
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.player_audio_track
import com.drdisagree.teledrive.resources.player_fewer_controls
import com.drdisagree.teledrive.resources.player_hide_subtitles
import com.drdisagree.teledrive.resources.player_lock_controls
import com.drdisagree.teledrive.resources.player_more_controls
import com.drdisagree.teledrive.resources.player_mute
import com.drdisagree.teledrive.resources.player_pause
import com.drdisagree.teledrive.resources.player_picture_in_picture
import com.drdisagree.teledrive.resources.player_play
import com.drdisagree.teledrive.resources.player_repeat_off
import com.drdisagree.teledrive.resources.player_repeat_one
import com.drdisagree.teledrive.resources.player_replay
import com.drdisagree.teledrive.resources.player_show_subtitles
import com.drdisagree.teledrive.resources.player_subtitles
import com.drdisagree.teledrive.resources.player_subtitles_off
import com.drdisagree.teledrive.resources.player_track
import com.drdisagree.teledrive.resources.player_unmute
import com.drdisagree.teledrive.resources.preview_back_10_seconds
import com.drdisagree.teledrive.resources.preview_forward_10_seconds
import com.drdisagree.teledrive.resources.preview_playback_speed
import com.drdisagree.teledrive.presentation.common.Formatters
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

/**
 * Not the Media3 controller: it ignores window insets, leaves no side padding and anchors its popup
 * to the top.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerControls(
    player: Player,
    session: PlayerSession,
    visible: Boolean,
    audioOnly: Boolean,
    resizeMode: PlayerResizeMode,
    onCycleResizeMode: () -> Unit,
    onInteraction: () -> Unit,
    onLock: () -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    playFocusRequester: FocusRequester? = null,
    castButton: (@Composable () -> Unit)? = null,
    playlist: VideoPlaylist? = null,
    /** O vídeo (para juntar legendas e acertar o atraso); null = só as faixas que há. */
    videoId: String? = null,
    modifier: Modifier = Modifier
) {
    var showSleep by remember { mutableStateOf(false) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var ended by remember(player) { mutableStateOf(player.playbackState == Player.STATE_ENDED) }
    var playbackState by remember(player) { mutableIntStateOf(player.playbackState) }
    var playWhenReady by remember(player) { mutableStateOf(player.playWhenReady) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var scrubTarget by remember(player) { mutableStateOf<Float?>(null) }
    var pendingSeek by remember(player) { mutableStateOf<Long?>(null) }
    var speed by session::speed
    var muted by remember(player) { mutableStateOf(player.volume == 0f) }
    var repeatOne by remember(player) {
        mutableStateOf(player.repeatMode == Player.REPEAT_MODE_ONE)
    }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var subtitlesOn by remember(player) { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var showSpeeds by remember { mutableStateOf(false) }
    var showAudioTracks by remember { mutableStateOf(false) }
    var showTextTracks by remember { mutableStateOf(false) }

    val activity = LocalActivity.current
    var rotation by remember(activity) {
        mutableStateOf(PlayerRotation.of(activity?.requestedOrientation))
    }
    LaunchedEffect(visible) {
        if (visible) rotation = PlayerRotation.of(activity?.requestedOrientation)
    }

    /**
     * A seek on a stream can take a moment, so the button reports waiting for data instead of
     * showing play.
     */
    val waitingForData = playbackState == Player.STATE_BUFFERING ||
            (playWhenReady && !playing && !ended && playbackState != Player.STATE_IDLE)

    val trackWord = stringResource(Res.string.player_track)
    val textTracks = tracks.playerTracks(C.TRACK_TYPE_TEXT, trackWord)
    val audioTracks = tracks.playerTracks(C.TRACK_TYPE_AUDIO, trackWord)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                ended = state == Player.STATE_ENDED
                duration = player.duration.coerceAtLeast(0)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    position = newPosition.positionMs.coerceAtLeast(0)
                    pendingSeek = null
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReadyNow: Boolean, reason: Int) {
                playWhenReady = playWhenReadyNow
            }

            override fun onTracksChanged(current: Tracks) {
                tracks = current
                subtitlesOn = current.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, visible, playing) {
        while (visible) {
            val current = player.currentPosition.coerceAtLeast(0)
            val target = pendingSeek
            if (target == null || abs(current - target) <= SEEK_TOLERANCE_MS) {
                pendingSeek = null
                position = current
            }
            duration = player.duration.coerceAtLeast(0)
            delay(PROGRESS_INTERVAL_MS.milliseconds)
        }
    }

    LaunchedEffect(visible) {
        if (!visible) expanded = false
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
      CompositionLocalProvider(LocalOverVideo provides !audioOnly) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = TOP_BAR_HEIGHT, start = 12.dp, end = 12.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.Top
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            ExtraControl(expanded || audioOnly) {
                                ControlButton(
                                    icon = if (muted) {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    },
                                    description = if (muted) {
                                        stringResource(Res.string.player_unmute)
                                    } else {
                                        stringResource(Res.string.player_mute)
                                    },
                                    active = muted,
                                    onClick = {
                                        onInteraction()
                                        muted = !muted
                                        player.volume = if (muted) 0f else 1f
                                    }
                                )
                            }
                            castButton?.let { button ->
                                CompositionLocalProvider(LocalContentColor provides playerContentColor()) { button() }
                            }
                            if (onEnterPip != null) {
                                ControlButton(
                                    icon = Icons.Filled.PictureInPictureAlt,
                                    description = stringResource(
                                        Res.string.player_picture_in_picture
                                    ),
                                    onClick = {
                                        onInteraction()
                                        onEnterPip()
                                    }
                                )
                            }
                            if (!audioOnly) {
                                ControlButton(
                                    icon = Icons.Filled.Lock,
                                    description = stringResource(Res.string.player_lock_controls),
                                    onClick = {
                                        onInteraction()
                                        onLock()
                                    }
                                )
                            }
                            ExtraControl(expanded) {
                                ControlButton(
                                    icon = rotation.icon,
                                    description = rotation.description,
                                    active = rotation != PlayerRotation.AUTO,
                                    onClick = {
                                        onInteraction()
                                        rotation = rotation.next()
                                        activity?.requestedOrientation = rotation.orientation
                                    }
                                )
                            }
                            if (!audioOnly) {
                                ExtraControl(expanded) {
                                    ControlButton(
                                        icon = resizeMode.icon,
                                        description = resizeMode.description,
                                        onClick = {
                                            onInteraction()
                                            onCycleResizeMode()
                                        }
                                    )
                                }
                            }
                            ExtraControl(expanded) {
                                ControlButton(
                                    icon = Icons.Filled.SlowMotionVideo,
                                    description = stringResource(Res.string.preview_playback_speed),
                                    active = speed != 1f,
                                    onClick = {
                                        onInteraction()
                                        showSpeeds = true
                                    }
                                )
                            }
                            if (!audioOnly) {
                                ExtraControl(expanded || session.sleep != SleepTimer.Off) {
                                    ControlButton(
                                        icon = Icons.Filled.Bedtime,
                                        description = musicString(R.string.music_sleep_timer),
                                        active = session.sleep != SleepTimer.Off,
                                        onClick = {
                                            onInteraction()
                                            showSleep = true
                                        }
                                    )
                                }
                            }
                            ExtraControl(expanded) {
                                ControlButton(
                                    icon = if (repeatOne) {
                                        Icons.Filled.RepeatOne
                                    } else {
                                        Icons.Filled.Repeat
                                    },
                                    description = if (repeatOne) stringResource(Res.string.player_repeat_off) else stringResource(
                                        Res.string.player_repeat_one
                                    ),
                                    active = repeatOne,
                                    onClick = {
                                        onInteraction()
                                        repeatOne = !repeatOne
                                        player.repeatMode = if (repeatOne) {
                                            Player.REPEAT_MODE_ONE
                                        } else {
                                            Player.REPEAT_MODE_OFF
                                        }
                                    }
                                )
                            }
                            if (!audioOnly) {
                                ExtraControl(expanded || textTracks.isNotEmpty() || videoId != null) {
                                    ControlButton(
                                        icon = if (subtitlesOn) {
                                            Icons.Filled.Subtitles
                                        } else {
                                            Icons.Filled.SubtitlesOff
                                        },
                                        description = if (subtitlesOn) {
                                            stringResource(Res.string.player_hide_subtitles)
                                        } else {
                                            stringResource(Res.string.player_show_subtitles)
                                        },
                                        active = subtitlesOn,
                                        enabled = textTracks.isNotEmpty() || videoId != null,
                                        onClick = {
                                            onInteraction()
                                            showTextTracks = true
                                        }
                                    )
                                }
                            }
                            ExtraControl(expanded || audioTracks.size > 1) {
                                ControlButton(
                                    icon = Icons.Filled.Audiotrack,
                                    description = stringResource(Res.string.player_audio_track),
                                    enabled = audioTracks.isNotEmpty(),
                                    onClick = {
                                        onInteraction()
                                        showAudioTracks = true
                                    }
                                )
                            }
                        }
                    }
                }
                ControlButton(
                    icon = if (expanded) Icons.Filled.ChevronRight else Icons.Filled.ChevronLeft,
                    description = if (expanded) stringResource(Res.string.player_fewer_controls) else stringResource(
                        Res.string.player_more_controls
                    ),
                    onClick = {
                        onInteraction()
                        expanded = !expanded
                    }
                )
            }

            if (!audioOnly) {
                // Teldra: caixa de controlos como a do leitor de música (e do PC).
                TeldraVideoBar(
                    onTogglePlay = {
                        when {
                            ended -> { player.seekTo(0); player.play() }
                            player.isPlaying -> player.pause()
                            else -> player.play()
                        }
                    },
                    onSeekBy = { delta ->
                        val limit = player.duration.coerceAtLeast(0)
                        player.seekTo((player.currentPosition + delta).coerceIn(0, limit.coerceAtLeast(0)))
                    },
                    onStop = {
                        player.pause()
                        if (playlist != null) playlist.close() else player.seekTo(0)
                    },
                    playing = playing,
                    ended = ended,
                    waiting = waitingForData,
                    position = scrubTarget?.toLong() ?: position,
                    duration = duration,
                    onScrub = { value ->
                        onInteraction()
                        scrubTarget = value * duration
                    },
                    onScrubEnd = {
                        scrubTarget?.let { target ->
                            val millis = target.toLong()
                            position = millis
                            pendingSeek = millis
                            player.seekTo(millis)
                        }
                        scrubTarget = null
                    },
                    playlist = playlist,
                    onInteraction = onInteraction,
                    playFocusRequester = playFocusRequester,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            if (audioOnly) Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.scrim.copy(alpha = 0f),
                                MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA)
                            )
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                if (audioOnly) {
                    TransportRow(
                        player = player,
                        playing = playing,
                        ended = ended,
                        waiting = waitingForData,
                        onInteraction = onInteraction,
                        playFocusRequester = playFocusRequester,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 8.dp)
                    )
                }
                Slider(
                    value = scrubTarget ?: position.toFloat(),
                    onValueChange = { value ->
                        onInteraction()
                        scrubTarget = value
                    },
                    onValueChangeFinished = {
                        scrubTarget?.let { target ->
                            val millis = target.toLong()
                            position = millis
                            pendingSeek = millis
                            player.seekTo(millis)
                        }
                        scrubTarget = null
                    },
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(width = THUMB_WIDTH, height = THUMB_HEIGHT)
                                .background(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape
                                )
                        )
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Formatters.duration(scrubTarget?.toLong() ?: position),
                        style = MaterialTheme.typography.labelLarge,
                        color = playerContentColor()
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (speed != 1f) {
                        Text(
                            text = speedLabel(speed),
                            style = MaterialTheme.typography.labelLarge,
                            color = playerSecondaryColor()
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Text(
                        text = Formatters.duration(duration),
                        style = MaterialTheme.typography.labelLarge,
                        color = playerSecondaryColor()
                    )
                }
            }
        }
      }
    }

    if (showSleep) SleepTimerSheet(session) { showSleep = false }

    if (showSpeeds) {
        ModalBottomSheet(onDismissRequest = { showSpeeds = false }) {
            FocusRingHost {
                Text(
                    text = stringResource(Res.string.preview_playback_speed),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
                SPEEDS.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = speed == option,
                                role = Role.RadioButton,
                                onClick = {
                                    speed = option
                                    player.setPlaybackSpeed(option)
                                    onInteraction()
                                }
                            )
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = speed == option, onClick = null)
                        Text(
                            text = speedLabel(option),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(8.dp)
                )
            }
        }
    }

    if (showAudioTracks) {
        TrackPickerSheet(
            title = stringResource(Res.string.player_audio_track),
            tracks = audioTracks,
            offLabel = null,
            offSelected = false,
            onSelectOff = {},
            onSelect = { track ->
                onInteraction()
                showAudioTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .setOverrideForType(
                        TrackSelectionOverride(track.group.mediaTrackGroup, track.index)
                    )
                    .setPreferredAudioLanguage(track.language.ifEmpty { null })
                    .build()
                onPreferredAudioLanguage(track.language)
            },
            onDismiss = { showAudioTracks = false }
        )
    }

    if (showTextTracks && videoId == null) {
        TrackPickerSheet(
            title = stringResource(Res.string.player_subtitles),
            tracks = textTracks,
            offLabel = stringResource(Res.string.player_subtitles_off),
            offSelected = !subtitlesOn,
            onSelectOff = {
                onInteraction()
                showTextTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setPreferredTextLanguage(null)
                    .build()
                subtitlesOn = false
                onPreferredSubtitleLanguage("")
            },
            onSelect = { track ->
                onInteraction()
                showTextTracks = false
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setOverrideForType(
                        TrackSelectionOverride(track.group.mediaTrackGroup, track.index)
                    )
                    .setPreferredTextLanguage(track.language.ifEmpty { null })
                    .build()
                subtitlesOn = true
                onPreferredSubtitleLanguage(track.language)
            },
            onDismiss = { showTextTracks = false }
        )
    }
    if (showTextTracks && videoId != null) {
        val sidecarRepo = koinInject<SidecarSubtitles>()
        val context = LocalContext.current
        val folderSubs by produceState(emptyList<SidecarSubtitle>(), videoId) { value = sidecarRepo.inFolder(videoId) }
        val versions by VideoSubtitleChoices.versions.collectAsState()
        val delayNow = versions.let { VideoSubtitleChoices.delayMs(videoId) }
        val selectOff = {
            onInteraction()
            showTextTracks = false
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setPreferredTextLanguage(null)
                .build()
            subtitlesOn = false
            onPreferredSubtitleLanguage("")
        }
        SubtitleSheet(
            tracks = textTracks.map { track ->
                SubtitleTrackOption(track.label, subtitlesOn && track.selected, external = track.external) {
                    onInteraction()
                    showTextTracks = false
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setOverrideForType(TrackSelectionOverride(track.group.mediaTrackGroup, track.index))
                        .setPreferredTextLanguage(track.language.ifEmpty { null })
                        .build()
                    subtitlesOn = true
                    onPreferredSubtitleLanguage(track.language)
                }
            },
            offSelected = !subtitlesOn,
            onOff = selectOff,
            inFolder = folderSubs,
            onAdd = { sub -> VideoSubtitleChoices.add(videoId, sub); showTextTracks = false },
            onPickFromPhone = { uri -> VideoSubtitleChoices.addLocal(context, videoId, uri); showTextTracks = false },
            delayMs = delayNow,
            onDelay = { ms -> VideoSubtitleChoices.setDelay(videoId, ms) },
            onDismiss = { showTextTracks = false },
        )
    }
}

/** The sleep timer choices. [endOfVideo] is off while casting: the phone does not decide what follows on the TV. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerSheet(session: PlayerSession, endOfVideo: Boolean = true, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = { onDismiss() },
        containerColor = TeldraColors.bg2,
        contentColor = TeldraColors.text
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(musicString(R.string.music_sleep_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimer.PRESETS_MIN.forEach { m ->
                    FilterChip(
                        selected = false,
                        onClick = { session.sleep = SleepTimer.inMinutes(System.currentTimeMillis(), m); onDismiss() },
                        label = { Text(musicString(R.string.music_minutes, m)) }
                    )
                }
                if (endOfVideo) {
                    FilterChip(
                        selected = session.sleep == SleepTimer.EndOfTrack,
                        onClick = { session.sleep = SleepTimer.EndOfTrack; onDismiss() },
                        label = { Text(musicString(R.string.video_end_of_video)) }
                    )
                }
                if (session.sleep != SleepTimer.Off) {
                    FilterChip(
                        selected = false,
                        onClick = { session.sleep = SleepTimer.Off; onDismiss() },
                        label = { Text(musicString(R.string.music_turn_off)) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransportRow(
    player: Player,
    playing: Boolean,
    ended: Boolean,
    waiting: Boolean,
    onInteraction: () -> Unit,
    playFocusRequester: FocusRequester?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = {
                onInteraction()
                player.seekTo((player.currentPosition - SEEK_STEP_MS).coerceAtLeast(0))
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = playerSurfaceColor().copy(alpha = TRANSPORT_ALPHA),
                contentColor = playerContentColor()
            )
        ) {
            Icon(
                Icons.Filled.Replay10,
                contentDescription = stringResource(Res.string.preview_back_10_seconds)
            )
        }
        FilledIconButton(
            onClick = {
                onInteraction()
                when {
                    ended -> {
                        player.seekTo(0)
                        player.play()
                    }

                    player.isPlaying -> player.pause()
                    else -> player.play()
                }
            },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = playerSurfaceColor().copy(alpha = TRANSPORT_ALPHA),
                contentColor = playerContentColor()
            ),
            modifier = Modifier
                .size(PLAY_BUTTON_SIZE)
                .then(
                    if (playFocusRequester != null) {
                        Modifier.focusRequester(playFocusRequester)
                    } else {
                        Modifier
                    }
                )
        ) {
            if (waiting) {
                LoadingIndicator(
                    color = LocalContentColor.current,
                    modifier = Modifier.size(PLAY_ICON_SIZE)
                )
            } else {
                Icon(
                    imageVector = when {
                        ended -> Icons.Filled.Replay
                        playing -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    },
                    contentDescription = when {
                        ended -> stringResource(Res.string.player_replay)
                        playing -> stringResource(Res.string.player_pause)
                        else -> stringResource(Res.string.player_play)
                    },
                    modifier = Modifier.size(PLAY_ICON_SIZE)
                )
            }
        }
        IconButton(
            onClick = {
                onInteraction()
                val limit = player.duration.coerceAtLeast(0)
                player.seekTo((player.currentPosition + SEEK_STEP_MS).coerceAtMost(limit))
            },
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = playerSurfaceColor().copy(alpha = TRANSPORT_ALPHA),
                contentColor = playerContentColor()
            )
        ) {
            Icon(
                Icons.Filled.Forward10,
                contentDescription = stringResource(Res.string.preview_forward_10_seconds)
            )
        }
    }
}

/**
 * Barra de baixo do leitor de vídeo com o aspeto do Teldra (a mesma do leitor de
 * música): barra do tempo e Anterior / −10 s / Pausa (azul) / Stop (vermelho) /
 * +10 s / Seguinte. Ao alto só os ícones; deitado também os nomes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TeldraVideoBar(
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    /** Null while casting: stopping is «Parar a transmissão», in the cast button. */
    onStop: (() -> Unit)?,
    playing: Boolean,
    ended: Boolean,
    waiting: Boolean,
    position: Long,
    duration: Long,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    playlist: VideoPlaylist?,
    onInteraction: () -> Unit,
    playFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val wide = wideLayout()
    val shape = RoundedCornerShape(11.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .clip(shape)
            .background(TeldraColors.bg3.copy(alpha = TELDRA_BAR_ALPHA))
            .border(BorderStroke(1.dp, TeldraColors.border), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(Formatters.duration(position), color = TeldraColors.muted, fontSize = 12.sp)
            Slider(
                value = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = onScrub,
                onValueChangeFinished = onScrubEnd,
                enabled = duration > 0,
                colors = SliderDefaults.colors(
                    thumbColor = TeldraColors.accent,
                    activeTrackColor = TeldraColors.accent,
                    inactiveTrackColor = TeldraColors.border,
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text(if (duration > 0) Formatters.duration(duration) else "--:--", color = TeldraColors.muted, fontSize = 12.sp)
        }
        val list = playlist?.takeIf { it.total > 1 }
        // Manter premido Anterior/Seguinte recua/avança rápido (como na música).
        val rewind = rememberHoldRepeat { onInteraction(); onSeekBy(-HOLD_SEEK_MS) }
        val forward = rememberHoldRepeat { onInteraction(); onSeekBy(HOLD_SEEK_MS) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            if (list != null) {
                VideoBarButton(Icons.Filled.SkipPrevious, musicString(R.string.music_previous), wide,
                    { rewind.tap { onInteraction(); list.previous() } }, Modifier.weight(1f), interactionSource = rewind.source)
            }
            VideoBarButton(Icons.Filled.Replay10, stringResource(Res.string.preview_back_10_seconds), wide && list == null, {
                onInteraction()
                onSeekBy(-SEEK_STEP_MS)
            }, Modifier.weight(1f))
            val playLabel = when {
                ended -> stringResource(Res.string.player_replay)
                playing -> musicString(R.string.music_pause)
                else -> musicString(R.string.music_play)
            }
            TeldraButton(
                onClick = {
                    onInteraction()
                    onTogglePlay()
                },
                kind = TeldraButtonKind.PLAY,
                modifier = Modifier
                    .weight(1f)
                    .then(if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier)
            ) {
                if (waiting) {
                    LoadingIndicator(color = LocalContentColor.current, modifier = Modifier.size(22.dp))
                } else {
                    Icon(
                        when {
                            ended -> Icons.Filled.Replay
                            playing -> Icons.Filled.Pause
                            else -> Icons.Filled.PlayArrow
                        },
                        contentDescription = playLabel,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (wide) {
                    Spacer(Modifier.width(4.dp))
                    TeldraButtonText(playLabel, bold = true)
                }
            }
            if (onStop != null) VideoBarButton(Icons.Filled.Stop, musicString(R.string.music_stop), wide, onStop,
                Modifier.weight(1f), kind = TeldraButtonKind.STOP, bold = true)
            VideoBarButton(Icons.Filled.Forward10, stringResource(Res.string.preview_forward_10_seconds), wide && list == null, {
                onInteraction()
                onSeekBy(SEEK_STEP_MS)
            }, Modifier.weight(1f))
            if (list != null) {
                VideoBarButton(Icons.Filled.SkipNext, musicString(R.string.music_next), wide,
                    { forward.tap { onInteraction(); list.next() } }, Modifier.weight(1f), interactionSource = forward.source)
            }
        }
        if (list != null && list.position > 0) {
            Text(
                musicString(R.string.video_of, list.position, list.total),
                color = TeldraColors.muted,
                fontSize = 11.5.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun VideoBarButton(
    icon: ImageVector,
    label: String,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: TeldraButtonKind = TeldraButtonKind.NORMAL,
    bold: Boolean = false,
    enabled: Boolean = true,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
) {
    TeldraButton(onClick = onClick, kind = kind, modifier = modifier, enabled = enabled, interactionSource = interactionSource) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        if (showLabel) {
            Spacer(Modifier.width(4.dp))
            TeldraButtonText(label, bold = bold)
        }
    }
}

@Composable
internal fun ExtraControl(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(expandFrom = Alignment.End) + fadeIn(),
        exit = shrinkHorizontally(shrinkTowards = Alignment.End) + fadeOut()
    ) {
        content()
    }
}

@Composable
internal fun ControlButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (active) TeldraColors.accentSoft else TeldraColors.bg2.copy(alpha = TELDRA_BUTTON_ALPHA),
            contentColor = if (active) TeldraColors.accentText else TeldraColors.text,
            disabledContainerColor = TeldraColors.bg2.copy(alpha = TELDRA_BUTTON_ALPHA / 2),
            disabledContentColor = TeldraColors.muted,
        ),
        modifier = Modifier.border(1.dp, if (active) TeldraColors.accent else TeldraColors.border, CircleShape)
    ) {
        Icon(imageVector = icon, contentDescription = description)
    }
}

private val LocalOverVideo = compositionLocalOf { true }

@Composable
private fun playerSurfaceColor(): Color =
    if (LocalOverVideo.current) Color.Black else MaterialTheme.colorScheme.surface

@Composable
private fun playerContentColor(): Color =
    if (LocalOverVideo.current) Color.White else MaterialTheme.colorScheme.onSurface

@Composable
private fun playerSecondaryColor(): Color =
    if (LocalOverVideo.current) {
        Color.White.copy(alpha = SECONDARY_ALPHA)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

internal fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"

internal val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private const val SEEK_STEP_MS = 10_000L
private const val TELDRA_BUTTON_ALPHA = 0.78f
private const val TELDRA_BAR_ALPHA = 0.9f
private const val PROGRESS_INTERVAL_MS = 250L
private const val SEEK_TOLERANCE_MS = 500L
private const val SCRIM_ALPHA = 0.35f
private const val SURFACE_ALPHA = 0.35f
private const val SECONDARY_ALPHA = 0.7f
private const val TRANSPORT_ALPHA = 0.7f
private val THUMB_WIDTH = 5.dp
private val THUMB_HEIGHT = 26.dp
private val PLAY_BUTTON_SIZE = 72.dp
private val PLAY_ICON_SIZE = 36.dp
internal val TOP_BAR_HEIGHT = 64.dp
