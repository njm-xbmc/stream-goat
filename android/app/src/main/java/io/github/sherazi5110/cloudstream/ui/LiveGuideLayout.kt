package io.github.sherazi5110.cloudstream.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sherazi5110.cloudstream.LiveTv

/**
 * B2B GOAT TV's TV guide, laid out like B2B FORGE TV's: a header with the highlighted programme (channel, title, time,
 * progress, what it's about), the groups down the left, and a timeline grid: one row per channel, its programmes
 * across, all rows moving together, with a line at the time now. OK plays the channel; holding OK opens its menu.
 * In the Haven theme the highlight is the violet-to-pink of Forge's Haven.
 */
@Composable
internal fun LiveGuideGrid(
    shown: List<LiveTv.Channel>,
    filters: List<String>,
    counts: Map<String, Int>,
    filter: String,
    onFilter: (String) -> Unit,
    favourites: Set<String>,
    numberOf: (LiveTv.Channel) -> Int,
    now: Long,
    guideVersion: Int,
    toolbar: @Composable () -> Unit,
    onPlay: (LiveTv.Channel) -> Unit,
    onMenu: (LiveTv.Channel) -> Unit,
) {
    // The window: from the half hour before now, 12 hours ahead.
    val start = remember(now / 1_800_000L) { now / 1_800_000L * 1_800_000L }
    val end = start + 12 * 3_600_000L
    val perMinute: Dp = 6.dp
    val channelColumn = 230.dp
    val rowHeight = 64.dp
    val hScroll = rememberScrollState()
    var focusedChannel by remember { mutableStateOf<LiveTv.Channel?>(null) }
    var focusedProgramme by remember { mutableStateOf<LiveTv.Programme?>(null) }
    val haven = ThemeState.preset == ThemePreset.HAVEN
    val highlight: Brush = if (haven) Brush.horizontalGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))) else Palette.accentBrush
    val listState = rememberLazyListState()
    LaunchedEffect(filter) { listState.scrollToItem(0) }

    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)) {
        toolbar()
        // The highlighted programme.
        val c = focusedChannel?.let { f -> shown.firstOrNull { it.key == f.key } } ?: shown.firstOrNull()
        val p = focusedProgramme ?: c?.let { remember(it.key, guideVersion, now / 60_000) { LiveTv.nowNext(it, now).first } }
        GuideHeader(c, p, c?.let(numberOf) ?: 0, now, highlight)
        Row(Modifier.fillMaxSize().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Groups.
            Column(Modifier.width(190.dp).fillMaxHeight().background(Palette.pane(0.70f), RoundedCornerShape(18.dp))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)).padding(8.dp)) {
                Text("GROUPS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = Palette.muted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(filters, key = { "g|$it" }) { f ->
                        val on = f == filter
                        Row(Modifier.fillMaxWidth().card(RoundedCornerShape(12.dp), focusScale = 1.02f) { onFilter(f) }
                            .then(if (on) Modifier.background(highlight, RoundedCornerShape(12.dp)) else Modifier)
                            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(f, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (on) Color.White else Palette.text.copy(alpha = 0.78f), modifier = Modifier.weight(1f))
                            counts[f]?.let { Text(it.toString(), style = MaterialTheme.typography.labelSmall, color = if (on) Color.White else Palette.muted) }
                        }
                    }
                }
            }
            // The timeline grid.
            Column(Modifier.weight(1f).fillMaxHeight().background(Palette.pane(0.70f), RoundedCornerShape(18.dp))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))) {
                TimeRuler(start, end, now, perMinute, channelColumn, hScroll)
                if (shown.isEmpty()) Text("No channels in this group", style = MaterialTheme.typography.bodyMedium, color = Palette.muted,
                    modifier = Modifier.padding(30.dp))
                LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(shown, key = { it.key }) { ch ->
                        GuideRow(ch, numberOf(ch), ch.key in favourites, start, end, now, guideVersion, perMinute, channelColumn, rowHeight, hScroll, highlight,
                            onFocus = { prog -> focusedChannel = ch; focusedProgramme = prog },
                            onPlay = { onPlay(ch) }, onMenu = { onMenu(ch) })
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideHeader(c: LiveTv.Channel?, p: LiveTv.Programme?, number: Int, now: Long, highlight: Brush) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(118.dp).background(Palette.pane(0.70f), RoundedCornerShape(18.dp))
        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (c == null) { Text("Pick a channel", style = MaterialTheme.typography.titleMedium); return@Row }
        ChannelLogo(c, 64.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(listOfNotNull("CH $number".takeIf { number > 0 }, c.name).joinToString(" · "), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p?.title ?: "No guide for this channel", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p != null) {
                val live = now in p.start until p.stop
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text("${clockOf(p.start)} – ${clockOf(p.stop)}", style = MaterialTheme.typography.labelMedium, color = Palette.text.copy(alpha = 0.8f))
                    if (live) Text("LIVE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = Color.White,
                        modifier = Modifier.padding(start = 8.dp).background(highlight, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp))
                    if (live) Text("${((p.stop - now) / 60_000).coerceAtLeast(0)} min left", style = MaterialTheme.typography.labelSmall,
                        color = Palette.muted, modifier = Modifier.padding(start = 8.dp))
                }
                if (live) LinearProgressIndicator(progress = { ((now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f) },
                    color = Color(0xFFEC4899), trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.padding(top = 6.dp).width(260.dp).height(4.dp))
                p.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.text.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Text(clockOf(now), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Palette.text.copy(alpha = 0.9f),
            modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun TimeRuler(start: Long, end: Long, now: Long, perMinute: Dp, channelColumn: Dp, hScroll: ScrollState) {
    Row(Modifier.fillMaxWidth().height(34.dp).background(Color.White.copy(alpha = 0.04f)), verticalAlignment = Alignment.CenterVertically) {
        Text("TODAY", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = Palette.muted,
            modifier = Modifier.width(channelColumn).padding(start = 14.dp))
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll, enabled = false)) {
            Box(Modifier.width(perMinute * ((end - start) / 60_000L).toInt()).fillMaxHeight()) {
                var t = start
                while (t < end) {
                    val x = perMinute * ((t - start) / 60_000L).toInt()
                    Text(clockOf(t), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Palette.text.copy(alpha = 0.75f),
                        modifier = Modifier.offset(x = x + 8.dp).align(Alignment.CenterStart))
                    t += 1_800_000L
                }
                if (now in start until end) Box(Modifier.offset(x = perMinute * ((now - start) / 60_000L).toInt()).width(2.dp).fillMaxHeight()
                    .background(Color(0xFFEC4899)))
            }
        }
    }
}

@Composable
private fun GuideRow(
    c: LiveTv.Channel, number: Int, favourite: Boolean, start: Long, end: Long, now: Long, guideVersion: Int,
    perMinute: Dp, channelColumn: Dp, rowHeight: Dp, hScroll: ScrollState, highlight: Brush,
    onFocus: (LiveTv.Programme?) -> Unit, onPlay: () -> Unit, onMenu: () -> Unit,
) {
    val programmes = remember(c.key, guideVersion, start) { LiveTv.programmes(c, start, end).filter { it.stop > start && it.start < end }.sortedBy { it.start } }
    Row(Modifier.fillMaxWidth().height(rowHeight).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // The channel.
        Row(Modifier.width(channelColumn).fillMaxHeight().padding(horizontal = 6.dp)
            .card(RoundedCornerShape(12.dp), focusScale = 1.02f, onFocus = { onFocus(null) }, onLongClick = onMenu) { onPlay() }
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(number.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Palette.muted,
                maxLines = 1, modifier = Modifier.width(30.dp))
            ChannelLogo(c, 40.dp)
            Text(c.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp))
            if (favourite) Text("★", color = Color(0xFFFBBF24), style = MaterialTheme.typography.labelMedium)
        }
        // Its programmes, on the shared timeline.
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(hScroll)) {
            val total = perMinute * ((end - start) / 60_000L).toInt()
            Box(Modifier.width(total).fillMaxHeight()) {
                if (programmes.isEmpty()) {
                    ProgrammeCell("No guide information", null, Modifier.width(total), live = false, highlight = highlight,
                        onFocus = { onFocus(null) }, onMenu = onMenu, onPlay = onPlay)
                } else programmes.forEach { p ->
                    val from = maxOf(p.start, start); val to = minOf(p.stop, end)
                    val x = perMinute * ((from - start) / 60_000L).toInt()
                    val w = (perMinute * ((to - from) / 60_000L).toInt()).coerceAtLeast(24.dp)
                    ProgrammeCell(p.title, "${clockOf(p.start)} – ${clockOf(p.stop)}", Modifier.offset(x = x).width(w), live = now in p.start until p.stop,
                        highlight = highlight, onFocus = { onFocus(p) }, onMenu = onMenu, onPlay = onPlay)
                }
                if (now in start until end) Box(Modifier.offset(x = perMinute * ((now - start) / 60_000L).toInt()).width(2.dp).fillMaxHeight()
                    .background(Color(0xFFEC4899).copy(alpha = 0.85f)))
            }
        }
    }
}

@Composable
private fun ProgrammeCell(title: String, time: String?, modifier: Modifier, live: Boolean, highlight: Brush,
                          onFocus: () -> Unit, onMenu: () -> Unit, onPlay: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.fillMaxHeight().padding(horizontal = 2.dp)
        .onFocusChanged { focused = it.hasFocus }
        .card(shape, focusScale = 1f, onFocus = { onFocus() }, onLongClick = onMenu) { onPlay() }
        .then(if (focused) Modifier.background(highlight, shape)
            else Modifier.background(Color.White.copy(alpha = if (live) 0.12f else 0.06f), shape))
        .border(1.dp, Color.White.copy(alpha = if (live) 0.18f else 0.08f), shape)
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = Color.White)
        time?.let { Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = if (focused) Color.White.copy(alpha = 0.9f) else Palette.muted) }
    }
}

private fun clockOf(t: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))
