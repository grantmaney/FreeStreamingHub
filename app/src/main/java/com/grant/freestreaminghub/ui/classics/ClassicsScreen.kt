package com.grant.freestreaminghub.ui.classics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.ClassicCollection
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.Classics
import com.grant.freestreaminghub.data.queueAfter
import com.grant.freestreaminghub.ui.components.ErrorMessage
import com.grant.freestreaminghub.ui.components.PositionFocusedItem
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.grant.freestreaminghub.ui.theme.Hub

data class ClassicRow(val title: String, val items: List<ClassicItem>)

sealed interface ClassicsUiState {
    data object Loading : ClassicsUiState
    data class Ready(val rows: List<ClassicRow>) : ClassicsUiState
    data class Error(val message: String) : ClassicsUiState
}

class ClassicsViewModel : ViewModel() {
    private val _state = MutableStateFlow<ClassicsUiState>(ClassicsUiState.Loading)
    val state: StateFlow<ClassicsUiState> = _state.asStateFlow()

    /** id -> how far through (0..1), for the red resume bars. */
    val progress: StateFlow<Map<String, Float>> = HubApp.library.progress
        .map { list -> list.associate { it.id to it.fraction } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        load()
    }

    fun load() {
        _state.value = ClassicsUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                coroutineScope {
                    val rows = ClassicCollection.entries.map { c -> async { ClassicRow(c.label, Classics.collection(c)) } }.awaitAll()
                    ClassicsUiState.Ready(rows.filter { it.items.isNotEmpty() })
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ClassicsUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }
}

@Composable
fun ClassicsScreen(onItemClick: (ClassicItem, String) -> Unit, viewModel: ClassicsViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Hub.Ink)) {
        when (val s = state) {
            ClassicsUiState.Loading -> Text("Loading classics…", color = Hub.TextDim, fontSize = 22.sp, modifier = Modifier.padding(48.dp))
            is ClassicsUiState.Error -> ErrorMessage("Couldn't reach the Internet Archive.", s.message, viewModel::load)
            is ClassicsUiState.Ready -> {
                val first = s.rows.firstOrNull()?.items?.firstOrNull()?.let { "${s.rows.first().title}/${it.id}" }
                val focusMemory = rememberFocusMemory(initialKey = first)
                PositionFocusedItem(parentFraction = 0f, offset = 150.dp) {
                    LazyColumn(contentPadding = PaddingValues(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        item(key = "header") {
                            Column(Modifier.padding(horizontal = 48.dp)) {
                                Text("Classics", color = Color.White, fontSize = 32.sp)
                                Text(
                                    "Public-domain films from the Internet Archive. They play right here, free, no app needed.",
                                    color = Hub.TextDim,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                        items(s.rows, key = { it.title }) { row ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(row.title, color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(start = 48.dp))
                                PositionFocusedItem(parentFraction = 0f, offset = 48.dp) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        items(row.items, key = { it.id }) { item ->
                                            ClassicCard(
                                                item = item,
                                                onClick = { onItemClick(item, queueAfter(item, row.items)) },
                                                progress = progress[item.id],
                                                showBadge = false,
                                                modifier = Modifier.rememberFocus("${row.title}/${item.id}", focusMemory),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "credit") {
                            Text(
                                "Films courtesy of the Internet Archive (archive.org).",
                                color = Hub.TextFaint,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 48.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
