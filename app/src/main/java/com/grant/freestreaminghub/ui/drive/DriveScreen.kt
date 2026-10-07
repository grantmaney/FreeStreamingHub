package com.grant.freestreaminghub.ui.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.DriveItem
import com.grant.freestreaminghub.data.DriveItemKind
import com.grant.freestreaminghub.data.WebDavClient
import com.grant.freestreaminghub.data.WebDavRepository
import com.grant.freestreaminghub.ui.DriveRoute
import com.grant.freestreaminghub.ui.components.CardShape
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.hubCardBorder
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface DriveUiState {
    data object Loading : DriveUiState
    data object NotSetUp : DriveUiState
    data class Ready(val items: List<DriveItem>) : DriveUiState
    data class Error(val message: String) : DriveUiState
}

/** One folder of the drive. Each folder is its own DriveRoute, so Back goes up a level. */
class DriveViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val folderUrl = savedStateHandle.toRoute<DriveRoute>().folderUrl
    private val repository = WebDavClient.fromBuildConfig()?.let(::WebDavRepository)

    private val _state = MutableStateFlow<DriveUiState>(DriveUiState.Loading)
    val state: StateFlow<DriveUiState> = _state.asStateFlow()

    /** "Drive / Movies / 1960s": the folders below the top one, decoded. */
    val breadcrumb: String = buildList {
        add("Drive")
        val root = repository?.rootUrl?.toHttpUrlOrNull()
        val here = folderUrl?.toHttpUrlOrNull()
        if (root != null && here != null) {
            addAll(here.pathSegments.filter { it.isNotEmpty() }.drop(root.pathSegments.count { it.isNotEmpty() }))
        }
    }.joinToString("  /  ")

    init {
        load()
    }

    fun load() {
        val repo = repository ?: run { _state.value = DriveUiState.NotSetUp; return }
        _state.value = DriveUiState.Loading
        viewModelScope.launch {
            _state.value = repo.folder(folderUrl).fold(
                onSuccess = { DriveUiState.Ready(it) },
                // The message never includes request headers, so no credentials can reach the screen.
                onFailure = { DriveUiState.Error(it.message ?: it::class.simpleName.orEmpty()) },
            )
        }
    }
}

/**
 * A grid of the drive's files and folders. Folders open with [onOpenFolder]; video files
 * play with [onPlay] (in-app, through the Media3 player); other files can't be opened.
 */
@Composable
fun DriveScreen(
    onOpenFolder: (DriveItem) -> Unit,
    onPlay: (DriveItem) -> Unit,
    viewModel: DriveViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Hub.Ink)) {
        when (val s = state) {
            DriveUiState.Loading -> Text("Loading…", color = Hub.TextDim, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
            DriveUiState.NotSetUp -> Text(
                "No drive set up. Add WEBDAV_SERVER_URL (plus WEBDAV_USERNAME and WEBDAV_PASSWORD) to local.properties and rebuild.",
                color = Hub.TextDim,
                fontSize = 18.sp,
                modifier = Modifier.padding(48.dp),
            )
            is DriveUiState.Error -> ErrorMessage("Couldn't open the drive.", s.message, viewModel::load)
            is DriveUiState.Ready -> DriveGrid(viewModel.breadcrumb, s.items, onOpenFolder, onPlay)
        }
    }
}

@Composable
private fun DriveGrid(
    breadcrumb: String,
    items: List<DriveItem>,
    onOpenFolder: (DriveItem) -> Unit,
    onPlay: (DriveItem) -> Unit,
) {
    // Remembers the focused tile, so coming back from a subfolder or the player lands on it again.
    val focusMemory = rememberFocusMemory(initialKey = items.firstOrNull()?.url)
    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(breadcrumb, color = Color.White, fontSize = 32.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (items.isEmpty()) "This folder is empty." else "${items.size} items. Videos play right here.",
                    color = Hub.TextDim,
                    fontSize = 15.sp,
                )
            }
        }
        items(items, key = { it.url }) { item ->
            DriveTile(
                item = item,
                onClick = {
                    when (item.kind) {
                        DriveItemKind.Folder -> onOpenFolder(item)
                        DriveItemKind.Video -> onPlay(item)
                        DriveItemKind.File -> Unit // Not something the player can open.
                    }
                },
                modifier = Modifier.rememberFocus(item.url, focusMemory),
            )
        }
    }
}

/** A file or folder: a coloured panel with its type, then the name and size. */
@Composable
private fun DriveTile(item: DriveItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (label, panel) = when (item.kind) {
        DriveItemKind.Folder -> "FOLDER" to SolidColor(Hub.SurfaceHigh)
        DriveItemKind.Video -> "▶  ${item.extension}" to Hub.Accent
        DriveItemKind.File -> item.extension.ifEmpty { "FILE" } to SolidColor(Hub.Surface)
    }
    Card(
        onClick = { if (item.kind != DriveItemKind.File) SoundFx.select(); onClick() },
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.06f),
        border = hubCardBorder(),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(panel, alpha = if (item.kind == DriveItemKind.File) 1f else 0.9f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (item.kind == DriveItemKind.File) Hub.TextFaint else Hub.Text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    item.name,
                    color = if (item.kind == DriveItemKind.File) Hub.TextDim else Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp,
                )
                Text(item.sizeLabel ?: if (item.kind == DriveItemKind.Folder) "Folder" else "", color = Hub.TextFaint, fontSize = 12.sp)
            }
        }
    }
}
