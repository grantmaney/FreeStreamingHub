package com.grant.freestreaminghub.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.TmdbImages
import com.grant.freestreaminghub.data.WatchChoice
import com.grant.freestreaminghub.data.WatchOption
import com.grant.freestreaminghub.data.serviceName
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub

/** Rows shown before "More options"; most titles fit, long rent/buy lists fold away. */
private const val SHOWN_AT_FIRST = 5

private val RowShape = RoundedCornerShape(14.dp)

/**
 * "Where to watch": every way to watch, one line each, best first (the same choice as the Play
 * button), e.g. "✓ Included with Hulu", "Free with ads on Tubi", "Rent $3.99 · Buy $14.99 on
 * Prime Video". Long lists show the first few and a "More options" button for the rest.
 */
@Composable
fun WhereToWatch(
    /** Ranked choices; null if they couldn't be loaded. */
    choices: List<WatchChoice>?,
    /** "Rent $3.99 · Buy $14.99" for a rent/buy choice when prices are known, else null. */
    priceText: (WatchChoice) -> String?,
    onChoiceClick: (WatchChoice) -> Unit,
    onTopRowFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    // After "More options", focus moves to the first newly shown row (the button disappears).
    val firstMoreFocus = remember { FocusRequester() }
    Column(modifier = modifier.padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Where to watch", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(bottom = 4.dp))
        when {
            choices == null -> Note("Couldn't load streaming options right now.")
            choices.isEmpty() -> Note("Not available to stream, rent, or buy in the US right now.")
            else -> {
                // When the best way costs nothing extra (your service, or free), the rent/buy
                // stores are just noise: fold them into "More options".
                val noCost = { c: WatchChoice -> c.option != WatchOption.RentOrBuy && (c.option != WatchOption.Subscription || c.isMine) }
                val firstCount = if (noCost(choices.first())) choices.takeWhile(noCost).size.coerceIn(1, SHOWN_AT_FIRST) else SHOWN_AT_FIRST
                val shown = if (expanded) choices else choices.take(firstCount)
                shown.forEachIndexed { index, choice ->
                    ChoiceRow(
                        choice = choice,
                        text = choiceText(choice, priceText(choice)),
                        isBest = index == 0,
                        onClick = { onChoiceClick(choice) },
                        modifier = when (index) {
                            0 -> Modifier.onFocusChanged { if (it.hasFocus) onTopRowFocused() }
                            firstCount -> Modifier.focusRequester(firstMoreFocus)
                            else -> Modifier
                        },
                    )
                }
                val hidden = choices.size - shown.size
                if (hidden > 0) {
                    SecondaryButton("More options ($hidden)  ▾", { expanded = true }, Modifier.padding(top = 4.dp))
                }
                if (expanded && choices.size > firstCount) {
                    LaunchedEffect(Unit) { runCatching { firstMoreFocus.requestFocus() } }
                }
            }
        }
        // TMDB's provider data comes from JustWatch, and their terms ask for this credit.
        Text("Streaming availability data from JustWatch", color = Hub.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** The words for one line, e.g. "✓ Included with Hulu" or "Rent $3.99 on Apple TV". */
private fun choiceText(choice: WatchChoice, price: String?): String {
    val name = choice.provider.serviceName
    return when (choice.option) {
        // The tick marks your own services; other subscriptions read the same, but dimmer.
        WatchOption.Subscription -> if (choice.isMine) "✓  Included with $name" else "Included with $name"
        WatchOption.Free -> "Free on $name"
        WatchOption.FreeWithAds -> "Free on $name"
        WatchOption.RentOrBuy -> "${price ?: "Rent or buy"} on $name"
    }
}

/** One focusable line: service logo, what it costs, and a "Best" tag on the top choice. */
@Composable
private fun ChoiceRow(choice: WatchChoice, text: String, isBest: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier
            .width(620.dp)
            .onFocusChanged {
                if (it.isFocused && !focused) SoundFx.move()
                focused = it.isFocused
            },
        shape = ClickableSurfaceDefaults.shape(RowShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Hub.Text.copy(alpha = 0.08f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(PaddingValues(horizontal = 12.dp, vertical = 10.dp)),
        ) {
            AsyncImage(
                model = TmdbImages.logo(choice.provider.logoPath),
                contentDescription = null, // The name is in the text next to it.
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Hub.SurfaceHigh),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                // Your services stand out in mint, like the green ticks elsewhere.
                color = when {
                    focused -> Color.Unspecified
                    choice.option != WatchOption.Subscription -> Color.Unspecified
                    choice.isMine -> Hub.Mint
                    else -> Hub.TextDim
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isBest) {
                Badge("BEST", color = if (focused) Hub.Ink else Hub.Mint, textColor = if (focused) Hub.Text else Hub.Ink)
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Hub.TextDim, fontSize = 16.sp)
}
