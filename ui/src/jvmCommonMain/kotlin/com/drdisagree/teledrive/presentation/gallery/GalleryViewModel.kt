package com.drdisagree.teledrive.presentation.gallery

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import androidx.paging.insertSeparators
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.GalleryDay
import com.drdisagree.teledrive.domain.model.GalleryEntry
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.domain.usecase.MakeAvailableOfflineUseCase
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.common.ListPosition
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.components.GridZoomLevel
import com.drdisagree.teledrive.presentation.components.MAX_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.MIN_GRID_COLUMNS
import com.drdisagree.teledrive.presentation.components.SelectionCapabilities
import com.drdisagree.teledrive.presentation.components.zoomedIn
import com.drdisagree.teledrive.presentation.components.zoomedOut
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_cut_count
import com.drdisagree.teledrive.resources.files_queued_for_download
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(
    savedStateHandle: SavedStateHandle,
    private val fileRepository: FileRepository,
    private val trashRepository: TrashRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val syncRepository: SyncRepository,
    private val makeAvailableOffline: MakeAvailableOfflineUseCase,
    private val clipboard: FileClipboard,
    private val channelRepository: com.drdisagree.teledrive.domain.repository.ChannelRepository
) : ViewModel() {

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private fun report(error: AppError) {
        _messages.tryEmit(error.toUiText())
    }

    private fun AppResult<*>.reportFailure() {
        if (this is AppResult.Failure) report(error)
    }

    private val route: Route.GalleryAlbum? = runCatching {
        savedStateHandle.toRoute<Route.GalleryAlbum>()
    }.getOrNull()

    private val albumFolderId: String? = route?.folderId
    private val isAlbumView: Boolean = route != null

    private val tab = MutableStateFlow(GalleryTabRequest.consume() ?: lastTab)
    private val sort = settingsRepository.preferences
        .map { it.gallerySortField to it.gallerySortDirection }
        .distinctUntilChanged()

    val listPosition = ListPosition(savedStateHandle)

    private val selection = MutableStateFlow<Set<String>>(emptySet())
    private var rangeBase: Set<String>? = null
    private val _allSelected = MutableStateFlow(false)
    private val _clickSelection = MutableStateFlow(false)
    val clickSelection: StateFlow<Boolean> = _clickSelection.asStateFlow()
    val allSelected: StateFlow<Boolean> = _allSelected.asStateFlow()

    /** Modo «Por pastas» do separador atual: pasta aberta (null = raiz), ou nada se desligado. */
    private val folderMode: Flow<Pair<Boolean, String?>> = combine(tab, GalleryFolderMode.enabled, GalleryFolderMode.folder) { t, on, open ->
        (!isAlbumView && t != GalleryTab.MUSIC && on[t] == true) to open[t]
    }.distinctUntilChanged()

    private val spec: Flow<FileQuerySpec> = combine(
        tab,
        sort,
        settingsRepository.preferences,
        folderMode
    ) { currentTab, (field, direction), _, (byFolder, openFolder) ->
        FileQuerySpec(
            folderId = if (byFolder) openFolder else albumFolderId,
            filterByFolder = isAlbumView || byFolder,
            categories = when {
                isAlbumView -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
                currentTab == GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
                currentTab == GalleryTab.DOCUMENTS -> listOf(FileCategory.DOCUMENT)
                else -> listOf(FileCategory.IMAGE)
            },
            showHidden = false,
            showArchived = false,
            sortField = field,
            sortDirection = direction
        )
    }.distinctUntilChanged()

    private val albums: Flow<List<MediaAlbum>> = settingsRepository.preferences
        .map { it.showHiddenFiles to it.showArchivedFiles }
        .distinctUntilChanged()
        .flatMapLatest {
            if (isAlbumView) flowOf(emptyList())
            else fileRepository.observeAlbums(showHidden = false, showArchived = false)
        }

    val previewSequence: StateFlow<PreviewSequence> = combine(tab, sort, folderMode) { current, (field, dir), (byFolder, openFolder) ->
        PreviewSequence(
            folderId = if (byFolder) openFolder else albumFolderId,
            filterByFolder = isAlbumView || byFolder,
            categories = when {
                isAlbumView -> listOf(FileCategory.IMAGE, FileCategory.VIDEO)
                current == GalleryTab.VIDEOS -> listOf(FileCategory.VIDEO)
                current == GalleryTab.DOCUMENTS -> listOf(FileCategory.DOCUMENT)
                else -> listOf(FileCategory.IMAGE)
            },
            sortField = field,
            sortDirection = dir
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreviewSequence())

    /**
     * Modo «Por pastas»: caminho da pasta aberta e as subpastas que têm (elas ou as de
     * dentro) ficheiros do tipo do separador, com quantos.
     */
    val folderBrowse: StateFlow<FolderBrowse?> = combine(tab, folderMode) { t, m -> t to m }
        .flatMapLatest { (t, mode) ->
            val (on, open) = mode
            if (!on) return@flatMapLatest flowOf(null)
            val category = when (t) {
                GalleryTab.VIDEOS -> FileCategory.VIDEO
                GalleryTab.DOCUMENTS -> FileCategory.DOCUMENT
                else -> FileCategory.IMAGE
            }
            fileRepository.observeFolderCounts(FileQuerySpec(categories = listOf(category))).map { direct ->
                val cache = HashMap<String, DriveFolder?>()
                suspend fun folder(id: String) = cache.getOrPut(id) { fileRepository.getFolder(id) }
                // Quantos ficheiros do tipo há em cada pasta, contando as de dentro.
                val counts = HashMap<String, Int>()
                for ((folderId, fileCount) in direct) {
                    var id: String? = folderId
                    var guard = 0
                    while (id != null && guard++ < 64) {
                        counts[id] = (counts[id] ?: 0) + fileCount
                        id = folder(id)?.parentId
                    }
                }
                val subs = counts.keys.mapNotNull { folder(it) }
                    .filter { it.parentId == open && it.trashedAt == null && !it.isHidden }
                    .map { TypedFolder(it.id, it.name, counts[it.id] ?: 0) }
                    .sortedBy { it.name.lowercase() }
                val path = ArrayList<Pair<String?, String>>()
                var id = open
                var guard = 0
                while (id != null && guard++ < 64) {
                    val f = folder(id) ?: break
                    path.add(0, f.id to f.name)
                    id = f.parentId
                }
                FolderBrowse(path, subs)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleFolderMode() = GalleryFolderMode.toggle(tab.value)

    fun openFolder(folderId: String?) = GalleryFolderMode.open(tab.value, folderId)

    /** Discos ativos (T: Telegram, G: Google Drive), os mesmos em todos os menus. */
    private val telegramActive = settingsRepository.preferences.map { it.diskTelegramActive }.distinctUntilChanged()

    /** Fotos com 5 ou mais por linha (dedos juntos): agrupadas por meses, como no Google Fotos. */
    private val monthMode: Flow<Boolean> = combine(
        tab,
        settingsRepository.preferences.map { it.galleryGridSize }.distinctUntilChanged()
    ) { current, size -> !isAlbumView && current == GalleryTab.PHOTOS && size >= MONTH_MODE_COLUMNS }
        .distinctUntilChanged()

    val pagedMedia: Flow<PagingData<GalleryListItem>> = combine(spec, telegramActive, monthMode) { a, b, c -> Triple(a, b, c) }
        .flatMapLatest { (current, _, months) ->
            when {
                months && current.isDated() -> pagedByMonth(current)
                else -> pagedItems(current)
            }
        }
        .cachedIn(viewModelScope)

    private fun pagedByMonth(spec: FileQuerySpec): Flow<PagingData<GalleryListItem>> {
        val scope = spec.categories.joinToString("+") { it.name } + ":m"
        return fileRepository.pagedFiles(spec).map { data ->
            data.map<DriveFile, GalleryListItem> { GalleryListItem.Media(it, scope) }
                .insertSeparators { before, after ->
                    val next = (after as? GalleryListItem.Media)?.file ?: return@insertSeparators null
                    val nextMonth = monthStart(timestampFor(next, spec.sortField))
                    val prevMonth = (before as? GalleryListItem.Media)?.file?.let { monthStart(timestampFor(it, spec.sortField)) }
                    if (prevMonth == nextMonth) null else GalleryListItem.DayHeader(nextMonth, scope, month = true)
                }
        }
    }

    /** Pasta de cada vídeo («T: › Filmes › Série»), para a lista dos vídeos. */
    private val folderPaths = java.util.concurrent.ConcurrentHashMap<String, String>()
    /**
     * Caminho do ficheiro começado pelo NOME do disco (sem letras de unidade no telemóvel):
     * «NAS Drive», «Vídeos», «Series TV», «Will And Grace».
     */
    suspend fun folderParts(file: com.drdisagree.teledrive.domain.model.DriveFile): List<String> {
        val key = "${file.chatId}|${file.folderId}"
        folderPartsCache[key]?.let { return it }
        val parts = ArrayList<String>()
        var id = file.folderId
        var guard = 0
        while (id != null && guard++ < 20) {
            val folder = fileRepository.getFolder(id) ?: break
            parts.add(0, folder.name)
            id = folder.parentId
        }
        val disk = runCatching {
            channelRepository.observeChannels().first().firstOrNull { it.chatId == file.chatId }?.label
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Teldra"
        return (listOf(disk) + parts).also { folderPartsCache[key] = it }
    }

    private val folderPartsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    fun setDiskActive(telegram: Boolean? = null, drive: Boolean? = null) {
        viewModelScope.launch {
            settingsRepository.update { p ->
                p.copy(
                    diskTelegramActive = telegram ?: p.diskTelegramActive,
                    diskDriveActive = drive ?: p.diskDriveActive
                )
            }
        }
    }

    fun setVideoViewMode(mode: ViewMode) {
        viewModelScope.launch { settingsRepository.update { it.copy(galleryVideoViewMode = mode) } }
    }

    /** Botão das vistas, igual nos separadores (pedido do Bruno). */
    fun setTabViewMode(tab: GalleryTab, mode: ViewMode) {
        if (tab == GalleryTab.VIDEOS) setVideoViewMode(mode)
        else GalleryViewModes.modes.value = GalleryViewModes.modes.value + (tab to mode)
    }

    private val selectionCapabilities: Flow<Pair<Set<String>, SelectionCapabilities>> = selection
        .flatMapLatest { ids ->
            flow {
                emit(ids to SelectionCapabilities.of(fileRepository.getFiles(ids.toList())))
            }
        }

    val uiState: StateFlow<GalleryUiState> = combine(
        tab,
        sort,
        selectionCapabilities,
        settingsRepository.preferences
            .map { it.galleryGridSize to it.albumGridSize }
            .distinctUntilChanged(),
        combine(
            albums,
            combine(tab, settingsRepository.preferences.map { it.galleryViewMode to it.galleryVideoViewMode }.distinctUntilChanged(), GalleryViewModes.modes) { t, (photos, videos), modes ->
                when {
                    isAlbumView -> photos
                    t == GalleryTab.VIDEOS -> videos
                    // Fotos em grelha e documentos em lista por omissão; o botão das vistas troca.
                    t == GalleryTab.DOCUMENTS -> modes[t] ?: ViewMode.LIST
                    else -> modes[t] ?: ViewMode.GRID
                }
            }
        ) { albumList, mode -> albumList to mode }
    ) { currentTab, (field, direction), selectionState, sizes, extras ->
        val (selected, capabilities) = selectionState
        val (albumList, mode) = extras
        val (gridSize, albumGridSize) = sizes
        GalleryUiState(
            tab = currentTab,
            albums = albumList,
            albumTitle = route?.title,
            viewMode = mode,
            isAlbumView = isAlbumView,
            gridSize = gridSize,
            albumGridSize = albumGridSize,
            sortField = field,
            sortDirection = direction,
            selection = selected,
            capabilities = capabilities,
            loaded = true
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryUiState())

    val days: StateFlow<List<GalleryDay>> = combine(spec, telegramActive, monthMode) { a, b, c -> Triple(a, b, c) }
        .flatMapLatest { (current, _, months) ->
            when {
                !current.isDated() -> flowOf(emptyList())
                months -> fileRepository.galleryDays(current).map { list ->
                    // Por meses: um cabeçalho por mês, com a soma das fotos desse mês.
                    list.groupBy { monthStart(it.dayStartMillis) }
                        .map { (start, d) -> GalleryDay(start, d.sumOf { it.count }) }
                }
                else -> fileRepository.galleryDays(current)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun FileQuerySpec.isDated(): Boolean =
        sortField == FileSortField.DATE_TAKEN || sortField == FileSortField.DATE_ADDED

    private fun pagedItems(spec: FileQuerySpec): Flow<PagingData<GalleryListItem>> {
        val scope = spec.categories.joinToString("+") { it.name }
        if (!spec.isDated()) {
            return fileRepository.pagedFiles(spec).map { data ->
                data.map<DriveFile, GalleryListItem> { GalleryListItem.Media(it, scope) }
            }
        }
        return fileRepository.pagedGallery(spec).map { data ->
            data.map { entry ->
                when (entry) {
                    is GalleryEntry.Day -> GalleryListItem.DayHeader(entry.dayStartMillis, scope)
                    is GalleryEntry.Item -> GalleryListItem.Media(entry.file, scope)
                }
            }
        }
    }

    private fun timestampFor(file: DriveFile, sortField: FileSortField): Long =
        if (sortField == FileSortField.DATE_ADDED) file.addedAt else file.createdAt

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    fun refresh() {
        if (_refreshing.value) return
        _refreshing.update { true }
        viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            syncRepository.fullResync()
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed < MIN_REFRESH_VISIBLE_MS) delay((MIN_REFRESH_VISIBLE_MS - elapsed).milliseconds)
            _refreshing.update { false }
        }
    }

    fun setTab(value: GalleryTab) {
        clearSelection()
        tab.update { value }
        if (!isAlbumView) lastTab = value
    }

    /** Atalho do Início pedido com a Galeria já aberta. */
    fun consumeTabRequest() {
        GalleryTabRequest.consume()?.let { setTab(it) }
    }

    fun setSort(field: FileSortField, direction: SortDirection) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(gallerySortField = field, gallerySortDirection = direction)
            }
        }
    }

    fun zoomIn() = applyZoom(GridZoomLevel::zoomedIn)

    fun zoomOut() = applyZoom(GridZoomLevel::zoomedOut)

    fun zoomAlbumsIn() = stepAlbumColumns(-1)

    fun zoomAlbumsOut() = stepAlbumColumns(1)

    private fun stepAlbumColumns(step: Int) {
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                prefs.copy(
                    albumGridSize = (prefs.albumGridSize + step)
                        .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
                )
            }
        }
    }

    private fun applyZoom(transform: (GridZoomLevel) -> GridZoomLevel) {
        viewModelScope.launch {
            settingsRepository.update { prefs ->
                when {
                    !isAlbumView && tab.value == GalleryTab.DOCUMENTS -> prefs
                    // Vídeos: juntar os dedos passa da lista às miniaturas e volta.
                    !isAlbumView && tab.value == GalleryTab.VIDEOS -> {
                        val next = transform(GridZoomLevel(prefs.galleryVideoViewMode, prefs.galleryGridSize))
                        prefs.copy(galleryVideoViewMode = next.viewMode, galleryGridSize = next.gridSize)
                    }
                    // Fotos: só muda quantas por linha (2 a 6); com 5 ou 6 ficam por meses.
                    !isAlbumView -> {
                        val next = transform(GridZoomLevel(ViewMode.GRID, prefs.galleryGridSize))
                        prefs.copy(galleryGridSize = if (next.viewMode == ViewMode.LIST) MAX_GRID_COLUMNS else next.gridSize)
                    }
                    else -> {
                        val next = transform(GridZoomLevel(prefs.galleryViewMode, prefs.galleryGridSize))
                        prefs.copy(galleryViewMode = next.viewMode, galleryGridSize = next.gridSize)
                    }
                }
            }
        }
    }

    fun toggleSelection(id: String) {
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        _allSelected.update { false }
        selection.update { emptySet() }
    }

    fun hasSelection(): Boolean = selection.value.isNotEmpty()

    fun selectAll() {
        viewModelScope.launch {
            selection.update { fileRepository.fileIds(spec.first()).toSet() }
            _allSelected.update { true }
            _clickSelection.update { false }
        }
    }

    fun selectOnly(id: String, byClick: Boolean) {
        _allSelected.update { false }
        _clickSelection.update { byClick }
        selection.update { setOf(id) }
    }

    fun selectRange(ids: List<String>) {
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { ids.toSet() }
    }

    fun startRangeSelection() {
        rangeBase = selection.value
    }

    fun extendRangeSelection(ids: List<String>) {
        val base = rangeBase ?: return
        _allSelected.update { false }
        _clickSelection.update { false }
        selection.update { base + ids }
    }

    fun endRangeSelection() {
        rangeBase = null
    }

    suspend fun childFolders(parentId: String?): List<DriveFolder> =
        fileRepository.observeFolders(parentId, showHidden = true, showArchived = true).first()

    suspend fun createFolderIn(parentId: String?, name: String): Boolean =
        when (val result = fileRepository.createFolder(parentId, name)) {
            is AppResult.Success -> true
            is AppResult.Failure -> {
                report(result.error)
                false
            }
        }

    fun moveSelected(targetFolderId: String?) {
        val ids = selection.value.toList()
        clearSelection()
        if (ids.isEmpty()) return
        viewModelScope.launch { fileRepository.moveFiles(ids, targetFolderId).reportFailure() }
    }

    fun cutSelected() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        clearSelection()
        clipboard.cut(CutItems(ids, emptyList()))
        _messages.tryEmit(UiText.Resource(Res.string.files_cut_count, ids.size))
    }

    fun trashSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { trashRepository.moveFilesToTrash(ids).reportFailure() }
    }

    fun downloadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            ids.forEach { transferRepository.enqueueDownload(it).reportFailure() }
        }
    }

    fun uploadSelected() {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            ids.forEach { transferRepository.enqueueUpload(it).reportFailure() }
        }
    }

    private val _renameTarget = MutableStateFlow<DriveFile?>(null)
    val renameTarget: StateFlow<DriveFile?> = _renameTarget.asStateFlow()

    fun requestRenameSelected() {
        requestRename(selection.value.singleOrNull() ?: return)
    }

    fun requestRename(id: String) {
        viewModelScope.launch { _renameTarget.value = fileRepository.getFile(id) }
    }

    private val _albumFolder = MutableStateFlow<DriveFolder?>(null)
    val albumFolder: StateFlow<DriveFolder?> = _albumFolder.asStateFlow()

    private val _albumRename = MutableStateFlow<DriveFolder?>(null)
    val albumRename: StateFlow<DriveFolder?> = _albumRename.asStateFlow()

    private val _albumInfo = MutableStateFlow<DriveFolder?>(null)
    val albumInfo: StateFlow<DriveFolder?> = _albumInfo.asStateFlow()

    fun openAlbumMenu(folderId: String) {
        viewModelScope.launch { _albumFolder.value = fileRepository.getFolder(folderId) }
    }

    fun dismissAlbumMenu() {
        _albumFolder.value = null
    }

    fun downloadAlbum(folderId: String) {
        viewModelScope.launch {
            val ids = fileRepository.fileIdsInTree(folderId)
            ids.forEach { transferRepository.enqueueDownload(it).reportFailure() }
            if (ids.isNotEmpty()) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, ids.size))
            }
        }
    }

    fun setAlbumFavorite(folderId: String, favorite: Boolean) {
        viewModelScope.launch { fileRepository.setFolderFavorite(folderId, favorite) }
    }

    fun setAlbumAvailableOffline(folderId: String, available: Boolean) {
        viewModelScope.launch {
            val queued = makeAvailableOffline(emptyList(), listOf(folderId), available)
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun setAlbumHidden(folderId: String, hidden: Boolean) {
        viewModelScope.launch { fileRepository.setFolderHidden(folderId, hidden) }
    }

    fun setAlbumArchived(folderId: String, archived: Boolean) {
        viewModelScope.launch { fileRepository.setFolderArchived(folderId, archived) }
    }

    fun requestAlbumRename(folder: DriveFolder) {
        _albumRename.value = folder
    }

    fun dismissAlbumRename() {
        _albumRename.value = null
    }

    fun confirmAlbumRename(newName: String) {
        val folder = _albumRename.value ?: return
        _albumRename.value = null
        viewModelScope.launch { fileRepository.renameFolder(folder.id, newName).reportFailure() }
    }

    fun trashAlbum(folderId: String) {
        viewModelScope.launch { trashRepository.moveFolderToTrash(folderId).reportFailure() }
    }

    fun showAlbumInfo(folder: DriveFolder) {
        _albumInfo.value = folder
    }

    fun dismissAlbumInfo() {
        _albumInfo.value = null
    }

    fun dismissRename() {
        _renameTarget.value = null
    }

    fun confirmRename(newName: String) {
        val target = _renameTarget.value ?: return
        _renameTarget.value = null
        clearSelection()
        viewModelScope.launch { fileRepository.renameFile(target.id, newName).reportFailure() }
    }

    fun favoriteSelected(favorite: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesFavorite(ids, favorite) }
    }

    fun setSelectedAvailableOffline(available: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch {
            val queued = makeAvailableOffline(ids, available = available)
            if (queued > 0) {
                _messages.tryEmit(UiText.Resource(Res.string.files_queued_for_download, queued))
            }
        }
    }

    fun hideSelected(hidden: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesHidden(ids, hidden) }
    }

    fun archiveSelected(archived: Boolean) {
        val ids = selection.value.toList()
        clearSelection()
        viewModelScope.launch { fileRepository.setFilesArchived(ids, archived) }
    }

    companion object {
        private const val MIN_REFRESH_VISIBLE_MS = 700L
    }
}

/** Primeiro dia do mês (hora local) de [millis]. */
internal fun monthStart(millis: Long): Long = java.util.Calendar.getInstance().run {
    timeInMillis = millis
    set(java.util.Calendar.DAY_OF_MONTH, 1)
    set(java.util.Calendar.HOUR_OF_DAY, 0)
    set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0)
    set(java.util.Calendar.MILLISECOND, 0)
    timeInMillis
}

/** O separador escolhido por último (a Galeria volta a abrir nele). */
private var lastTab: GalleryTab = GalleryTab.PHOTOS
private const val MONTH_MODE_COLUMNS = 5

/** Vista escolhida em Fotos e Documentos (enquanto a app está aberta). */
object GalleryViewModes {
    val modes = kotlinx.coroutines.flow.MutableStateFlow<Map<GalleryTab, ViewMode>>(emptyMap())
}
