package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import org.koin.compose.koinInject
import com.drdisagree.teledrive.presentation.platform.LocalPlatformScreens
import kotlinx.coroutines.launch

import androidx.compose.runtime.rememberCoroutineScope

import com.drdisagree.teledrive.resources.files_search

import androidx.compose.material.icons.filled.Search

import com.drdisagree.teledrive.domain.model.FileCategory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.common.AppBackHandler
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.DayBucket
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.add
import com.drdisagree.teledrive.presentation.common.isInitialLoad
import com.drdisagree.teledrive.presentation.common.rememberPosition
import com.drdisagree.teledrive.presentation.components.ActionMenu
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.CollectionShortcuts
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.FastScroller
import com.drdisagree.teledrive.presentation.components.FastScrollerGutter
import com.drdisagree.teledrive.presentation.components.FileGridItem
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FolderInfoSheet
import com.drdisagree.teledrive.presentation.components.GALLERY_SORT_FIELDS
import com.drdisagree.teledrive.presentation.components.LazyIndexLocator
import com.drdisagree.teledrive.presentation.components.LineModel
import com.drdisagree.teledrive.presentation.components.MenuAction
import com.drdisagree.teledrive.presentation.components.PointerMenu
import com.drdisagree.teledrive.presentation.components.RefreshAction
import com.drdisagree.teledrive.presentation.components.RefreshableContent
import com.drdisagree.teledrive.presentation.components.RenameDialog
import com.drdisagree.teledrive.presentation.components.SortMenu
import com.drdisagree.teledrive.presentation.components.VerticalScrollbar
import com.drdisagree.teledrive.presentation.components.glass.GlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassStyles
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.glass.LocalGlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.liquidGlass
import com.drdisagree.teledrive.presentation.components.keyboardCollection
import com.drdisagree.teledrive.presentation.components.keyboardCollectionItem
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.pinchZoom
import com.drdisagree.teledrive.presentation.components.pointerBackground
import com.drdisagree.teledrive.presentation.components.pointerSelection
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.components.rememberKeyboardCollection
import com.drdisagree.teledrive.presentation.components.rememberPointerItems
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift
import com.drdisagree.teledrive.presentation.components.skeleton.CollectionSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.GridItemSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.ListItemSkeleton
import com.drdisagree.teledrive.presentation.components.skeleton.rememberShimmerBrush
import com.drdisagree.teledrive.presentation.files.FolderPickerHost
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_actions
import com.drdisagree.teledrive.resources.common_add_favorites
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear_selection
import com.drdisagree.teledrive.resources.common_confirm_trash_count_title
import com.drdisagree.teledrive.resources.common_deselect_all
import com.drdisagree.teledrive.resources.common_download
import com.drdisagree.teledrive.resources.common_make_available_offline
import com.drdisagree.teledrive.resources.common_move_trash
import com.drdisagree.teledrive.resources.common_organize
import com.drdisagree.teledrive.resources.common_remove_from_offline
import com.drdisagree.teledrive.resources.common_rename
import com.drdisagree.teledrive.resources.common_rename_file
import com.drdisagree.teledrive.resources.common_restore_trash_emptied
import com.drdisagree.teledrive.resources.common_select_all
import com.drdisagree.teledrive.resources.common_selection_count
import com.drdisagree.teledrive.resources.common_storage_actions
import com.drdisagree.teledrive.resources.common_upload
import com.drdisagree.teledrive.resources.date_days_ago
import com.drdisagree.teledrive.resources.date_today
import com.drdisagree.teledrive.resources.date_yesterday
import com.drdisagree.teledrive.resources.files_archive
import com.drdisagree.teledrive.resources.files_hide
import com.drdisagree.teledrive.resources.files_move_here
import com.drdisagree.teledrive.resources.files_move_to
import com.drdisagree.teledrive.resources.files_rename_folder
import com.drdisagree.teledrive.resources.files_sort
import com.drdisagree.teledrive.resources.gallery_albums_appear_organise_media
import com.drdisagree.teledrive.resources.gallery_no_albums
import com.drdisagree.teledrive.resources.gallery_no_media
import com.drdisagree.teledrive.resources.gallery_by_folders
import com.drdisagree.teledrive.resources.gallery_photos_videos_appear_here
import com.drdisagree.teledrive.resources.gallery_title
import com.drdisagree.teledrive.resources.info_details
import com.drdisagree.teledrive.resources.nav_gallery
import com.drdisagree.teledrive.resources.preview_remove_favorites
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
private fun DayHeaderRow(dayStartMillis: Long, modifier: Modifier = Modifier, month: Boolean = false) {
    Text(
        text = if (month) {
            // «dezembro 2026», como no Google Fotos com as fotos pequenas.
            java.text.SimpleDateFormat("LLLL yyyy", java.util.Locale.getDefault()).format(java.util.Date(dayStartMillis))
        } else when (val bucket = Formatters.dayBucket(dayStartMillis)) {
            DayBucket.Today -> stringResource(Res.string.date_today)
            DayBucket.Yesterday -> stringResource(Res.string.date_yesterday)
            is DayBucket.DaysAgo -> stringResource(Res.string.date_days_ago, bucket.days)
            is DayBucket.Absolute -> bucket.text
        },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .semantics { heading() }
            .padding(start = 4.dp, top = 12.dp, bottom = 4.dp)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GalleryTabSelector(
    selected: GalleryTab,
    onSelect: (GalleryTab) -> Unit
) {
    val backdrop = LocalGlassBackdrop.current
    val compact = LocalPlatformCapabilities.current.usesPointerSelection
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (backdrop != null) {
            GlassToolbarItem(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                TabButtons(selected, onSelect, backdrop, compact)
            }
        } else {
            Box(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                TabButtons(selected, onSelect, null, compact)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun translucentToggleColors(): ToggleButtonColors {
    val colors = ToggleButtonDefaults.toggleButtonColors()
    return colors.copy(
        containerColor = colors.containerColor.copy(alpha = TAB_ALPHA),
        checkedContainerColor = Color.Transparent,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabButtons(
    selected: GalleryTab,
    onSelect: (GalleryTab) -> Unit,
    backdrop: GlassBackdrop?,
    compact: Boolean
) {
    if (backdrop == null) {
        TabButtonRow(selected, onSelect, null, compact)
        return
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        TabButtonRow(selected, onSelect, backdrop, compact)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabButtonRow(
    selected: GalleryTab,
    onSelect: (GalleryTab) -> Unit,
    backdrop: GlassBackdrop?,
    compact: Boolean
) {
    Row(
        modifier = if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        GalleryTab.entries.forEachIndexed { index, tab ->
            val checked = tab == selected
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(tab) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    GalleryTab.entries.lastIndex ->
                        ButtonGroupDefaults.connectedTrailingButtonShapes()

                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(
                    horizontal = if (compact) COMPACT_TAB_PADDING else 2.dp,
                    vertical = 10.dp
                ),
                colors = if (backdrop != null) {
                    translucentToggleColors()
                } else {
                    ToggleButtonDefaults.toggleButtonColors()
                },
                modifier = (if (compact) Modifier else Modifier.weight(1f)).then(
                    if (backdrop != null && checked) {
                        Modifier.liquidGlass(
                            backdrop,
                            GlassStyles.indicator(MaterialTheme.colorScheme.secondaryContainer)
                        )
                    } else {
                        Modifier
                    }
                )
            ) {
                // «Documentos» tem de caber inteiro: letras um pouco mais juntas e, se
                // ainda assim não couber, o texto encolhe em vez de cortar.
                androidx.compose.foundation.text.BasicText(
                    text = stringResource(tab.labelRes),
                    style = MaterialTheme.typography.labelLarge.copy(
                        letterSpacing = (-0.2).sp,
                        color = androidx.compose.material3.LocalContentColor.current
                    ),
                    maxLines = 1,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                        minFontSize = 10.sp,
                        maxFontSize = MaterialTheme.typography.labelLarge.fontSize
                    )
                )
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<MediaAlbum>,
    columns: Int,
    topPadding: Dp,
    bottomPadding: Dp,
    onOpenAlbum: (MediaAlbum) -> Unit,
    onAlbumMenu: (MediaAlbum, Offset) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit
) {
    if (albums.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.PhotoLibrary,
            title = stringResource(Res.string.gallery_no_albums),
            description = stringResource(Res.string.gallery_albums_appear_organise_media),
            modifier = Modifier.padding(top = topPadding)
        )
        return
    }
    val gridState = rememberLazyGridState()
    val keyboard = rememberKeyboardCollection(gridState, columns)
    val pointer = LocalPlatformCapabilities.current.usesPointerSelection
    var highlighted by remember { mutableStateOf<String?>(null) }
    Box {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .keyboardCollection(keyboard, albums.size)
                .pinchZoom(onZoomIn = onZoomIn, onZoomOut = onZoomOut)
                .pointerBackground(
                    enabled = pointer,
                    onClick = { highlighted = null },
                    onContextMenu = {},
                    onBack = null
                ),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 12.dp + topPadding,
                bottom = 12.dp + bottomPadding
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(
                albums,
                key = { _, album -> album.folderId ?: UNFILED_ALBUM_KEY }
            ) { index, album ->
                val key = album.folderId ?: UNFILED_ALBUM_KEY
                AlbumCard(
                    album = album,
                    onClick = { onOpenAlbum(album) },
                    selected = pointer && highlighted == key,
                    modifier = Modifier
                        .pointerSelection(
                            enabled = pointer,
                            onClick = { highlighted = key },
                            onOpen = {
                                highlighted = null
                                onOpenAlbum(album)
                            },
                            onDrag = {},
                            onContextMenu = { at ->
                                if (album.folderId != null) {
                                    highlighted = key
                                    onAlbumMenu(album, at)
                                }
                            }
                        )
                        .keyboardCollectionItem(keyboard, index)
                        .animateItem()
                )
            }
        }
        VerticalScrollbar(gridState, PaddingValues(top = topPadding, bottom = bottomPadding))
    }
}

private const val UNFILED_ALBUM_KEY = "__unfiled__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenAlbum: (MediaAlbum) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenSearch: ((FileCategory?) -> Unit)? = null,
    viewModel: GalleryViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tabRequest by GalleryTabRequest.pending.collectAsStateWithLifecycle()
    LaunchedEffect(tabRequest) { if (tabRequest != null) viewModel.consumeTabRequest() }
    val media = viewModel.pagedMedia.collectAsLazyPagingItems()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    var confirmTrash by remember { mutableStateOf(false) }
    var showSelectionOverflow by remember { mutableStateOf(false) }
    var showMovePicker by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val renameTarget by viewModel.renameTarget.collectAsStateWithLifecycle()

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)

    if (showMovePicker) {
        FolderPickerHost(
            title = stringResource(Res.string.files_move_to),
            confirmLabel = stringResource(Res.string.files_move_here),
            loadChildren = viewModel::childFolders,
            createFolder = viewModel::createFolderIn,
            onConfirm = { target ->
                showMovePicker = false
                viewModel.moveSelected(target)
            },
            onDismiss = { showMovePicker = false }
        )
    }

    if (confirmTrash) {
        ConfirmDialog(
            title = stringResource(
                Res.string.common_confirm_trash_count_title,
                state.selection.size
            ),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                confirmTrash = false
                viewModel.trashSelected()
            },
            onDismiss = { confirmTrash = false }
        )
    }

    renameTarget?.let { file ->
        RenameDialog(
            title = stringResource(Res.string.common_rename_file),
            initialValue = file.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmRename,
            onDismiss = viewModel::dismissRename
        )
    }

    AppBackHandler(enabled = state.selectionMode) { viewModel.clearSelection() }

    val mediaListState = rememberSaveable(state.tab, saver = LazyListState.Saver) {
        LazyListState()
    }
    val allSelected by viewModel.allSelected.collectAsStateWithLifecycle()
    val previewSequence by viewModel.previewSequence.collectAsStateWithLifecycle()
    val mediaGridState = rememberSaveable(state.tab, saver = LazyGridState.Saver) {
        LazyGridState()
    }
    val scrolled = if (state.viewMode == ViewMode.LIST) mediaListState else mediaGridState
    if (state.viewMode == ViewMode.LIST) {
        mediaListState.rememberPosition(viewModel.listPosition, media.itemCount)
    } else {
        mediaGridState.rememberPosition(viewModel.listPosition, media.itemCount)
    }
    val lifted by rememberToolbarLift(scrolled)
    val selectionActions = if (state.selectionMode) {
        val storage = buildList {
            if (state.capabilities.canDownload) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_download),
                        icon = Icons.Filled.Download
                    ) { viewModel.downloadSelected() }
                )
            }
            if (state.capabilities.canUpload) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_upload),
                        icon = Icons.Filled.Upload
                    ) { viewModel.uploadSelected() }
                )
            }
        }
        val organize = buildList {
            add(
                MenuAction(
                    label = stringResource(
                        if (state.allSelectedFavorite) {
                            Res.string.preview_remove_favorites
                        } else {
                            Res.string.common_add_favorites
                        }
                    ),
                    icon = if (state.allSelectedFavorite) {
                        Icons.Filled.Star
                    } else {
                        Icons.Filled.StarOutline
                    }
                ) { viewModel.favoriteSelected(!state.allSelectedFavorite) }
            )
            add(
                MenuAction(
                    label = stringResource(
                        if (state.allSelectedAvailableOffline) {
                            Res.string.common_remove_from_offline
                        } else {
                            Res.string.common_make_available_offline
                        }
                    ),
                    icon = Icons.Filled.OfflinePin
                ) { viewModel.setSelectedAvailableOffline(!state.allSelectedAvailableOffline) }
            )
            add(
                MenuAction(
                    label = stringResource(Res.string.files_hide),
                    icon = Icons.Filled.VisibilityOff
                ) { viewModel.hideSelected(true) }
            )
            add(
                MenuAction(
                    label = stringResource(Res.string.files_archive),
                    icon = Icons.Filled.Archive
                ) { viewModel.archiveSelected(true) }
            )
        }
        val actions = buildList {
            if (state.selection.size == 1) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_rename),
                        icon = Icons.Filled.DriveFileRenameOutline
                    ) { viewModel.requestRenameSelected() }
                )
            }
            add(
                MenuAction(
                    label = stringResource(Res.string.files_move_to),
                    icon = Icons.AutoMirrored.Filled.DriveFileMove
                ) { showMovePicker = true }
            )
            if (storage.isNotEmpty()) {
                add(
                    MenuAction(
                        label = stringResource(Res.string.common_storage_actions),
                        icon = Icons.Filled.Storage,
                        children = storage
                    )
                )
            }
            add(
                MenuAction(
                    label = stringResource(Res.string.common_organize),
                    icon = Icons.Filled.Tune,
                    children = organize
                )
            )
            add(
                MenuAction(
                    label = stringResource(Res.string.common_move_trash),
                    icon = Icons.Filled.DeleteOutline
                ) { confirmTrash = true }
            )
        }
        actions
    } else {
        emptyList()
    }
    val pointer = LocalPlatformCapabilities.current.usesPointerSelection
    val clickSelected by viewModel.clickSelection.collectAsStateWithLifecycle()
    val plainClick = pointer && clickSelected
    var contextMenuAt by remember { mutableStateOf<Offset?>(null) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    var contextCreatedSelection by remember { mutableStateOf(false) }
    var albumMenuAt by remember { mutableStateOf<Offset?>(null) }
    var albumTrashId by remember { mutableStateOf<String?>(null) }
    val albumFolder by viewModel.albumFolder.collectAsStateWithLifecycle()
    val albumRename by viewModel.albumRename.collectAsStateWithLifecycle()
    val albumInfo by viewModel.albumInfo.collectAsStateWithLifecycle()
    val albumActions = albumFolder?.let { folder ->
        val storage = listOf(
            MenuAction(
                label = stringResource(Res.string.common_download),
                icon = Icons.Filled.Download
            ) { viewModel.downloadAlbum(folder.id) }
        )
        val organize = listOf(
            MenuAction(
                label = stringResource(
                    if (folder.isFavorite) {
                        Res.string.preview_remove_favorites
                    } else {
                        Res.string.common_add_favorites
                    }
                ),
                icon = if (folder.isFavorite) Icons.Filled.Star else Icons.Filled.StarOutline
            ) { viewModel.setAlbumFavorite(folder.id, !folder.isFavorite) },
            MenuAction(
                label = stringResource(
                    if (folder.isAvailableOffline) {
                        Res.string.common_remove_from_offline
                    } else {
                        Res.string.common_make_available_offline
                    }
                ),
                icon = Icons.Filled.OfflinePin
            ) { viewModel.setAlbumAvailableOffline(folder.id, !folder.isAvailableOffline) },
            MenuAction(
                label = stringResource(Res.string.files_hide),
                icon = Icons.Filled.VisibilityOff
            ) { viewModel.setAlbumHidden(folder.id, true) },
            MenuAction(
                label = stringResource(Res.string.files_archive),
                icon = Icons.Filled.Archive
            ) { viewModel.setAlbumArchived(folder.id, true) }
        )
        listOf(
            MenuAction(
                label = stringResource(Res.string.common_rename),
                icon = Icons.Filled.DriveFileRenameOutline
            ) { viewModel.requestAlbumRename(folder) },
            MenuAction(
                label = stringResource(Res.string.common_storage_actions),
                icon = Icons.Filled.Storage,
                children = storage
            ),
            MenuAction(
                label = stringResource(Res.string.common_organize),
                icon = Icons.Filled.Tune,
                children = organize
            ),
            MenuAction(
                label = stringResource(Res.string.info_details),
                icon = Icons.Outlined.Info
            ) { viewModel.showAlbumInfo(folder) },
            MenuAction(
                label = stringResource(Res.string.common_move_trash),
                icon = Icons.Filled.DeleteOutline
            ) { albumTrashId = folder.id }
        )
    }.orEmpty()
    albumRename?.let { folder ->
        RenameDialog(
            title = stringResource(Res.string.files_rename_folder),
            initialValue = folder.name,
            confirmLabel = stringResource(Res.string.common_rename),
            onConfirm = viewModel::confirmAlbumRename,
            onDismiss = viewModel::dismissAlbumRename
        )
    }
    albumTrashId?.let { id ->
        ConfirmDialog(
            title = stringResource(Res.string.common_confirm_trash_count_title, 1),
            message = stringResource(Res.string.common_restore_trash_emptied),
            confirmLabel = stringResource(Res.string.common_move_trash),
            destructive = true,
            onConfirm = {
                albumTrashId = null
                viewModel.trashAlbum(id)
            },
            onDismiss = { albumTrashId = null }
        )
    }
    albumInfo?.let { folder ->
        FolderInfoSheet(folder = folder, onDismiss = viewModel::dismissAlbumInfo)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { screenOrigin = it.positionInRoot() }
    ) {
        PointerMenu(
            at = albumMenuAt?.minus(screenOrigin),
            actions = albumActions,
            onDismiss = {
                albumMenuAt = null
                viewModel.dismissAlbumMenu()
            }
        )
        PointerMenu(
            at = contextMenuAt?.minus(screenOrigin),
            actions = selectionActions,
            onDismiss = { acted ->
                contextMenuAt = null
                if (!acted && contextCreatedSelection) viewModel.clearSelection()
            }
        )
        var tabsVisible by remember { mutableStateOf(true) }
        val mediaScrolls by remember(scrolled) {
            derivedStateOf { scrolled.canScrollForward || scrolled.canScrollBackward }
        }
        LaunchedEffect(state.tab) { tabsVisible = true }
        LaunchedEffect(mediaScrolls) { if (!mediaScrolls) tabsVisible = true }
        val tabScrollConnection = remember {
            object : NestedScrollConnection {
                @Suppress("SameReturnValue")
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (!mediaScrolls) return Offset.Zero
                    when {
                        available.y < -TAB_SCROLL_THRESHOLD -> tabsVisible = false
                        available.y > TAB_SCROLL_THRESHOLD -> tabsVisible = true
                    }
                    return Offset.Zero
                }
            }
        }

        GlassScaffold(
            snackbarHost = {
                BottomBarSnackbarHost(
                    hostState = snackbarHostState,
                    applyInset = !state.selectionMode
                )
            },
            topBar = {
                    Column {
                    if (state.selectionMode && !plainClick) {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                GlassToolbarTitle {
                                    Text(
                                        text = stringResource(
                                            Res.string.common_selection_count,
                                            state.selection.size
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            navigationIcon = {
                                GlassToolbarItem {
                                    IconButton(onClick = viewModel::clearSelection) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(Res.string.common_clear_selection)
                                        )
                                    }
                                }
                            },
                            actions = {
                                GlassToolbarItem {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                if (allSelected) viewModel.clearSelection() else viewModel.selectAll()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (allSelected) {
                                                    Icons.Filled.Deselect
                                                } else {
                                                    Icons.Filled.SelectAll
                                                },
                                                contentDescription = if (allSelected) {
                                                    stringResource(Res.string.common_deselect_all)
                                                } else {
                                                    stringResource(Res.string.common_select_all)
                                                }
                                            )
                                        }
                                        Box {
                                            IconButton(onClick = { showSelectionOverflow = true }) {
                                                Icon(
                                                    Icons.Filled.MoreVert,
                                                    contentDescription = stringResource(Res.string.common_actions)
                                                )
                                            }
                                            ActionMenu(
                                                expanded = showSelectionOverflow,
                                                onDismissRequest = { showSelectionOverflow = false },
                                                actions = selectionActions
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        TopAppBar(
                            colors = liftedTopAppBarColors(lifted),
                            title = {
                                GlassToolbarTitle {
                                    Text(state.albumTitle ?: stringResource(Res.string.gallery_title))
                                }
                            },
                            navigationIcon = {
                                onBack?.let {
                                    GlassToolbarItem {
                                        IconButton(onClick = it) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = stringResource(Res.string.common_back)
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                // Pedido do Bruno: os 4 separadores com os mesmos botões, pela mesma
                                // ordem (pastas, vistas, ordenar, procurar), e a lupa no extremo direito.
                                if (!state.isAlbumView) {
                                    val folderModes by GalleryFolderMode.enabled.collectAsStateWithLifecycle()
                                    val byFolder = folderModes[state.tab] == true
                                    IconButton(onClick = viewModel::toggleFolderMode) {
                                        Icon(
                                            if (byFolder) Icons.Filled.FolderOpen else Icons.Outlined.Folder,
                                            contentDescription = stringResource(Res.string.gallery_by_folders),
                                            tint = if (byFolder) androidx.compose.ui.graphics.Color(0xFF3B9EFF) else androidx.compose.material3.LocalContentColor.current
                                        )
                                    }
                                }
                                if (!state.isAlbumView && state.tab != GalleryTab.MUSIC) {
                                    IconButton(onClick = {
                                        viewModel.setTabViewMode(state.tab, if (state.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
                                    }) {
                                        Icon(
                                            if (state.viewMode == ViewMode.LIST) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                                            contentDescription = null
                                        )
                                    }
                                }
                                GlassToolbarItem {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RefreshAction(refreshing = refreshing, onRefresh = viewModel::refresh)
                                        if (state.tab == GalleryTab.MUSIC && !state.isAlbumView) {
                                            LocalPlatformScreens.current.MusicSortAction()
                                        } else {
                                            var showSortMenu by remember { mutableStateOf(false) }
                                            Box {
                                                IconButton(onClick = { showSortMenu = true }) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.Sort,
                                                        contentDescription = stringResource(Res.string.files_sort)
                                                    )
                                                }
                                                SortMenu(
                                                    expanded = showSortMenu,
                                                    current = state.sortField,
                                                    direction = state.sortDirection,
                                                    onDismiss = { showSortMenu = false },
                                                    onSelect = { field, direction ->
                                                        showSortMenu = false
                                                        viewModel.setSort(field, direction)
                                                    },
                                                    fields = GALLERY_SORT_FIELDS
                                                )
                                            }
                                        }
                                        // Procurar adapta-se ao separador: Fotos procura fotos, Vídeos procura vídeos.
                                        onOpenSearch?.let { open ->
                                            IconButton(onClick = {
                                                open(
                                                    when {
                                                        state.isAlbumView -> null
                                                        state.tab == GalleryTab.PHOTOS -> FileCategory.IMAGE
                                                        state.tab == GalleryTab.VIDEOS -> FileCategory.VIDEO
                                                        state.tab == GalleryTab.MUSIC -> FileCategory.AUDIO
                                                        else -> FileCategory.DOCUMENT
                                                    }
                                                )
                                            }) {
                                                Icon(Icons.Filled.Search, contentDescription = stringResource(Res.string.files_search))
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }
                        if (!state.isAlbumView) {
                            AnimatedVisibility(
                                visible = tabsVisible,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column {
                                    GalleryTabSelector(
                                        selected = state.tab,
                                        onSelect = viewModel::setTab
                                    )
                                    // Discos ativos, compactos, como no painel do PC.
                                    com.drdisagree.teledrive.presentation.components.DiskChipsRow(
                                        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp)
                                    )
                                    if (state.tab != GalleryTab.MUSIC) {
                                        val browse by viewModel.folderBrowse.collectAsStateWithLifecycle()
                                        browse?.let { FolderBrowseStrip(it, onOpen = viewModel::openFolder) }
                                    }
                                }
                            }
                        }
                    }
            }
        ) { padding ->
            val density = LocalDensity.current
            val contentTop = padding.calculateTopPadding()
            val rebuild = com.drdisagree.teledrive.presentation.components.rememberRebuildingIndex()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(tabScrollConnection)
            ) {
                if (state.tab == GalleryTab.MUSIC && !state.isAlbumView) {
                    // A biblioteca de música é um separador da Galeria (pedido do Bruno).
                    Box(Modifier.fillMaxSize().padding(top = contentTop)) {
                        LocalPlatformScreens.current.Music(embedded = true)
                    }
                    return@Box
                }

                val mediaIdAt: (Int) -> String? = { index ->
                    (media.peek(index) as? GalleryListItem.Media)?.file?.id
                }
                val listDragSelect = rememberDragSelect(
                    listState = mediaListState,
                    onStart = viewModel::startRangeSelection,
                    onRange = { range ->
                        viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt))
                    },
                    onEnd = viewModel::endRangeSelection
                )
                val gridDragSelect = rememberDragSelect(
                    gridState = mediaGridState,
                    onStart = viewModel::startRangeSelection,
                    onRange = { range ->
                        viewModel.extendRangeSelection(range.mapNotNull(mediaIdAt))
                    },
                    onEnd = viewModel::endRangeSelection
                )
                val locator = remember { LazyIndexLocator() }
                val clickSelection by viewModel.clickSelection.collectAsStateWithLifecycle()
                val pointerItems = rememberPointerItems(
                    resetKey = state.tab,
                    selectionActive = state.selectionMode,
                    itemCount = media.itemCount,
                    clickSelection = clickSelection,
                    isSelected = { index -> mediaIdAt(index) in state.selection },
                    selectOnly = { index, byClick ->
                        mediaIdAt(index)?.let { viewModel.selectOnly(it, byClick) }
                    },
                    toggle = { index -> mediaIdAt(index)?.let(viewModel::toggleSelection) },
                    selectRange = { range -> viewModel.selectRange(range.mapNotNull(mediaIdAt)) },
                    open = { index -> mediaIdAt(index)?.let { onOpenFile(it, previewSequence) } },
                    isSelectable = { index -> mediaIdAt(index) != null },
                    indexAt = { at ->
                        if (state.viewMode == ViewMode.LIST) {
                            locator.indexAt(mediaListState, at)
                        } else {
                            locator.indexAt(mediaGridState, at)
                        }
                    },
                    onContextMenu = { at, created ->
                        contextMenuAt = at
                        contextCreatedSelection = created
                    }
                )
                val pointerItem = pointerItems.item
                val ticks = !pointerItems.clickSelection
                val background = Modifier.pointerBackground(
                    enabled = pointer,
                    onClick = viewModel::clearSelection,
                    onContextMenu = {},
                    onBack = onBack
                )
                val days by viewModel.days.collectAsStateWithLifecycle()
                val folderBrowsing by viewModel.folderBrowse.collectAsStateWithLifecycle()
                val lineModel = remember(days, state.viewMode, state.gridSize) {
                    days.takeIf { it.isNotEmpty() }?.let { list ->
                        LineModel.days(
                            list.map { it.count },
                            if (state.viewMode == ViewMode.LIST) 1 else state.gridSize
                        )
                    }
                }
                val dayStarts = remember(days) {
                    var next = 0
                    IntArray(days.size) { day -> next.also { next += days[day].count + 1 } }
                }
                val jumpScope = rememberCoroutineScope()
                val dateLabel: (Int) -> String? = { index ->
                    var low = 0
                    var high = dayStarts.lastIndex
                    while (low < high) {
                        val mid = (low + high + 1) / 2
                        if (dayStarts[mid] <= index) low = mid else high = mid - 1
                    }
                    days.getOrNull(low)?.let { Formatters.date(it.dayStartMillis) }
                }
                val isMedia: (Int) -> Boolean = { index ->
                    index < media.itemCount && media.peek(index) is GalleryListItem.Media
                }
                val listKeyboard = rememberKeyboardCollection(mediaListState, isItem = isMedia)
                val gridKeyboard = rememberKeyboardCollection(mediaGridState, state.gridSize, isMedia)
                val selectIfNone: (Int) -> Unit = { index ->
                    if (!state.selectionMode) mediaIdAt(index)?.let(viewModel::toggleSelection)
                }
                val shortcuts = CollectionShortcuts(
                    onToggleSelect = { index -> mediaIdAt(index)?.let(viewModel::toggleSelection) },
                    onSelectAll = viewModel::selectAll,
                    onDelete = { index ->
                        selectIfNone(index)
                        if (viewModel.hasSelection()) confirmTrash = true
                    },
                    onRename = { index -> mediaIdAt(index)?.let(viewModel::requestRename) },
                    onCut = { index ->
                        selectIfNone(index)
                        viewModel.cutSelected()
                    },
                    onBack = onBack,
                    onClear = if (state.selectionMode) viewModel::clearSelection else null
                )
                RefreshableContent(
                    isRefreshing = refreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize(),
                    indicatorPadding = PaddingValues(top = contentTop)
                ) {
                    when {
                        media.isInitialLoad || !state.loaded -> {
                            val list = state.viewMode == ViewMode.LIST
                            val edge = if (list) 8.dp else 12.dp
                            GallerySkeleton(
                                columns = state.gridSize,
                                list = list,
                                contentPadding = PaddingValues(
                                    start = edge,
                                    end = edge,
                                    top = edge + contentTop,
                                    bottom = edge + padding.calculateBottomPadding() +
                                            LocalBottomBarInset.current
                                )
                            )
                        }

                        media.itemCount == 0 && rebuild.first -> com.drdisagree.teledrive.presentation.components.RebuildingIndexCard(
                            rebuild.second,
                            Modifier.padding(top = contentTop + 12.dp).padding(horizontal = 16.dp)
                        )

                        media.itemCount == 0 && folderBrowsing != null -> Box(Modifier.fillMaxSize())

                        media.itemCount == 0 -> EmptyState(
                            icon = Icons.Outlined.Photo,
                            title = stringResource(Res.string.gallery_no_media),
                            description = stringResource(Res.string.gallery_photos_videos_appear_here),
                            modifier = Modifier.padding(top = contentTop)
                        )

                        state.viewMode == ViewMode.LIST -> Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = mediaListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .keyboardCollection(
                                        listKeyboard,
                                        media.itemCount,
                                        shortcuts,
                                        label = stringResource(Res.string.nav_gallery)
                                    )
                                    .pinchZoom(
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut
                                    )
                                    .then(if (pointer) locator.modifier else listDragSelect)
                                    .then(background),
                                contentPadding = PaddingValues(
                                    start = 8.dp,
                                    end = 8.dp,
                                    top = 8.dp + contentTop,
                                    bottom = 8.dp + padding.calculateBottomPadding() + LocalBottomBarInset.current
                                ).add(end = if (pointer) FastScrollerGutter - 8.dp else 0.dp)
                            ) {
                                items(
                                    count = media.itemCount,
                                    key = media.itemKey { it.key }
                                ) { index ->
                                    when (val item = media[index]) {
                                        is GalleryListItem.DayHeader -> DayHeaderRow(
                                            dayStartMillis = item.dayStartMillis,
                                            modifier = Modifier.animateItem(),
                                            month = item.month
                                        )

                                        is GalleryListItem.Media -> if (!state.isAlbumView) {
                                            val file = item.file
                                            VideoListRow(
                                                file = file,
                                                folderParts = { viewModel.folderParts(file) },
                                                selected = file.id in state.selection,
                                                onlySelected = state.selection.size == 1 && file.id in state.selection,
                                                onClick = {
                                                    if (state.selectionMode && !pointer) {
                                                        viewModel.toggleSelection(file.id)
                                                    } else {
                                                        onOpenFile(file.id, previewSequence)
                                                    }
                                                },
                                                onLongClick = { viewModel.toggleSelection(file.id) },
                                                modifier = Modifier
                                                    .then(pointerItem(index))
                                                    .keyboardCollectionItem(listKeyboard, index)
                                                    .animateItem()
                                            )
                                        } else {
                                            val file = item.file
                                            FileListItem(
                                                file = file,
                                                selected = file.id in state.selection,
                                                checked = file.id in state.selection && ticks,
                                                selectionMode = state.selectionMode,
                                                onClick = {
                                                    if (state.selectionMode && !pointer) {
                                                        viewModel.toggleSelection(file.id)
                                                    } else {
                                                        onOpenFile(file.id, previewSequence)
                                                    }
                                                },
                                                onLongClick = { viewModel.toggleSelection(file.id) },
                                                modifier = Modifier
                                                    .then(pointerItem(index))
                                                    .keyboardCollectionItem(listKeyboard, index)
                                                    .animateItem()
                                            )
                                        }

                                        null -> ListItemSkeleton(rememberShimmerBrush())
                                    }
                                }
                            }
                            MonthYearJump(
                                days = days,
                                dayStarts = dayStarts,
                                firstVisibleIndex = mediaListState.firstVisibleItemIndex,
                                visible = true,
                                onJump = { index -> jumpScope.launch { mediaListState.scrollToItem(index) } },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp + contentTop)
                            )
                            FastScroller(
                                state = mediaListState,
                                model = lineModel,
                                label = dateLabel,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(
                                        top = 8.dp + contentTop,
                                        bottom = padding.calculateBottomPadding() +
                                                LocalBottomBarInset.current + 8.dp
                                    )
                            )
                        }

                        else -> Box(Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                state = mediaGridState,
                                columns = GridCells.Fixed(state.gridSize),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .keyboardCollection(
                                        gridKeyboard,
                                        media.itemCount,
                                        shortcuts,
                                        label = stringResource(Res.string.nav_gallery)
                                    )
                                    .pinchZoom(
                                        onZoomIn = viewModel::zoomIn,
                                        onZoomOut = viewModel::zoomOut
                                    )
                                    .then(if (pointer) locator.modifier else gridDragSelect)
                                    .then(background),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 12.dp + contentTop,
                                    bottom = 12.dp + padding.calculateBottomPadding() + LocalBottomBarInset.current
                                ).add(end = if (pointer) FastScrollerGutter - 8.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(
                                    count = media.itemCount,
                                    key = media.itemKey { it.key },
                                    span = { index ->
                                        if (media.peek(index) is GalleryListItem.DayHeader) {
                                            GridItemSpan(maxLineSpan)
                                        } else {
                                            GridItemSpan(1)
                                        }
                                    }
                                ) { index ->
                                    when (val item = media[index]) {
                                        is GalleryListItem.DayHeader -> DayHeaderRow(
                                            dayStartMillis = item.dayStartMillis,
                                            modifier = Modifier.animateItem(),
                                            month = item.month
                                        )

                                        is GalleryListItem.Media -> {
                                            val file = item.file
                                            FileGridItem(
                                                file = file,
                                                selected = file.id in state.selection,
                                                checked = file.id in state.selection && ticks,
                                                compact = true,
                                                onClick = {
                                                    if (state.selectionMode && !pointer) {
                                                        viewModel.toggleSelection(file.id)
                                                    } else {
                                                        onOpenFile(file.id, previewSequence)
                                                    }
                                                },
                                                onLongClick = { viewModel.toggleSelection(file.id) },
                                                modifier = Modifier
                                                    .then(pointerItem(index))
                                                    .keyboardCollectionItem(gridKeyboard, index)
                                                    .animateItem()
                                            )
                                        }

                                        null -> GridItemSkeleton(rememberShimmerBrush(), compact = true)
                                    }
                                }
                            }
                            MonthYearJump(
                                days = days,
                                dayStarts = dayStarts,
                                firstVisibleIndex = mediaGridState.firstVisibleItemIndex,
                                visible = true,
                                onJump = { index -> jumpScope.launch { mediaGridState.scrollToItem(index) } },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp + contentTop)
                            )
                            FastScroller(
                                state = mediaGridState,
                                model = lineModel,
                                label = dateLabel,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(
                                        top = 8.dp + contentTop,
                                        bottom = padding.calculateBottomPadding() +
                                                LocalBottomBarInset.current + 8.dp
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val TAB_SCROLL_THRESHOLD = 6f

private val COMPACT_TAB_PADDING = 24.dp
private const val TAB_ALPHA = 0.4f


/** Vídeo em lista: nome, pasta, tamanho. Sem miniatura (as dos filmes não dizem nada e gastam). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun VideoListRow(
    file: com.drdisagree.teledrive.domain.model.DriveFile,
    folderParts: suspend () -> List<String>,
    selected: Boolean,
    /** Único ficheiro selecionado: o caminho completo aparece a rodar. */
    onlySelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val parts by androidx.compose.runtime.produceState(emptyList<String>(), file.id) { value = folderParts() }
    // Como nas outras apps: o meio do caminho fica encurtado («NAS Drive › … › Will And Grace»);
    // com este ficheiro selecionado sozinho, o caminho completo passa a rodar.
    val path = when {
        onlySelected || parts.size <= 2 -> parts.joinToString(" › ")
        else -> parts.first() + " › … › " + parts.last()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Icon(
                when {
                    selected -> Icons.Filled.CheckCircle
                    file.category == FileCategory.VIDEO -> Icons.Filled.Movie
                    file.category == FileCategory.IMAGE -> Icons.Filled.Image
                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "📁 " + path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                overflow = if (onlySelected) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = if (onlySelected) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 800) else Modifier
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.drdisagree.teledrive.presentation.components.KeySeal(file, Modifier.padding(end = 4.dp))
                Text(
                    Formatters.bytes(file.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            com.drdisagree.teledrive.presentation.components.IncompletePartsBadge(file.id, Modifier.padding(top = 2.dp))
        }
    }
}


/**
 * Modo «Por pastas»: linha fina com o caminho (encurtado ao meio; tocar numa parte volta
 * a ela) e as subpastas que têm ficheiros do tipo do separador.
 */
@Composable
private fun FolderBrowseStrip(browse: FolderBrowse, onOpen: (String?) -> Unit) {
    val accent = androidx.compose.ui.graphics.Color(0xFF3B9EFF)
    // Voltar sobe uma pasta (até à raiz do separador).
    com.drdisagree.teledrive.presentation.common.AppBackHandler(enabled = browse.path.isNotEmpty()) {
        onOpen(browse.path.dropLast(1).lastOrNull()?.first)
    }
    // Pedido do Bruno: a lista de ficheiros nunca passa por baixo das pastas (fundo opaco)
    // e há uma divisória que se arrasta com o dedo para dar mais ou menos espaço às pastas.
    var foldersHeight by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(220f) }
    val density = LocalDensity.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp)
    ) {
        // Caminho: Início › … › penúltima › atual (com muitas pastas, o meio encolhe).
        val parts: List<Pair<String?, String>> = listOf<Pair<String?, String>>(null to "📁") + browse.path
        val shown: List<Pair<String?, String>?> = if (parts.size <= 4) parts else listOf(parts[0], null) + parts.takeLast(2)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp)
        ) {
            shown.forEachIndexed { i, part ->
                if (i > 0) Text(" › ", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (part == null) {
                    Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                } else {
                    val last = i == shown.lastIndex
                    Text(
                        part.second,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (last) MaterialTheme.colorScheme.onSurface else accent,
                        maxLines = 1,
                        modifier = Modifier
                            .then(if (last) Modifier else Modifier.clickable { onOpen(part.first) })
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                    )
                }
            }
        }
        if (browse.subfolders.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = foldersHeight.dp).verticalScroll(rememberScrollState())
            ) {
                browse.subfolders.forEach { f ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpen(f.id) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                        Text(
                            f.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 12.dp)
                        )
                        Text(f.count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // Divisória móvel: arrastar para baixo mostra mais pastas, para cima mais ficheiros.
            val dragState = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
                foldersHeight = (foldersHeight + with(density) { delta.toDp().value }).coerceIn(0f, 560f)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .draggable(dragState, androidx.compose.foundation.gestures.Orientation.Vertical)
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Box(
                    Modifier
                        .width(44.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
        } else {
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.height(4.dp))
    }
}
