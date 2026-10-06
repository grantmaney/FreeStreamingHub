package com.grant.freestreaminghub.ui.classics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.ClassicDetail
import com.grant.freestreaminghub.data.ClassicPosters
import com.grant.freestreaminghub.data.Classics
import com.grant.freestreaminghub.data.WatchProgress
import com.grant.freestreaminghub.ui.ClassicRoute
import com.grant.freestreaminghub.ui.components.ErrorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ClassicDetailUiState {
    data object Loading : ClassicDetailUiState
    data class Ready(val detail: ClassicDetail) : ClassicDetailUiState
    data class Error(val message: String) : ClassicDetailUiState
}

class ClassicDetailViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val id = savedStateHandle.toRoute<ClassicRoute>().id
    private val _state = MutableStateFlow<ClassicDetailUiState>(ClassicDetailUiState.Loading)
    val state: StateFlow<ClassicDetailUiState> = _state.asStateFlow()

    val progress: StateFlow<WatchProgress?> = HubApp.library.progress
        .map { list -> list.firstOrNull { it.id == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        load()
    }

    fun load() {
        _state.value = ClassicDetailUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                ClassicDetailUiState.Ready(Classics.detail(id))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ClassicDetailUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }
}

/** [onPlay] gets the detail and where to start (ms): the saved position to resume, or 0. */
@Composable
fun ClassicDetailScreen(onPlay: (ClassicDetail, Long) -> Unit, viewModel: ClassicDetailViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val s = state) {
            ClassicDetailUiState.Loading -> Text("Loading…", color = Color.LightGray, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
            is ClassicDetailUiState.Error -> ErrorMessage("Couldn't load this film.", s.message, viewModel::load)
            is ClassicDetailUiState.Ready -> Content(s.detail, progress, onPlay)
        }
    }
}

@Composable
private fun Content(detail: ClassicDetail, progress: WatchProgress?, onPlay: (ClassicDetail, Long) -> Unit) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(detail.videoUrl) { if (detail.videoUrl != null) playFocus.requestFocus() }
    val resumable = progress?.isResumable == true
    var image by remember(detail.item.id) { mutableStateOf(detail.item.imageUrl) }
    LaunchedEffect(detail.item.id) { ClassicPosters.posterFor(detail.item)?.let { image = it } }

    Row(
        modifier = Modifier.padding(48.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = image,
            contentDescription = detail.item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 240.dp, height = 340.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF222222)),
        )
        Column(Modifier.fillMaxWidth(0.8f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(detail.item.title, color = Color.White, fontSize = 34.sp, lineHeight = 42.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(detail.item.year, detail.runtime, "Public domain", "Plays in this app").joinToString("  ·  "),
                color = Color(0xFFDDDDDD),
                fontSize = 17.sp,
            )
            Text(
                detail.description.ifBlank { "No description available." },
                color = Color.White,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                maxLines = 7,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.videoUrl == null) {
                Text("Sorry, this film has no playable video file.", color = Color(0xFFFF8A80), fontSize = 16.sp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(
                        onClick = { onPlay(detail, if (resumable) progress!!.positionMs else 0L) },
                        colors = ButtonDefaults.colors(
                            containerColor = Color.White.copy(alpha = 0.85f),
                            contentColor = Color.Black,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black,
                        ),
                        modifier = Modifier.focusRequester(playFocus),
                    ) {
                        Text(if (resumable) "▶  Resume at ${formatTime(progress!!.positionMs)}" else "▶  Play", fontSize = 18.sp)
                    }
                    if (resumable) {
                        OutlinedButton(onClick = { onPlay(detail, 0L) }) { Text("Start over", fontSize = 18.sp) }
                    }
                }
            }
            Text("From the Internet Archive (archive.org)", color = Color.Gray, fontSize = 12.sp)
        }
    }
}

/** 3725000 ms -> "1:02:05". */
fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
