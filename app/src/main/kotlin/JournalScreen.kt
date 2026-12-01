package com.healthify.app.ui.history

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.history.HistoryRepository
import com.healthify.app.history.JournalItem
import com.healthify.app.history.JournalSearch
import com.healthify.app.journal.DayTags
import com.healthify.app.time.DayClock
import com.healthify.app.ui.charts.Moods
import com.healthify.app.ui.journal.tagLine
import com.healthify.app.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MonthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val ItemDate = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)

/** Everything written: notes and tags, newest first, searchable and by tag. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun JournalScreen(history: HistoryRepository, onBack: () -> Unit, onOpenDay: (LocalDate) -> Unit) {
    val items by remember { history.journalFlow() }.collectAsState(initial = null)
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val today = DayClock.today()

    Scaffold(
        topBar = { TabHeader("Journal", kicker = "Only on this phone", onBack = onBack) },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        val all = items ?: return@Scaffold
        if (all.isEmpty()) {
            EmptyJournal(Modifier.padding(pad), onWrite = { onOpenDay(today) })
            return@Scaffold
        }
        val tags = remember(all) { JournalSearch.tags(all) }
        val shown = remember(all, query, tag) { JournalSearch.filter(all, query, tag) }
        val months = remember(shown) { shown.groupBy { YearMonth.from(it.date) }.toList() }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = LocalBottomBarClearance.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search your notes", color = TextDim) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextMuted) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search", tint = TextMuted) }
                    }),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = glassFieldColors(Teal)
                )
            }
            if (tags.isNotEmpty()) item(key = "tags") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tags, key = { it }) { t ->
                        GlassChip(
                            DayTags.label(t), selected = tag == t, color = Teal, leading = DayTags.emoji(t),
                            onClick = { tag = if (tag == t) null else t }
                        )
                    }
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Text(
                    "Nothing matches.", style = MaterialTheme.typography.bodyMedium, color = TextMuted,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
                )
            }
            months.forEach { (month, list) ->
                item(key = "m$month") {
                    Text(
                        month.format(MonthTitle).uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall, color = TextMuted,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
                    )
                }
                items(list, key = { it.date.toString() }) { item ->
                    EntryCard(item, today, Modifier.animateItemPlacement()) { onOpenDay(item.date) }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(item: JournalItem, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = onClick) {
        Row(Modifier.padding(16.dp)) {
            Text(item.mood?.let(Moods::face) ?: "📝", fontSize = 24.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (item.date) {
                        today              -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else               -> item.date.format(ItemDate)
                    },
                    style = MaterialTheme.typography.titleSmall, color = TextPrimary
                )
                if (item.note.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.note, style = MaterialTheme.typography.bodyMedium, color = TextPrimary.copy(alpha = 0.86f), maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
                if (item.tags.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(tagLine(item.tags), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
    }
}

@Composable
private fun EmptyJournal(modifier: Modifier, onWrite: () -> Unit) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(26.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("📝", fontSize = 42.sp)
                Spacer(Modifier.height(10.dp))
                Text("Nothing written yet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Add a line or a few tags at the end of a check-in, or on any day's page. They never leave this phone.",
                    style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                GlowButton("Write about today", onWrite, accent = Teal, height = 52.dp)
            }
        }
    }
}
